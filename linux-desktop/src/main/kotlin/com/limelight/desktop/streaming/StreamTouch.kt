// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.binding.input.touch.AbsoluteTouchContext
import com.limelight.binding.input.touch.RelativeTouchContext
import com.limelight.binding.input.touch.TouchArea
import com.limelight.binding.input.touch.TouchContext
import com.limelight.binding.input.touch.TouchTimer
import com.limelight.binding.input.touch.TrackpadContext
import com.limelight.nvstream.input.MouseInput
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration

/**
 * The touch screen over the stream, as Android's StreamPointerHandler takes a finger (handleFingerEvent, handleTouchInput,
 * handleMultiTouchGesture) in the touchscreen mode MouseModeController installs ([applyMouseMode]): multi-touch sends the fingers
 * to the PC as touches, the mouse modes make a finger the mouse (a long press is a right click, a second finger scrolls), the
 * trackpad modes move the mouse by the finger's motion, and 3, 4 and 5 fingers tapped together open the keyboard, the Full keyboard
 * and the stream menu. The touch contexts are Android's own. Positions are pixels of the stream picture ([area]); one per stream,
 * on the window's event thread.
 */
internal class StreamTouch(
    private val prefs: PreferenceConfiguration,
    private val mouse: MouseInput,
    /** MoonBridge.sendTouchEvent: a finger for the PC, at its share of the picture; LI_ERR_UNSUPPORTED where the PC takes none. */
    private val sendTouch: (type: Byte, pointerId: Int, x: Float, y: Float, pressure: Float) -> Int,
    private val newTimer: () -> TouchTimer,
    private val gestures: Gestures,
) {
    /** What the multi-finger taps open (Android: StreamPointerHandler.Host). */
    interface Gestures {
        /** 3-finger tap: the keyboard. */
        fun toggleKeyboard()

        /** 4-finger tap: the Full keyboard. */
        fun toggleFullKeyboard()

        /** 5-finger tap: the stream menu. */
        fun showGameMenu()
    }

    enum class Action { DOWN, POINTER_DOWN, MOVE, POINTER_UP, UP, CANCEL }

    /** A finger of a touch event: its [id], where it is on the picture and its [pressure]. */
    class Finger(val id: Int, val x: Float, val y: Float, val pressure: Float = 1f)

    /** A finger as the window lists it in a pointer event: whether it is down now and was down before ([wasPressed]). */
    class Contact(val id: Int, val x: Float, val y: Float, val pressed: Boolean, val wasPressed: Boolean, val pressure: Float = 1f)

    /** A touch event as [onTouch] takes it. */
    class Event(val action: Action, val fingers: List<Finger>, val index: Int)

    /** The picture the touches land on, in pixels; the stream sets it as the window and the video change. */
    val area = PictureArea()

    class PictureArea : TouchArea {
        var widthPx = 0
        var heightPx = 0
        override fun getWidth() = widthPx
        override fun getHeight() = heightPx
    }

    // Only 2 touches are supported
    private val contexts = arrayOfNulls<TouchContext>(2)
    private var threeFingerDownTime = 0L
    private var fourFingerDownTime = 0L
    private var fiveFingerDownTime = 0L
    /** The PC was sent fingers it still holds (multi-touch): a cancel lets go of them. */
    private var hostTouches = false

    /** The touchscreen mode (mouse_mode_list) now. */
    var mouseMode = DEFAULT_MOUSE_MODE
        private set

    /** MouseModeController.applyMouseMode: the mode's flags and the touch contexts it installs. */
    fun applyMouseMode(mode: Int) {
        mouseMode = mode
        when (mode) {
            0 -> { prefs.enableMultiTouchScreen = true; prefs.touchscreenTrackpad = false }
            1, 5 -> { prefs.enableMultiTouchScreen = false; prefs.touchscreenTrackpad = false }
            2, 3 -> { prefs.enableMultiTouchScreen = false; prefs.touchscreenTrackpad = true }
        }
        for (i in contexts.indices) {
            contexts[i]?.cancelTouch()
            contexts[i] = when {
                mode == 4 -> null
                !prefs.touchscreenTrackpad -> AbsoluteTouchContext(mouse, i, area, mode == 5, newTimer())
                mode == 3 -> RelativeTouchContext(mouse, i, REFERENCE_HORIZ_RES, REFERENCE_VERT_RES, area, prefs, newTimer())
                else -> TrackpadContext(mouse, i, newTimer())
            }
        }
    }

    /**
     * A touch event (Android's MotionEvent of the touch screen): [action] of the finger at [actionIndex] of [fingers], every finger
     * on the screen (a lifting one still listed), at [eventTime] ms.
     */
    fun onTouch(action: Action, fingers: List<Finger>, actionIndex: Int, eventTime: Long) {
        if (area.widthPx <= 0 || area.heightPx <= 0 || fingers.isEmpty()) return
        // If touch is disabled, nothing reaches the PC
        if (contexts[0] == null) return
        if (prefs.enableMultiTouchGestures || !prefs.enableMultiTouchScreen) {
            val pointerCount = fingers.size
            if (pointerCount > 2 && (action == Action.POINTER_DOWN || action == Action.POINTER_UP || action == Action.UP) &&
                handleMultiTouchGesture(action, pointerCount, eventTime)) {
                return
            }
        }
        if (prefs.enableMultiTouchScreen && !prefs.touchscreenTrackpad && trySendTouchEvent(action, fingers, actionIndex)) {
            // The PC takes touches and direct touch is on: the fingers go to it as they are
            return
        }
        handleTouchInput(action, fingers, actionIndex, eventTime)
    }

    /** Every finger is gone without lifting (the stream lost the window or the menu took over): what the PC holds is let go. */
    fun cancel() {
        if (hostTouches) sendTouch(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, 0, 0f, 0f, 0f)
        hostTouches = false
        for (context in contexts) {
            context?.cancelTouch()
            context?.setPointerCount(0)
        }
    }

    private fun trySendTouchEvent(action: Action, fingers: List<Finger>, actionIndex: Int): Boolean {
        val type = when (action) {
            Action.DOWN, Action.POINTER_DOWN -> MoonBridge.LI_TOUCH_EVENT_DOWN
            Action.POINTER_UP, Action.UP -> MoonBridge.LI_TOUCH_EVENT_UP
            Action.MOVE -> MoonBridge.LI_TOUCH_EVENT_MOVE
            Action.CANCEL -> MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL
        }
        val sent = when (action) {
            // Move events may impact all active pointers
            Action.MOVE -> fingers.all { send(type, it, action) }
            // Cancel impacts all active pointers
            Action.CANCEL -> sendTouch(type, 0, 0f, 0f, 0f) != MoonBridge.LI_ERR_UNSUPPORTED
            // Up and down are specific to the action index
            else -> send(type, fingers[actionIndex], action)
        }
        // The PC holds fingers until the last one lifts or a cancel
        if (sent) hostTouches = action != Action.CANCEL && action != Action.UP
        return sent
    }

    private fun send(type: Byte, finger: Finger, action: Action): Boolean {
        val (sensitiveX, sensitiveY) = sensitive(action, finger)
        val x = sensitiveX.coerceIn(0f, area.widthPx.toFloat()) / area.widthPx
        val y = sensitiveY.coerceIn(0f, area.heightPx.toFloat()) / area.heightPx
        return sendTouch(type, finger.id, x, y, finger.pressure) != MoonBridge.LI_ERR_UNSUPPORTED
    }

    /** A finger's motion under the touch sensitivity (StreamPointerHandler's SensitivityBean): where it was and where it was sent. */
    private class Sensitivity {
        var lastAbsoluteX = -1f
        var lastAbsoluteY = -1f
        var lastX = 0f
        var lastY = 0f
    }

    private val sensitivity = HashMap<Int, Sensitivity>()

    /**
     * StreamPointerHandler.getStreamViewRelativeSensitivityXY: with the touch sensitivity on and not 100 %, a finger's motion reaches
     * the PC scaled by touchSensitivityX and Y, on the right half of the picture only unless it is global (Android measures the half on
     * the screen; the picture is centred in the window here). A finger that goes down starts afresh; one that leaves the half forgets
     * its offset, so it does not jump when it comes back.
     */
    private fun sensitive(action: Action, finger: Finger): Pair<Float, Float> {
        if (!prefs.enableTouchSensitivity || prefs.touchSensitivityX == 100 && prefs.touchSensitivityY == 100) return finger.x to finger.y
        if (action == Action.DOWN || action == Action.POINTER_DOWN) sensitivity.remove(finger.id)
        if (!prefs.touchSensitivityGlobal && finger.x < area.widthPx / 2f) {
            sensitivity.remove(finger.id)
            return finger.x to finger.y
        }
        var x = finger.x
        var y = finger.y
        if (action == Action.MOVE) {
            val last = sensitivity.getOrPut(finger.id) { Sensitivity() }
            if (last.lastAbsoluteX != -1f) {
                x = last.lastX + (finger.x - last.lastAbsoluteX) * 0.01f * prefs.touchSensitivityX
                y = last.lastY + (finger.y - last.lastAbsoluteY) * 0.01f * prefs.touchSensitivityY
            }
            if (prefs.touchSensitivityRotationAuto) {
                if (x >= area.widthPx) x = area.widthPx / 2f
                if (y >= area.heightPx) y = area.heightPx / 2f
            }
            last.lastAbsoluteX = finger.x
            last.lastAbsoluteY = finger.y
            last.lastX = x
            last.lastY = y
        }
        if (action == Action.UP || action == Action.POINTER_UP) sensitivity.remove(finger.id)
        return x to y
    }

    private fun handleTouchInput(action: Action, fingers: List<Finger>, actionIndex: Int, eventTime: Long) {
        val context = contexts.getOrNull(actionIndex) ?: return
        val pointerCount = fingers.size
        if (action == Action.MOVE) {
            // A move has no action index: every context with a finger moves
            for (each in contexts) {
                if (each != null && each.actionIndex < pointerCount) {
                    val finger = fingers[each.actionIndex]
                    each.touchMoveEvent(finger.x.toInt(), finger.y.toInt(), eventTime)
                }
            }
            return
        }
        val finger = fingers[actionIndex]
        val eventX = finger.x.toInt()
        val eventY = finger.y.toInt()
        when (action) {
            Action.DOWN, Action.POINTER_DOWN -> {
                for (each in contexts) each?.setPointerCount(pointerCount)
                context.touchDownEvent(eventX, eventY, eventTime, true)
            }
            Action.POINTER_UP, Action.UP -> {
                if (prefs.touchscreenTrackpad && pointerCount == 1) {
                    // All fingers up
                    when {
                        eventTime - threeFingerDownTime < THREE_FINGER_TAP_THRESHOLD -> { gestures.toggleKeyboard(); return }
                        eventTime - fourFingerDownTime < FOUR_FINGER_TAP_THRESHOLD -> { gestures.toggleFullKeyboard(); return }
                        eventTime - fiveFingerDownTime < FIVE_FINGER_TAP_THRESHOLD -> { gestures.showGameMenu(); return }
                    }
                }
                context.touchUpEvent(eventX, eventY, eventTime)
                for (each in contexts) each?.setPointerCount(pointerCount - 1)
                if (actionIndex == 0 && pointerCount > 1 && !context.isCancelled) {
                    // The original secondary touch now becomes primary
                    context.touchDownEvent(fingers[1].x.toInt(), fingers[1].y.toInt(), eventTime, false)
                }
            }
            Action.CANCEL -> for (each in contexts) {
                each?.cancelTouch()
                each?.setPointerCount(0)
            }
            Action.MOVE -> Unit
        }
    }

    private fun handleMultiTouchGesture(action: Action, pointerCount: Int, eventTime: Long): Boolean {
        if (action == Action.POINTER_DOWN) {
            when (pointerCount) {
                3 -> threeFingerDownTime = eventTime
                4 -> {
                    threeFingerDownTime = 0
                    fourFingerDownTime = eventTime
                }
                5 -> {
                    threeFingerDownTime = 0
                    fourFingerDownTime = 0
                    fiveFingerDownTime = eventTime
                }
            }
            return false
        }
        when {
            pointerCount >= 5 && fiveFingerDownTime > 0 && eventTime - fiveFingerDownTime < FIVE_FINGER_TAP_THRESHOLD -> {
                gestures.showGameMenu()
                fiveFingerDownTime = 0
            }
            pointerCount == 4 && fourFingerDownTime > 0 && eventTime - fourFingerDownTime < FOUR_FINGER_TAP_THRESHOLD -> {
                gestures.toggleFullKeyboard()
                fourFingerDownTime = 0
            }
            pointerCount == 3 && threeFingerDownTime > 0 && eventTime - threeFingerDownTime < THREE_FINGER_TAP_THRESHOLD -> {
                gestures.toggleKeyboard()
                threeFingerDownTime = 0
            }
            else -> {
                threeFingerDownTime = 0
                fourFingerDownTime = 0
                fiveFingerDownTime = 0
                cancel()
                return false
            }
        }
        cancel()
        return true
    }

    companion object {
        /** Multi-touch, the default of the mouse_mode_list preference. */
        const val DEFAULT_MOUSE_MODE = 0
        private const val LAST_MOUSE_MODE = 5
        private const val REFERENCE_HORIZ_RES = 1280
        private const val REFERENCE_VERT_RES = 720
        // StreamPointerHandler's tap thresholds
        private const val THREE_FINGER_TAP_THRESHOLD = 300
        private const val FOUR_FINGER_TAP_THRESHOLD = 300
        private const val FIVE_FINGER_TAP_THRESHOLD = 300

        fun isKnownMode(mode: Int) = mode in 0..LAST_MOUSE_MODE

        /** MouseModeController.savedMouseMode: the mode a saved mouse_mode_list value stands for; anything else is the default. */
        fun savedMouseMode(saved: String?): Int = saved?.toIntOrNull()?.takeIf(::isKnownMode) ?: DEFAULT_MOUSE_MODE

        /**
         * Android's MotionEvent of a pointer event listing [contacts] (the window lists every finger on it, a lifting one once more as
         * no longer down), positions made relative to the picture's top left ([left], [top]): the finger that went down or up is the
         * action's, whichever of them it is; null when no finger is down or lifting. The fingers keep the window's order, as Android's
         * pointer indexes do.
         */
        fun event(contacts: List<Contact>, left: Float, top: Float): Event? {
            fun finger(contact: Contact) = Finger(contact.id, contact.x - left, contact.y - top, contact.pressure)
            val changed = contacts.firstOrNull { it.pressed != it.wasPressed }
            if (changed == null) {
                val down = contacts.filter { it.pressed }
                return if (down.isEmpty()) null else Event(Action.MOVE, down.map(::finger), 0)
            }
            val listed = contacts.filter { it.pressed || it === changed }
            val action = when {
                changed.pressed -> if (listed.size == 1) Action.DOWN else Action.POINTER_DOWN
                else -> if (listed.size == 1) Action.UP else Action.POINTER_UP
            }
            return Event(action, listed.map(::finger), listed.indexOf(changed))
        }
    }
}
