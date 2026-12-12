// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import com.limelight.shell.platform.SystemClock
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.InputKind
import com.limelight.shell.ui.WheelFinger
import kotlinx.coroutines.delay

/**
 * DELOS's own pointer from the Steam Deck's trackpads in gamescope's Game Mode ([SdlController.setShellPointer]): the trackpads'
 * movement, wheel and buttons of one poll ([PadEvent.Pointer], [PadEvent.Wheel], [PadEvent.MouseButton]) as mouse events for the
 * window's Compose scene, in its pixels. The pointer starts in the middle of the scene and stays inside it; the moves between two
 * other events become one. Window thread.
 */
internal class TrackpadPointer {
    /** A mouse event for the scene: where the pointer is, the buttons held after it, the [button] it presses or releases. */
    data class SceneEvent(
        val kind: Kind,
        val x: Float,
        val y: Float,
        val primary: Boolean,
        val secondary: Boolean,
        val button: Button? = null,
        val scrollX: Float = 0f,
        val scrollY: Float = 0f,
        val finger: Int = 0,
    )

    /** [FINGER]: no mouse event, the wheel's finger ([PadEvent.WheelFinger] state in [SceneEvent.finger]) for [tellWheelFinger]. */
    enum class Kind { MOVE, PRESS, RELEASE, SCROLL, FINGER }

    enum class Button { PRIMARY, SECONDARY }

    private var x = Float.NaN
    private var y = Float.NaN
    private var primary = false
    private var secondary = false

    /** The scene events of [batch] (one poll's trackpad events, in order) for a scene of [width] x [height] pixels. */
    fun events(batch: List<PadEvent>, width: Float, height: Float): List<SceneEvent> {
        if (x.isNaN()) {
            x = width / 2
            y = height / 2
        }
        val out = ArrayList<SceneEvent>(2)
        var dx = 0
        var dy = 0
        fun flushMove() {
            if (dx == 0 && dy == 0) return
            x = (x + dx).coerceIn(0f, maxOf(width - 1, 0f))
            y = (y + dy).coerceIn(0f, maxOf(height - 1, 0f))
            dx = 0
            dy = 0
            out += SceneEvent(Kind.MOVE, x, y, primary, secondary)
        }
        for (event in batch) when (event) {
            is PadEvent.Pointer -> {
                dx += event.dx
                dy += event.dy
            }
            is PadEvent.Wheel -> {
                flushMove()
                // Compose's wheel: one notch is 1, down and right are positive
                out += SceneEvent(Kind.SCROLL, x, y, primary, secondary, scrollX = event.right / NOTCH, scrollY = -event.up / NOTCH)
            }
            is PadEvent.WheelFinger -> {
                flushMove()
                out += SceneEvent(Kind.FINGER, x, y, primary, secondary, finger = event.state)
            }
            is PadEvent.MouseButton -> {
                flushMove()
                val button = if (event.button == PadEvent.MouseButton.RIGHT) Button.SECONDARY else Button.PRIMARY
                val held = if (button == Button.PRIMARY) primary else secondary
                if (held == event.down) continue
                if (button == Button.PRIMARY) primary = event.down else secondary = event.down
                out += SceneEvent(if (event.down) Kind.PRESS else Kind.RELEASE, x, y, primary, secondary, button)
            }
            else -> Unit
        }
        flushMove()
        return out
    }

    companion object {
        /** The native wheel's units: 120ths of a notch. */
        private const val NOTCH = 120f

        /** The shell's [WheelFinger] hears the wheel trackpad's finger [state] ([PadEvent.WheelFinger]), in order with the wheel's scrolls. */
        fun tellWheelFinger(state: Int) {
            when (state) {
                PadEvent.WheelFinger.DOWN -> WheelFinger.down()
                PadEvent.WheelFinger.UP_SPINNING -> WheelFinger.up(spins = true)
                PadEvent.WheelFinger.UP -> WheelFinger.up(spins = false)
                PadEvent.WheelFinger.STOPPED -> WheelFinger.stopped()
            }
        }
    }
}

/**
 * The trackpads' pointer drawn over DELOS's window ([TrackpadPointer]): gamescope draws no pointer for the window. It shows where the
 * pointer is from the trackpads' first input while the mouse is the input kind, and hides [HIDE_MS] after their last input or as soon
 * as another kind of input (the D-pad, a stick, a touch) takes over.
 */
object TrackpadCursor {
    const val HIDE_MS = 3_000L

    private val position = mutableStateOf<Offset?>(null)
    @Volatile private var lastInput = 0L

    /** The pointer is at ([x], [y]) in the scene's pixels: it shows there. Window thread. */
    fun show(x: Float, y: Float) {
        lastInput = SystemClock.uptimeMillis()
        position.value = Offset(x, y)
    }

    fun hide() {
        position.value = null
    }

    /** The pointer over the whole window; draws nothing while it is hidden. Only its drawing follows a move. */
    @Composable
    fun Overlay() {
        val visible by remember { derivedStateOf { position.value != null } }
        val kind = ControllerGlyphs.kind
        LaunchedEffect(kind) { if (kind != InputKind.POINTER) hide() }
        if (!visible || kind != InputKind.POINTER) return
        LaunchedEffect(Unit) {
            while (true) {
                val wait = lastInput + HIDE_MS - SystemClock.uptimeMillis()
                if (wait <= 0) break
                delay(wait)
            }
            hide()
        }
        val scale = LocalDensity.current.density
        val arrow = remember(scale) { arrow(scale) }
        val outline = remember(scale) { Stroke(width = scale * OUTLINE_DP) }
        Spacer(Modifier.fillMaxSize().drawBehind {
            val at = position.value ?: return@drawBehind
            translate(at.x, at.y) {
                drawPath(arrow, Color.White)
                drawPath(arrow, Color.Black, style = outline)
            }
        })
    }

    private const val OUTLINE_DP = 1.2f

    /** The usual arrow pointer, its tip at the origin, in dp times [scale]. */
    private fun arrow(scale: Float) = Path().apply {
        val points = listOf(0f to 0f, 0f to 17f, 4.5f to 13f, 7.5f to 19.5f, 10.5f to 18.2f, 7.6f to 11.8f, 13f to 11.8f)
        moveTo(points[0].first * scale, points[0].second * scale)
        for ((px, py) in points.drop(1)) lineTo(px * scale, py * scale)
        close()
    }
}
