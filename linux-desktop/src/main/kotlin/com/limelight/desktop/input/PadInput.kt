// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.shell.platform.InputDevice
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.MotionEvent
import com.limelight.shell.platform.ShellKeys
import kotlin.math.abs

/**
 * SDL's game controllers as Android shows them to an app: each controller an [InputDevice] (gamepad and joystick), each button a key
 * event with Android's key code, the left stick as D-pad keys (Android's synthetic joystick keys), the triggers as L2 and R2, and a held
 * key repeating with Android's key-repeat timing. The window host feeds [handle] what SDL reported and [tick] on every poll.
 */
class PadInput {
    sealed interface Output {
        data class Key(val event: KeyEvent) : Output
        /** A stick moved: for the input kind (ControllerGlyphs.motion), not for navigation. */
        data class Motion(val event: MotionEvent) : Output
        data class Added(val device: InputDevice) : Output
        data class Removed(val id: Int) : Output
        /** One of the Steam Deck's back buttons ([index] 0..3: SDL's PADDLE1..4, L4 R4 L5 R5) of its built-in controller. */
        data class Paddle(val deviceId: Int, val index: Int, val down: Boolean) : Output
    }

    private class Held(val deviceId: Int, val keyCode: Int, val source: Int, val downTime: Long) {
        var repeatCount = 0
        var nextRepeat = downTime + KEY_REPEAT_TIMEOUT_MS
    }

    private class Pad(val id: Int, val steamDeck: Boolean) {
        var stickX = 0
        var stickY = 0
        var stickKeyX = ShellKeys.KEYCODE_UNKNOWN
        var stickKeyY = ShellKeys.KEYCODE_UNKNOWN
        var leftTrigger = false
        var rightTrigger = false
    }

    private val pads = HashMap<Int, Pad>()
    private var held: Held? = null

    /** What [event] means to the shell, at [now] (milliseconds, the clock of the events' times). */
    fun handle(event: PadEvent, now: Long): List<Output> {
        val id = deviceId(event.instance)
        return when (event) {
            is PadEvent.Added -> {
                pads[event.instance] = Pad(id, isSteamDeck(event.vendor, event.product))
                listOf(Output.Added(device(id, event)))
            }
            is PadEvent.Removed -> {
                pads.remove(event.instance)
                val out = ArrayList<Output>()
                held?.takeIf { it.deviceId == id }?.let { out += Output.Key(key(it, KeyEvent.ACTION_UP, now, KeyEvent.FLAG_CANCELED)); held = null }
                out += Output.Removed(id)
                out
            }
            is PadEvent.Button -> {
                val paddle = event.button - SDL_PADDLE1
                if (paddle in 0..3) {
                    return if (pads[event.instance]?.steamDeck == true) listOf(Output.Paddle(id, paddle, event.down)) else emptyList()
                }
                // The Steam Deck's Steam button is Steam's (its menu and chords such as Steam + X; owner, 2026-12-21: Steam + X opened the
                // PC's Game Bar): neither the shell nor the PC gets it, L4 is the Deck's Guide (PadMenuButtons.DECK_BACK_BUTTONS)
                if (event.button == ShellKeyMap.SDL_GUIDE && pads[event.instance]?.steamDeck == true) return emptyList()
                // Its "..." button opens Steam's quick access menu
                if (event.button == ShellKeyMap.SDL_MISC1 && pads[event.instance]?.steamDeck == true) return emptyList()
                val keyCode = ShellKeyMap.fromSdlButton(event.button)
                if (keyCode == ShellKeys.KEYCODE_UNKNOWN) emptyList()
                else listOfNotNull(press(id, keyCode, if (isDpad(keyCode)) DPAD_SOURCE else BUTTON_SOURCE, event.down, now))
            }
            is PadEvent.Stick -> stick(pads[event.instance] ?: return emptyList(), event, now)
            is PadEvent.Triggers -> triggers(pads[event.instance] ?: return emptyList(), event, now)
            // The joystick's own changes are for the diagnostic log only; the controller's mapping of them arrives as buttons
            is PadEvent.Joystick -> emptyList()
            // The trackpads' pointer is the window's mouse (TrackpadPointer), no pad key
            is PadEvent.Pointer, is PadEvent.Wheel, is PadEvent.MouseButton, is PadEvent.WheelFinger -> emptyList()
        }
    }

