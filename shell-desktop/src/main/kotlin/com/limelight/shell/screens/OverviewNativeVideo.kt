package com.limelight.shell.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.limelight.diag.DiagLog
import com.limelight.shell.platform.Log
import com.limelight.shell.trailer.TrailerDecoders
import com.limelight.shell.trailer.TrailerEngine
import com.limelight.shell.trailer.TrailerInfo
import com.limelight.shell.trailer.TrailerVariants
import java.awt.EventQueue
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode

/** The log tag of the native trailer player (as on Android). */
private const val TAG = "OverviewNativePlayer"

/** How often the dock's timeline reads the position and the buffered part (as on Android). */
private const val POLL_MS = 250L

/** How often a paused or ended trailer looks for a change of its picture or state (a playing one does on every frame). */
private const val IDLE_FRAME_MS = 50L

/**
 * A Steam trailer on DELOS for Linux, the twin of OverviewNativeVideo.android.kt: the same states and commands, with the desktop
 * host's decoder ([TrailerDecoders]; DELOS for Linux registers its FFmpeg one) behind a [TrailerEngine] instead of Media3 ExoPlayer.
 * Its picture is a Skia image drawn in the viewer's own Compose tree ([NativeVideoSurface]), so the thumbnail, the dock and its glass
 * draw over the moving picture as on Android. Without a host decoder (the shell on macOS) it never starts: the viewer keeps the
 * trailer's thumbnail. The quality is [TrailerQuality]'s, as on Android: the best variant from the start; a stall reopens the
 * next lower one where the trailer is.
 */
@Stable
internal class NativeVideoPlayer(val stream: String) : OverviewVideoPlayer() {
    /** The picture's width over its height, once the video says. */
    var aspect by mutableFloatStateOf(16f / 9f)
        private set

    /** The picture on screen now; replaced (and the old one closed) on the UI thread only. */
    internal var picture by mutableStateOf<Image?>(null)
        private set
    private var engine: TrailerEngine? = null
    private var active = false
    private var wantsPlayback = true
    private var released = false
    private var lastState = TrailerEngine.State.IDLE
    private val variants = TrailerVariants(stream)
    private val quality = TrailerQuality()

    private val listener = object : TrailerEngine.Listener {
        override fun onInfo(info: TrailerInfo) = EventQueue.invokeLater {
            if (released) return@invokeLater
            quality.rungs = variants.size
            if (info.width > 0 && info.height > 0) aspect = info.width * info.pixelAspect / info.height
        }

        override fun onError(cause: Throwable) = EventQueue.invokeLater { fail(cause) }
    }

    /** Builds the player on first use (OverviewNativeVideo.android.kt `attach`); it starts as soon as it can unless paused. */
    fun attach() {
        if (released) return
        if (engine == null) open(0L)
        applyPlayback()
    }

    /** Opens [quality]'s variant at [atUs] (0: from the start); nothing without a host decoder. */
    private fun open(atUs: Long) {
        val decoder = TrailerDecoders.open ?: return
        val rung = quality.rung
        engine = TrailerEngine({ variants.inputs(rung) }, decoder, listener).also { player ->
            player.volume = if (muted) 0f else volume / 100f
            player.prepare()
            if (atUs > 0) player.seekTo(atUs)
        }
        lastState = TrailerEngine.State.IDLE
    }

    /** The UI thread's frame: takes the picture of the moment; a change of state reads the dock's values as Android's onEvents does. */
    fun render() {
        val player = engine ?: return
        player.render()?.let { next ->
            val previous = picture
            picture = next
            previous?.close()
            started = true
        }
        if (player.state != lastState) {
            lastState = player.state
            sync()
        }
    }

    /** Whether the next frame may change the picture or the state; a paused trailer is looked at less often. */
    fun wantsFrames(): Boolean = engine?.wantsFrames() == true

