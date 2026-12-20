// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.input.virtual_controller

import androidx.compose.ui.graphics.drawscope.DrawScope
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.shell.platform.SystemClock
import com.limelight.shell.ui.Symbols
import kotlin.math.hypot

/**
 * A PlayStation stream's on-screen touchpad (Android: binding/input/virtual_controller/OscTouchpad.java): every finger on it is a
 * finger on the DualSense's touchpad (its place over the element), and a short tap that hardly moved also clicks the pad.
 */
class OscTouchpad(controller: VirtualController) : VirtualControllerElement(controller, EID_TOUCHPAD) {
    private var downAt = 0L
    private var downX = 0f
    private var downY = 0f
    private var moved = false

    private val releaseClick = Runnable {
        val input = virtualController.getControllerInputContext()
        input.inputMap = input.inputMap and ControllerPacket.TOUCHPAD_FLAG.inv()
        virtualController.sendControllerInputContext()
    }

    override fun DrawScope.onElementDraw() {
        virtualController.style.drawButton(this, Symbols.PAD_DUALSENSE_TOUCHPAD, isPressed, elementOpacity(), square = true)
        drawConfigFrame()
    }

    private fun x(event: OscTouch) = (event.x / maxOf(1, width)).coerceIn(0f, 1f)

    private fun y(event: OscTouch) = (event.y / maxOf(1, height)).coerceIn(0f, 1f)

    /** One finger (the controls take no second pointer). */
    override fun onElementTouchEvent(event: OscTouch): Boolean {
        val id = event.pointerId
        when (event.action) {
            OscTouch.ACTION_DOWN -> {
                downAt = SystemClock.uptimeMillis()
                downX = x(event)
                downY = y(event)
                moved = false
                setPressed(true)
                invalidate()
                virtualController.sendTouchpad(MoonBridge.LI_TOUCH_EVENT_DOWN.toInt(), id, downX, downY)
            }
            OscTouch.ACTION_MOVE -> {
                if (hypot(x(event) - downX, (y(event) - downY) * height / maxOf(1f, width.toFloat())) > TAP_SLOP) moved = true
                virtualController.sendTouchpad(MoonBridge.LI_TOUCH_EVENT_MOVE.toInt(), id, x(event), y(event))
            }
            OscTouch.ACTION_UP -> {
                virtualController.sendTouchpad(MoonBridge.LI_TOUCH_EVENT_UP.toInt(), id, x(event), y(event))
                setPressed(false)
                invalidate()
                if (!moved && SystemClock.uptimeMillis() - downAt <= TAP_MS) click()
            }
            OscTouch.ACTION_CANCEL -> {
                virtualController.sendTouchpad(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL.toInt(), 0, 0f, 0f)
                setPressed(false)
                invalidate()
            }
        }
        return true
    }

    private fun click() {
        val input = virtualController.getControllerInputContext()
        input.inputMap = input.inputMap or ControllerPacket.TOUCHPAD_FLAG
        virtualController.sendControllerInputContext()
        virtualController.getHandler().removeCallbacks(releaseClick)
        virtualController.getHandler().postDelayed(releaseClick, CLICK_MS)
    }

    private companion object {
        /** A tap: let go within this long, and moved less than [TAP_SLOP] of the pad's width. */
        const val TAP_MS = 250L
        const val TAP_SLOP = .04f

        /** How long a tap's click is held. */
        const val CLICK_MS = 80L
    }
}