    /** The repeats of a held key that are due at [now]. */
    fun tick(now: Long): List<Output> {
        val key = held ?: return emptyList()
        if (now < key.nextRepeat) return emptyList()
        key.repeatCount++
        key.nextRepeat = now + KEY_REPEAT_DELAY_MS
        return listOf(Output.Key(key(key, KeyEvent.ACTION_DOWN, now)))
    }

    private fun press(deviceId: Int, keyCode: Int, source: Int, down: Boolean, now: Long): Output? {
        if (down) {
            val key = Held(deviceId, keyCode, source, now)
            held = key
            return Output.Key(key(key, KeyEvent.ACTION_DOWN, now))
        }
        val key = held?.takeIf { it.deviceId == deviceId && it.keyCode == keyCode }
        if (key != null) held = null
        return Output.Key(KeyEvent(key?.downTime ?: now, now, KeyEvent.ACTION_UP, keyCode, 0, deviceId = deviceId, source = source))
    }

    private fun key(key: Held, action: Int, now: Long, flags: Int = 0) =
        KeyEvent(key.downTime, now, action, key.keyCode, if (action == KeyEvent.ACTION_DOWN) key.repeatCount else 0,
            deviceId = key.deviceId, flags = flags, source = key.source)

    /** Android turns a pushed stick into D-pad keys: past half its travel on an axis is that direction, back inside it is a release. */
    private fun stick(pad: Pad, event: PadEvent.Stick, now: Long): List<Output> {
        val out = ArrayList<Output>()
        if (abs(event.x - pad.stickX) > STICK_MOTION_STEP || abs(event.y - pad.stickY) > STICK_MOTION_STEP) {
            pad.stickX = event.x
            pad.stickY = event.y
            out += Output.Motion(MotionEvent(MotionEvent.ACTION_MOVE, InputDevice.SOURCE_JOYSTICK, pad.id,
                axes = mapOf(MotionEvent.AXIS_X to event.x / AXIS_MAX, MotionEvent.AXIS_Y to event.y / AXIS_MAX), eventTime = now))
        }
        val keyX = when {
            event.x <= -STICK_HALF -> ShellKeys.KEYCODE_DPAD_LEFT
            event.x >= STICK_HALF -> ShellKeys.KEYCODE_DPAD_RIGHT
            else -> ShellKeys.KEYCODE_UNKNOWN
        }
        val keyY = when {
            event.y <= -STICK_HALF -> ShellKeys.KEYCODE_DPAD_UP
            event.y >= STICK_HALF -> ShellKeys.KEYCODE_DPAD_DOWN
            else -> ShellKeys.KEYCODE_UNKNOWN
        }
        if (keyX != pad.stickKeyX) {
            if (pad.stickKeyX != ShellKeys.KEYCODE_UNKNOWN) press(pad.id, pad.stickKeyX, InputDevice.SOURCE_JOYSTICK, false, now)?.let(out::add)
            if (keyX != ShellKeys.KEYCODE_UNKNOWN) press(pad.id, keyX, InputDevice.SOURCE_JOYSTICK, true, now)?.let(out::add)
            pad.stickKeyX = keyX
        }
        if (keyY != pad.stickKeyY) {
            if (pad.stickKeyY != ShellKeys.KEYCODE_UNKNOWN) press(pad.id, pad.stickKeyY, InputDevice.SOURCE_JOYSTICK, false, now)?.let(out::add)
            if (keyY != ShellKeys.KEYCODE_UNKNOWN) press(pad.id, keyY, InputDevice.SOURCE_JOYSTICK, true, now)?.let(out::add)
            pad.stickKeyY = keyY
        }
        return out
    }

