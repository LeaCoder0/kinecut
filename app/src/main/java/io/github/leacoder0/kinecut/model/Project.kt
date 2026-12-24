package io.github.leacoder0.kinecut.model

import android.net.Uri
import java.util.UUID

enum class ClipType { VIDEO, IMAGE }

enum class AspectRatio(val label: String, val width: Int, val height: Int) {
    LANDSCAPE("16:9", 1920, 1080),
    PORTRAIT("9:16", 1080, 1920),
    SQUARE("1:1", 1080, 1080);

    val ratio: Float get() = width.toFloat() / height
}

fun newId(): String = UUID.randomUUID().toString()

data class Clip(
    val uri: Uri,
    val type: ClipType,
    /** Full length of the source; for images, the longest duration the handles allow. */
    val sourceDurationMs: Long,
    val trimStartMs: Long = 0,
    val trimEndMs: Long = sourceDurationMs,
    val volume: Float = 1f,
    /** Colour filter id from the effect catalogue, applied to the whole clip. */
    val filter: String? = null,
    val id: String = newId(),
) {
    val durationMs: Long get() = trimEndMs - trimStartMs
}

/**
 * Placement of a visual layer on the output frame. [x]/[y] are the layer centre in normalised
 * device coordinates (-1..1, y up), [scale] is relative to the layer's natural size.
 */
data class Transform(val x: Float = 0f, val y: Float = 0f, val scale: Float = 1f, val rotation: Float = 0f)

enum class StickerAnim { NONE, PULSE, SPIN, BOUNCE, FADE }

/** Everything that sits above the primary track for a time range. List order is z-order (last on top). */
sealed interface Layer {
    val id: String
    val startMs: Long
    val endMs: Long
    val durationMs: Long get() = endMs - startMs
}

sealed interface VisualLayer : Layer {
    val transform: Transform
}

data class TextLayer(
    val text: String,
    override val startMs: Long,
    override val endMs: Long,
    val color: Int = 0xFFFFFFFF.toInt(),
    /** Text height as a fraction of the output frame height. */
    val size: Float = 0.07f,
    /** Android font family name, e.g. "sans-serif", "serif", "casual". */
    val font: String = "sans-serif",
    val bold: Boolean = true,
    override val transform: Transform = Transform(y = -0.75f),
    override val id: String = newId(),
) : VisualLayer

data class StickerLayer(
    val stickerId: String,
    override val startMs: Long,
    override val endMs: Long,
    val anim: StickerAnim = StickerAnim.NONE,
    override val transform: Transform = Transform(),
    override val id: String = newId(),
) : VisualLayer

/** Picture-in-picture photo or video. For video, [trimStartMs] is the source position shown at [startMs]. */
data class MediaLayer(
    val uri: Uri,
    val type: ClipType,
    val sourceDurationMs: Long,
    override val startMs: Long,
    override val endMs: Long,
    val trimStartMs: Long = 0,
    val volume: Float = 1f,
    /** Source pixel size (after rotation), used to size the on-preview handles; 0 if unknown. */
    val width: Int = 0,
    val height: Int = 0,
    override val transform: Transform = Transform(x = 0.5f, y = 0.5f, scale = 0.4f),
    override val id: String = newId(),
) : VisualLayer

/** A freehand stroke; points are in normalised frame coordinates (0..1, y down). */
data class Stroke(val points: List<Pair<Float, Float>>, val color: Int, val width: Float)

data class DrawingLayer(
    val strokes: List<Stroke>,
    override val startMs: Long,
    override val endMs: Long,
    override val id: String = newId(),
) : VisualLayer {
    override val transform: Transform get() = Transform()
}

/** A full-frame effect (filter/blur/vignette…) applied to the video underneath the other layers. */
data class EffectLayer(
    val effect: String,
    override val startMs: Long,
    override val endMs: Long,
    val intensity: Float = 1f,
    override val id: String = newId(),
) : Layer

enum class AudioKind { MUSIC, SFX, VOICE, FILE }

data class AudioTrack(
    val uri: Uri,
    val name: String,
    val kind: AudioKind,
    /** Length of the source file. */
    val sourceDurationMs: Long,
    val startMs: Long = 0,
    /** Loop to the end of the video (background music). */
    val loop: Boolean = false,
    /** Playing length when not looping; null = play the source to its end. */
    val lengthMs: Long? = null,
    val volume: Float = 1f,
    val id: String = newId(),
) {
    /** When the track stops on a timeline of [totalMs]. */
    fun endMs(totalMs: Long): Long =
        if (loop) totalMs else (startMs + (lengthMs ?: sourceDurationMs)).coerceAtMost(totalMs)
}

data class Project(
    val aspect: AspectRatio = AspectRatio.LANDSCAPE,
    val clips: List<Clip> = emptyList(),
    val layers: List<Layer> = emptyList(),
    val audio: List<AudioTrack> = emptyList(),
) {
    val durationMs: Long get() = clips.sumOf { it.durationMs }

    /** Timeline start of each clip, in the same order as [clips]. */
    fun clipStarts(): List<Long> = clips.runningFold(0L) { acc, c -> acc + c.durationMs }.dropLast(1)

    fun indexAt(timeMs: Long): Int {
        var start = 0L
        clips.forEachIndexed { i, c ->
            if (timeMs < start + c.durationMs) return i
            start += c.durationMs
        }
        return clips.lastIndex
    }

    fun layer(id: String): Layer? = layers.firstOrNull { it.id == id }
    fun track(id: String): AudioTrack? = audio.firstOrNull { it.id == id }
}

const val MIN_CLIP_MS = 300L
const val IMAGE_DEFAULT_MS = 3_000L
const val IMAGE_MAX_MS = 15_000L
const val LAYER_DEFAULT_MS = 3_000L
