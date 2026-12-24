package io.github.leacoder0.kinecut.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.FilterVintage
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.VerticalAlignBottom
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import io.github.leacoder0.kinecut.assets.AssetType
import io.github.leacoder0.kinecut.assets.FilterKind
import io.github.leacoder0.kinecut.model.AspectRatio
import io.github.leacoder0.kinecut.model.ClipType
import io.github.leacoder0.kinecut.model.DrawingLayer
import io.github.leacoder0.kinecut.model.EffectLayer
import io.github.leacoder0.kinecut.model.MediaLayer
import io.github.leacoder0.kinecut.model.Project
import io.github.leacoder0.kinecut.model.StickerAnim
import io.github.leacoder0.kinecut.model.StickerLayer
import io.github.leacoder0.kinecut.model.Stroke
import io.github.leacoder0.kinecut.model.TextLayer
import io.github.leacoder0.kinecut.model.Transform
import io.github.leacoder0.kinecut.model.VisualLayer

/** Handwriting in progress: strokes plus the current brush. */
private class DrawState {
    val strokes = mutableStateListOf<Stroke>()
    var color by mutableIntStateOf(BrushColors[2])
    var width by mutableFloatStateOf(0.012f)
}

private class EditorActions(
    val addMedia: () -> Unit,
    val addMediaLayer: () -> Unit,
    val addText: () -> Unit,
    val editText: (TextLayer) -> Unit,
    val record: () -> Unit,
    val openStore: (AssetType?) -> Unit,
    val export: () -> Unit,
)

