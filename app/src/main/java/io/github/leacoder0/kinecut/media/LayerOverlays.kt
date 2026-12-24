package io.github.leacoder0.kinecut.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.LruCache
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings
import io.github.leacoder0.kinecut.assets.StickerArt
import io.github.leacoder0.kinecut.model.DrawingLayer
import io.github.leacoder0.kinecut.model.MediaLayer
import io.github.leacoder0.kinecut.model.StickerAnim
import io.github.leacoder0.kinecut.model.StickerLayer
import io.github.leacoder0.kinecut.model.TextLayer
import io.github.leacoder0.kinecut.model.Transform
import io.github.leacoder0.kinecut.model.VisualLayer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * A bitmap layer on the composition timeline. Composition effects receive output-timeline
 * timestamps, so visibility is a range check and animation is a function of time since start.
 */
@UnstableApi
class LayerOverlay(
    private val bitmap: Bitmap,
    private val startUs: Long,
    private val endUs: Long,
    private val transform: Transform,
    private val anim: StickerAnim = StickerAnim.NONE,
) : BitmapOverlay() {
    private val hidden = StaticOverlaySettings.Builder().setAlphaScale(0f).build()

    override fun getBitmap(presentationTimeUs: Long): Bitmap = bitmap

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        if (presentationTimeUs !in startUs until endUs) return hidden
        val t = (presentationTimeUs - startUs) / 1_000_000f
        var scale = transform.scale
        var rotation = transform.rotation
        var y = transform.y
        var alpha = 1f
        when (anim) {
            StickerAnim.NONE -> Unit
            StickerAnim.PULSE -> scale *= 1f + 0.08f * sin(t * 2 * PI.toFloat() * 1.5f)
            StickerAnim.SPIN -> rotation += t * 180f
            StickerAnim.BOUNCE -> y += 0.06f * abs(sin(t * PI.toFloat() * 2f))
            StickerAnim.FADE -> alpha = (t / 0.5f).coerceAtMost(1f).coerceAtMost(((endUs - presentationTimeUs) / 500_000f))
        }
        return StaticOverlaySettings.Builder()
            .setBackgroundFrameAnchor(transform.x, y)
            .setScale(scale, scale)
            // Transform.rotation is clockwise like the Compose UI; media3 rotates counter-clockwise.
            .setRotationDegrees(-rotation)
            .setAlphaScale(alpha.coerceIn(0f, 1f))
            .build()
    }
}

/**
 * Renders layer bitmaps at output resolution, cached by content so rebuilding the preview on
 * each edit (or moving a layer) doesn't re-render or re-decode anything.
 */
class LayerBitmaps(private val context: Context) {
    private val cache = object : LruCache<String, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun get(layer: VisualLayer, frameW: Int, frameH: Int): Bitmap? {
        val key = when (layer) {
            is TextLayer -> "t|${layer.text}|${layer.color}|${layer.size}|${layer.font}|${layer.bold}|$frameH"
            is StickerLayer -> "s|${layer.stickerId}|$frameW|$frameH"
            is MediaLayer -> "m|${layer.uri}|$frameW|$frameH"
            is DrawingLayer -> "d|${layer.strokes.hashCode()}|$frameW|$frameH"
        }
        cache.get(key)?.let { return it }
        val bmp = runCatching {
            when (layer) {
                is TextLayer -> renderText(layer, frameH)
                is StickerLayer -> StickerArt.render(layer.stickerId, if (StickerArt.isFrame(layer.stickerId)) frameW else (frameH * STICKER_FRACTION).toInt(), frameH)
                is MediaLayer -> decodeFit(layer, frameW, frameH)
                is DrawingLayer -> renderDrawing(layer, frameW, frameH)
            }
        }.getOrNull() ?: return null
        cache.put(key, bmp)
        return bmp
    }

    private fun decodeFit(layer: MediaLayer, w: Int, h: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(layer.uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= w && bounds.outHeight / (sample * 2) >= h) sample *= 2
        val raw = context.contentResolver.openInputStream(layer.uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        // Natural size = fit inside the frame, like a full-screen photo; the transform scales it down.
        val fit = minOf(w.toFloat() / raw.width, h.toFloat() / raw.height)
        return Bitmap.createScaledBitmap(raw, (raw.width * fit).toInt().coerceAtLeast(1), (raw.height * fit).toInt().coerceAtLeast(1), true)
            .also { if (it !== raw) raw.recycle() }
    }

    companion object {
        /** Sticker side at scale 1, as a fraction of frame height. */
        const val STICKER_FRACTION = 0.3f

        fun renderText(item: TextLayer, frameHeight: Int): Bitmap {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = item.color
                textSize = item.size * frameHeight
                typeface = Typeface.create(item.font, if (item.bold) Typeface.BOLD else Typeface.NORMAL)
                setShadowLayer(textSize / 12f, 0f, textSize / 24f, Color.argb(200, 0, 0, 0))
            }
            val pad = (paint.textSize / 4).toInt()
            val lines = item.text.ifBlank { " " }.lines()
            val lineHeight = paint.fontMetrics.let { it.descent - it.ascent }
            val width = (lines.maxOf { paint.measureText(it) } + 2 * pad).toInt().coerceAtLeast(1)
            val height = (lineHeight * lines.size + 2 * pad).toInt().coerceAtLeast(1)
            return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bmp ->
                val canvas = Canvas(bmp)
                lines.forEachIndexed { i, line ->
                    canvas.drawText(line, (width - paint.measureText(line)) / 2, pad - paint.fontMetrics.ascent + i * lineHeight, paint)
                }
            }
        }

        fun renderDrawing(layer: DrawingLayer, w: Int, h: Int): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp ->
            val c = Canvas(bmp)
            layer.strokes.forEach { s ->
                if (s.points.isEmpty()) return@forEach
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = s.color; style = Paint.Style.STROKE; strokeWidth = s.width * h
                    strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
                }
                val path = Path()
                s.points.forEachIndexed { i, (x, y) -> if (i == 0) path.moveTo(x * w, y * h) else path.lineTo(x * w, y * h) }
                if (s.points.size == 1) path.lineTo(s.points[0].first * w + 0.1f, s.points[0].second * h)
                c.drawPath(path, paint)
            }
        }
    }
}
