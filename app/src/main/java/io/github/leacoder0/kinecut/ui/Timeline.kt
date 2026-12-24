package io.github.leacoder0.kinecut.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.leacoder0.kinecut.media.MediaProbe
import io.github.leacoder0.kinecut.model.Clip
import io.github.leacoder0.kinecut.model.ClipType
import io.github.leacoder0.kinecut.model.MIN_CLIP_MS
import io.github.leacoder0.kinecut.model.Project
import io.github.leacoder0.kinecut.assets.FilterKind
import io.github.leacoder0.kinecut.model.AudioKind
import io.github.leacoder0.kinecut.model.DrawingLayer
import io.github.leacoder0.kinecut.model.Edits
import io.github.leacoder0.kinecut.model.EffectLayer
import io.github.leacoder0.kinecut.model.Layer
import io.github.leacoder0.kinecut.model.MediaLayer
import io.github.leacoder0.kinecut.model.StickerLayer
import io.github.leacoder0.kinecut.model.TextLayer
import kotlin.math.abs
import kotlin.math.roundToInt

val SelectionYellow = Color(0xFFFFC107)
private val PlayheadRed = Color(0xFFFF3B30)

private fun layerColor(l: Layer) = when (l) {
    is TextLayer -> Color(0xFF7E57C2)
    is StickerLayer -> Color(0xFFEC407A)
    is MediaLayer -> Color(0xFF42A5F5)
    is DrawingLayer -> Color(0xFFFFA726)
    is EffectLayer -> Color(0xFF26C6DA)
}

private fun layerLabel(l: Layer) = when (l) {
    is TextLayer -> "T  ${l.text}"
    is StickerLayer -> if (l.stickerId.startsWith("emoji:")) l.stickerId.removePrefix("emoji:") else "★ " + l.stickerId.removePrefix("shape:").replace('_', ' ')
    is MediaLayer -> if (l.type == io.github.leacoder0.kinecut.model.ClipType.VIDEO) "▶  Video" else "▣  Photo"
    is DrawingLayer -> "✎  Drawing"
    is EffectLayer -> "FX  ${FilterKind.of(l.effect)?.label ?: l.effect}"
}

private fun audioColor(k: AudioKind) = when (k) {
    AudioKind.MUSIC -> Color(0xFF26A69A)
    AudioKind.SFX -> Color(0xFF9CCC65)
    AudioKind.VOICE -> Color(0xFFEF5350)
    AudioKind.FILE -> Color(0xFF26A69A)
}

private val RULER_H = 22.dp
private val CLIP_H = 58.dp
private val ROW_H = 26.dp
private val GAP = 5.dp
private val TILE_W = 36.dp
private val HANDLE_W = 14.dp
private val HANDLE_HIT = 22.dp
private const val DEFAULT_DP_PER_SEC = 64f
private const val MIN_DP_PER_SEC = 10f
private const val MAX_DP_PER_SEC = 480f

private enum class Edge { START, END }

/** A trim-handle drag in progress; [deltaMs] is how far the grabbed edge has moved. */
private data class TrimDrag(val target: Selection, val edge: Edge, val deltaMs: Long = 0)

/** Vertical lane geometry, in px: ruler, primary clips, layer rows, audio rows. */
private class Lanes(d: Density, layerRows: Int, audioRows: Int, scrollY: Float = 0f) {
    val rulerBottom = with(d) { RULER_H.toPx() }
    val clipTop = rulerBottom + with(d) { GAP.toPx() } - scrollY
    val clipBottom = clipTop + with(d) { CLIP_H.toPx() }
    val rowH = with(d) { ROW_H.toPx() } + with(d) { 3.dp.toPx() }
    val layerTop = clipBottom + with(d) { GAP.toPx() }
    val layerBottom = layerTop + rowH * layerRows
    val audioTop = layerBottom + with(d) { GAP.toPx() }
    val audioBottom = audioTop + rowH * audioRows

