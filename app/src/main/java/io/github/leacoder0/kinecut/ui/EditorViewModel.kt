package io.github.leacoder0.kinecut.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import io.github.leacoder0.kinecut.assets.AssetRepository
import io.github.leacoder0.kinecut.assets.AssetType
import io.github.leacoder0.kinecut.assets.AudioEntry
import io.github.leacoder0.kinecut.assets.FilterKind
import io.github.leacoder0.kinecut.media.CompositionFactory
import io.github.leacoder0.kinecut.media.Exporter
import io.github.leacoder0.kinecut.media.LayerBitmaps
import io.github.leacoder0.kinecut.media.MediaProbe
import io.github.leacoder0.kinecut.media.VoiceRecorder
import io.github.leacoder0.kinecut.model.AspectRatio
import io.github.leacoder0.kinecut.model.AudioKind
import io.github.leacoder0.kinecut.model.AudioTrack
import io.github.leacoder0.kinecut.model.ClipType
import io.github.leacoder0.kinecut.model.DrawingLayer
import io.github.leacoder0.kinecut.model.Edits
import io.github.leacoder0.kinecut.model.EffectLayer
import io.github.leacoder0.kinecut.model.LAYER_DEFAULT_MS
import io.github.leacoder0.kinecut.model.Layer
import io.github.leacoder0.kinecut.model.MIN_CLIP_MS
import io.github.leacoder0.kinecut.model.MediaLayer
import io.github.leacoder0.kinecut.model.Project
import io.github.leacoder0.kinecut.model.StickerAnim
import io.github.leacoder0.kinecut.model.StickerLayer
import io.github.leacoder0.kinecut.model.Stroke
import io.github.leacoder0.kinecut.model.Transform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val percent: Int) : ExportState
    data class Done(val uri: Uri) : ExportState
    data class Failed(val message: String) : ExportState
}

/** What the timeline has selected; drives the option panel. */
sealed interface Selection {
    data class ClipSel(val id: String) : Selection
    data class LayerSel(val id: String) : Selection
    data class AudioSel(val id: String) : Selection
}

/** What the control pane shows when nothing is selected (or a picker was opened for a selection). */
sealed interface Pane {
    data object MainWheel : Pane
    data object LayerWheel : Pane
    data object Stickers : Pane
    /** Effect layer picker, or a filter picker for the clip [clipId]. */
    data class Effects(val clipId: String? = null) : Pane
    data object Handwriting : Pane
}

@OptIn(UnstableApi::class, FlowPreview::class)
class EditorViewModel(app: Application) : AndroidViewModel(app) {
    val probe = MediaProbe(app)
    val preview = PreviewController(app)
    val assets = AssetRepository(app)
    val bitmaps = LayerBitmaps(app)
    private val factory = CompositionFactory(bitmaps)
    private val exporter = Exporter(app)
    private val recorder = VoiceRecorder(app)

    private val _project = MutableStateFlow(Project())
    val project: StateFlow<Project> = _project.asStateFlow()

    private val undo = ArrayDeque<Project>()
    private val redo = ArrayDeque<Project>()
    private val _history = MutableStateFlow(false to false)
    /** (canUndo, canRedo) */
    val history: StateFlow<Pair<Boolean, Boolean>> = _history.asStateFlow()

