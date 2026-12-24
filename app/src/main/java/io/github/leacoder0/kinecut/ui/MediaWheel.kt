package io.github.leacoder0.kinecut.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** A wheel entry at [angle] degrees (0 = up, clockwise). */
data class WheelItem(val label: String, val icon: ImageVector, val angle: Float, val enabled: Boolean = true, val onClick: () -> Unit)

private val WheelBg = Color(0xFF2A2A2E)
private val WheelDivider = Color(0xFF151517)

/**
 * The round main menu: items spread around a centre button. With [dividers] (the 4-quadrant main
 * wheel) the segments are drawn; the layer wheel is a plain disc.
 */
@Composable
fun MediaWheel(
    items: List<WheelItem>,
    centerIcon: ImageVector,
    centerLabel: String,
    centerColor: Color,
    onCenter: () -> Unit,
    modifier: Modifier = Modifier,
    dividers: Boolean = true,
    discColor: Color = WheelBg,
    contentColor: Color = Color.White,
) {
    BoxWithConstraints(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        val d = minOf(maxWidth, maxHeight)
        val innerFrac = 0.34f
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(items) {
                    detectTapGestures { p ->
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val r = hypot(p.x - c.x, p.y - c.y)
                        val outer = size.width / 2f
                        when {
                            r <= outer * innerFrac -> onCenter()
                            r <= outer -> {
                                val deg = ((Math.toDegrees(atan2((p.x - c.x).toDouble(), (c.y - p.y).toDouble())) + 360) % 360).toFloat()
                                items.minByOrNull { angleDiff(it.angle, deg) }?.takeIf { it.enabled }?.onClick?.invoke()
                            }
                        }
                    }
                },
        ) {
            val outer = size.minDimension / 2
            drawCircle(discColor, outer)
            if (dividers && items.size > 1) {
                val sorted = items.map { it.angle }.sorted()
                sorted.forEachIndexed { i, a ->
                    val next = if (i + 1 < sorted.size) sorted[i + 1] else sorted[0] + 360
                    val rad = Math.toRadians(((a + next) / 2).toDouble())
                    val dir = Offset(sin(rad).toFloat(), -cos(rad).toFloat())
                    drawLine(WheelDivider, center + dir * (outer * innerFrac), center + dir * outer, strokeWidth = 3.dp.toPx())
                }
            }
            drawCircle(WheelDivider, outer * innerFrac + 3.dp.toPx())
            drawCircle(centerColor, outer * innerFrac)
        }
        val r = d / 2 * 0.67f
        items.forEach { item ->
            val rad = Math.toRadians(item.angle.toDouble())
            val tint = if (item.enabled) contentColor else Color.Gray
            Column(
                Modifier.offset(r * sin(rad).toFloat(), -r * cos(rad).toFloat()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(item.icon, null, tint = tint, modifier = Modifier.size(d * 0.11f))
                Text(item.label, color = tint, fontSize = (d.value * 0.052f).sp, maxLines = 1)
            }
        }
        Icon(centerIcon, centerLabel, tint = Color.White, modifier = Modifier.size(d * 0.15f))
    }
}

private fun angleDiff(a: Float, b: Float): Float {
    val d = abs(a - b) % 360
    return if (d > 180) 360 - d else d
}