    /** Height of all tracks when unscrolled, from the top of the timeline. */
    val contentBottom = audioBottom + scrollY + with(d) { GAP.toPx() }

    fun layerRowTop(row: Int) = layerTop + rowH * row
    fun audioRowTop(row: Int) = audioTop + rowH * row
}

/** Greedy interval packing so overlapping items get their own rows. */
private fun <T> packRows(items: List<T>, id: (T) -> String, start: (T) -> Long, end: (T) -> Long): Map<String, Int> {
    val rowEnds = mutableListOf<Long>()
    val rows = mutableMapOf<String, Int>()
    items.sortedBy(start).forEach { t ->
        val row = rowEnds.indexOfFirst { it <= start(t) }.let { if (it < 0) rowEnds.size.also { rowEnds += 0 } else it }
        rowEnds[row] = end(t)
        rows[id(t)] = row
    }
    return rows
}

private class Rows(p: Project) {
    val layers = packRows(p.layers, { it.id }, { it.startMs }, { it.endMs })
    val audio = packRows(p.audio, { it.id }, { it.startMs }, { it.endMs(p.durationMs) })
    val layerCount = (layers.values.maxOrNull() ?: -1) + 1
    val audioCount = (audio.values.maxOrNull() ?: -1) + 1
}

/** Applies an in-progress trim drag to a copy of the project, clamped like the real edit. */
private fun Project.withDrag(drag: TrimDrag?): Project {
    if (drag == null) return this
    val d = drag.deltaMs
    val start = drag.edge == Edge.START
    return when (val t = drag.target) {
        is Selection.ClipSel -> {
            val c = clips.firstOrNull { it.id == t.id } ?: return this
            when {
                c.type == ClipType.IMAGE && start -> Edits.trim(this, c.id, 0, c.trimEndMs - d)
                start -> Edits.trim(this, c.id, c.trimStartMs + d, c.trimEndMs)
                else -> Edits.trim(this, c.id, c.trimStartMs, c.trimEndMs + d)
            }
        }
        is Selection.LayerSel -> {
            val l = layer(t.id) ?: return this
            if (start) Edits.retimeLayer(this, l.id, l.startMs + d, l.endMs) else Edits.retimeLayer(this, l.id, l.startMs, l.endMs + d)
        }
        is Selection.AudioSel -> {
            val a = track(t.id) ?: return this
            val end = a.endMs(durationMs)
            // Start edge slides the whole track; end edge changes its length.
            if (start) Edits.retimeAudio(this, a.id, a.startMs + d, end + d) else Edits.retimeAudio(this, a.id, a.startMs, end + d)
        }
    }
}

/**
 * Timeline: the playhead is fixed at the centre and the tracks slide under it.
 * One drag scrubs, two fingers zoom, a tap selects, and the selected item's yellow handles trim.
 */
