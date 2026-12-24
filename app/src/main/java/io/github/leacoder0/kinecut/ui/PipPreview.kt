package io.github.leacoder0.kinecut.ui

import android.view.TextureView
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import io.github.leacoder0.kinecut.model.MediaLayer
import kotlin.math.abs
import kotlin.math.roundToInt

private const val PLAY_DRIFT_MS = 250
private const val PAUSED_DRIFT_MS = 40

/**
 * Preview-only picture-in-picture video. CompositionPlayer's multi-input graph deadlocks on paused
 * seeks, so each video layer here is its own ExoPlayer on a TextureView, placed like the export
 * compositor does and kept in sync with the timeline. Export still composites it for real.
 */
@Composable
fun PipPreview(layers: List<MediaLayer>, playheadMs: Long, playing: Boolean, frameW: Int, frameH: Int, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val viewW = constraints.maxWidth.toFloat()
        val viewH = constraints.maxHeight.toFloat()
        // Later layers are on top, matching z-order.
        layers.forEach { l -> key(l.id) { PipVideo(l, playheadMs, playing, frameW, frameH, viewW, viewH) } }
    }
}

@Composable
private fun PipVideo(l: MediaLayer, playheadMs: Long, playing: Boolean, frameW: Int, frameH: Int, viewW: Float, viewH: Float) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val player = remember(l.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(l.uri))
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    val active = playheadMs in l.startMs until l.endMs
    LaunchedEffect(playheadMs, playing, l) {
        player.volume = l.volume.coerceIn(0f, 1f)
        if (!active) {
            player.pause()
            return@LaunchedEffect
        }
        val target = l.trimStartMs + (playheadMs - l.startMs)
        val drift = abs(player.currentPosition - target)
        if (playing) {
            if (!player.isPlaying || drift > PLAY_DRIFT_MS) player.seekTo(target)
            player.play()
        } else {
            player.pause()
            if (drift > PAUSED_DRIFT_MS) player.seekTo(target)
        }
    }

    // Same placement maths as the export compositor: fit the source into the frame, then transform.
    val (nw, nh) = if (l.width > 0 && l.height > 0) {
        val fit = minOf(frameW.toFloat() / l.width, frameH.toFloat() / l.height)
        l.width * fit to l.height * fit
    } else frameW.toFloat() to frameH.toFloat()
    val t = l.transform
    val toView = viewW / frameW
    val w = nw * t.scale * toView
    val h = nh * t.scale * toView
    val cx = (t.x + 1) / 2 * viewW
    val cy = (1 - t.y) / 2 * viewH
    AndroidView(
        factory = { TextureView(it).also(player::setVideoTextureView) },
        onRelease = { player.clearVideoTextureView(it) },
        modifier = Modifier
            .offset { IntOffset((cx - w / 2).roundToInt(), (cy - h / 2).roundToInt()) }
            .size(with(density) { w.toDp() }, with(density) { h.toDp() })
            .rotate(t.rotation)
            .alpha(if (active) 1f else 0f),
    )
}
