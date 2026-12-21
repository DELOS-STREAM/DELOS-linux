// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.input.virtual_controller

import androidx.compose.ui.graphics.drawscope.DrawScope
import com.limelight.nvstream.input.ControllerPacket
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The listener of an analog stick (Android: AnalogStick.AnalogStickListener): movement outside the dead zone (-1 to 1 per axis), a
 * click, a double click within [AnalogStick.TIMEOUT_DOUBLE_CLICK] and the release.
 */
interface AnalogStickListener {
    fun onMovement(x: Float, y: Float)
    fun onClick()
    fun onDoubleClick()
    fun onRevoke()
}

/** Android's AnalogStick.getAngle: the angle of a way from the element's centre, per quadrant. */
internal fun stickAngle(wayX: Float, wayY: Float): Double {
    // prevent divisions by zero for corner cases
    if (wayX == 0f) return if (wayY < 0) PI else 0.0
    if (wayY == 0f) {
        if (wayX > 0) return PI * 3 / 2
        if (wayX < 0) return PI * 1 / 2
    }
    // return correct calculated angle for each quadrant
    return if (wayX > 0) {
        if (wayY < 0) 3 * PI / 2 + atan((-wayY / wayX).toDouble()) else PI + atan((wayX / wayY).toDouble())
    } else {
        if (wayY > 0) PI / 2 + atan((wayY / -wayX).toDouble()) else 0 + atan((-wayX / -wayY).toDouble())
    }
}

/** The listener of the left or right stick ([left]): its axes into the input context, a double click is L3 or R3 while held. */
internal fun stickListener(controller: VirtualController, left: Boolean) = object : AnalogStickListener {
    private val clickFlag = if (left) ControllerPacket.LS_CLK_FLAG else ControllerPacket.RS_CLK_FLAG

    override fun onMovement(x: Float, y: Float) {
        val inputContext = controller.getControllerInputContext()
        if (left) {
            inputContext.leftStickX = (x * 0x7FFE).toInt().toShort().toInt()
            inputContext.leftStickY = (y * 0x7FFE).toInt().toShort().toInt()
        } else {
            inputContext.rightStickX = (x * 0x7FFE).toInt().toShort().toInt()
            inputContext.rightStickY = (y * 0x7FFE).toInt().toShort().toInt()
        }
        controller.sendControllerInputContext(10, 0x11)
    }

    override fun onClick() = Unit

    override fun onDoubleClick() {
        controller.getControllerInputContext().inputMap = controller.getControllerInputContext().inputMap or clickFlag
        controller.sendControllerInputContext()
    }

    override fun onRevoke() {
        controller.getControllerInputContext().inputMap = controller.getControllerInputContext().inputMap and clickFlag.inv()
        controller.sendControllerInputContext()
    }
}

/**
 * An analog stick on screen (Android: binding/input/virtual_controller/AnalogStick.java and its Left/RightAnalogStick): 2-axis input
 * from the finger's way from the centre, a dead zone lifted after [TIMEOUT_DEADZONE] or once left, and a double click for L3 / R3.
 */
class AnalogStick(controller: VirtualController, elementId: Int) : VirtualControllerElement(controller, elementId) {
    private enum class StickState { NO_MOVEMENT, MOVED_IN_DEAD_ZONE, MOVED_ACTIVE }
    private enum class ClickState { SINGLE, DOUBLE }

    // Android: onSizeChanged's radii, from the element's size
    private val radiusComplete get() = getPercent(getCorrectWidth() / 2f, 100f) - 2 * getDefaultStrokeWidth()
    private val radiusDeadZone get() = getPercent(getCorrectWidth() / 2f, 30f)
    private val radiusAnalogStick get() = getPercent(getCorrectWidth() / 2f, 20f)

    private var movementRadius = 0.0
    private var movementAngle = 0.0
    private var positionStickX = 0f
    private var positionStickY = 0f
    private var stickState = StickState.NO_MOVEMENT
    private var clickState = ClickState.SINGLE
    private val listeners = ArrayList<AnalogStickListener>()
    private var timeLastClick = 0L

    fun addAnalogStickListener(listener: AnalogStickListener) {
        listeners += listener
    }