@Composable
fun Timeline(
    project: Project,
    playheadMs: Long,
    selection: Selection?,
    probe: MediaProbe,
    onSeek: (Long) -> Unit,
    onScrub: (Boolean) -> Unit,
    onSelect: (Selection?) -> Unit,
    onTrimClip: (id: String, startMs: Long, endMs: Long) -> Unit,
    onRetimeLayer: (id: String, startMs: Long, endMs: Long) -> Unit,
    onRetimeAudio: (id: String, startMs: Long, endMs: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var dpPerSec by remember { mutableFloatStateOf(DEFAULT_DP_PER_SEC) }
    var widthPx by remember { mutableIntStateOf(0) }
    var drag by remember { mutableStateOf<TrimDrag?>(null) }
    var heightPx by remember { mutableIntStateOf(0) }
    // Tracks scroll vertically when layer/audio rows don't fit; the ruler stays put.
    var scrollY by remember { mutableFloatStateOf(0f) }

    val shown = project.withDrag(drag)
    val rows = Rows(shown)
    val maxScroll = (Lanes(density, rows.layerCount, rows.audioCount).contentBottom - heightPx).coerceAtLeast(0f)
    scrollY = scrollY.coerceIn(0f, maxScroll)
    val lanes = Lanes(density, rows.layerCount, rows.audioCount, scrollY)
    val latestMaxScroll by rememberUpdatedState(maxScroll)
    val pxPerMs = with(density) { dpPerSec.dp.toPx() } / 1000f
    val center = widthPx / 2f

    // During a start-edge clip drag the edge follows the finger while everything else holds still;
    // the gap closes when the edit is committed.
    val clipShiftMs = drag?.let { d ->
        val t = d.target
        if (t is Selection.ClipSel && d.edge == Edge.START) {
            val before = project.clips.first { it.id == t.id }
            val after = shown.clips.first { it.id == t.id }
            if (after.type == ClipType.IMAGE) before.durationMs - after.durationMs else after.trimStartMs - before.trimStartMs
        } else null
    } ?: 0L
    val shiftFromIndex = (drag?.target as? Selection.ClipSel)?.let { s -> shown.clips.indexOfFirst { it.id == s.id } } ?: Int.MAX_VALUE

    fun xOf(ms: Long) = center + (ms - playheadMs) * pxPerMs

    val starts = shown.clipStarts()
    val latest by rememberUpdatedState(Triple(project, playheadMs, selection))
    val latestLanes by rememberUpdatedState(lanes)
    val latestRows by rememberUpdatedState(rows)

    Box(
        modifier
            .clipToBounds()
            // Trim handles live near the screen edges; keep the system back swipe off the timeline.
            .systemGestureExclusion()
            .background(Color(0xFF101012))
            .onSizeChanged { widthPx = it.width; heightPx = it.height }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val (proj, head, sel) = latest
                    val l = latestLanes
                    val ppm = with(density) { dpPerSec.dp.toPx() } / 1000f
                    val mid = size.width / 2f
                    fun timeAt(x: Float) = head + ((x - mid) / ppm).toLong()

                    val down = awaitFirstDown(requireUnconsumed = false)
                    val grabbed = hitHandle(down.position, proj, sel, head, ppm, mid, l, latestRows, with(density) { HANDLE_HIT.toPx() })
                    var moved = false
                    var zooming = false
                    var vertical = false
                    var scrubMs = head
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        if (pressed.size >= 2) {
                            zooming = true
                            dpPerSec = (dpPerSec * event.calculateZoom()).coerceIn(MIN_DP_PER_SEC, MAX_DP_PER_SEC)
                            event.changes.forEach { it.consume() }
                            continue
                        }
                        val ch = pressed.first()
                        if (!moved && (ch.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                            moved = true
                            val d = ch.position - down.position
                            vertical = grabbed == null && abs(d.y) > abs(d.x) && latestMaxScroll > 0f
                            if (grabbed == null && !zooming && !vertical) onScrub(true)
                        }
                        if (moved && !zooming) {
                            if (vertical) {
                                scrollY = (scrollY - (ch.position.y - ch.previousPosition.y)).coerceIn(0f, latestMaxScroll)
                            } else if (grabbed != null) {
                                drag = TrimDrag(grabbed.first, grabbed.second, ((ch.position.x - down.position.x) / ppm).toLong())
                            } else {
                                scrubMs = (scrubMs - ((ch.position.x - ch.previousPosition.x) / ppm).toLong()).coerceIn(0, proj.durationMs)
                                onSeek(scrubMs)
                            }
                        }
                        ch.consume()
                    }
                    val finished = drag
                    when {
                        grabbed != null && moved && finished != null -> {
                            val result = proj.withDrag(finished)
                            when (val t = finished.target) {
                                is Selection.ClipSel -> result.clips.first { it.id == t.id }.let { onTrimClip(it.id, it.trimStartMs, it.trimEndMs) }
                                is Selection.LayerSel -> result.layer(t.id)?.let { onRetimeLayer(it.id, it.startMs, it.endMs) }
                                is Selection.AudioSel -> result.track(t.id)?.let { onRetimeAudio(it.id, it.startMs, it.endMs(result.durationMs)) }
                            }
                            drag = null
                        }
                        grabbed == null && moved && !zooming && !vertical -> onScrub(false)
                        !moved && !zooming -> onSelect(hitItem(down.position, proj, timeAt(down.position.x), l, latestRows, sel))
                    }
                    drag = null
                }
            },
    ) {
        // Primary track: clips with thumbnail strips.
        shown.clips.forEachIndexed { i, clip ->
            val shift = if (i >= shiftFromIndex) clipShiftMs else 0L
            val x = xOf(starts[i] + shift)
            val w = clip.durationMs * pxPerMs
            if (x + w < 0 || x > widthPx) return@forEachIndexed
            ClipBlock(clip, x, w, lanes.clipTop, pxPerMs, widthPx, probe)
        }

        // Layer rows (text, stickers, PiP, drawings, effects).
        shown.layers.forEach { l ->
            val x = xOf(l.startMs)
            val w = l.durationMs * pxPerMs
            if (x + w < 0 || x > widthPx) return@forEach
            LaneBlock(layerLabel(l), layerColor(l), x, w, lanes.layerRowTop(rows.layers[l.id] ?: 0))
        }

        // Audio rows.
        shown.audio.forEach { a ->
            val end = a.endMs(shown.durationMs)
            val x = xOf(a.startMs)
            val w = (end - a.startMs) * pxPerMs
            if (x + w < 0 || x > widthPx) return@forEach
            val icon = when (a.kind) { AudioKind.VOICE -> "🎙  "; AudioKind.SFX -> "✦  "; else -> "♪  " }
            LaneBlock(icon + a.name + if (a.loop) "  ⟳" else "", audioColor(a.kind), x, w, lanes.audioRowTop(rows.audio[a.id] ?: 0))
        }

        // Selection frame with trim handles.
        selectionRect(shown, selection, ::xOf, lanes, rows, clipShiftMs, pxPerMs, starts)?.let { (x, top, w, h) ->
            SelectionFrame(x, top, w, h, handles = !(selection is Selection.AudioSel && shown.track(selection.id)?.loop == true))
        }

        Box(Modifier.fillMaxWidth().height(RULER_H).background(Color(0xFF101012))) { Ruler(playheadMs, dpPerSec, widthPx) }

        // Fixed centre playhead + time pill.
        Canvas(Modifier.fillMaxSize()) {
            drawLine(PlayheadRed, Offset(size.width / 2, 0f), Offset(size.width / 2, size.height), strokeWidth = 2.dp.toPx())
        }
        Text(
            formatMs(playheadMs),
            fontSize = 10.sp,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .clip(RoundedCornerShape(4.dp))
                .background(PlayheadRed)
                .padding(horizontal = 4.dp, vertical = 1.dp),
        )
    }

    LaunchedEffect(project.clips.isEmpty()) { if (project.clips.isEmpty()) dpPerSec = DEFAULT_DP_PER_SEC }
}