@OptIn(UnstableApi::class)
@Composable
fun EditorScreen(vm: EditorViewModel = viewModel()) {
    val context = LocalContext.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val project by vm.project.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    val playhead by vm.playheadMs.collectAsStateWithLifecycle()
    val selection by vm.selection.collectAsStateWithLifecycle()
    val pane by vm.pane.collectAsStateWithLifecycle()
    val audioOpen by vm.audioBrowserOpen.collectAsStateWithLifecycle()
    val store by vm.store.collectAsStateWithLifecycle()
    val exportState by vm.export.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    val installed by vm.assets.installed.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var editingText by remember { mutableStateOf<TextLayer?>(null) }
    val draw = remember { DrawState() }

    val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) vm.addMedia(uris)
    }
    val pickLayerMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(5)) { uris ->
        if (uris.isNotEmpty()) vm.addMediaLayers(uris)
    }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startExport() else vm.message.value = "Storage permission is needed to save the video"
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startRecording() else vm.message.value = "Microphone permission is needed to record"
    }
    val media = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
    val actions = EditorActions(
        addMedia = { pickMedia.launch(media) },
        addMediaLayer = { pickLayerMedia.launch(media) },
        addText = {
            val end = (playhead + 3000).coerceAtMost(project.durationMs)
            editingText = TextLayer(text = "", startMs = (end - 3000).coerceAtLeast(0), endMs = end)
        },
        editText = { editingText = it },
        record = {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.startRecording()
            else micPermission.launch(Manifest.permission.RECORD_AUDIO)
        },
        openStore = { vm.store.value = EditorViewModel.StoreState(it) },
        export = {
            val needsPermission = Build.VERSION.SDK_INT < 29 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
            if (needsPermission) storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else vm.startExport()
        },
    )

    // Back unwinds overlays first, then leaves the editor.
    BackHandler(enabled = store != null || audioOpen || selection != null || pane != Pane.MainWheel) {
        when {
            store != null -> vm.store.value = store!!.let { if (it.packId != null) it.copy(packId = null) else null }
            audioOpen -> vm.audioBrowserOpen.value = false
            selection != null && pane is Pane.Effects -> vm.pane.value = Pane.MainWheel
            selection != null -> vm.selection.value = null
            pane == Pane.LayerWheel -> vm.pane.value = Pane.MainWheel
            else -> vm.pane.value = Pane.LayerWheel
        }
    }

    LaunchedEffect(message) {
        message?.let {
            snackbar.showSnackbar(it)
            vm.message.value = null
        }
    }
    // Leaving handwriting (any way) discards an unfinished drawing.
    LaunchedEffect(pane) { if (pane != Pane.Handwriting) draw.strokes.clear() }

    val toolbar = @Composable { vertical: Boolean, m: Modifier ->
        SideToolbar(
            vertical, history.first, history.second, project.clips.isNotEmpty(), project.aspect.label,
            vm::undo, vm::redo,
            onAspect = { AspectRatio.entries.let { all -> vm.setAspect(all[(all.indexOf(project.aspect) + 1) % all.size]) } },
            onExport = actions.export, modifier = m,
        )
    }
    val preview = @Composable { m: Modifier -> PreviewArea(vm, project, selection, pane, draw, m) }
    val timeline = @Composable { m: Modifier ->
        Timeline(
            project = project,
            playheadMs = playhead,
            selection = selection,
            probe = vm.probe,
            onSeek = vm::seek,
            onScrub = { if (it) vm.beginScrub() else vm.endScrub() },
            onSelect = { vm.selection.value = it; if (it != null && pane !is Pane.Effects) vm.pane.value = Pane.MainWheel },
            onTrimClip = vm::trim,
            onRetimeLayer = vm::retimeLayer,
            onRetimeAudio = vm::retimeAudio,
            modifier = m,
        )
    }
    val controls = @Composable { m: Modifier -> ControlPane(vm, project, selection, pane, installed, draw, actions, m) }
    val audio = @Composable { m: Modifier -> AudioBrowser(vm, onStore = actions.openStore, onClose = { vm.audioBrowserOpen.value = false }, modifier = m) }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        if (landscape) {
            // Landscape: tools | preview | wheel on top, full-width timeline below.
            Column(Modifier.fillMaxSize()) {
                if (audioOpen) {
                    audio(Modifier.weight(0.58f).fillMaxWidth())
                } else {
                    Row(Modifier.weight(0.58f).fillMaxWidth()) {
                        toolbar(true, Modifier.width(60.dp).fillMaxHeight())
                        preview(Modifier.weight(1f).fillMaxHeight())
                        controls(Modifier.width(310.dp).fillMaxHeight())
                    }
                }
                timeline(Modifier.weight(0.42f).fillMaxWidth())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                toolbar(false, Modifier.fillMaxWidth().height(56.dp))
                if (audioOpen) {
                    audio(Modifier.weight(1f).fillMaxWidth())
                    timeline(Modifier.height(190.dp).fillMaxWidth())
                } else {
                    preview(Modifier.weight(1f).fillMaxWidth())
                    timeline(Modifier.height(190.dp).fillMaxWidth())
                    controls(Modifier.height(270.dp).fillMaxWidth())
                }
            }
        }
        store?.let { s -> StoreScreen(vm, s, onState = { vm.store.value = it }, modifier = Modifier.fillMaxSize()) }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    editingText?.let { t ->
        TextDialog(
            initial = t,
            timelineMs = project.durationMs,
            isNew = project.layer(t.id) == null,
            fonts = vm.assets.installedItems(AssetType.FONT).map { it.id },
            onMoreFonts = { editingText = null; actions.openStore(AssetType.FONT) },
            onSave = {
                if (project.layer(it.id) == null) vm.addTextLayer(it) else vm.upsertLayer(it)
                editingText = null
            },
            onDelete = { vm.removeLayer(t.id); editingText = null },
            onDismiss = { editingText = null },
        )
    }
    ExportDialog(
        state = exportState,
        onCancel = vm::cancelExport,
        onOpen = { uri ->
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        },
        onShare = { uri ->
            val send = Intent(Intent.ACTION_SEND).setType("video/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, "Share video"))
        },
        onDismiss = vm::dismissExport,
    )
}

