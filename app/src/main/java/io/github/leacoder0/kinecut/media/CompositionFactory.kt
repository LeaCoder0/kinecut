package io.github.leacoder0.kinecut.media

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.OverlaySettings
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import io.github.leacoder0.kinecut.assets.FilterKind
import io.github.leacoder0.kinecut.model.AudioTrack
import io.github.leacoder0.kinecut.model.Clip
import io.github.leacoder0.kinecut.model.ClipType
import io.github.leacoder0.kinecut.model.EffectLayer
import io.github.leacoder0.kinecut.model.MediaLayer
import io.github.leacoder0.kinecut.model.Project
import io.github.leacoder0.kinecut.model.StickerAnim
import io.github.leacoder0.kinecut.model.StickerLayer
import io.github.leacoder0.kinecut.model.VisualLayer

/**
 * Turns a [Project] into a Media3 [Composition]; the same graph drives preview and export.
 *
 * - One video sequence per video picture-in-picture layer, first, topmost first: media3's
 *   compositor draws input 0 on top and times the output from it, so each is padded with gaps to
 *   the full timeline. The compositor places it and hides it (alpha 0) outside its time range,
 *   which also hides the gaps' black frames.
 * - Then the primary clips, each fitted to the output frame (+ its own filter).
 * - One audio-only sequence per audio track, delayed by a leading gap.
 * - Composition effects run after compositing: effect layers, then all bitmap layers in z-order.
 */
@UnstableApi
class CompositionFactory(private val bitmaps: LayerBitmaps) {

    /**
     * [withPip] = false leaves video picture-in-picture out: CompositionPlayer's multi-input graph
     * deadlocks on paused seeks, so the preview draws those layers itself (see PipPreview).
     */
    fun build(project: Project, withPip: Boolean = true): Composition {
        val w = project.aspect.width
        val h = project.aspect.height
        val total = project.durationMs

        // Declaring both track types makes photos (no audio) mix into a single audio stream.
        val primary = EditedMediaItemSequence.Builder(AUDIO_VIDEO)
            .addItems(project.clips.map { clipItem(it, w, h) })
            .build()

        // Topmost (last in the layer list) first.
        val pipLayers = if (!withPip) emptyList() else project.layers.filterIsInstance<MediaLayer>().filter { it.type == ClipType.VIDEO }.reversed()
        val pipSequences = pipLayers.map { pipSequence(it, w, h, total) }
        val audioSequences = project.audio.mapNotNull { audioSequence(it, total) }

        val compositionEffects = mutableListOf<Effect>()
        project.layers.filterIsInstance<EffectLayer>().forEach { e ->
            FilterKind.of(e.effect)?.let { compositionEffects += FilterEffect(it, e.intensity, e.startMs * 1000, e.endMs * 1000) }
        }
        val overlays = project.layers.filterIsInstance<VisualLayer>()
            .filterNot { it is MediaLayer && it.type == ClipType.VIDEO }
            .mapNotNull { l ->
                val bmp = bitmaps.get(l, w, h) ?: return@mapNotNull null
                LayerOverlay(bmp, l.startMs * 1000, l.endMs * 1000, l.transform, (l as? StickerLayer)?.anim ?: StickerAnim.NONE)
            }
        if (overlays.isNotEmpty()) compositionEffects += OverlayEffect(overlays)

        return Composition.Builder(pipSequences + primary + audioSequences)
            .setEffects(Effects(emptyList(), compositionEffects))
            .apply { if (pipLayers.isNotEmpty()) setVideoCompositorSettings(PipCompositor(pipLayers, Size(w, h))) }
            .build()
    }

    /** Pre-renders every layer bitmap off the main thread so [build] only hits the cache. */
    fun prepare(project: Project) {
        project.layers.filterIsInstance<VisualLayer>().forEach { bitmaps.get(it, project.aspect.width, project.aspect.height) }
    }