private data class Rect4(val x: Float, val top: Float, val w: Float, val h: Float)

private fun selectionRect(
    p: Project,
    sel: Selection?,
    xOf: (Long) -> Float,
    l: Lanes,
    rows: Rows,
    clipShiftMs: Long,
    pxPerMs: Float,
    starts: List<Long>,
): Rect4? = when (sel) {
    is Selection.ClipSel -> p.clips.indexOfFirst { it.id == sel.id }.takeIf { it >= 0 }?.let { i ->
        Rect4(xOf(starts[i] + clipShiftMs), l.clipTop, p.clips[i].durationMs * pxPerMs, l.clipBottom - l.clipTop)
    }
    is Selection.LayerSel -> p.layer(sel.id)?.let { t ->
        Rect4(xOf(t.startMs), l.layerRowTop(rows.layers[t.id] ?: 0), t.durationMs * pxPerMs, l.rowH - 3f)
    }
    is Selection.AudioSel -> p.track(sel.id)?.let { a ->
        Rect4(xOf(a.startMs), l.audioRowTop(rows.audio[a.id] ?: 0), (a.endMs(p.durationMs) - a.startMs) * pxPerMs, l.rowH - 3f)
    }
    null -> null
}

private fun hitHandle(
    pos: Offset,
    p: Project,
    sel: Selection?,
    head: Long,
    ppm: Float,
    mid: Float,
    l: Lanes,
    rows: Rows,
    slop: Float,
): Pair<Selection, Edge>? {
    if (sel == null || (sel is Selection.AudioSel && p.track(sel.id)?.loop == true)) return null
    val r = selectionRect(p, sel, { mid + (it - head) * ppm }, l, rows, 0, ppm, p.clipStarts()) ?: return null
    if (pos.y < r.top - slop / 2 || pos.y > r.top + r.h + slop / 2) return null
    return when {
        abs(pos.x - r.x) <= slop -> sel to Edge.START
        abs(pos.x - (r.x + r.w)) <= slop -> sel to Edge.END
        else -> null
    }
}

