// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.input.virtual_controller

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke

/**
 * One finger on an element (Android: the element's MotionEvent): [action] one of the ACTION_* constants, ([x], [y]) in the element's
 * own pixels, [eventTime] in milliseconds. An element takes one finger at a time ([VirtualControllerOverlay]), as Android's
 * VirtualControllerElement.onTouchEvent ignores secondary touches.
 */
class OscTouch(val action: Int, val x: Float, val y: Float, val pointerId: Int, val eventTime: Long) {
    companion object {
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val ACTION_MOVE = 2
        const val ACTION_CANCEL = 3
    }
}

/**
 * An on-screen control (Android: binding/input/virtual_controller/VirtualControllerElement.java), drawn and touched in the stream
 * window's Compose overlay instead of being an Android View: its place and size are its FrameLayout margins and size there (pixels of
 * the overlay, [VirtualController.panelWidth] × [VirtualController.panelHeight]), Compose state so the overlay lays it out and draws it
 * again when they change. The layout editor's move, resize and on/off are Android's.
 */
abstract class VirtualControllerElement(protected val virtualController: VirtualController, val elementId: Int) {
    // Android: FrameLayout.LayoutParams leftMargin, topMargin, width, height
    var left by mutableIntStateOf(0)
    var top by mutableIntStateOf(0)
    var width by mutableIntStateOf(0)
    var height by mutableIntStateOf(0)

    /** Android: View.VISIBLE / GONE. */
    var visible by mutableStateOf(true)

    var enabled = true

    private var pressed = false

    /** Android: View.isPressed. */
    val isPressed: Boolean get() = pressed

    private var drawn by mutableIntStateOf(0)

    /** Read while drawing: [invalidate] draws the element again. */
    val drawVersion: Int get() = drawn

    /** Android: View.invalidate. */
    fun invalidate() {
        drawn++
    }

    protected fun setPressed(pressed: Boolean) {
        this.pressed = pressed
    }

    protected var normalColor = 0xF0888888.toInt()
    protected var pressedColor = 0xF07272ED.toInt()
    private val configMoveColor = 0xF0FF0000.toInt()
    private val configResizeColor = 0xF0FF00FF.toInt()
    private val configSelectedColor = 0xF000FF00.toInt()
    private val configDisabledColor = 0xF0AAAAAA.toInt()

    protected var startSizeX = 0
    protected var startSizeY = 0
    private var positionPressedX = 0f
    private var positionPressedY = 0f

    private enum class Mode { Normal, Resize, Move }

    private var currentMode = Mode.Normal

    protected fun moveElement(pressedX: Int, pressedY: Int, x: Int, y: Int) {
        val newX = left + x - pressedX
        val newY = top + y - pressedY
        left = if (newX > 0) newX else 0
        top = if (newY > 0) newY else 0
    }

    protected fun resizeElement(pressedX: Int, pressedY: Int, width: Int, height: Int) {
        val newHeight = height + (startSizeY - pressedY)
        val newWidth = width + (startSizeX - pressedX)
        this.height = if (newHeight > 20) newHeight else 20
        this.width = if (newWidth > 20) newWidth else 20
    }

    protected open fun actionDisableEnableButton() {
        enabled = !enabled
    }

    /** Android: onDraw. */
    fun draw(scope: DrawScope) {
        scope.onElementDraw()
        if (currentMode != Mode.Normal) scope.drawFrame(Color(configSelectedColor))
    }

    protected fun actionEnableMove() {
        currentMode = Mode.Move
    }

    protected fun actionEnableResize() {
        currentMode = Mode.Resize
    }

    protected fun actionCancel() {
        currentMode = Mode.Normal
        invalidate()
    }

    /** The element's opacity (the on-screen controls opacity setting), for OscStyle. */
    protected fun elementOpacity(): Float = (normalColor ushr 24) / 255f

    /** Whether the layout is being edited (moving, resizing, turning buttons on or off). */
    protected fun isConfiguring(): Boolean = virtualController.getControllerMode() != VirtualController.ControllerMode.Active