    /** A trigger pulled past half its travel is BUTTON_L2 or BUTTON_R2 held, as Android reports most pads' triggers. */
    private fun triggers(pad: Pad, event: PadEvent.Triggers, now: Long): List<Output> {
        val out = ArrayList<Output>(2)
        val left = event.left >= STICK_HALF
        val right = event.right >= STICK_HALF
        if (left != pad.leftTrigger) { pad.leftTrigger = left; press(pad.id, ShellKeys.KEYCODE_BUTTON_L2, BUTTON_SOURCE, left, now)?.let(out::add) }
        if (right != pad.rightTrigger) { pad.rightTrigger = right; press(pad.id, ShellKeys.KEYCODE_BUTTON_R2, BUTTON_SOURCE, right, now)?.let(out::add) }
        return out
    }

    private fun isDpad(keyCode: Int) = keyCode in ShellKeys.KEYCODE_DPAD_UP..ShellKeys.KEYCODE_DPAD_RIGHT

    private fun device(id: Int, added: PadEvent.Added) = InputDevice(
        id = id, name = added.name, sources = InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK or InputDevice.SOURCE_DPAD,
        vendorId = added.vendor, productId = added.product, keyboardType = InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC,
        axes = PAD_AXES.associateWith { InputDevice.SOURCE_JOYSTICK }, keys = PAD_KEYS,
    )

    companion object {
        /** Android's key repeat (ViewConfiguration's default key repeat timeout and delay), for buttons and the stick alike. */
        const val KEY_REPEAT_TIMEOUT_MS = 400L
        const val KEY_REPEAT_DELAY_MS = 50L

        /** Pad device ids start here, clear of the keyboard's and the mouse's. */
        const val PAD_ID_BASE = 1000

        fun deviceId(instance: Int) = PAD_ID_BASE + instance

        /** SDL2's SDL_CONTROLLER_BUTTON_PADDLE1; PADDLE2..4 follow it. */
        const val SDL_PADDLE1 = 16
        private const val STEAM_DECK_VENDOR = 0x28de
        private const val STEAM_DECK_PRODUCT = 0x1205

        /** The Steam Deck's built-in controller (Valve 28de:1205), whose back buttons open the stream menu. */
        fun isSteamDeck(vendor: Int, product: Int) = vendor == STEAM_DECK_VENDOR && product == STEAM_DECK_PRODUCT

        private const val AXIS_MAX = 32767f
        private const val STICK_HALF = 16384
        /** A stick change smaller than this (about 1 % of its travel) is noise, not a move worth telling the input kind. */
        private const val STICK_MOTION_STEP = 328
        private const val BUTTON_SOURCE = InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_KEYBOARD
        private const val DPAD_SOURCE = InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_DPAD

        private val PAD_AXES = listOf(
            MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER,
        )
        private val PAD_KEYS = setOf(
            ShellKeys.KEYCODE_BUTTON_A, ShellKeys.KEYCODE_BUTTON_B, ShellKeys.KEYCODE_BUTTON_X, ShellKeys.KEYCODE_BUTTON_Y,
            ShellKeys.KEYCODE_BUTTON_L1, ShellKeys.KEYCODE_BUTTON_R1, ShellKeys.KEYCODE_BUTTON_L2, ShellKeys.KEYCODE_BUTTON_R2,
            ShellKeys.KEYCODE_BUTTON_THUMBL, ShellKeys.KEYCODE_BUTTON_THUMBR, ShellKeys.KEYCODE_BUTTON_START, ShellKeys.KEYCODE_BUTTON_SELECT,
            ShellKeys.KEYCODE_BUTTON_MODE, ShellKeys.KEYCODE_DPAD_UP, ShellKeys.KEYCODE_DPAD_DOWN, ShellKeys.KEYCODE_DPAD_LEFT,
            ShellKeys.KEYCODE_DPAD_RIGHT,
        )
    }
}
