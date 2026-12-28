package com.limelight.shell.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.nativeCanvas
import com.limelight.shell.platform.Context
import org.jetbrains.skia.Canvas as SkiaCanvas
import kotlin.math.roundToInt

/** One start's tunnel as the host's OpenGL draws it; [resources] is the host's. */
internal class TunnelPicture(val tunnel: LaunchTunnel, val colours: TunnelColours) {
    var resources: Any? = null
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
    TunnelHosts.host?.prepare(LaunchTunnels.next(context))
}

/** Android gives up its context when the shell leaves the screen; here the tunnels live in the window's own. */
internal fun restLaunchTunnel() = Unit

/** [tunnel] over the whole scene, drawn by the host's OpenGL; the classic one as an SkSL shader ([HyperspaceTunnel]) where there is none. */
@Suppress("UNUSED_PARAMETER")
@Composable
internal fun LaunchTunnelScene(tunnel: LaunchTunnel, progress: () -> Float, opening: () -> Float, clock: () -> Float, colours: TunnelColours, ground: Brush, modifier: Modifier = Modifier) {
    val classic = LocalClassicTunnel.current
    val host = remember { TunnelHosts.host?.takeUnless { classic || it.classicOnly() } }
    var refused by remember { mutableStateOf(false) }
    if (host == null || refused) return HyperspaceTunnel(progress, opening, clock, colours, modifier)
    val picture = remember(tunnel, colours) { TunnelPicture(tunnel, colours) }
    DisposableEffect(picture) { onDispose { host.release(picture) } }
    // Draw-phase state (not Compose state), as in HyperspaceTunnel
    val run = remember { TunnelRun(LaunchHandoff.travel, LaunchHandoff.speedProgress) }
    Canvas(modifier.fillMaxSize()) {
        val o = opening()
        if (o >= 1f || size.width < 1f || size.height < 1f) return@Canvas
        val frame = run.step(clock(), progress(), o)
        if (!host.draw(drawContext.canvas.nativeCanvas, picture, frame, size.width.roundToInt(), size.height.roundToInt())) {
            drawRect(colours.ground)
            refused = true
        }
    }
}
