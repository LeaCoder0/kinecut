package io.github.leacoder0.kinecut.ui

import android.content.Context
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.CompositionPlayer

/**
 * Owns the preview [CompositionPlayer]. A CompositionPlayer accepts exactly one composition and
 * does not re-layout its GL output when the surface is resized, so both edits and surface size
 * changes swap in a fresh player at the previous position.
 */
@UnstableApi
class PreviewController(private val context: Context) {
    private var player: CompositionPlayer? = null
    private var surface: SurfaceView? = null
    private var source: (() -> Composition?)? = null
    private var surfaceSize = 0 to 0

    var onPlayingChanged: (Boolean) -> Unit = {}
    var onError: (String) -> Unit = {}

    val positionMs: Long get() = player?.currentPosition ?: 0


    private val sizeWatcher = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) = Unit
        override fun surfaceDestroyed(holder: SurfaceHolder) = Unit
        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            val old = surfaceSize
            surfaceSize = width to height
            if (old != (0 to 0) && old != surfaceSize) reload()
        }
    }

    /** [composition] is a factory: effect instances hold GL state and must not be shared between players. */
    fun load(composition: (() -> Composition?)?, positionMs: Long) {
        release()
        source = composition
        val c = composition?.invoke() ?: return
        player = CompositionPlayer.Builder(context).build().apply {
            addListener(object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) = onPlayingChanged(isPlaying)
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) seekTo(0)
                }
                override fun onPlayerError(error: PlaybackException) = onError(error.message ?: error.errorCodeName)
            })
            setComposition(c)
            surface?.let(::setVideoSurfaceView)
            seekTo(positionMs)
            prepare()
        }
    }

    private fun reload() = load(source, positionMs)

    fun attach(view: SurfaceView) {
        surface = view
        surfaceSize = 0 to 0
        view.holder.addCallback(sizeWatcher)
        player?.setVideoSurfaceView(view)
    }

    fun detach(view: SurfaceView) {
        view.holder.removeCallback(sizeWatcher)
        if (surface !== view) return
        player?.clearVideoSurfaceView(view)
        surface = null
    }

    fun toggle() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else p.play()
    }

    fun pause() = player?.pause()

    fun play() = player?.play()

    fun setVolume(v: Float) = player?.setVolume(v)

    fun seekTo(ms: Long) = player?.seekTo(ms)

    fun setScrubbing(enabled: Boolean) = player?.setScrubbingModeEnabled(enabled)

    fun release() {
        player?.let { p ->
            surface?.let(p::clearVideoSurfaceView)
            p.release()
        }
        player = null
        onPlayingChanged(false)
    }
}