    val selection = MutableStateFlow<Selection?>(null)
    val pane = MutableStateFlow<Pane>(Pane.MainWheel)
    val audioBrowserOpen = MutableStateFlow(false)
    /** Non-null while the store is open, on this type (null type = Featured). */
    val store = MutableStateFlow<StoreState?>(null)
    val playheadMs = MutableStateFlow(0L)
    val isPlaying = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)
    val export = MutableStateFlow<ExportState>(ExportState.Idle)
    /** Timeline position where the current voice-over started, or null when not recording. */
    val recordingFrom = MutableStateFlow<Long?>(null)
    /** Bumped when recordings change so the browser reloads its list. */
    val recordingsVersion = MutableStateFlow(0)

    data class StoreState(val type: AssetType? = null, val packId: String? = null)

    private var ticker: Job? = null

    init {
        preview.onPlayingChanged = { playing ->
            isPlaying.value = playing
            if (playing) startTicker() else ticker?.cancel()
        }
        preview.onError = { message.value = "Preview: $it" }
        viewModelScope.launch {
            // Rebuilding the player is expensive; wait for a burst of edits to settle.
            _project.debounce(250).distinctUntilChanged().collect { p ->
                playheadMs.value = playheadMs.value.coerceIn(0, p.durationMs)
                withContext(Dispatchers.Default) { factory.prepare(p) }
                preview.load(if (p.clips.isEmpty()) null else ({ factory.build(p, withPip = false) }), playheadMs.value)
                // Drop a selection whose target no longer exists (undo, delete, clamp).
                selection.update { sel ->
                    when (sel) {
                        is Selection.ClipSel -> sel.takeIf { p.clips.any { it.id == sel.id } }
                        is Selection.LayerSel -> sel.takeIf { p.layer(sel.id) != null }
                        is Selection.AudioSel -> sel.takeIf { p.track(sel.id) != null }
                        null -> null
                    }
                }
            }
        }
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = viewModelScope.launch {
            while (isActive) {
                playheadMs.value = preview.positionMs
                delay(33)
            }
        }
    }

    private fun edit(f: (Project) -> Project) {
        val before = _project.value
        val after = f(before)
        if (after == before) return
        undo.addLast(before)
        if (undo.size > 100) undo.removeFirst()
        redo.clear()
        _project.value = after
        _history.value = true to false
    }

    fun undo() {
        val prev = undo.removeLastOrNull() ?: return
        redo.addLast(_project.value)
        _project.value = prev
        _history.value = undo.isNotEmpty() to true
    }

    fun redo() {
        val next = redo.removeLastOrNull() ?: return
        undo.addLast(_project.value)
        _project.value = next
        _history.value = true to redo.isNotEmpty()
    }

    // --- Primary track ---

    fun addMedia(uris: List<Uri>) = viewModelScope.launch {
        val clips = uris.mapNotNull { probe.clip(it) }
        if (clips.size < uris.size) message.value = "${uris.size - clips.size} item(s) could not be read"
        if (clips.isNotEmpty()) edit { Edits.addClips(it, clips) }
    }

    fun setAspect(a: AspectRatio) = edit { it.copy(aspect = a) }
    fun trim(id: String, s: Long, e: Long) = edit { Edits.trim(it, id, s, e) }
    fun setVolume(id: String, v: Float) = edit { Edits.setVolume(it, id, v) }
    fun move(id: String, d: Int) = edit { Edits.move(it, id, d) }
    fun split() = edit { Edits.split(it, playheadMs.value) }
    fun duplicateClip(id: String) = edit { Edits.duplicate(it, id) }
    fun setClipFilter(id: String, filter: String?) = edit { Edits.setFilter(it, id, filter) }

    fun deleteClip(id: String) {
        selection.value = null
        edit { Edits.remove(it, id) }
    }

    // --- Layers ---

    /** Default time range for a new layer: from the playhead, 3 s or to the end. */
    private fun newRange(): Pair<Long, Long> {
        val total = _project.value.durationMs
        val start = playheadMs.value.coerceIn(0, (total - MIN_CLIP_MS).coerceAtLeast(0))
        return start to (start + LAYER_DEFAULT_MS).coerceAtMost(total)
    }

    private fun addLayer(layer: Layer) {
        edit { Edits.upsertLayer(it, layer) }
        selection.value = Selection.LayerSel(layer.id)
        pane.value = Pane.MainWheel
    }

    fun upsertLayer(l: Layer) = edit { Edits.upsertLayer(it, l) }

    fun addTextLayer(l: Layer) = addLayer(l)

    fun addSticker(stickerId: String) {
        val (s, e) = newRange()
        addLayer(StickerLayer(stickerId, s, e, transform = if (io.github.leacoder0.kinecut.assets.StickerArt.isFrame(stickerId)) Transform() else Transform(scale = 1f)))
    }

    fun addEffect(kind: FilterKind) {
        val (s, e) = newRange()
        addLayer(EffectLayer(kind.id, s, e))
    }

    fun addDrawing(strokes: List<Stroke>) {
        if (strokes.isEmpty()) {
            pane.value = Pane.LayerWheel
            return
        }
        val (s, e) = newRange()
        addLayer(DrawingLayer(strokes, s, e))
    }

    fun addMediaLayers(uris: List<Uri>) = viewModelScope.launch {
        for (uri in uris) {
            val clip = probe.clip(uri) ?: continue
            val (w, h) = probe.pixelSize(uri, clip.type) ?: (0 to 0)
            val (s, e0) = newRange()
            val e = if (clip.type == ClipType.VIDEO) (s + clip.sourceDurationMs).coerceAtMost(_project.value.durationMs) else e0
            addLayer(MediaLayer(uri, clip.type, clip.sourceDurationMs, s, e, width = w, height = h))
        }
    }

    fun setTransform(id: String, t: Transform) = edit { Edits.setTransform(it, id, t) }
    fun retimeLayer(id: String, s: Long, e: Long) = edit { Edits.retimeLayer(it, id, s, e) }
    fun duplicateLayer(id: String) = edit { Edits.duplicateLayer(it, id) }
    fun reorderLayer(id: String, d: Int) = edit { Edits.reorderLayer(it, id, d) }

    fun setStickerAnim(id: String, anim: StickerAnim) = edit { p ->
        (p.layer(id) as? StickerLayer)?.let { Edits.upsertLayer(p, it.copy(anim = anim)) } ?: p
    }

    fun setLayerVolume(id: String, v: Float) = edit { p ->
        (p.layer(id) as? MediaLayer)?.let { Edits.upsertLayer(p, it.copy(volume = v)) } ?: p
    }

    fun setEffectIntensity(id: String, v: Float) = edit { p ->
        (p.layer(id) as? EffectLayer)?.let { Edits.upsertLayer(p, it.copy(intensity = v)) } ?: p
    }

    fun removeLayer(id: String) {
        selection.value = null
        edit { Edits.removeLayer(it, id) }
    }

    // --- Audio ---

    /** Adds a browser entry at the playhead; generated sounds are rendered to a file first. */
    fun addAudio(entry: AudioEntry, kind: AudioKind) = viewModelScope.launch {
        val uri = entry.uri ?: Uri.fromFile(assets.soundFile(entry.id))
        val duration = probe.durationMs(uri) ?: entry.durationMs
        val start = playheadMs.value.coerceIn(0, (_project.value.durationMs - MIN_CLIP_MS).coerceAtLeast(0))
        val track = AudioTrack(uri, entry.name, kind, duration, startMs = start, volume = if (kind == AudioKind.MUSIC) 0.8f else 1f)
        edit { Edits.addAudio(it, track) }
        audioBrowserOpen.value = false
        selection.value = Selection.AudioSel(track.id)
    }

    /** Resolves an entry's playable URI for the browser's preview player. */
    suspend fun audioUri(entry: AudioEntry): Uri = entry.uri ?: Uri.fromFile(assets.soundFile(entry.id))

    fun setAudioVolume(id: String, v: Float) = edit { Edits.updateAudio(it, id) { t -> t.copy(volume = v) } }
    fun setAudioLoop(id: String, loop: Boolean) = edit { Edits.updateAudio(it, id) { t -> t.copy(loop = loop, startMs = if (loop) 0 else t.startMs, lengthMs = null) } }
    fun retimeAudio(id: String, s: Long, e: Long) = edit { Edits.retimeAudio(it, id, s, e) }

    fun removeAudio(id: String) {
        selection.value = null
        edit { Edits.removeAudio(it, id) }
    }

    /** Voice-over: record the mic while the video plays from the playhead. */
    fun startRecording() {
        if (recordingFrom.value != null) return
        runCatching { recorder.start(assets.recordingsDir) }
            .onFailure { message.value = "Couldn't start recording: ${it.message}"; return }
        recordingFrom.value = playheadMs.value
        // Mute the preview so the mic doesn't pick the soundtrack back up.
        preview.setVolume(0f)
        preview.play()
    }

    fun stopRecording() = viewModelScope.launch {
        val from = recordingFrom.value ?: return@launch
        recordingFrom.value = null
        preview.pause()
        preview.setVolume(1f)
        val file = recorder.stop() ?: run { message.value = "Recording was too short"; return@launch }
        recordingsVersion.value++
        val uri = Uri.fromFile(file)
        val duration = probe.durationMs(uri) ?: return@launch
        val track = AudioTrack(uri, file.nameWithoutExtension.replace('_', ' '), AudioKind.VOICE, duration, startMs = from)
        edit { Edits.addAudio(it, track) }
        selection.value = Selection.AudioSel(track.id)
    }

    // --- Playback ---

    fun seek(ms: Long) {
        playheadMs.value = ms.coerceIn(0, _project.value.durationMs)
        preview.seekTo(playheadMs.value)
    }

    /** Timeline drag: pause and put the player into scrubbing mode until [endScrub]. */
    fun beginScrub() {
        preview.pause()
        preview.setScrubbing(true)
    }

    fun endScrub() {
        preview.setScrubbing(false)
        // Land exactly on the final position (scrub seeks may be coalesced).
        preview.seekTo(playheadMs.value)
    }

    // --- Export ---

    fun startExport() {
        val p = _project.value
        if (p.clips.isEmpty()) return
        preview.pause()
        export.value = ExportState.Running(0)
        exporter.start(
            factory.build(p),
            onProgress = { pct -> export.update { if (it is ExportState.Running) ExportState.Running(pct) else it } },
            onDone = { export.value = ExportState.Done(it) },
            onError = { export.value = ExportState.Failed(it) },
        )
    }

    fun cancelExport() {
        exporter.cancel()
        export.value = ExportState.Idle
    }

    fun dismissExport() {
        export.value = ExportState.Idle
    }

    override fun onCleared() {
        recorder.stop()
        exporter.cancel()
        preview.release()
    }
}
