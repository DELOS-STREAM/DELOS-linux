// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.nativeKeyLocation
import com.limelight.shell.platform.ShellKeys
import java.awt.event.KeyEvent as AwtKeyEvent

/**
 * The key codes of DELOS for Linux's input, as the shared shell reads them: a keyboard key (AWT) and a pad button (SDL's game
 * controller buttons) as Android's `KeyEvent.KEYCODE_*` ([ShellKeys]), and back the other way the AWT key code Compose for Desktop
 * turns into the Compose key the shell compares with (`Key.ButtonA` for Android's BUTTON_A, `Key.DirectionUp` for DPAD_UP).
 */
object ShellKeyMap {
    /** Android's key code of the AWT key [vk] at [location] (left or right Shift, the keypad's Enter); UNKNOWN for a key without one. */
    fun fromAwt(vk: Int, location: Int = AwtKeyEvent.KEY_LOCATION_STANDARD): Int {
        val right = location == AwtKeyEvent.KEY_LOCATION_RIGHT
        return when (vk) {
            in AwtKeyEvent.VK_A..AwtKeyEvent.VK_Z -> ShellKeys.KEYCODE_A + (vk - AwtKeyEvent.VK_A)
            in AwtKeyEvent.VK_0..AwtKeyEvent.VK_9 -> ShellKeys.KEYCODE_0 + (vk - AwtKeyEvent.VK_0)
            in AwtKeyEvent.VK_NUMPAD0..AwtKeyEvent.VK_NUMPAD9 -> KEYCODE_NUMPAD_0 + (vk - AwtKeyEvent.VK_NUMPAD0)
            in AwtKeyEvent.VK_F1..AwtKeyEvent.VK_F12 -> ShellKeys.KEYCODE_F1 + (vk - AwtKeyEvent.VK_F1)
            AwtKeyEvent.VK_ENTER -> if (location == AwtKeyEvent.KEY_LOCATION_NUMPAD) ShellKeys.KEYCODE_NUMPAD_ENTER else ShellKeys.KEYCODE_ENTER
            AwtKeyEvent.VK_ESCAPE -> ShellKeys.KEYCODE_ESCAPE
            AwtKeyEvent.VK_SPACE -> ShellKeys.KEYCODE_SPACE
            AwtKeyEvent.VK_TAB -> ShellKeys.KEYCODE_TAB
            AwtKeyEvent.VK_BACK_SPACE -> ShellKeys.KEYCODE_DEL
            AwtKeyEvent.VK_DELETE -> ShellKeys.KEYCODE_FORWARD_DEL
            AwtKeyEvent.VK_INSERT -> ShellKeys.KEYCODE_INSERT
            AwtKeyEvent.VK_HOME -> ShellKeys.KEYCODE_MOVE_HOME
            AwtKeyEvent.VK_END -> ShellKeys.KEYCODE_MOVE_END
            AwtKeyEvent.VK_PAGE_UP -> ShellKeys.KEYCODE_PAGE_UP
            AwtKeyEvent.VK_PAGE_DOWN -> ShellKeys.KEYCODE_PAGE_DOWN
            AwtKeyEvent.VK_UP, AwtKeyEvent.VK_KP_UP -> ShellKeys.KEYCODE_DPAD_UP
            AwtKeyEvent.VK_DOWN, AwtKeyEvent.VK_KP_DOWN -> ShellKeys.KEYCODE_DPAD_DOWN
            AwtKeyEvent.VK_LEFT, AwtKeyEvent.VK_KP_LEFT -> ShellKeys.KEYCODE_DPAD_LEFT
            AwtKeyEvent.VK_RIGHT, AwtKeyEvent.VK_KP_RIGHT -> ShellKeys.KEYCODE_DPAD_RIGHT
            AwtKeyEvent.VK_CONTEXT_MENU -> ShellKeys.KEYCODE_MENU
            AwtKeyEvent.VK_OPEN_BRACKET -> ShellKeys.KEYCODE_LEFT_BRACKET
            AwtKeyEvent.VK_CLOSE_BRACKET -> ShellKeys.KEYCODE_RIGHT_BRACKET
            AwtKeyEvent.VK_COMMA -> ShellKeys.KEYCODE_COMMA
            AwtKeyEvent.VK_PERIOD -> ShellKeys.KEYCODE_PERIOD
            AwtKeyEvent.VK_MINUS -> ShellKeys.KEYCODE_MINUS
            AwtKeyEvent.VK_EQUALS -> ShellKeys.KEYCODE_EQUALS
            AwtKeyEvent.VK_SLASH -> ShellKeys.KEYCODE_SLASH
            AwtKeyEvent.VK_BACK_SLASH -> ShellKeys.KEYCODE_BACKSLASH
            AwtKeyEvent.VK_SEMICOLON -> ShellKeys.KEYCODE_SEMICOLON
            AwtKeyEvent.VK_QUOTE -> ShellKeys.KEYCODE_APOSTROPHE
            AwtKeyEvent.VK_BACK_QUOTE -> ShellKeys.KEYCODE_GRAVE
            AwtKeyEvent.VK_SHIFT -> if (right) ShellKeys.KEYCODE_SHIFT_RIGHT else ShellKeys.KEYCODE_SHIFT_LEFT
            AwtKeyEvent.VK_CONTROL -> if (right) ShellKeys.KEYCODE_CTRL_RIGHT else ShellKeys.KEYCODE_CTRL_LEFT
            AwtKeyEvent.VK_ALT -> if (right) ShellKeys.KEYCODE_ALT_RIGHT else ShellKeys.KEYCODE_ALT_LEFT
            AwtKeyEvent.VK_META, AwtKeyEvent.VK_WINDOWS -> if (right) ShellKeys.KEYCODE_META_RIGHT else ShellKeys.KEYCODE_META_LEFT
            AwtKeyEvent.VK_CAPS_LOCK -> ShellKeys.KEYCODE_CAPS_LOCK
            else -> ShellKeys.KEYCODE_UNKNOWN
        }
    }