private fun hitItem(pos: Offset, p: Project, t: Long, l: Lanes, rows: Rows, current: Selection?): Selection? {
    val picked = when {
        pos.y in l.clipTop..l.clipBottom && t in 0 until p.durationMs -> Selection.ClipSel(p.clips[p.indexAt(t)].id)
        pos.y in l.layerTop..l.layerBottom -> {
            val row = ((pos.y - l.layerTop) / l.rowH).toInt()
            p.layers.lastOrNull { rows.layers[it.id] == row && t in it.startMs until it.endMs }?.let { Selection.LayerSel(it.id) }
        }
        pos.y in l.audioTop..l.audioBottom -> {
            val row = ((pos.y - l.audioTop) / l.rowH).toInt()
            p.audio.lastOrNull { rows.audio[it.id] == row && t in it.startMs until it.endMs(p.durationMs) }?.let { Selection.AudioSel(it.id) }
        }
        else -> null
    }
    // Tapping the selected item again deselects it.
    return if (picked == current) null else picked
}

@Composable
private fun Ruler(playheadMs: Long, dpPerSec: Float, widthPx: Int) {
    val density = LocalDensity.current
    // Pick a tick step that keeps labels at least ~56dp apart at the current zoom.
    val stepMs = listOf(250L, 500L, 1000L, 2000L, 5000L, 10_000L, 30_000L, 60_000L).first { it / 1000f * dpPerSec >= 56f }
    val pxPerMs = with(density) { dpPerSec.dp.toPx() } / 1000f
    val center = widthPx / 2f
    val firstMs = ((playheadMs - center / pxPerMs) / stepMs).toLong().coerceAtLeast(0) * stepMs
    val lastMs = (playheadMs + center / pxPerMs).toLong()
    Canvas(Modifier.fillMaxSize()) {
        var ms = firstMs
        val h = RULER_H.toPx()
        while (ms <= lastMs) {
            val x = center + (ms - playheadMs) * pxPerMs
            drawLine(Color.Gray, Offset(x, h * 0.55f), Offset(x, h), strokeWidth = 1.5f)
            val half = x + stepMs / 2f * pxPerMs
            drawLine(Color.DarkGray, Offset(half, h * 0.8f), Offset(half, h), strokeWidth = 1f)
            ms += stepMs
        }
    }
    var ms = firstMs
    while (ms <= lastMs) {
        val x = center + (ms - playheadMs) * pxPerMs
        Text(
            formatMs(ms).removeSuffix(".0"),
            fontSize = 9.sp,
            color = Color.Gray,
            modifier = Modifier.offset { IntOffset((x + 3).roundToInt(), 0) },
        )
        ms += stepMs
    }
}

