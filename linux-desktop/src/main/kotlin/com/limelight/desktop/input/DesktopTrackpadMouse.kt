// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import androidx.compose.ui.awt.ComposeWindow
import com.limelight.diag.DiagLog
import java.awt.MouseInfo
import java.awt.Robot
import java.awt.event.InputEvent

/**
 * The Steam Deck's trackpads as the desktop's mouse while DELOS has the focus in Desktop Mode, when Steam started DELOS with Steam
 * Input off for it (docs/LINUX_CONTROLS.md): Steam then applies DELOS's own layout, which makes no mouse of them, so the pointer did
 * not move until another app had the focus (owner, 2026-12-16). Steam's desktop layout drives the pointer whenever another app has
 * the focus, so LinuxInput turns this on only while one of DELOS's windows has it. The movement, presses and wheel come from the
 * same filter as DELOS's own pointer in Game Mode ([SdlController.setShellPointer]): the right trackpad moves the system pointer and
 * its press clicks, through X's test extension ([Robot]), so the pointer leaves the window as a mouse does; the left trackpad's wheel
 * scrolls DELOS's scene as in Game Mode (in fractions of a notch, with its glide) where the pointer is over the window, and other
 * windows a notch at a time. Window thread.
 */
internal class DesktopTrackpadMouse private constructor(private val robot: Robot, private val window: ComposeWindow) {
    private val scene = ComposeTouch.of(window)
    private val steps = Steps()
    private var primary = false
    private var secondary = false

    /** One poll's trackpad events, in order. True when the wheel scrolled DELOS's scene (the input kind hears it then). */
    fun handle(batch: List<PadEvent>): Boolean {
        val scale = window.graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
        var scrolled = false
        var dx = 0
        var dy = 0
        fun flushMove() {
            if (dx == 0 && dy == 0) return
            val (moveX, moveY) = steps.move(dx, dy, scale)
            dx = 0
            dy = 0
            if (moveX == 0 && moveY == 0) return
            val at = MouseInfo.getPointerInfo()?.location ?: return
            robot.mouseMove(at.x + moveX, at.y + moveY)
        }
        for (event in batch) when (event) {
            is PadEvent.Pointer -> {
                dx += event.dx
                dy += event.dy
            }
            is PadEvent.Wheel -> {
                flushMove()
                if (wheel(event, scale)) scrolled = true
            }
            is PadEvent.MouseButton -> {
                flushMove()
                button(event)
            }
            else -> Unit
        }
        flushMove()
        return scrolled
    }

    /** Lets go of the buttons it holds (DELOS closes). */
    fun release() {
        if (primary) robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
        if (secondary) robot.mouseRelease(InputEvent.BUTTON3_DOWN_MASK)
        primary = false
        secondary = false
    }

    /** True when [event] scrolled DELOS's scene; over another window it turns that window's wheel. */
    private fun wheel(event: PadEvent.Wheel, scale: Double): Boolean {
        val at = MouseInfo.getPointerInfo()?.location
        val position = if (at != null && window.mousePosition != null) scene?.position(at.x * scale, at.y * scale) else null
        if (position != null) {
            val sent = runCatching {
                // Compose's wheel: one notch is 1, down and right are positive
                scene!!.sendMouse(TrackpadPointer.SceneEvent(TrackpadPointer.Kind.SCROLL, position.x, position.y, primary, secondary,
                    scrollX = event.right / Steps.NOTCH_UNITS.toFloat(), scrollY = -event.up / Steps.NOTCH_UNITS.toFloat()),
                    System.currentTimeMillis())
            }.onFailure { DiagLog.w("Input", "Compose refused the trackpad's wheel: ${it.message}") } // l10n-ignore
            if (sent.isSuccess) return true
        }
        val notches = steps.notches(-event.up)
        if (notches != 0) robot.mouseWheel(notches)
        return false
    }

    private fun button(event: PadEvent.MouseButton) {
        val right = event.button == PadEvent.MouseButton.RIGHT
        if ((if (right) secondary else primary) == event.down) return
        if (right) secondary = event.down else primary = event.down
        val mask = if (right) InputEvent.BUTTON3_DOWN_MASK else InputEvent.BUTTON1_DOWN_MASK
        if (event.down) robot.mousePress(mask) else robot.mouseRelease(mask)
    }

    /** What the trackpads' moves and wheel come to on the desktop: whole pointer pixels and wheel notches, the rest kept for the next. */
    internal class Steps {
        private var restX = 0.0
        private var restY = 0.0
        private var restWheel = 0

        /** The pointer's move in whole AWT pixels for [dx], [dy] screen pixels, [scale] screen pixels to an AWT pixel. */
        fun move(dx: Int, dy: Int, scale: Double): Pair<Int, Int> {
            restX += dx / scale
            restY += dy / scale
            val moveX = restX.toInt()
            val moveY = restY.toInt()
            restX -= moveX
            restY -= moveY
            return moveX to moveY
        }

        /** Whole wheel notches for [down] 120ths of a notch, down positive as [Robot.mouseWheel] turns. */
        fun notches(down: Int): Int {
            restWheel += down
            val notches = restWheel / NOTCH_UNITS
            restWheel -= notches * NOTCH_UNITS
            return notches
        }

        companion object {
            /** The native wheel's units: 120ths of a notch. */
            const val NOTCH_UNITS = 120
        }
    }

    companion object {
        /** The desktop's mouse from the trackpads for [window]; null where X's test extension is missing. */
        fun start(window: ComposeWindow): DesktopTrackpadMouse? = runCatching { DesktopTrackpadMouse(Robot(), window) }
            .onSuccess { DiagLog.i("Input", "Started by Steam on a desktop: the trackpads are the mouse while DELOS has the focus") } // l10n-ignore
            .onFailure { DiagLog.w("Input", "The trackpads cannot drive the desktop's pointer: ${it.message}") } // l10n-ignore
            .getOrNull()
    }
}