    /**
     * Android's key code of a key AWT has no code for, by its X key code [xKeyCode] (the kernel's evdev code + 8,
     * [LinuxKeyTranslator.xKeyCode]): the volume keys (XF86AudioRaiseVolume, XF86AudioLowerVolume, XF86AudioMute; the Steam Deck's
     * volume buttons); UNKNOWN for any other.
     */
    fun fromXKeyCode(xKeyCode: Int): Int = when (xKeyCode - LinuxKeyTranslator.X_KEYCODE_OFFSET) {
        EVDEV_MUTE -> ShellKeys.KEYCODE_VOLUME_MUTE
        EVDEV_VOLUME_DOWN -> ShellKeys.KEYCODE_VOLUME_DOWN
        EVDEV_VOLUME_UP -> ShellKeys.KEYCODE_VOLUME_UP
        else -> ShellKeys.KEYCODE_UNKNOWN
    }

    // linux/input-event-codes.h
    private const val EVDEV_MUTE = 113
    private const val EVDEV_VOLUME_DOWN = 114
    private const val EVDEV_VOLUME_UP = 115

    /**
     * Android's key code of SDL game controller button [button] (SDL_GameControllerButton, SDL's standard Xbox layout), as Android
     * reports the same buttons of a pad; UNKNOWN for a button Android has no key for (the paddles, the touchpad).
     */
    fun fromSdlButton(button: Int): Int = when (button) {
        SDL_A -> ShellKeys.KEYCODE_BUTTON_A
        SDL_B -> ShellKeys.KEYCODE_BUTTON_B
        SDL_X -> ShellKeys.KEYCODE_BUTTON_X
        SDL_Y -> ShellKeys.KEYCODE_BUTTON_Y
        SDL_BACK -> ShellKeys.KEYCODE_BUTTON_SELECT
        SDL_GUIDE -> ShellKeys.KEYCODE_BUTTON_MODE
        SDL_START -> ShellKeys.KEYCODE_BUTTON_START
        SDL_LEFTSTICK -> ShellKeys.KEYCODE_BUTTON_THUMBL
        SDL_RIGHTSTICK -> ShellKeys.KEYCODE_BUTTON_THUMBR
        SDL_LEFTSHOULDER -> ShellKeys.KEYCODE_BUTTON_L1
        SDL_RIGHTSHOULDER -> ShellKeys.KEYCODE_BUTTON_R1
        SDL_MISC1 -> KEYCODE_SHARE
        SDL_DPAD_UP -> ShellKeys.KEYCODE_DPAD_UP
        SDL_DPAD_DOWN -> ShellKeys.KEYCODE_DPAD_DOWN
        SDL_DPAD_LEFT -> ShellKeys.KEYCODE_DPAD_LEFT
        SDL_DPAD_RIGHT -> ShellKeys.KEYCODE_DPAD_RIGHT
        else -> ShellKeys.KEYCODE_UNKNOWN
    }

