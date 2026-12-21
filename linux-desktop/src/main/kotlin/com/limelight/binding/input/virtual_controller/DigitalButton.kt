// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.input.virtual_controller

import androidx.compose.ui.graphics.drawscope.DrawScope

/**
 * A digital button on screen (Android: binding/input/virtual_controller/DigitalButton.java): click, long click (3 s) and release,
 * and a finger sliding off it onto another button of the same [layer] presses that one instead.
 */
open class DigitalButton(controller: VirtualController, elementId: Int, private val layer: Int) :
    VirtualControllerElement(controller, elementId) {

    interface DigitalButtonListener {
        fun onClick()
        fun onLongClick()
        fun onRelease()
    }

    private val listeners = ArrayList<DigitalButtonListener>()
    private var text = ""
    private val timerLongClickTimeout = 3000L
    private val longClickRunnable = Runnable { onLongClickCallback() }
    private var movingButton: DigitalButton? = null

    private fun inRange(x: Float, y: Float): Boolean = left < x && left + width > x && top < y && top + height > y

    fun checkMovement(x: Float, y: Float, movingButton: DigitalButton): Boolean {
        // check if the movement happened in the same layer
        if (movingButton.layer != layer) return false
        val wasPressed = isPressed
        if ((this.movingButton == null || movingButton == this.movingButton) && inRange(x, y)) {
            // set button pressed state depending on moving button pressed state
            if (isPressed != movingButton.isPressed) setPressed(movingButton.isPressed)
        } else if (movingButton == this.movingButton) {
            setPressed(false)
        }
        if (wasPressed != isPressed) {
            if (isPressed) {
                this.movingButton = movingButton
                onClickCallback()
            } else {
                this.movingButton = null
                onReleaseCallback()
            }
            invalidate()
            return true
        }
        return false
    }

    private fun checkMovementForAllButtons(x: Float, y: Float) {
        for (element in virtualController.getElements()) {
            if (element !== this && element is DigitalButton) element.checkMovement(x, y, this)
        }
    }

    fun addDigitalButtonListener(listener: DigitalButtonListener) {
        listeners += listener
    }

    fun setText(text: String) {
        this.text = text
        invalidate()
    }

    override fun DrawScope.onElementDraw() {
        virtualController.style.drawButton(this, text, isPressed, elementOpacity())
        drawConfigFrame()
    }

    private fun onClickCallback() {
        listeners.forEach { it.onClick() }
        virtualController.getHandler().removeCallbacks(longClickRunnable)
        virtualController.getHandler().postDelayed(longClickRunnable, timerLongClickTimeout)
    }

    private fun onLongClickCallback() {
        listeners.forEach { it.onLongClick() }
    }

    private fun onReleaseCallback() {
        listeners.forEach { it.onRelease() }
        // We may be called for a release without a prior click
        virtualController.getHandler().removeCallbacks(longClickRunnable)
    }

    override fun onElementTouchEvent(event: OscTouch): Boolean {
        val x = left + event.x
        val y = top + event.y
        when (event.action) {
            OscTouch.ACTION_DOWN -> {
                movingButton = null
                setPressed(true)
                onClickCallback()
                invalidate()
            }
            OscTouch.ACTION_MOVE -> checkMovementForAllButtons(x, y)
            OscTouch.ACTION_CANCEL, OscTouch.ACTION_UP -> {
                setPressed(false)
                onReleaseCallback()
                checkMovementForAllButtons(x, y)
                invalidate()
            }
        }
        return true
    }
}

/** The left trigger (Android: LeftTrigger.java): fully pressed while held. */
class LeftTrigger(controller: VirtualController, layer: Int) : DigitalButton(controller, EID_LT, layer) {
    init {
        addDigitalButtonListener(object : DigitalButtonListener {
            override fun onClick() {
                controller.getControllerInputContext().leftTrigger = 0xFF
                controller.sendControllerInputContext()
            }

            override fun onLongClick() = Unit

            override fun onRelease() {
                controller.getControllerInputContext().leftTrigger = 0x00
                controller.sendControllerInputContext()
            }
        })
    }
}

/** The right trigger (Android: RightTrigger.java): fully pressed while held. */
class RightTrigger(controller: VirtualController, layer: Int) : DigitalButton(controller, EID_RT, layer) {
    init {
        addDigitalButtonListener(object : DigitalButtonListener {
            override fun onClick() {
                controller.getControllerInputContext().rightTrigger = 0xFF
                controller.sendControllerInputContext()
            }

            override fun onLongClick() = Unit

            override fun onRelease() {
                controller.getControllerInputContext().rightTrigger = 0x00
                controller.sendControllerInputContext()
            }
        })
    }
}