    /** The frame of an element while the layout is edited, in the editing mode's color. */
    protected fun DrawScope.drawConfigFrame() {
        if (isConfiguring()) drawFrame(Color(getDefaultColor()))
    }

    private fun DrawScope.drawFrame(color: Color) {
        val stroke = getDefaultStrokeWidth().toFloat()
        drawRect(color, Offset(stroke, stroke), Size(size.width - 2 * stroke, size.height - 2 * stroke), style = Stroke(stroke))
    }

    protected fun getDefaultColor(): Int = when (virtualController.getControllerMode()) {
        VirtualController.ControllerMode.MoveButtons -> configMoveColor
        VirtualController.ControllerMode.ResizeButtons -> configResizeColor
        VirtualController.ControllerMode.DisableEnableButtons -> if (enabled) configSelectedColor else configDisabledColor
        else -> normalColor
    }

    /** Android: the screen's height times 0.004; here the overlay's. */
    protected fun getDefaultStrokeWidth(): Int = (virtualController.panelHeight * 0.004f).toInt()

    /** Android: onTouchEvent, the element's first finger only. */
    fun onTouchEvent(event: OscTouch): Boolean {
        if (virtualController.getControllerMode() == VirtualController.ControllerMode.Active) return onElementTouchEvent(event)
        when (event.action) {
            OscTouch.ACTION_DOWN -> {
                positionPressedX = event.x
                positionPressedY = event.y
                startSizeX = width
                startSizeY = height
                when (virtualController.getControllerMode()) {
                    VirtualController.ControllerMode.MoveButtons -> actionEnableMove()
                    VirtualController.ControllerMode.ResizeButtons -> actionEnableResize()
                    VirtualController.ControllerMode.DisableEnableButtons -> actionDisableEnableButton()
                    else -> Unit
                }
            }
            OscTouch.ACTION_MOVE -> when (currentMode) {
                Mode.Move -> moveElement(positionPressedX.toInt(), positionPressedY.toInt(), event.x.toInt(), event.y.toInt())
                Mode.Resize -> resizeElement(positionPressedX.toInt(), positionPressedY.toInt(), event.x.toInt(), event.y.toInt())
                Mode.Normal -> Unit
            }
            OscTouch.ACTION_CANCEL, OscTouch.ACTION_UP -> actionCancel()
        }
        return true
    }

    protected abstract fun DrawScope.onElementDraw()

    abstract fun onElementTouchEvent(event: OscTouch): Boolean

    open fun setOpacity(opacity: Int) {
        val hexOpacity = opacity * 255 / 100
        normalColor = (hexOpacity shl 24) or (normalColor and 0x00FFFFFF)
        pressedColor = (hexOpacity shl 24) or (pressedColor and 0x00FFFFFF)
        invalidate()
    }

    protected fun getPercent(value: Float, percent: Float): Float = value / 100 * percent

    protected fun getCorrectWidth(): Int = if (width > height) height else width

    /** Whether the element is on and where the default layout puts it on the panel it is laid out on (nothing of it to save). */
    fun isDefaultPlacement(): Boolean = enabled && OscDefaultLayout.isDefault(elementId, left, top, width, height,
        virtualController.panelWidth, virtualController.panelHeight)

    /** Where the element is in its frame: {left, top, width, height} in pixels. */
    fun rect(): IntArray = intArrayOf(left, top, width, height)

    /** Puts the element at [rect] ({left, top, width, height} in pixels), on or off. */
    fun place(rect: IntArray, enabled: Boolean) {
        left = rect[0]
        top = rect[1]
        width = rect[2]
        height = rect[3]
        this.enabled = enabled
        visible = enabled
    }

    companion object {
        const val EID_DPAD = 1
        const val EID_LT = 2
        const val EID_RT = 3
        const val EID_LB = 4
        const val EID_RB = 5
        const val EID_A = 6
        const val EID_B = 7
        const val EID_X = 8
        const val EID_Y = 9
        const val EID_BACK = 10
        const val EID_START = 11
        const val EID_LS = 12
        const val EID_RS = 13
        const val EID_LSB = 14
        const val EID_RSB = 15
        const val EID_GDB = 16
        const val EID_TOUCHPAD = 65
    }
}
