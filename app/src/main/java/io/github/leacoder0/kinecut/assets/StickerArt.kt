package io.github.leacoder0.kinecut.assets

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Draws sticker bitmaps. "emoji:X" renders the system emoji font; "shape:…" are vector drawings
 * made here. Frames are full-frame borders drawn at the output size.
 */
object StickerArt {
    fun isFrame(id: String) = id.startsWith("shape:frame_")

    /** Square stickers are [w]×[w]; frames use the full [w]×[h]. */
    fun render(id: String, w: Int, h: Int = w): Bitmap {
        val bmp = Bitmap.createBitmap(w, if (isFrame(id)) h else w, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val s = w.toFloat()
        when {
            id.startsWith("emoji:") -> drawEmoji(c, id.removePrefix("emoji:"), s)
            else -> drawShape(c, id.removePrefix("shape:"), s, bmp.height.toFloat())
        }
        return bmp
    }

    private fun drawEmoji(c: Canvas, e: String, s: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = s * 0.8f; textAlign = Paint.Align.CENTER }
        val fm = p.fontMetrics
        c.drawText(e, s / 2, s / 2 - (fm.ascent + fm.descent) / 2, p)
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
    private fun stroke(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeWidth = width; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    private fun label(c: Canvas, text: String, cx: Float, cy: Float, size: Float, color: Int = Color.WHITE) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; textSize = size; typeface = Typeface.create("sans-serif-black", Typeface.BOLD); textAlign = Paint.Align.CENTER
        }
        val fm = p.fontMetrics
        c.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2, p)
    }

    private fun star(cx: Float, cy: Float, outer: Float, inner: Float, points: Int) = Path().apply {
        for (i in 0 until points * 2) {
            val r = if (i % 2 == 0) outer else inner
            val a = Math.PI * i / points - Math.PI / 2
            val x = cx + (r * cos(a)).toFloat()
            val y = cy + (r * sin(a)).toFloat()
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }

    private fun drawShape(c: Canvas, id: String, s: Float, h: Float) {
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000; maskFilter = BlurMaskFilter(s * 0.03f, BlurMaskFilter.Blur.NORMAL) }
        when (id) {
            "bubble" -> {
                val r = RectF(s * 0.08f, s * 0.12f, s * 0.92f, s * 0.68f)
                val tail = Path().apply { moveTo(s * 0.3f, s * 0.64f); lineTo(s * 0.22f, s * 0.9f); lineTo(s * 0.48f, s * 0.66f); close() }
                c.drawRoundRect(RectF(r).apply { offset(0f, s * 0.02f) }, s * 0.2f, s * 0.2f, shadow)
                c.drawRoundRect(r, s * 0.2f, s * 0.2f, fill(Color.WHITE)); c.drawPath(tail, fill(Color.WHITE))
                c.drawRoundRect(r, s * 0.2f, s * 0.2f, stroke(Color.BLACK, s * 0.025f))
            }
            "thought" -> {
                val white = fill(Color.WHITE); val line = stroke(Color.BLACK, s * 0.02f)
                listOf(Triple(0.5f, 0.38f, 0.3f), Triple(0.28f, 0.42f, 0.18f), Triple(0.72f, 0.42f, 0.18f)).forEach { (x, y, r) ->
                    c.drawCircle(s * x, s * y, s * r, white); c.drawCircle(s * x, s * y, s * r, line)
                }
                c.drawCircle(s * 0.5f, s * 0.38f, s * 0.29f, white)
                c.drawCircle(s * 0.3f, s * 0.75f, s * 0.06f, white); c.drawCircle(s * 0.3f, s * 0.75f, s * 0.06f, line)
                c.drawCircle(s * 0.2f, s * 0.88f, s * 0.035f, white); c.drawCircle(s * 0.2f, s * 0.88f, s * 0.035f, line)
            }
            "arrow_right" -> {
                val p = Path().apply {
                    moveTo(s * 0.08f, s * 0.4f); lineTo(s * 0.6f, s * 0.4f); lineTo(s * 0.6f, s * 0.22f); lineTo(s * 0.94f, s * 0.5f)
                    lineTo(s * 0.6f, s * 0.78f); lineTo(s * 0.6f, s * 0.6f); lineTo(s * 0.08f, s * 0.6f); close()
                }
                c.drawPath(p, fill(0xFFFF3D00.toInt())); c.drawPath(p, stroke(Color.WHITE, s * 0.02f))
            }
            "arrow_curved" -> {
                val p = stroke(0xFFFFEA00.toInt(), s * 0.07f)
                c.drawPath(Path().apply { moveTo(s * 0.15f, s * 0.8f); quadTo(s * 0.2f, s * 0.2f, s * 0.78f, s * 0.28f) }, p)
                c.drawPath(Path().apply { moveTo(s * 0.62f, s * 0.12f); lineTo(s * 0.84f, s * 0.29f); lineTo(s * 0.64f, s * 0.46f) }, p)
            }
            "circle_mark" -> c.drawOval(RectF(s * 0.08f, s * 0.2f, s * 0.92f, s * 0.8f), stroke(0xFFFF1744.toInt(), s * 0.05f))
            "underline" -> c.drawPath(Path().apply { moveTo(s * 0.05f, s * 0.6f); cubicTo(s * 0.35f, s * 0.5f, s * 0.6f, s * 0.7f, s * 0.95f, s * 0.52f) }, stroke(0xFFFFEA00.toInt(), s * 0.06f))
            "check" -> {
                c.drawCircle(s / 2, s / 2, s * 0.44f, fill(0xFF00C853.toInt()))
                c.drawPath(Path().apply { moveTo(s * 0.28f, s * 0.52f); lineTo(s * 0.44f, s * 0.68f); lineTo(s * 0.74f, s * 0.36f) }, stroke(Color.WHITE, s * 0.08f))
            }
            "cross" -> {
                c.drawCircle(s / 2, s / 2, s * 0.44f, fill(0xFFD50000.toInt()))
                val p = stroke(Color.WHITE, s * 0.08f)
                c.drawLine(s * 0.33f, s * 0.33f, s * 0.67f, s * 0.67f, p); c.drawLine(s * 0.67f, s * 0.33f, s * 0.33f, s * 0.67f, p)
            }
            "badge_new", "badge_sale", "badge_live" -> {
                val (text, color) = when (id) {
                    "badge_new" -> "NEW" to 0xFF00B0FF.toInt()
                    "badge_sale" -> "SALE" to 0xFFFF1744.toInt()
                    else -> "● LIVE" to 0xFFD50000.toInt()
                }
                val r = RectF(s * 0.06f, s * 0.3f, s * 0.94f, s * 0.7f)
                c.drawRoundRect(RectF(r).apply { offset(0f, s * 0.02f) }, s * 0.08f, s * 0.08f, shadow)
                c.drawRoundRect(r, s * 0.08f, s * 0.08f, fill(color))
                label(c, text, s / 2, s / 2, s * 0.22f)
            }
            "subscribe" -> {
                val r = RectF(s * 0.04f, s * 0.34f, s * 0.96f, s * 0.66f)
                c.drawRoundRect(r, s * 0.06f, s * 0.06f, fill(0xFFFF0000.toInt()))
                label(c, "SUBSCRIBE", s / 2, s / 2, s * 0.13f)
            }
            "like" -> {
                c.drawCircle(s / 2, s / 2, s * 0.44f, fill(0xFF2962FF.toInt()))
                val thumb = Path().apply {
                    moveTo(s * 0.3f, s * 0.48f); lineTo(s * 0.42f, s * 0.48f); lineTo(s * 0.52f, s * 0.26f)
                    quadTo(s * 0.62f, s * 0.26f, s * 0.6f, s * 0.42f); lineTo(s * 0.72f, s * 0.42f)
                    quadTo(s * 0.78f, s * 0.44f, s * 0.75f, s * 0.52f); lineTo(s * 0.7f, s * 0.7f); lineTo(s * 0.3f, s * 0.7f); close()
                }
                c.drawPath(thumb, fill(Color.WHITE))
            }
            "starburst" -> {
                c.drawPath(star(s / 2, s / 2, s * 0.47f, s * 0.36f, 16), fill(0xFFFFD600.toInt()))
                label(c, "WOW!", s / 2, s / 2, s * 0.2f, 0xFFD50000.toInt())
            }
            "star" -> {
                val p = star(s / 2, s * 0.53f, s * 0.46f, s * 0.2f, 5)
                c.drawPath(p, fill(0xFFFFC400.toInt())); c.drawPath(p, stroke(0xFFFF6D00.toInt(), s * 0.025f))
            }
            "ribbon" -> {
                val r = RectF(s * 0.1f, s * 0.36f, s * 0.9f, s * 0.64f)
                val red = fill(0xFFC62828.toInt())
                c.drawPath(Path().apply { moveTo(s * 0.02f, s * 0.42f); lineTo(s * 0.16f, s * 0.42f); lineTo(s * 0.16f, s * 0.7f); lineTo(s * 0.02f, s * 0.7f); lineTo(s * 0.08f, s * 0.56f); close() }, fill(0xFF8E0000.toInt()))
                c.drawPath(Path().apply { moveTo(s * 0.98f, s * 0.42f); lineTo(s * 0.84f, s * 0.42f); lineTo(s * 0.84f, s * 0.7f); lineTo(s * 0.98f, s * 0.7f); lineTo(s * 0.92f, s * 0.56f); close() }, fill(0xFF8E0000.toInt()))
                c.drawRect(r, red)
                label(c, "BEST", s / 2, s / 2, s * 0.16f)
            }
            "frame_polaroid" -> {
                val w = s; val b = min(w, h) * 0.05f
                val white = fill(0xFFFAFAFA.toInt())
                c.drawRect(0f, 0f, w, b, white); c.drawRect(0f, 0f, b, h, white); c.drawRect(w - b, 0f, w, h, white)
                c.drawRect(0f, h - b * 3.5f, w, h, white)
            }
            "frame_film" -> {
                val w = s; val band = h * 0.1f
                val black = fill(Color.BLACK); val hole = fill(0xFFEEEEEE.toInt())
                c.drawRect(0f, 0f, w, band, black); c.drawRect(0f, h - band, w, h, black)
                val holeW = band * 0.5f; var x = holeW * 0.5f
                while (x < w) {
                    c.drawRoundRect(RectF(x, band * 0.25f, x + holeW, band * 0.75f), band * 0.1f, band * 0.1f, hole)
                    c.drawRoundRect(RectF(x, h - band * 0.75f, x + holeW, h - band * 0.25f), band * 0.1f, band * 0.1f, hole)
                    x += holeW * 2
                }
            }
            "frame_glow" -> {
                val w = s; val t = min(w, h) * 0.03f
                val p = stroke(Color.WHITE, t).apply {
                    shader = LinearGradient(0f, 0f, w, h, 0xFFFF00FF.toInt(), 0xFF00E5FF.toInt(), Shader.TileMode.CLAMP)
                    maskFilter = BlurMaskFilter(t, BlurMaskFilter.Blur.SOLID)
                }
                c.drawRoundRect(RectF(t * 2, t * 2, w - t * 2, h - t * 2), t * 4, t * 4, p)
            }
            "frame_corners" -> {
                val w = s; val len = min(w, h) * 0.18f; val m = min(w, h) * 0.05f
                val p = stroke(Color.WHITE, min(w, h) * 0.012f)
                for ((x, y, dx, dy) in listOf(listOf(m, m, 1f, 1f), listOf(w - m, m, -1f, 1f), listOf(m, h - m, 1f, -1f), listOf(w - m, h - m, -1f, -1f))) {
                    c.drawLine(x, y, x + dx * len, y, p); c.drawLine(x, y, x, y + dy * len, p)
                }
            }
            else -> label(c, "?", s / 2, s / 2, s * 0.5f)
        }
    }
}
