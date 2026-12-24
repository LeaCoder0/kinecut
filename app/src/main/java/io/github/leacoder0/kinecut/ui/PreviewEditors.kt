package io.github.leacoder0.kinecut.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.leacoder0.kinecut.model.Stroke
import io.github.leacoder0.kinecut.model.Transform
import kotlin.math.roundToInt

/**
 * Move / pinch-scale / twist-rotate the selected layer directly on the preview. While the gesture
 * runs a ghost of the layer follows the fingers; the edit is committed on release. A tap without
 * movement is forwarded to [onTap] (play/pause).
 *
 * [naturalW]/[naturalH] are the layer's size in output-frame pixels at scale 1.
 */
@Composable
fun LayerTransformOverlay(
    transform: Transform,
    naturalW: Float,
    naturalH: Float,
    frameW: Int,
    frameH: Int,
    ghost: ImageBitmap?,
    onCommit: (Transform) -> Unit,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var live by remember(transform) { mutableStateOf<Transform?>(null) }
    val current by rememberUpdatedState(transform)
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val viewW = constraints.maxWidth.toFloat()
        val viewH = constraints.maxHeight.toFloat()
        val t = live ?: transform
        val scaleToView = viewW / frameW
        val boxW = naturalW * t.scale * scaleToView
        val boxH = naturalH * t.scale * scaleToView
        val cx = (t.x + 1) / 2 * viewW
        val cy = (1 - t.y) / 2 * viewH

        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(frameW, frameH, naturalW, naturalH) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var acc = current
                        var moved = false
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.none { it.pressed }) break
                            val pan = event.calculatePan()
                            val zoom = event.calculateZoom()
                            val rot = event.calculateRotation()
                            if (!moved && ((event.calculateCentroid() - down.position).getDistance() > viewConfiguration.touchSlop || zoom != 1f)) moved = true
                            if (moved) {
                                acc = acc.copy(
                                    x = acc.x + pan.x / size.width * 2,
                                    y = acc.y - pan.y / size.height * 2,
                                    scale = (acc.scale * zoom).coerceIn(0.05f, 8f),
                                    rotation = acc.rotation + rot,
                                )
                                live = acc
                            }
                            // Consume everything (including the up) so the preview's own tap-to-play doesn't also fire.
                            event.changes.forEach { it.consume() }
                        }
                        if (moved) onCommit(acc) else onTap()
                    }
                },
        ) {
            val wDp = with(density) { boxW.toDp() }
            val hDp = with(density) { boxH.toDp() }
            val placement = Modifier
                .offset { IntOffset((cx - boxW / 2).roundToInt(), (cy - boxH / 2).roundToInt()) }
                .size(wDp, hDp)
                .rotate(t.rotation)
            if (live != null && ghost != null) Image(ghost, null, placement.alpha(0.85f))
            Box(placement.border(1.5.dp, SelectionYellow))
        }
    }
}

/** Finger-painting surface. Strokes are stored in normalised coordinates so they scale to the output. */
@Composable
fun DrawingCanvas(strokes: List<Stroke>, color: Int, width: Float, onStroke: (Stroke) -> Unit, modifier: Modifier = Modifier) {
    val active = remember { mutableStateListOf<Pair<Float, Float>>() }
    val latestColor by rememberUpdatedState(color)
    val latestWidth by rememberUpdatedState(width)
    Canvas(
        modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                active.clear()
                active += down.position.x / size.width to down.position.y / size.height
                while (true) {
                    val event = awaitPointerEvent()
                    val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) break
                    active += (ch.position.x / size.width).coerceIn(0f, 1f) to (ch.position.y / size.height).coerceIn(0f, 1f)
                    ch.consume()
                }
                onStroke(Stroke(active.toList(), latestColor, latestWidth))
                active.clear()
            }
        },
    ) {
        fun draw(points: List<Pair<Float, Float>>, c: Int, w: Float) {
            if (points.isEmpty()) return
            val path = Path()
            points.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x * size.width, y * size.height) else path.lineTo(x * size.width, y * size.height) }
            if (points.size == 1) path.lineTo(points[0].first * size.width + 0.1f, points[0].second * size.height)
            drawPath(path, Color(c), style = DrawStroke(width = w * size.height, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        strokes.forEach { draw(it.points, it.color, it.width) }
        draw(active, latestColor, latestWidth)
    }
}