    /** Reads the position, the length, the buffered part and the state into the dock's values; a stall steps the video down. */
    fun sync() {
        val player = engine ?: return
        val state = player.state
        ended = state == TrailerEngine.State.ENDED
        val wants = active && wantsPlayback && player.playWhenReady
        playing = wants && (state == TrailerEngine.State.READY || state == TrailerEngine.State.BUFFERING)
        val length = player.durationUs
        val buffered = player.bufferedUs
        if (length > 0) {
            duration = length / 1_000_000f
            loaded = (buffered.toFloat() / length).coerceIn(0f, 1f)
        }
        val position = player.positionUs().coerceAtLeast(0L)
        time = position / 1_000_000f
        val stalled = quality.update(
            playing = wants && state == TrailerEngine.State.READY,
            buffering = wants && state == TrailerEngine.State.BUFFERING,
            aheadMs = (buffered - position) / 1000,
            loadedToEnd = length > 0 && buffered >= length,
        )
        if (stalled) stepDown(position)
    }

    /** The trailer stalled: the next lower variant opens where it is; the picture on screen stays until the new one draws. */
    private fun stepDown(atUs: Long) {
        val message = "Steam trailer stalled; stepping down to variant ${quality.rung + 1} of ${quality.rungs}" // l10n-ignore
        Log.i(TAG, message)
        DiagLog.i(TAG, message)
        engine?.release()
        open(atUs)
        applyPlayback()
    }

    override fun setActive(value: Boolean) {
        active = value && !released
        if (!active) {
            wantsPlayback = false
            playing = false
        }
        applyPlayback()
    }

    private fun applyPlayback() {
        engine?.playWhenReady = active && wantsPlayback
    }

    override fun release() {
        setActive(false)
        released = true
        engine?.release()
        engine = null
        picture?.close()
        picture = null
    }

    override fun togglePlay() {
        if (!active || released || error != null) return
        wantsPlayback = !playing
        if (wantsPlayback && ended) {
            engine?.seekTo(0L)
            quality.restart()
        }
        playing = wantsPlayback
        applyPlayback()
    }

    override fun pause() {
        wantsPlayback = false
        playing = false
        applyPlayback()
    }

    override fun seekBy(seconds: Int) {
        val player = engine ?: return
        val length = player.durationUs.takeIf { it > 0 } ?: Long.MAX_VALUE
        val target = (player.positionUs() + seconds * 1_000_000L).coerceIn(0L, length)
        player.seekTo(target)
        quality.restart()
        time = target / 1_000_000f
    }

    override fun seekTo(fraction: Float) {
        val player = engine ?: return
        if (duration <= 0f) return
        val target = (fraction.coerceIn(0f, 1f) * duration * 1_000_000.0).toLong()
        player.seekTo(target)
        quality.restart()
        time = target / 1_000_000f
    }

    override fun toggleMute() {
        muted = !muted
        applyVolume()
    }

    override fun changeVolume(value: Int) {
        volume = value.coerceIn(0, 100)
        if (volume > 0 && muted) muted = false
        applyVolume()
    }

    private fun applyVolume() {
        engine?.volume = if (muted) 0f else volume / 100f
    }

    private fun fail(cause: Throwable) {
        if (error != null || released) return
        val message = "Steam trailer failed: ${cause.javaClass.simpleName} ${cause.message}" // l10n-ignore
        Log.w(TAG, message, cause)
        DiagLog.w(TAG, message)
        pause()
        error = -1
    }
}

/**
 * The trailer's picture, fitted to the viewer and drawn in the viewer's tree (Android: a TextureView, for the same reason: the
 * dock's glass blurs the moving picture). The window losing the front pauses the video (it stays paused on return); leaving
 * composition (another item, the viewer closed) releases the player and its decoder.
 */
@Composable
internal fun NativeVideoSurface(player: NativeVideoPlayer, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        key(player) {
            DisposableEffect(player) {
                player.attach()
                onDispose { }
            }
            Canvas(Modifier.aspectRatio(player.aspect)) {
                val image = player.picture ?: return@Canvas
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawImageRect(
                        image,
                        Rect.makeWH(image.width.toFloat(), image.height.toFloat()),
                        Rect.makeWH(size.width, size.height),
                        SamplingMode.LINEAR,
                        null,
                        true,
                    )
                }
            }
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, player) {
        player.setActive(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> player.setActive(true)
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> player.setActive(false)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            player.release()
        }
    }
    LaunchedEffect(player) {
        while (isActive) {
            player.sync()
            delay(POLL_MS)
        }
    }
    LaunchedEffect(player) {
        while (isActive) {
            if (player.wantsFrames()) withFrameNanos { player.render() } else {
                player.render()
                delay(IDLE_FRAME_MS)
            }
        }
    }
}