@OptIn(UnstableApi::class)
@Composable
private fun PreviewArea(vm: EditorViewModel, project: Project, selection: Selection?, pane: Pane, draw: DrawState, modifier: Modifier) {
    val playing by vm.isPlaying.collectAsState()
    val recording by vm.recordingFrom.collectAsState()
    val selectedLayer = (selection as? Selection.LayerSel)?.let { project.layer(it.id) } as? VisualLayer
    Box(
        modifier
            .background(Color.Black)
            .pointerInput(Unit) { detectTapGestures { vm.preview.toggle() } },
        contentAlignment = Alignment.Center,
    ) {
        if (project.clips.isEmpty()) {
            Text("Tap Media to add photos and videos", color = Color.Gray)
            return@Box
        }
        Box(Modifier.aspectRatio(project.aspect.ratio)) {
            AndroidView(
                factory = { SurfaceView(it).also(vm.preview::attach) },
                onRelease = vm.preview::detach,
                modifier = Modifier.fillMaxSize(),
            )
            val pips = project.layers.filterIsInstance<MediaLayer>().filter { it.type == ClipType.VIDEO }
            if (pips.isNotEmpty()) {
                val playhead by vm.playheadMs.collectAsState()
                PipPreview(pips, playhead, playing, project.aspect.width, project.aspect.height, Modifier.fillMaxSize())
            }
            when {
                pane == Pane.Handwriting -> DrawingCanvas(draw.strokes, draw.color, draw.width, onStroke = { draw.strokes += it }, modifier = Modifier.fillMaxSize())
                selectedLayer != null && selectedLayer !is DrawingLayer -> {
                    val w = project.aspect.width
                    val h = project.aspect.height
                    val bmp = remember(selectedLayer, w, h) { vm.bitmaps.get(selectedLayer, w, h) }
                    val (nw, nh) = naturalSize(selectedLayer, bmp?.width, bmp?.height, w, h)
                    LayerTransformOverlay(
                        transform = selectedLayer.transform,
                        naturalW = nw, naturalH = nh, frameW = w, frameH = h,
                        ghost = remember(bmp) { bmp?.asImageBitmap() },
                        onCommit = { vm.setTransform(selectedLayer.id, it) },
                        onTap = vm.preview::toggle,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        if (!playing && pane != Pane.Handwriting && selectedLayer == null) {
            Icon(
                Icons.Default.PlayArrow, "Play", tint = Color.White,
                modifier = Modifier.size(48.dp).background(Color(0x66000000), CircleShape).padding(8.dp),
            )
        }
        if (recording != null) RecordingBadge(Modifier.align(Alignment.TopStart).padding(8.dp))
    }
}

/** Layer size in output pixels at scale 1. */
private fun naturalSize(l: VisualLayer, bw: Int?, bh: Int?, frameW: Int, frameH: Int): Pair<Float, Float> {
    if (l is MediaLayer && l.type == ClipType.VIDEO) {
        if (l.width <= 0 || l.height <= 0) return frameW.toFloat() to frameH.toFloat()
        val fit = minOf(frameW.toFloat() / l.width, frameH.toFloat() / l.height)
        return l.width * fit to l.height * fit
    }
    return (bw ?: frameW).toFloat() to (bh ?: frameH).toFloat()
}

@Composable
private fun RecordingBadge(modifier: Modifier) {
    val pulse by rememberInfiniteTransition(label = "rec").animateFloat(0.3f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "rec")
    Row(modifier.background(Color(0x99000000), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).alpha(pulse).background(Color.Red, CircleShape))
        Text("  REC", color = Color.White)
    }
}

/** The right-hand (landscape) / bottom (portrait) pane. */
@OptIn(UnstableApi::class)
@Composable
private fun ControlPane(
    vm: EditorViewModel,
    project: Project,
    selection: Selection?,
    pane: Pane,
    installed: Set<String>,
    draw: DrawState,
    actions: EditorActions,
    modifier: Modifier,
) {
    val recording by vm.recordingFrom.collectAsState()
    val playing by vm.isPlaying.collectAsState()
    val close = { vm.selection.value = null }
    val hasClips = project.clips.isNotEmpty()

    if (recording != null) {
        Column(modifier.background(PaneBg), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            RecordingBadge(Modifier)
            Text("Recording voice-over from ${formatMs(recording!!)}", color = Color.Gray, modifier = Modifier.padding(12.dp))
            Button(onClick = { vm.stopRecording() }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF3B30))) {
                Icon(Icons.Default.Stop, null)
                Text("  Stop", color = Color.White)
            }
        }
        return
    }

    // Pickers opened from the wheels (or the clip panel's Filter).
    when (pane) {
        Pane.Stickers -> return StickerPicker(installed, onPick = vm::addSticker, onClose = { vm.pane.value = Pane.LayerWheel }, onStore = { actions.openStore(AssetType.STICKER) }, modifier = modifier)
        is Pane.Effects -> {
            val clip = pane.clipId?.let { id -> project.clips.firstOrNull { it.id == id } }
            return EffectPicker(
                installed, forClip = pane.clipId != null, current = clip?.filter,
                onPick = { k ->
                    if (clip != null) { vm.setClipFilter(clip.id, k?.id); vm.pane.value = Pane.MainWheel } else k?.let(vm::addEffect)
                },
                onClose = { vm.pane.value = if (pane.clipId != null) Pane.MainWheel else Pane.LayerWheel },
                onStore = { actions.openStore(if (pane.clipId != null) AssetType.FILTER else AssetType.EFFECT) },
                modifier = modifier,
            )
        }
        Pane.Handwriting -> return HandwritingControls(
            draw.color, draw.width, draw.strokes.isNotEmpty(),
            onColor = { draw.color = it }, onWidth = { draw.width = it },
            onUndo = { draw.strokes.removeAt(draw.strokes.lastIndex) }, onClear = { draw.strokes.clear() },
            onCancel = { vm.pane.value = Pane.LayerWheel },
            onDone = { vm.addDrawing(draw.strokes.toList()) },
            modifier = modifier,
        )
        else -> Unit
    }

    when (selection) {
        is Selection.ClipSel -> {
            val index = project.clips.indexOfFirst { it.id == selection.id }
            val clip = project.clips.getOrNull(index) ?: return
            val isVideo = clip.type == ClipType.VIDEO
            OptionPanel(
                title = if (isVideo) "Video clip" else "Image clip",
                subtitle = "${formatMs(clip.durationMs)} · drag the yellow handles to trim" + (FilterKind.of(clip.filter)?.let { " · ${it.label}" } ?: ""),
                slider = if (isVideo) SliderSpec("Volume", clip.volume, 0f..2f, { "${(it * 100).toInt()}%" }) { vm.setVolume(clip.id, it) } else null,
                options = listOf(
                    PanelOption("Split", Icons.Default.ContentCut, onClick = vm::split),
                    PanelOption("Filter", Icons.Default.FilterVintage) { vm.pane.value = Pane.Effects(clip.id) },
                    PanelOption("Duplicate", Icons.Default.ContentCopy) { vm.duplicateClip(clip.id) },
                    PanelOption("Move left", Icons.AutoMirrored.Filled.ArrowBack, enabled = index > 0) { vm.move(clip.id, -1) },
                    PanelOption("Move right", Icons.AutoMirrored.Filled.ArrowForward, enabled = index < project.clips.lastIndex) { vm.move(clip.id, 1) },
                    PanelOption("Delete", Icons.Default.Delete) { vm.deleteClip(clip.id) },
                ),
                onClose = close,
                modifier = modifier,
            )
        }
        is Selection.LayerSel -> {
            val l = project.layer(selection.id) ?: return
            val order = listOf(
                PanelOption("Forward", Icons.Default.VerticalAlignTop, enabled = project.layers.last().id != l.id) { vm.reorderLayer(l.id, 1) },
                PanelOption("Backward", Icons.Default.VerticalAlignBottom, enabled = project.layers.first().id != l.id) { vm.reorderLayer(l.id, -1) },
            )
            val common = listOf(
                PanelOption("Duplicate", Icons.Default.ContentCopy) { vm.duplicateLayer(l.id) },
                PanelOption("Delete", Icons.Default.Delete) { vm.removeLayer(l.id) },
            )
            val sizeSlider = (l as? VisualLayer)?.let { v ->
                SliderSpec("Size", v.transform.scale, 0.1f..3f, { "${(it * 100).toInt()}%" }) { vm.setTransform(v.id, v.transform.copy(scale = it)) }
            }
            val hint = "${formatMs(l.durationMs)} · drag on the preview to move, pinch to resize"
            when (l) {
                is TextLayer -> OptionPanel(
                    "Text layer", l.text, listOf(PanelOption("Edit", Icons.Default.Edit) { actions.editText(l) }) + order + common, close, modifier,
                    slider = SliderSpec("Size", l.size, 0.03f..0.2f, { "${(it * 100).toInt()}" }) { vm.upsertLayer(l.copy(size = it)) },
                )
                is StickerLayer -> {
                    val next = StickerAnim.entries[(l.anim.ordinal + 1) % StickerAnim.entries.size]
                    OptionPanel(
                        "Sticker", hint,
                        listOf(PanelOption("Anim: ${l.anim.name.lowercase().replaceFirstChar(Char::uppercase)}", Icons.Default.AutoAwesome) { vm.setStickerAnim(l.id, next) }) + order + common,
                        close, modifier, slider = sizeSlider,
                    )
                }
                is MediaLayer -> OptionPanel(
                    if (l.type == ClipType.VIDEO) "Video layer" else "Photo layer", hint,
                    listOf(PanelOption("Full screen", Icons.Default.Fullscreen) { vm.setTransform(l.id, Transform()) }) + order + common,
                    close, modifier,
                    slider = if (l.type == ClipType.VIDEO) SliderSpec("Volume", l.volume, 0f..2f, { "${(it * 100).toInt()}%" }) { vm.setLayerVolume(l.id, it) } else sizeSlider,
                )
                is DrawingLayer -> OptionPanel("Handwriting", "${l.strokes.size} strokes · ${formatMs(l.durationMs)}", order + common, close, modifier)
                is EffectLayer -> OptionPanel(
                    "Effect", "${FilterKind.of(l.effect)?.label ?: l.effect} · ${formatMs(l.durationMs)}", order + common, close, modifier,
                    slider = SliderSpec("Intensity", l.intensity, 0f..1f, { "${(it * 100).toInt()}%" }) { vm.setEffectIntensity(l.id, it) },
                )
            }
        }
        is Selection.AudioSel -> {
            val t = project.track(selection.id) ?: return
            OptionPanel(
                title = t.kind.name.lowercase().replaceFirstChar(Char::uppercase).let { if (it == "Sfx") "Sound effect" else it },
                subtitle = t.name + if (t.loop) " · loops to the end" else " · drag the yellow handles to move or shorten",
                slider = SliderSpec("Volume", t.volume, 0f..2f, { "${(it * 100).toInt()}%" }) { vm.setAudioVolume(t.id, it) },
                options = listOf(
                    PanelOption(if (t.loop) "Loop: On" else "Loop: Off", Icons.Default.Repeat) { vm.setAudioLoop(t.id, !t.loop) },
                    PanelOption("Delete", Icons.Default.Delete) { vm.removeAudio(t.id) },
                ),
                onClose = close,
                modifier = modifier,
            )
        }
        null -> Box(modifier.padding(8.dp), contentAlignment = Alignment.Center) {
            if (pane == Pane.LayerWheel) {
                MediaWheel(
                    items = listOf(
                        WheelItem("Media", Icons.Default.PhotoLibrary, 320f, hasClips, actions.addMediaLayer),
                        WheelItem("Effect", Icons.Default.AutoAwesome, 40f, hasClips) { vm.pane.value = Pane.Effects() },
                        WheelItem("Sticker", Icons.Default.EmojiEmotions, 100f, hasClips) { vm.pane.value = Pane.Stickers },
                        WheelItem("Handwriting", Icons.Default.Draw, 180f, hasClips) { vm.pane.value = Pane.Handwriting },
                        WheelItem("Text", Icons.Default.TextFields, 260f, hasClips, actions.addText),
                    ),
                    centerIcon = Icons.Default.Refresh, centerLabel = "Back", centerColor = Color(0xFF1C1C1E),
                    onCenter = { vm.pane.value = Pane.MainWheel },
                    dividers = false, discColor = Color(0xFFEDEDED), contentColor = Color(0xFF222222),
                    modifier = Modifier.fillMaxHeight(0.92f),
                )
            } else {
                MediaWheel(
                    items = listOf(
                        WheelItem("Media", Icons.Default.PhotoLibrary, 0f, onClick = actions.addMedia),
                        WheelItem("Layer", Icons.Default.Layers, 90f, hasClips) { vm.pane.value = Pane.LayerWheel },
                        WheelItem("Audio", Icons.Default.LibraryMusic, 180f, hasClips) { vm.audioBrowserOpen.value = true },
                        WheelItem("Voice", Icons.Default.Mic, 270f, hasClips, actions.record),
                    ),
                    centerIcon = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    centerLabel = if (playing) "Pause" else "Play",
                    centerColor = Color(0xFFFF3B30),
                    onCenter = vm.preview::toggle,
                    modifier = Modifier.fillMaxHeight(0.92f),
                )
            }
            FilledIconButton(
                onClick = { actions.openStore(null) },
                modifier = Modifier.align(Alignment.BottomStart),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF2A2A2E)),
            ) { Icon(Icons.Default.Storefront, "Store") }
            if (pane == Pane.LayerWheel) {
                FilledIconButton(
                    onClick = vm.preview::toggle,
                    modifier = Modifier.align(Alignment.BottomEnd),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = Color(0xFF2A2A2E)),
                ) { Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play") }
            }
        }
    }
}