@Composable
private fun ClipBlock(clip: Clip, x: Float, w: Float, top: Float, pxPerMs: Float, viewWidth: Int, probe: MediaProbe) {
    val density = LocalDensity.current
    val tilePx = with(density) { TILE_W.toPx() }
    val hPx = with(density) { CLIP_H.roundToPx() }
    Box(
        Modifier
            .offset { IntOffset(x.roundToInt(), top.roundToInt()) }
            .size(with(density) { (w - 2f).coerceAtLeast(1f).toDp() }, CLIP_H)
            .clip(RoundedCornerShape(4.dp))
            .background(Color(0xFF2C2C2E)),
    ) {
        // Only compose tiles that are on screen.
        val first = ((-x) / tilePx).toInt().coerceAtLeast(0)
        val last = ((viewWidth - x) / tilePx).toInt().coerceAtMost((w / tilePx).toInt())
        for (k in first..last) {
            val timeMs = clip.trimStartMs + (k * tilePx / pxPerMs).toLong()
            Thumb(clip, timeMs, hPx, probe, Modifier.offset { IntOffset((k * tilePx).roundToInt(), 0) }.size(TILE_W, CLIP_H))
        }
        Text(
            formatMs(clip.durationMs),
            fontSize = 9.sp,
            color = Color.White,
            modifier = Modifier.align(Alignment.BottomEnd).background(Color(0x99000000)).padding(horizontal = 3.dp),
        )
    }
}

@Composable
private fun Thumb(clip: Clip, timeMs: Long, heightPx: Int, probe: MediaProbe, modifier: Modifier) {
    val key = if (clip.type == ClipType.IMAGE) 0 else timeMs / 500
    var bmp by remember(clip.uri, key) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(clip.uri, key) { bmp = probe.thumbnail(clip, timeMs, heightPx)?.asImageBitmap() }
    bmp?.let { Image(it, null, modifier, contentScale = ContentScale.Crop) }
}

@Composable
private fun LaneBlock(label: String, color: Color, x: Float, w: Float, top: Float) {
    val density = LocalDensity.current
    Box(
        Modifier
            .offset { IntOffset(x.roundToInt(), top.roundToInt()) }
            .size(with(density) { (w - 2f).coerceAtLeast(1f).toDp() }, ROW_H)
            .clip(RoundedCornerShape(4.dp))
            .background(color)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(label, fontSize = 11.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
private fun SelectionFrame(x: Float, top: Float, w: Float, h: Float, handles: Boolean) {
    val density = LocalDensity.current
    val hw = with(density) { HANDLE_W.toPx() }
    Box(
        Modifier
            .offset { IntOffset(x.roundToInt(), top.roundToInt()) }
            .size(with(density) { w.coerceAtLeast(1f).toDp() }, with(density) { h.toDp() })
            .border(2.dp, SelectionYellow, RoundedCornerShape(4.dp)),
    )
    if (!handles) return
    listOf(x - hw, x + w).forEachIndexed { i, hx ->
        Canvas(
            Modifier
                .offset { IntOffset(hx.roundToInt(), top.roundToInt()) }
                .size(HANDLE_W, with(density) { h.toDp() }),
        ) {
            drawRoundRect(SelectionYellow, cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
            // Grip chevron pointing outward.
            val cx = size.width / 2
            val cy = size.height / 2
            val s = size.width / 4
            val dir = if (i == 0) 1 else -1
            drawLine(Color.Black, Offset(cx + dir * s / 2, cy - s), Offset(cx - dir * s / 2, cy), strokeWidth = 2f)
            drawLine(Color.Black, Offset(cx - dir * s / 2, cy), Offset(cx + dir * s / 2, cy + s), strokeWidth = 2f)
        }
    }
}
