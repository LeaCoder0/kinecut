package io.github.leacoder0.kinecut.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.LruCache
import io.github.leacoder0.kinecut.model.Clip
import io.github.leacoder0.kinecut.model.ClipType
import io.github.leacoder0.kinecut.model.IMAGE_DEFAULT_MS
import io.github.leacoder0.kinecut.model.IMAGE_MAX_MS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads durations, names and thumbnails from content URIs. */
class MediaProbe(private val context: Context) {
    private val thumbs = LruCache<String, Bitmap>(120)

    suspend fun clip(uri: Uri): Clip? = withContext(Dispatchers.IO) {
        val mime = context.contentResolver.getType(uri).orEmpty()
        if (mime.startsWith("image/")) {
            Clip(uri, ClipType.IMAGE, sourceDurationMs = IMAGE_MAX_MS, trimEndMs = IMAGE_DEFAULT_MS)
        } else {
            durationMs(uri)?.let { Clip(uri, ClipType.VIDEO, it) }
        }
    }

    suspend fun durationMs(uri: Uri): Long? = withContext(Dispatchers.IO) {
        runCatching {
            retriever(uri) { it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() }
        }.getOrNull()?.takeIf { it > 0 }
    }

    /** Display size of a photo or video (rotation applied), or null. */
    suspend fun pixelSize(uri: Uri, type: ClipType): Pair<Int, Int>? = withContext(Dispatchers.IO) {
        runCatching {
            if (type == ClipType.IMAGE) {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
                o.outWidth to o.outHeight
            } else {
                retriever(uri) { r ->
                    val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt()
                    val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()
                    val rot = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    if (rot % 180 == 0) w to h else h to w
                }
            }
        }.getOrNull()?.takeIf { it.first > 0 && it.second > 0 }
    }

    fun displayName(uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()

    /** A frame near [timeMs] (ignored for images), scaled to roughly [sizePx] tall. */
    suspend fun thumbnail(clip: Clip, timeMs: Long, sizePx: Int): Bitmap? {
        val bucket = if (clip.type == ClipType.IMAGE) 0 else timeMs / 500
        val key = "${clip.uri}#$bucket"
        thumbs.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                if (clip.type == ClipType.IMAGE) decodeImage(clip.uri, sizePx) else videoFrame(clip.uri, bucket * 500, sizePx)
            }.getOrNull()
        }?.also { thumbs.put(key, it) }
    }

    private fun videoFrame(uri: Uri, timeMs: Long, sizePx: Int): Bitmap? = retriever(uri) { r ->
        val frame = r.getFrameAtTime(timeMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return@retriever null
        val scale = sizePx.toFloat() / frame.height
        Bitmap.createScaledBitmap(frame, (frame.width * scale).toInt().coerceAtLeast(1), sizePx, true)
            .also { if (it !== frame) frame.recycle() }
    }

    private fun decodeImage(uri: Uri, sizePx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private inline fun <T> retriever(uri: Uri, block: (MediaMetadataRetriever) -> T): T {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            return block(r)
        } finally {
            r.release()
        }
    }
}
