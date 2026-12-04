package com.limelight.shell.ui

import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.InputDevice
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.MotionEvent
import kotlin.math.abs
import kotlin.math.max

/** Which kind of input an Android event is: pure functions of the event's numbers, so the rules are tested without devices. */
object InputKinds {
    private fun has(source: Int, wanted: Int) = source and wanted == wanted

    /** The event comes from a pad's buttons or its stick (Android turns a stick into d-pad keys with the joystick source). */
    fun fromPad(source: Int): Boolean = has(source, InputDevice.SOURCE_GAMEPAD) || has(source, InputDevice.SOURCE_JOYSTICK)

    /** Keys that the system or the hardware sends on its own, or that change the device, not the interface: never an input kind. */
    fun systemKey(keyCode: Int): Boolean = when (keyCode) {
        ShellKeys.KEYCODE_VOLUME_UP, ShellKeys.KEYCODE_VOLUME_DOWN, ShellKeys.KEYCODE_VOLUME_MUTE, ShellKeys.KEYCODE_POWER,
        ShellKeys.KEYCODE_SLEEP, ShellKeys.KEYCODE_WAKEUP, ShellKeys.KEYCODE_CAMERA, ShellKeys.KEYCODE_FOCUS,
        ShellKeys.KEYCODE_BRIGHTNESS_UP, ShellKeys.KEYCODE_BRIGHTNESS_DOWN, ShellKeys.KEYCODE_HEADSETHOOK, ShellKeys.KEYCODE_UNKNOWN,
        -> true
        else -> false
    }

    /**
     * The kind of a key event, or null when it is none. A press (not a release or a repeat's release) from a pad is the controller; from a
     * physical keyboard with letters ([keyboard]) it is the keyboard. Keys of other devices (the handheld's own Back and volume keys, a TV
     * remote, the navigation bar and the on-screen keyboard, which a touch already counted) are none.
     */
    fun key(action: Int, keyCode: Int, source: Int, keyboard: Boolean): InputKind? = when {
        action != KeyEvent.ACTION_DOWN || systemKey(keyCode) -> null
        fromPad(source) -> InputKind.CONTROLLER
        keyboard -> InputKind.KEYBOARD
        else -> null
    }

    /** A physical keyboard with letters: not virtual (the on-screen keyboard, injected keys), not a pad. */
    fun isKeyboard(device: InputDevice?): Boolean =
        device != null && !device.isVirtual && device.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC && !fromPad(device.sources)

    /**
     * A TV remote: a physical device with D-pad or keyboard keys that is neither a pad nor a keyboard with letters. A virtual
     * device (injected keys, the on-screen keyboard, a remote-control app) is not one: its keys pass through as they are.
     */
    fun isTvRemote(device: InputDevice?): Boolean =
        device != null && !device.isVirtual && (has(device.sources, InputDevice.SOURCE_DPAD) || has(device.sources, InputDevice.SOURCE_KEYBOARD)) &&
            !isPad(device) && device.keyboardType != InputDevice.KEYBOARD_TYPE_ALPHABETIC

    /**
     * A pad: gamepad buttons, or a joystick with a stick or a hat. Bluetooth TV remotes often report the joystick source for a
     * consumer-control axis alone (the TCL RC833 remote: only GENERIC_1); that is not a pad, so the remote map applies to them.
     */
    private fun isPad(device: InputDevice): Boolean =
        has(device.sources, InputDevice.SOURCE_GAMEPAD) || (has(device.sources, InputDevice.SOURCE_JOYSTICK) &&
            listOf(MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y)
                .any { device.getMotionRange(it, InputDevice.SOURCE_JOYSTICK) != null })

    private fun mouseLike(source: Int): Boolean =
        has(source, InputDevice.SOURCE_MOUSE) || has(source, InputDevice.SOURCE_MOUSE_RELATIVE) || has(source, InputDevice.SOURCE_TOUCHPAD)

    /** The kind of a touch event: a finger or a pen going down is touch, a mouse button going down is the pointer; anything else is none. */
    fun touch(actionMasked: Int, toolType: Int, source: Int): InputKind? {
        if (actionMasked != MotionEvent.ACTION_DOWN && actionMasked != MotionEvent.ACTION_POINTER_DOWN) return null
        return when (toolType) {
            MotionEvent.TOOL_TYPE_MOUSE -> InputKind.POINTER
            MotionEvent.TOOL_TYPE_FINGER, MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_ERASER -> InputKind.TOUCH
            else -> when {
                has(source, InputDevice.SOURCE_TOUCHSCREEN) -> InputKind.TOUCH
                mouseLike(source) -> InputKind.POINTER
                else -> null
            }
        }
    }

    /**
     * The kind of a generic motion event of a mouse or a trackpad (also captured, in the stream): it moves, scrolls or clicks. A pen's
     * hover is not the pointer; the cursor entering or leaving the window is the system's.
     */
    fun pointer(actionMasked: Int, toolType: Int, source: Int): InputKind? {
        if (!mouseLike(source) || toolType == MotionEvent.TOOL_TYPE_STYLUS || toolType == MotionEvent.TOOL_TYPE_ERASER) return null
        return when (actionMasked) {
            MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_SCROLL, MotionEvent.ACTION_BUTTON_PRESS,
            MotionEvent.ACTION_DOWN,
            -> InputKind.POINTER
            else -> null
        }
    }

    /** The push of a pad's left stick or hat: the largest of the four axes, 0..1. */
    fun stickMagnitude(x: Float, y: Float, hatX: Float, hatY: Float): Float = max(max(abs(x), abs(y)), max(abs(hatX), abs(hatY)))
}
