package io.github.leacoder0.kinecut.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import java.io.File

/** Encodes a composition to H.264/AAC MP4 and publishes it to the gallery under Movies/KineCut. */
@UnstableApi
class Exporter(private val context: Context) {
    private var transformer: Transformer? = null
    private val handler = Handler(Looper.getMainLooper())

    fun start(
        composition: Composition,
        onProgress: (Int) -> Unit,
        onDone: (Uri) -> Unit,
        onError: (String) -> Unit,
    ) {
        val out = File(context.cacheDir, "export-${System.currentTimeMillis()}.mp4")
        val progress = ProgressHolder()
        lateinit var poll: Runnable
        val t = Transformer.Builder(context)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    handler.removeCallbacks(poll)
                    transformer = null
                    runCatching { publish(out) }
                        .onSuccess(onDone)
                        .onFailure { onError("Saving failed: ${it.message}") }
                    out.delete()
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    handler.removeCallbacks(poll)
                    transformer = null
                    out.delete()
                    onError(exportException.message ?: exportException.errorCodeName)
                }
            })
            .build()
        transformer = t
        poll = Runnable {
            if (t.getProgress(progress) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(progress.progress)
            handler.postDelayed(poll, 300)
        }
        t.start(composition, out.absolutePath)
        handler.post(poll)
    }

    fun cancel() {
        transformer?.cancel()
        transformer = null
        handler.removeCallbacksAndMessages(null)
    }

    private fun publish(file: File): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "KineCut_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/KineCut")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val collection = if (Build.VERSION.SDK_INT >= 29) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }
        val uri = checkNotNull(resolver.insert(collection, values)) { "MediaStore insert failed" }
        resolver.openOutputStream(uri)!!.use { os -> file.inputStream().use { it.copyTo(os) } }
        if (Build.VERSION.SDK_INT >= 29) {
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        }
        return uri
    }
}