    /** The Compose key the shell compares with for Android's [keyCode] when it has its own (a pad button, the D-pad); else null. */
    fun composeKey(keyCode: Int): Key? = when (keyCode) {
        ShellKeys.KEYCODE_BUTTON_A -> Key.ButtonA
        ShellKeys.KEYCODE_BUTTON_B -> Key.ButtonB
        ShellKeys.KEYCODE_BUTTON_X -> Key.ButtonX
        ShellKeys.KEYCODE_BUTTON_Y -> Key.ButtonY
        ShellKeys.KEYCODE_BUTTON_L1 -> Key.ButtonL1
        ShellKeys.KEYCODE_BUTTON_R1 -> Key.ButtonR1
        ShellKeys.KEYCODE_BUTTON_L2 -> Key.ButtonL2
        ShellKeys.KEYCODE_BUTTON_R2 -> Key.ButtonR2
        ShellKeys.KEYCODE_BUTTON_THUMBL -> Key.ButtonThumbLeft
        ShellKeys.KEYCODE_BUTTON_THUMBR -> Key.ButtonThumbRight
        ShellKeys.KEYCODE_BUTTON_START -> Key.ButtonStart
        ShellKeys.KEYCODE_BUTTON_SELECT -> Key.ButtonSelect
        ShellKeys.KEYCODE_BUTTON_MODE -> Key.ButtonMode
        ShellKeys.KEYCODE_DPAD_UP -> Key.DirectionUp
        ShellKeys.KEYCODE_DPAD_DOWN -> Key.DirectionDown
        ShellKeys.KEYCODE_DPAD_LEFT -> Key.DirectionLeft
        ShellKeys.KEYCODE_DPAD_RIGHT -> Key.DirectionRight
        ShellKeys.KEYCODE_DPAD_CENTER -> Key.DirectionCenter
        ShellKeys.KEYCODE_BACK -> Key.Back
        else -> null
    }

    /** The AWT key code and location that Compose for Desktop reads as [key]. */
    fun awtCode(key: Key): Pair<Int, Int> = key.nativeKeyCode to key.nativeKeyLocation

    /** Android's KEYCODE_NUMPAD_0 (the keypad's digits follow it); the shell has no constant for them. */
    private const val KEYCODE_NUMPAD_0 = 144

    // SDL_GameControllerButton
    const val SDL_A = 0
    const val SDL_B = 1
    const val SDL_X = 2
    const val SDL_Y = 3
    const val SDL_BACK = 4
    const val SDL_GUIDE = 5
    /**
     * A pad's Share, Android's KEYCODE_MEDIA_RECORD. SDL calls a DualSense's Mute (the native bridge does not report it) and the Steam
     * Deck's quick access button (PadInput leaves it to Steam) by the same name.
     */
    const val SDL_MISC1 = 15
    const val KEYCODE_SHARE = 130
    const val SDL_START = 6
    const val SDL_LEFTSTICK = 7
    const val SDL_RIGHTSTICK = 8
    const val SDL_LEFTSHOULDER = 9
    const val SDL_RIGHTSHOULDER = 10
    const val SDL_DPAD_UP = 11
    const val SDL_DPAD_DOWN = 12
    const val SDL_DPAD_LEFT = 13
    const val SDL_DPAD_RIGHT = 14
}
