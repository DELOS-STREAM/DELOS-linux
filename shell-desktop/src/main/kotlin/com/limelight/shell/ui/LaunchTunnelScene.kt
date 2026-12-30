package com.limelight.shell.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalWindowInfo
import com.limelight.BuildConfig
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.StreamActivity
import org.jetbrains.skia.Canvas as SkiaCanvas
import kotlin.math.roundToInt

/**
 * One start's tunnel as the host's OpenGL draws it; [resources] is the host's. The host gives the scene [ceiling] as `uCeiling`, the dust
 * [TunnelText.DUST] as `uKeep`, and both the frame's [TunnelFrame.text] as `uText`.
 */
internal class TunnelPicture(val tunnel: LaunchTunnel, val colours: TunnelColours, val ceiling: Float) {
    var resources: Any? = null

    /** Set by the scene: this flight waits for long, so frames are left out on purpose ([TunnelPace]). */
    var waits = false

    /** Set by the host, once: this computer cannot hold a tunnel ([TunnelBudget.calm]), or was judged and holds it ([TunnelBudget.held]). */
    var calm by mutableStateOf(false)
    var held by mutableStateOf(false)
}

/** The OpenGL a desktop host draws Android's tunnels with ([TunnelScenes]; Android: TunnelRenderer). */
internal interface TunnelHost {
    /** Makes [tunnel] ready ahead of a start; any thread. */
    fun prepare(tunnel: LaunchTunnel)

    /** Draws [frame] over [canvas], [width] × [height] pixels; false where this window has no OpenGL or refuses the tunnel. Drawing thread. */
    fun draw(canvas: SkiaCanvas, picture: TunnelPicture, frame: TunnelFrame, width: Int, height: Int): Boolean

    fun release(picture: TunnelPicture)

    /** Whether the start now under way may move to a window without OpenGL (an HDR stream's), which only the classic tunnel can follow. */
    fun classicOnly(): Boolean
}

/** Set by the host; without one every start has the classic tunnel. */
internal object TunnelHosts {
    @Volatile var host: TunnelHost? = null
}

/** A window that can only show the classic tunnel: an HDR stream's interface is a recorded picture, drawn elsewhere. */
internal val LocalClassicTunnel = staticCompositionLocalOf { false }

internal fun prepareLaunchTunnel(context: Context) {
    // Not beside a stream
    if (StreamActivity.instance == null) TunnelHosts.host?.prepare(LaunchTunnels.next(context))
}

/** Android gives up its context when the shell leaves the screen; here the tunnels live in the window's own. */
internal fun restLaunchTunnel() = Unit

/**
 * How many starts in a row had to give up their tunnel ([TunnelBudget.calm]) in a window of so many pixels (LaunchTunnelScene.android.kt's
 * CalmTunnel): a docked handheld's TV says nothing about its own screen. After [STARTS] of them every start in such a window is calm at once,
 * for [HOLDS_MS] or until the app is updated; then one start tries again, and one slow one is enough for the next days.
 */
internal object CalmTunnel {
    private const val VERSION = "too_slow_since"
    private const val COUNT = "too_slow_starts_"
    private const val AT = "too_slow_at_"
    private const val STARTS = 2
    internal const val HOLDS_MS = 3 * 24 * 3_600_000L

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("launch_tunnel", Context.MODE_PRIVATE)
    private fun starts(context: Context, pixels: Int, now: Long): Int = prefs(context).run {
        if (getString(VERSION, null) != BuildConfig.VERSION_NAME) return 0
        val count = getInt(COUNT + pixels, 0)
        // Also a clock set back ends it
        if (now - getLong(AT + pixels, 0L) in 0 until HOLDS_MS) count else minOf(count, STARTS) - 1
    }.coerceAtLeast(0)

    fun kept(context: Context, pixels: Int, now: Long = System.currentTimeMillis()): Boolean = starts(context, pixels, now) >= STARTS

    /** Whether the start under way shows the calm scene; the stream's loader shows what the shell's launch ended with. */
    fun shown(context: Context, pixels: Int, now: Long = System.currentTimeMillis()): Boolean {
        if (LaunchHandoff.slowStarts.getOrPut(pixels) { starts(context, pixels, now).also { renew(context, pixels, it, now) } } >= STARTS) LaunchHandoff.calm = true
        return LaunchHandoff.calm
    }

    /** The days are over and this start tries again. Until it was judged the computer stays as it was: a try too short must not make every start a try. */
    private fun renew(context: Context, pixels: Int, count: Int, now: Long) {
        val prefs = prefs(context)
        if (count > 0 && count < prefs.getInt(COUNT + pixels, 0)) prefs.edit().putLong(AT + pixels, now).apply()
    }