    private fun notifyOnMovement(x: Float, y: Float) = listeners.forEach { it.onMovement(x, y) }
    private fun notifyOnClick() = listeners.forEach { it.onClick() }
    private fun notifyOnDoubleClick() = listeners.forEach { it.onDoubleClick() }
    private fun notifyOnRevoke() = listeners.forEach { it.onRevoke() }

    override fun DrawScope.onElementDraw() {
        // The knob follows the finger, the ring lights up on a click
        val moved = stickState != StickState.NO_MOVEMENT
        virtualController.style.drawStick(this, width / 2f, height / 2f, radiusComplete, radiusDeadZone,
            if (moved) positionStickX else width / 2f, if (moved) positionStickY else height / 2f, radiusAnalogStick,
            moved, isPressed && clickState != ClickState.SINGLE, elementOpacity())
        drawConfigFrame()
    }

    private fun updatePosition(eventTime: Long) {
        // get 100% way
        val complete = radiusComplete - radiusAnalogStick
        // calculate relative way
        val correlatedY = (sin(PI / 2 - movementAngle) * movementRadius).toFloat()
        val correlatedX = (cos(PI / 2 - movementAngle) * movementRadius).toFloat()
        positionStickX = width / 2f - correlatedX
        positionStickY = height / 2f - correlatedY
        // Stay active even if we're back in the deadzone because we know the user is actively giving analog stick input and we don't
        // want to snap back into the deadzone. We also release the deadzone if the user keeps the stick pressed for a bit to allow
        // them to make precise movements.
        stickState = if (stickState == StickState.MOVED_ACTIVE || eventTime - timeLastClick > TIMEOUT_DEADZONE ||
            movementRadius > radiusDeadZone) StickState.MOVED_ACTIVE else StickState.MOVED_IN_DEAD_ZONE
        // trigger move event if state active
        if (stickState == StickState.MOVED_ACTIVE) notifyOnMovement(-correlatedX / complete, correlatedY / complete)
    }

    override fun onElementTouchEvent(event: OscTouch): Boolean {
        val lastClickState = clickState
        // get absolute way for each axis
        val relativeX = -(width / 2f - event.x)
        val relativeY = -(height / 2f - event.y)
        movementRadius = sqrt((relativeX * relativeX + relativeY * relativeY).toDouble())
        movementAngle = stickAngle(relativeX, relativeY)
        // Android passes a touch outside the outer circle on to the views under it; the overlay's element takes it and ignores it
        if (movementRadius > radiusComplete && !isPressed) return false
        // chop radius if out of outer circle or near the edge
        if (movementRadius > radiusComplete - radiusAnalogStick) movementRadius = (radiusComplete - radiusAnalogStick).toDouble()
        when (event.action) {
            OscTouch.ACTION_DOWN -> {
                // set to dead zoned, will be corrected in update position if necessary
                stickState = StickState.MOVED_IN_DEAD_ZONE
                if (lastClickState == ClickState.SINGLE && event.eventTime - timeLastClick <= TIMEOUT_DOUBLE_CLICK) {
                    clickState = ClickState.DOUBLE
                    notifyOnDoubleClick()
                } else {
                    clickState = ClickState.SINGLE
                    notifyOnClick()
                }
                timeLastClick = event.eventTime
                setPressed(true)
            }
            OscTouch.ACTION_CANCEL, OscTouch.ACTION_UP -> setPressed(false)
        }
        if (isPressed) {
            // when is pressed calculate new positions (will trigger movement if necessary)
            updatePosition(event.eventTime)
        } else {
            stickState = StickState.NO_MOVEMENT
            notifyOnRevoke()
            // not longer pressed reset analog stick
            notifyOnMovement(0f, 0f)
        }
        invalidate()
        return true
    }

    companion object {
        /** time frame for a double click */
        const val TIMEOUT_DOUBLE_CLICK = 350L

        /** touch down time until the deadzone is lifted to allow precise movements with the analog sticks */
        const val TIMEOUT_DEADZONE = 150L

        /** Android: LeftAnalogStick. */
        fun left(controller: VirtualController) = AnalogStick(controller, EID_LS).apply { addAnalogStickListener(stickListener(controller, true)) }

        /** Android: RightAnalogStick. */
        fun right(controller: VirtualController) = AnalogStick(controller, EID_RS).apply { addAnalogStickListener(stickListener(controller, false)) }
    }
}
