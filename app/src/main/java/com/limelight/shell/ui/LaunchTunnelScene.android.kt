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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Log
import com.limelight.shell.platform.StreamActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Makes the tunnel of the next start ready while nothing else happens ([TunnelRenderer.prepare]). */
internal fun prepareLaunchTunnel(context: Context) {
    // Not beside a stream that plays in a small window
    if (supportsHyperspaceTunnel() && StreamActivity.instance == null && !CalmTunnel.kept(context)) TunnelRenderer.prepare(LaunchTunnels.next(context))
}

/** The shell left the screen: a tunnel made ready and not used need not stay. */
internal fun restLaunchTunnel() {
    if (supportsHyperspaceTunnel()) TunnelRenderer.rest()
}

/**
 * How many starts in a row had to give up their tunnel ([TunnelBudget.calm]), kept on the device. After [STARTS] of them every start is calm at
 * once, until the app is updated: a new version may draw them faster. One alone may only have met a hot or busy device. A start that held the
 * pace clears the count, one too short to be judged leaves it. Main thread, but for [kept].
 */
internal object CalmTunnel {
    private const val VERSION = "too_slow_since"
    private const val COUNT = "too_slow_starts"
    private const val STARTS = 2

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("launch_tunnel", Context.MODE_PRIVATE)
    private fun installed(context: Context) = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
    private fun starts(context: Context): Int = prefs(context).run { if (getLong(VERSION, -1L) == installed(context)) getInt(COUNT, 0) else 0 }

    fun kept(context: Context): Boolean = starts(context) >= STARTS

    /** Whether the start under way shows the calm scene; its second window shows what the first one ended with. */
    fun shown(context: Context): Boolean {
        if (LaunchHandoff.slowStarts < 0) LaunchHandoff.slowStarts = starts(context)
        if (LaunchHandoff.slowStarts >= STARTS) LaunchHandoff.calm = true
        return LaunchHandoff.calm
    }

    /** The start under way gives up. Counted from the starts before it: its other window may have held the pace, or given up as well. */
    fun gaveUp(context: Context) =
        prefs(context).edit().putLong(VERSION, installed(context)).putInt(COUNT, LaunchHandoff.slowStarts.coerceAtLeast(0) + 1).apply()

    /** The start under way holds the pace, unless it gave up already. */
    fun held(context: Context) {
        if (starts(context) in 1..LaunchHandoff.slowStarts) forget(context)
    }

    /** Also for the debug tools: the device is measured again. */
    fun forget(context: Context) = prefs(context).edit().remove(VERSION).remove(COUNT).apply()
}

/** The tunnel gives way to the calm scene in this time. */
private const val CALM_MS = 500

/** A tunnel that comes this long after its scene was not ready: it fades in over the ground instead of appearing. */
private const val LATE_MS = 120L

/**
 * [tunnel] over the whole scene, drawn by [TunnelRenderer]. Its first frame is asked for at once, before its view is in the window, so that
 * the stream's window opens with the tunnel the shell's one showed. Until a tunnel is ready, or where it cannot be drawn, the scene is the
 * calm one of reduced motion ([ground]); a device that cannot hold a tunnel ([TunnelBudget]) fades to it ([CalmTunnel]).
 * [judged]: false for the debug tools, which look at the tunnel however slow it is. [text]: where the information stands, whose dimmest line is [ink]; the tunnel steps back there.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun LaunchTunnelScene(tunnel: LaunchTunnel, progress: () -> Float, opening: () -> Float, clock: () -> Float, colours: TunnelColours, ground: Brush, modifier: Modifier = Modifier,
                               ink: Color = Color.White, judged: Boolean = true, text: () -> TunnelText? = { null }) {
    val context = LocalContext.current
    val calm = remember { judged && CalmTunnel.shown(context) }
    if (calm) remember { Log.i("LaunchTunnel", "the calm scene: this device does not keep up with a tunnel") }
    if (calm) return CalmScene(colours, ground, opening, modifier)
    val run = remember { TunnelRun(LaunchHandoff.travel, LaunchHandoff.speedProgress) }
    val output = remember(tunnel, colours, ink) {
        val window = context.getSystemService(WindowManager::class.java).currentWindowMetrics.bounds
        TunnelRenderer.open(tunnel, colours, window.width(), window.height(), TunnelText.ceiling(ink), judged).also { it.draw(run.step(clock(), progress(), opening(), text())) }
    }
    var ready by remember(output) { mutableStateOf(false) }
    // Its last picture would lie over the stream
    var failed by remember(output) { mutableStateOf(false) }
    // The view shows a frame that waits for it from its first draw on, before anything here could be told of it. Only a tunnel that is late
    // is taken back, so that it can fade in
    var late by remember(output) { mutableStateOf(false) }
    val fade = remember(output) { Animatable(0f) }
    // Too slow: it goes, 1 to 0
    var leaving by remember(output) { mutableStateOf(false) }
    val leave = remember(output) { Animatable(1f) }
    DisposableEffect(output) {
        output.onReady = { ready = true }
        output.onFailed = { failed = true }
        output.onCalm = {
            CalmTunnel.gaveUp(context)
            // Once the stream opens out of it, the tunnel flies to its end
            if (opening() <= 0f) {
                LaunchHandoff.calm = true
                leaving = true
            }
        }
        output.onHeld = { CalmTunnel.held(context) }
        onDispose { output.release() }
    }
    LaunchedEffect(output) {
        val pace = TunnelPace()
        while (true) withFrameNanos { now -> if (leave.value > 0f && pace.due(now, opening())) output.draw(run.step(clock(), progress(), opening(), text())) }
    }
    LaunchedEffect(output) {
        withTimeoutOrNull(LATE_MS) { snapshotFlow { ready }.first { it } }
        if (ready) return@LaunchedEffect
        late = true
        snapshotFlow { ready }.first { it }
        // The stream already opens out of the calm scene: no tunnel comes over its picture
        if (opening() > 0f) return@LaunchedEffect
        fade.animateTo(1f, tween(Motion.FADE))
    }
    if (leaving) LaunchedEffect(output) { leave.animateTo(0f, tween(CALM_MS)) }
    val gone by remember(output) { derivedStateOf { leave.value <= 0f } }
    Box(modifier.fillMaxSize()) {
        if (!ready || failed || leaving || late && fade.value < 1f) CalmScene(colours, ground, opening)
        if (!gone) key(output) {
            AndroidView(
                factory = {
                    TextureView(it).apply {
                        isOpaque = false
                        setSurfaceTexture(output.texture)
                        surfaceTextureListener = KeepTexture
                    }
                },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (failed) 0f else (if (late) fade.value else 1f) * leave.value },
            )
        }
    }
}

/** The scene of reduced motion: it gives way evenly from the opening's start. */
@Composable
private fun CalmScene(colours: TunnelColours, ground: Brush, opening: () -> Float, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxSize().graphicsLayer { alpha = 1f - opening().coerceIn(0f, 1f) }) {
        drawRect(colours.ground)
        drawRect(ground)
    }
}

/** The [TunnelRenderer] frees the texture, after its last frame. */
private object KeepTexture : TextureView.SurfaceTextureListener {
    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture) = false
    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
}
