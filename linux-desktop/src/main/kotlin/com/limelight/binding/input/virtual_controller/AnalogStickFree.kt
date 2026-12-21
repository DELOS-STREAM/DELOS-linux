// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.input.virtual_controller

import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The free analog stick (Android: binding/input/virtual_controller/AnalogStickFree.java and its Left/RightAnalogStickFree, "New analog
 * stick" in the settings): the stick appears where the finger lands in its area and moves from there, drawn at least as opaque as
 * its own opacity setting ([freeOpacity], seekbar_osc_free_analog_stick_opacity).
 */
class AnalogStickFree(controller: VirtualController, elementId: Int, private val stickSide: String, private val freeOpacity: Int) :
    VirtualControllerElement(controller, elementId) {
    private enum class StickState { NO_MOVEMENT, MOVED_IN_DEAD_ZONE, MOVED_ACTIVE }
    private enum class ClickState { SINGLE, DOUBLE }

    private val radiusComplete get() = getPercent(getCorrectWidth() / 2f, 100f) - 2 * getDefaultStrokeWidth()
    private val radiusDeadZone get() = getPercent(getCorrectWidth() / 2f, 30f)
    private val radiusAnalogStick get() = getPercent(getCorrectWidth() / 2f, 20f)

    private var fingerOnScreen = false
    private var movementRadius = 0.0
    private var movementAngle = 0.0
    private var positionStickX = 0f
    private var positionStickY = 0f
    private var stickState = StickState.NO_MOVEMENT
    private var clickState = ClickState.SINGLE
    private val listeners = ArrayList<AnalogStickListener>()
    private var timeLastClick = 0L
    private var touchId = 0
    private var touchStartX = 0f
    private var touchStartY = 0f

    // Android: bgCircleColor's alpha (setBgOpacity)
    private var bgCircleAlpha = 0x2B

    fun addAnalogStickListener(listener: AnalogStickListener) {
        listeners += listener
    }

    private fun notifyOnMovement(x: Float, y: Float) = listeners.forEach { it.onMovement(x, y) }
    private fun notifyOnClick() = listeners.forEach { it.onClick() }
    private fun notifyOnDoubleClick() = listeners.forEach { it.onDoubleClick() }
    private fun notifyOnRevoke() = listeners.forEach { it.onRevoke() }

    override fun DrawScope.onElementDraw() {
        if (isConfiguring()) virtualController.style.drawArea(this, getDefaultColor(), stickSide)
        // Where the finger landed
        if (fingerOnScreen && stickState != StickState.NO_MOVEMENT) {
            virtualController.style.drawStick(this, touchStartX, touchStartY, radiusComplete, radiusDeadZone, positionStickX, positionStickY,
                radiusAnalogStick, true, false, max(elementOpacity(), bgCircleAlpha / 255f))
        }
    }

    override fun setOpacity(opacity: Int) {
        super.setOpacity(opacity)
        bgCircleAlpha = freeOpacity * 255 / 100
        invalidate()
    }

    private fun updatePosition(eventTime: Long) {
        val complete = radiusComplete - radiusAnalogStick
        val correlatedY = (sin(PI / 2 - movementAngle) * movementRadius).toFloat()
        val correlatedX = (cos(PI / 2 - movementAngle) * movementRadius).toFloat()
        positionStickX = touchStartX - correlatedX
        positionStickY = touchStartY - correlatedY
        // Stay active even if we're back in the deadzone because we know the user is actively giving analog stick input and we don't
        // want to snap back into the deadzone. We also release the deadzone if the user keeps the stick pressed for a bit to allow
        // them to make precise movements.
        stickState = if (stickState == StickState.MOVED_ACTIVE || eventTime - timeLastClick > AnalogStick.TIMEOUT_DEADZONE ||
            movementRadius > radiusDeadZone) StickState.MOVED_ACTIVE else StickState.MOVED_IN_DEAD_ZONE
        if (stickState == StickState.MOVED_ACTIVE) notifyOnMovement(-correlatedX / complete, correlatedY / complete)
    }

    override fun onElementTouchEvent(event: OscTouch): Boolean {
        val lastClickState = clickState
        // get absolute way for each axis
        val relativeX = -(touchStartX - event.x)
        val relativeY = -(touchStartY - event.y)
        movementRadius = sqrt((relativeX * relativeX + relativeY * relativeY).toDouble())
        movementAngle = stickAngle(relativeX, relativeY)
        // chop radius if out of outer circle or near the edge
        if (movementRadius > radiusComplete - radiusAnalogStick) movementRadius = (radiusComplete - radiusAnalogStick).toDouble()
        when (event.action) {
            OscTouch.ACTION_DOWN -> {
                if (!fingerOnScreen) {
                    touchId = event.pointerId
                    touchStartX = event.x
                    touchStartY = event.y
                    fingerOnScreen = true
                }
                if (touchId == event.pointerId) {
                    // set to dead zoned, will be corrected in update position if necessary
                    stickState = StickState.MOVED_IN_DEAD_ZONE
                    val now = System.currentTimeMillis()
                    if (lastClickState == ClickState.SINGLE && timeLastClick + AnalogStick.TIMEOUT_DOUBLE_CLICK > now) {
                        clickState = ClickState.DOUBLE
                        notifyOnDoubleClick()
                    } else {
                        clickState = ClickState.SINGLE
                        notifyOnClick()
                    }
                    timeLastClick = now
                    setPressed(true)
                    updatePosition(event.eventTime)
                }
            }
            OscTouch.ACTION_MOVE -> if (touchId == event.pointerId) updatePosition(event.eventTime)
            OscTouch.ACTION_UP, OscTouch.ACTION_CANCEL -> if (touchId == event.pointerId) {
                setPressed(false)
                fingerOnScreen = false
            }
        }
        if (isPressed) {
            updatePosition(event.eventTime)
        } else {
            stickState = StickState.NO_MOVEMENT
            notifyOnRevoke()
            notifyOnMovement(0f, 0f)
        }
        invalidate()
        return true
    }

    companion object {
        /** Android: LeftAnalogStickFree. */
        fun left(controller: VirtualController, freeOpacity: Int) =
            AnalogStickFree(controller, EID_LS, "L", freeOpacity).apply { addAnalogStickListener(stickListener(controller, true)) }

        /** Android: RightAnalogStickFree. */
        fun right(controller: VirtualController, freeOpacity: Int) =
            AnalogStickFree(controller, EID_RS, "R", freeOpacity).apply { addAnalogStickListener(stickListener(controller, false)) }
    }
}
