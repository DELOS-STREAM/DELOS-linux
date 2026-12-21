// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.input.virtual_controller

import androidx.compose.ui.graphics.drawscope.DrawScope

/** The D-pad (Android: binding/input/virtual_controller/DigitalPad.java): the outer thirds of the pad are its directions. */
class DigitalPad(controller: VirtualController) : VirtualControllerElement(controller, EID_DPAD) {
    fun interface DigitalPadListener {
        fun onDirectionChange(direction: Int)
    }

    private var direction = DIGITAL_PAD_DIRECTION_NO_DIRECTION
    private val listeners = ArrayList<DigitalPadListener>()

    fun addDigitalPadListener(listener: DigitalPadListener) {
        listeners += listener
    }

    override fun DrawScope.onElementDraw() {
        virtualController.style.drawDpad(this, direction and DIGITAL_PAD_DIRECTION_UP > 0, direction and DIGITAL_PAD_DIRECTION_DOWN > 0,
            direction and DIGITAL_PAD_DIRECTION_LEFT > 0, direction and DIGITAL_PAD_DIRECTION_RIGHT > 0, elementOpacity())
        drawConfigFrame()
    }

    private fun newDirectionCallback(direction: Int) {
        listeners.forEach { it.onDirectionChange(direction) }
    }

    override fun onElementTouchEvent(event: OscTouch): Boolean {
        when (event.action) {
            OscTouch.ACTION_DOWN, OscTouch.ACTION_MOVE -> {
                direction = 0
                if (event.x < getPercent(width.toFloat(), 33f)) direction = direction or DIGITAL_PAD_DIRECTION_LEFT
                if (event.x > getPercent(width.toFloat(), 66f)) direction = direction or DIGITAL_PAD_DIRECTION_RIGHT
                if (event.y > getPercent(height.toFloat(), 66f)) direction = direction or DIGITAL_PAD_DIRECTION_DOWN
                if (event.y < getPercent(height.toFloat(), 33f)) direction = direction or DIGITAL_PAD_DIRECTION_UP
                newDirectionCallback(direction)
                invalidate()
            }
            OscTouch.ACTION_CANCEL, OscTouch.ACTION_UP -> {
                direction = 0
                newDirectionCallback(direction)
                invalidate()
            }
        }
        return true
    }

    companion object {
        const val DIGITAL_PAD_DIRECTION_NO_DIRECTION = 0
        const val DIGITAL_PAD_DIRECTION_LEFT = 1
        const val DIGITAL_PAD_DIRECTION_UP = 2
        const val DIGITAL_PAD_DIRECTION_RIGHT = 4
        const val DIGITAL_PAD_DIRECTION_DOWN = 8
    }
}
