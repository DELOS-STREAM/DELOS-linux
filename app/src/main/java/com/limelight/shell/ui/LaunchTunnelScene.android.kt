package com.limelight.shell.ui

import android.graphics.SurfaceTexture
import android.os.Build
import android.view.TextureView
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.StreamActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Makes the tunnel of the next start ready while nothing else happens ([TunnelRenderer.prepare]). */
internal fun prepareLaunchTunnel(context: Context) {
    // Not beside a stream that plays in a small window
    if (supportsHyperspaceTunnel() && StreamActivity.instance == null) TunnelRenderer.prepare(LaunchTunnels.next(context))
}

/** The shell left the screen: a tunnel made ready and not used need not stay. */
internal fun restLaunchTunnel() {
    if (supportsHyperspaceTunnel()) TunnelRenderer.rest()
}

/** A tunnel that comes this long after its scene was not ready: it fades in over the ground instead of appearing. */
private const val LATE_MS = 120L

/** A start that takes longer than this waits (a console that wakes, the cloud's queue): the tunnel then flies at half the pictures or less, for the battery. */
private const val WAITING_NS = 60_000_000_000L
private const val WAITING_FRAME_NS = 30_000_000L

/**
 * [tunnel] over the whole scene, drawn by [TunnelRenderer]. Its first frame is asked for at once, before its view is in the window, so that
 * the stream's window opens with the tunnel the shell's one showed. Until a tunnel is ready, or where it cannot be drawn, the scene is the
 * calm one of reduced motion ([ground]).
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun LaunchTunnelScene(tunnel: LaunchTunnel, progress: () -> Float, opening: () -> Float, clock: () -> Float, colours: TunnelColours, ground: Brush, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val run = remember { TunnelRun(LaunchHandoff.travel, LaunchHandoff.speedProgress) }
    val output = remember(tunnel, colours) {
        val window = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
        TunnelRenderer.open(tunnel, colours, window.width(), window.height()).also { it.draw(run.step(clock(), progress(), opening())) }
    }
    var ready by remember(output) { mutableStateOf(false) }
    // Its last picture would lie over the stream
    var failed by remember(output) { mutableStateOf(false) }
    // The view shows a frame that waits for it from its first draw on, before anything here could be told of it. Only a tunnel that is late
    // is taken back, so that it can fade in
    var late by remember(output) { mutableStateOf(false) }
    val fade = remember(output) { Animatable(0f) }
    DisposableEffect(output) {
        output.onReady = { ready = true }
        output.onFailed = { failed = true }
        onDispose { output.release() }
    }
    LaunchedEffect(output) {
        var from = 0L
        var last = 0L
        while (true) withFrameNanos { now ->
            if (from == 0L) from = now
            if (now - from > WAITING_NS && opening() <= 0f && now - last < WAITING_FRAME_NS) return@withFrameNanos
            last = now
            output.draw(run.step(clock(), progress(), opening()))
        }
    }
    LaunchedEffect(output) {
        withTimeoutOrNull(LATE_MS) { snapshotFlow { ready }.first { it } }
        if (ready) return@LaunchedEffect
        late = true
        snapshotFlow { ready }.first { it }
        fade.animateTo(1f, tween(Motion.FADE))
    }
    Box(modifier.fillMaxSize()) {
        if (!ready || failed || late && fade.value < 1f) Canvas(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - opening().coerceIn(0f, 1f) }) {
            drawRect(colours.ground)
            drawRect(ground)
        }
        key(output) {
            AndroidView(
                factory = {
                    TextureView(it).apply {
                        isOpaque = false
                        setSurfaceTexture(output.texture)
                        surfaceTextureListener = KeepTexture
                    }
                },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (failed) 0f else if (late) fade.value else 1f },
            )
        }
    }
}

/** The [TunnelRenderer] frees the texture, after its last frame. */
private object KeepTexture : TextureView.SurfaceTextureListener {
    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture) = false
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
}