    /** The start under way gives up. Counted from the starts before it: its other scene may have given up as well. */
    fun gaveUp(context: Context, pixels: Int, now: Long = System.currentTimeMillis()) {
        LaunchHandoff.gaveUp += pixels
        val prefs = prefs(context)
        if (prefs.getString(VERSION, null) != BuildConfig.VERSION_NAME) forget(context)
        prefs.edit().putString(VERSION, BuildConfig.VERSION_NAME).putInt(COUNT + pixels, (LaunchHandoff.slowStarts[pixels] ?: 0) + 1).putLong(AT + pixels, now).apply()
    }

    /** The start under way holds the pace, unless it gave up already: it was no slow one, and what comes later in it counts from the beginning. */
    fun held(context: Context, pixels: Int) {
        val before = LaunchHandoff.slowStarts[pixels] ?: 0
        if (before == 0 || pixels in LaunchHandoff.gaveUp) return
        prefs(context).edit().remove(COUNT + pixels).remove(AT + pixels).apply()
        LaunchHandoff.slowStarts[pixels] = 0
    }

    /** The computer is measured again. */
    fun forget(context: Context) = prefs(context).run {
        edit().also { edit -> all.keys.filter { it.startsWith("too_slow_") }.forEach(edit::remove) }.apply()
    }
}

/** The tunnel gives way to the calm scene in this time. */
private const val CALM_MS = 500

/**
 * [tunnel] over the whole scene, drawn by the host's OpenGL; the classic one as an SkSL shader ([HyperspaceTunnel]) where there is none. A
 * computer that cannot hold a tunnel ([TunnelBudget]) fades to the calm scene of reduced motion ([ground], [CalmTunnel]).
 */
@Composable
internal fun LaunchTunnelScene(tunnel: LaunchTunnel, progress: () -> Float, opening: () -> Float, clock: () -> Float, colours: TunnelColours, ground: Brush, modifier: Modifier = Modifier,
                               ink: Color = Color.White, text: () -> TunnelText? = { null }) {
    val context = LocalContext.current
    val window = LocalWindowInfo.current.containerSize
    val pixels = remember { window.width * window.height }
    val calm = remember { CalmTunnel.shown(context, pixels) }
    if (calm) return CalmScene(colours, ground, opening, modifier)
    val classic = LocalClassicTunnel.current
    val host = remember { TunnelHosts.host?.takeUnless { classic || it.classicOnly() } }
    var refused by remember { mutableStateOf(false) }
    if (host == null || refused) return HyperspaceTunnel(progress, opening, clock, colours, modifier, ink, text)
    val picture = remember(tunnel, colours, ink) { TunnelPicture(tunnel, colours, TunnelText.ceiling(ink)) }
    DisposableEffect(picture) { onDispose { host.release(picture) } }
    // Draw-phase state (not Compose state), as in HyperspaceTunnel
    val run = remember { TunnelRun(LaunchHandoff.travel, LaunchHandoff.speedProgress) }
    // Too slow: it goes, 1 to 0. Once the stream opens out of it, the tunnel flies to its end
    var leaving by remember(picture) { mutableStateOf(false) }
    val leave = remember(picture) { Animatable(1f) }
    if (picture.calm) LaunchedEffect(picture) {
        CalmTunnel.gaveUp(context, pixels)
        if (opening() > 0f) return@LaunchedEffect
        LaunchHandoff.calm = true
        leaving = true
        leave.animateTo(0f, tween(CALM_MS))
    }
    if (picture.held) LaunchedEffect(picture) { CalmTunnel.held(context, pixels) }
    // The scene's clock, which stands still between the fewer pictures of a long wait: the canvas is drawn again only when it moves
    val shown = remember(clock, picture) {
        val pace = TunnelPace()
        var last = 0f
        derivedStateOf {
            val now = clock()
            if (pace.due((now.toDouble() * 1e9).toLong(), opening())) last = now else picture.waits = true
            if (opening() > 0f) picture.waits = false
            last
        }
    }
    val gone by remember(picture) { derivedStateOf { leave.value <= 0f } }
    if (leaving) CalmScene(colours, ground, opening, modifier)
    if (!gone) Canvas(modifier.fillMaxSize().graphicsLayer { alpha = leave.value }) {
        val o = opening()
        if (o >= 1f || size.width < 1f || size.height < 1f) return@Canvas
        val frame = run.step(shown.value, progress(), o, text())
        if (!host.draw(drawContext.canvas.nativeCanvas, picture, frame, size.width.roundToInt(), size.height.roundToInt())) {
            drawRect(colours.ground)
            refused = true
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