    private fun fit(w: Int, h: Int) = Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT)

    private fun clipItem(clip: Clip, w: Int, h: Int): EditedMediaItem {
        val videoEffects = mutableListOf<Effect>(fit(w, h))
        FilterKind.of(clip.filter)?.let { videoEffects += FilterEffect(it, 1f) }
        return when (clip.type) {
            ClipType.IMAGE -> EditedMediaItem.Builder(MediaItem.Builder().setUri(clip.uri).setImageDurationMs(clip.durationMs).build())
                .setFrameRate(IMAGE_FPS)
                .setEffects(Effects(emptyList(), videoEffects))
                .build()

            ClipType.VIDEO -> EditedMediaItem.Builder(clipped(clip.uri, clip.trimStartMs, clip.trimEndMs))
                .setDurationUs(clip.sourceDurationMs * 1000)
                .setRemoveAudio(clip.volume == 0f)
                .setEffects(Effects(if (clip.volume == 1f) emptyList() else listOf(gain(clip.volume)), videoEffects))
                .build()
        }
    }

    private fun pipSequence(layer: MediaLayer, w: Int, h: Int, totalMs: Long): EditedMediaItemSequence {
        val item = EditedMediaItem.Builder(clipped(layer.uri, layer.trimStartMs, layer.trimStartMs + layer.durationMs))
            .setDurationUs(layer.sourceDurationMs * 1000)
            .setRemoveAudio(layer.volume == 0f)
            .setEffects(Effects(if (layer.volume == 1f) emptyList() else listOf(gain(layer.volume)), listOf(fit(w, h))))
            .build()
        return EditedMediaItemSequence.Builder(AUDIO_VIDEO)
            .apply { if (layer.startMs > 0) addGap(layer.startMs * 1000) }
            .addItem(item)
            .apply { if (totalMs > layer.endMs) addGap((totalMs - layer.endMs) * 1000) }
            .build()
    }

    private fun audioSequence(t: AudioTrack, totalMs: Long): EditedMediaItemSequence? {
        val playMs = t.endMs(totalMs) - t.startMs
        if (playMs <= 0) return null
        val effects = Effects(listOf(gain(t.volume)), emptyList())
        if (t.loop) {
            // Looping sequences repeat everything, so a looping track always starts at 0.
            val item = EditedMediaItem.Builder(MediaItem.fromUri(t.uri)).setRemoveVideo(true).setDurationUs(t.sourceDurationMs * 1000).setEffects(effects).build()
            return EditedMediaItemSequence.Builder(AUDIO_ONLY).addItem(item).setIsLooping(true).build()
        }
        val item = EditedMediaItem.Builder(clipped(t.uri, 0, minOf(playMs, t.sourceDurationMs)))
            .setRemoveVideo(true)
            .setDurationUs(t.sourceDurationMs * 1000)
            .setEffects(effects)
            .build()
        return EditedMediaItemSequence.Builder(AUDIO_ONLY)
            .apply { if (t.startMs > 0) addGap(t.startMs * 1000) }
            .addItem(item)
            .build()
    }

    private fun clipped(uri: Uri, startMs: Long, endMs: Long) = MediaItem.Builder()
        .setUri(uri)
        .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build())
        .build()

    private fun gain(volume: Float): AudioProcessor = ChannelMixingAudioProcessor().apply {
        for (channels in 1..2) putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(channels, 2).scaleBy(volume))
    }

    /** Places picture-in-picture inputs 0..n-1 and hides them outside their time range; input n is the primary track. */
    private class PipCompositor(private val layers: List<MediaLayer>, private val outputSize: Size) : VideoCompositorSettings {
        private val hidden = StaticOverlaySettings.Builder().setAlphaScale(0f).build()
        private val shown = layers.map { l ->
            StaticOverlaySettings.Builder()
                .setBackgroundFrameAnchor(l.transform.x, l.transform.y)
                .setScale(l.transform.scale, l.transform.scale)
                .setRotationDegrees(-l.transform.rotation)
                .build()
        }

        private val full = StaticOverlaySettings.Builder().build()

        override fun getOutputSize(inputSizes: List<Size>): Size = outputSize

        override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
            val l = layers.getOrNull(inputId) ?: return full
            return if (presentationTimeUs in l.startMs * 1000 until l.endMs * 1000) shown[inputId] else hidden
        }
    }

    private companion object {
        const val IMAGE_FPS = 30
        val AUDIO_VIDEO = setOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_VIDEO)
        val AUDIO_ONLY = setOf(C.TRACK_TYPE_AUDIO)
    }
}
