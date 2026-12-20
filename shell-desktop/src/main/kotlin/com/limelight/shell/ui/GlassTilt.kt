package com.limelight.shell.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import javax.swing.SwingUtilities

/**
 * Where DELOS for Linux reads the device's gravity from (owner, 2026-12-20: on the Steam Deck the glass did not follow the tilt): the
 * platform sets [gravity] at start where a pad with an accelerometer can stand for the device (the Steam Deck's built-in controller).
 */
object DesktopTilt {
    // A state: a source set after the shell first composed still reaches its glass
    var gravity: DesktopGravity? by mutableStateOf(null)
}

/**
 * A gravity reading for the glass light (Android's gravity sensor convention: m/s² along the screen's x to the right and y up, lying flat
 * both 0, upright y +9.8), about 50 a second while started.
 */
interface DesktopGravity {
    /** Starts the readings, each to [reading] on any thread, until [stop]. */
    fun start(reading: (gx: Float, gy: Float) -> Unit)

    fun stop()
}

/**
 * The glass light of a screen tree ([GlassLight]): one that follows the device's tilt where [moves] (not with reduced motion) and the
 * platform has a gravity source ([DesktopTilt]), else [StaticGlassLight], as on an iPad lying flat. The source runs only while some
 * glass is on screen; the light follows it as on Android (`GlassTilt.android.kt`, [GlassTiltFilter]).
 */
@Composable
fun rememberGlassLight(moves: Boolean): GlassLight {
    val source = DesktopTilt.gravity
    val light = remember(moves, source) { if (moves && source != null) DesktopTiltGlassLight(source) else null } ?: return StaticGlassLight
    DisposableEffect(light) { onDispose { light.dispose() } }
    return light
}

private class DesktopTiltGlassLight(private val source: DesktopGravity) : GlassLight() {
    private val filter = GlassTiltFilter()
    private var glass = 0
    private var listening = false
    private var disposed = false

    override val moves: Boolean get() = true

    override fun shown() { glass++; update() }

    override fun hidden() { glass--; update() }

    fun dispose() { disposed = true; update() }

    private fun update() {
        val listen = glass > 0 && !disposed
        if (listen == listening) return
        listening = listen
        if (listen) source.start { gx, gy -> SwingUtilities.invokeLater { feed(gx, gy) } }
        else {
            source.stop()
            filter.reset()
            position.value = glassLightAt(0f)
        }
    }

    private fun feed(gx: Float, gy: Float) {
        if (!listening) return
        filter.feed(gx, gy, 0)?.let { position.value = it }
    }
}
