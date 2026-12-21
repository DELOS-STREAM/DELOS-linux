// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.shell.platform.ShellKeys
import java.awt.event.InputEvent
import java.awt.event.KeyEvent as AwtKeyEvent

/**
 * The keys of the HDR stream window (an SDL window, NativeHdrPresentation) as AWT reports the DELOS window's keys, so they take the
 * same way through the stream's input ([LinuxInput], StreamInput: the menu, the client's combos, the PC). Letters follow the layout
 * (SDL's key code, as AWT's key code on X11 follows the keysym); every other key its place on the keyboard (SDL's scancode, USB HID
 * usage), so a game reads the number row and the keypad as on Windows whatever the layout.
 */
object SdlKeys {
    /** AWT's key [code] at [location]; [keyCode]: Android's key code of a key AWT has no code for (the volume keys), else null. */
    data class AwtKey(val code: Int, val location: Int = AwtKeyEvent.KEY_LOCATION_STANDARD, val keyCode: Int? = null)

    /** AWT's key of SDL's [scancode] and [keycode]; null for a key DELOS has no use for. */
    fun toAwt(scancode: Int, keycode: Int): AwtKey? {
        if (keycode in 'a'.code..'z'.code) return AwtKey(AwtKeyEvent.VK_A + (keycode - 'a'.code))
        val numpad = AwtKeyEvent.KEY_LOCATION_NUMPAD
        val left = AwtKeyEvent.KEY_LOCATION_LEFT
        val right = AwtKeyEvent.KEY_LOCATION_RIGHT
        return when (scancode) {
            in 4..29 -> AwtKey(AwtKeyEvent.VK_A + (scancode - 4))
            in 30..38 -> AwtKey(AwtKeyEvent.VK_1 + (scancode - 30))
            39 -> AwtKey(AwtKeyEvent.VK_0)
            40 -> AwtKey(AwtKeyEvent.VK_ENTER)
            41 -> AwtKey(AwtKeyEvent.VK_ESCAPE)
            42 -> AwtKey(AwtKeyEvent.VK_BACK_SPACE)
            43 -> AwtKey(AwtKeyEvent.VK_TAB)
            44 -> AwtKey(AwtKeyEvent.VK_SPACE)
            45 -> AwtKey(AwtKeyEvent.VK_MINUS)
            46 -> AwtKey(AwtKeyEvent.VK_EQUALS)
            47 -> AwtKey(AwtKeyEvent.VK_OPEN_BRACKET)
            48 -> AwtKey(AwtKeyEvent.VK_CLOSE_BRACKET)
            49, 50 -> AwtKey(AwtKeyEvent.VK_BACK_SLASH)
            51 -> AwtKey(AwtKeyEvent.VK_SEMICOLON)
            52 -> AwtKey(AwtKeyEvent.VK_QUOTE)
            53 -> AwtKey(AwtKeyEvent.VK_BACK_QUOTE)
            54 -> AwtKey(AwtKeyEvent.VK_COMMA)
            55 -> AwtKey(AwtKeyEvent.VK_PERIOD)
            56 -> AwtKey(AwtKeyEvent.VK_SLASH)
            57 -> AwtKey(AwtKeyEvent.VK_CAPS_LOCK)
            in 58..69 -> AwtKey(AwtKeyEvent.VK_F1 + (scancode - 58))
            70 -> AwtKey(AwtKeyEvent.VK_PRINTSCREEN)
            71 -> AwtKey(AwtKeyEvent.VK_SCROLL_LOCK)
            72 -> AwtKey(AwtKeyEvent.VK_PAUSE)
            73 -> AwtKey(AwtKeyEvent.VK_INSERT)
            74 -> AwtKey(AwtKeyEvent.VK_HOME)
            75 -> AwtKey(AwtKeyEvent.VK_PAGE_UP)
            76 -> AwtKey(AwtKeyEvent.VK_DELETE)
            77 -> AwtKey(AwtKeyEvent.VK_END)
            78 -> AwtKey(AwtKeyEvent.VK_PAGE_DOWN)
            79 -> AwtKey(AwtKeyEvent.VK_RIGHT)
            80 -> AwtKey(AwtKeyEvent.VK_LEFT)
            81 -> AwtKey(AwtKeyEvent.VK_DOWN)
            82 -> AwtKey(AwtKeyEvent.VK_UP)
            83 -> AwtKey(AwtKeyEvent.VK_NUM_LOCK, numpad)
            84 -> AwtKey(AwtKeyEvent.VK_DIVIDE, numpad)
            85 -> AwtKey(AwtKeyEvent.VK_MULTIPLY, numpad)
            86 -> AwtKey(AwtKeyEvent.VK_SUBTRACT, numpad)
            87 -> AwtKey(AwtKeyEvent.VK_ADD, numpad)
            88 -> AwtKey(AwtKeyEvent.VK_ENTER, numpad)
            in 89..97 -> AwtKey(AwtKeyEvent.VK_NUMPAD1 + (scancode - 89), numpad)
            98 -> AwtKey(AwtKeyEvent.VK_NUMPAD0, numpad)
            99 -> AwtKey(AwtKeyEvent.VK_DECIMAL, numpad)
            100 -> AwtKey(AwtKeyEvent.VK_LESS)
            101 -> AwtKey(AwtKeyEvent.VK_CONTEXT_MENU)
            in 104..115 -> AwtKey(AwtKeyEvent.VK_F13 + (scancode - 104))
            // SDL_SCANCODE_MUTE, VOLUMEUP, VOLUMEDOWN and AUDIOMUTE: the volume dial's keys (VolumeHud)
            127, 262 -> AwtKey(AwtKeyEvent.VK_UNDEFINED, keyCode = ShellKeys.KEYCODE_VOLUME_MUTE)
            128 -> AwtKey(AwtKeyEvent.VK_UNDEFINED, keyCode = ShellKeys.KEYCODE_VOLUME_UP)
            129 -> AwtKey(AwtKeyEvent.VK_UNDEFINED, keyCode = ShellKeys.KEYCODE_VOLUME_DOWN)
            224 -> AwtKey(AwtKeyEvent.VK_CONTROL, left)
            225 -> AwtKey(AwtKeyEvent.VK_SHIFT, left)
            226 -> AwtKey(AwtKeyEvent.VK_ALT, left)
            227 -> AwtKey(AwtKeyEvent.VK_WINDOWS, left)
            228 -> AwtKey(AwtKeyEvent.VK_CONTROL, right)
            229 -> AwtKey(AwtKeyEvent.VK_SHIFT, right)
            230 -> AwtKey(AwtKeyEvent.VK_ALT, right)
            231 -> AwtKey(AwtKeyEvent.VK_WINDOWS, right)
            else -> null
        }
    }

    /**
     * Whether SDL's key code [keycode] types a character: SDL names such a key by that character's code point; Enter, Tab, Backspace,
     * Escape and Delete are control characters, every other key without a character carries SDLK_SCANCODE_MASK.
     */
    fun printable(keycode: Int): Boolean = keycode >= ' '.code && keycode != DELETE && keycode and SCANCODE_MASK == 0

    /** Whether SDL's key modifiers [mod] hold Ctrl, Alt or the Windows key: the keys are a shortcut, not typing. */
    fun shortcut(mod: Int): Boolean = mod and (KMOD_LCTRL or KMOD_RCTRL or KMOD_LALT or KMOD_RALT or KMOD_LGUI or KMOD_RGUI) != 0

    /** The text of the window's INPUT_TEXT event at [at] of [events]: its code points after the type, up to the first 0. */
    fun text(events: IntArray, at: Int): String = buildString {
        for (field in 1 until com.limelight.desktop.nativeapi.NativeHdrPresentation.INPUT_FIELDS) {
            val point = events[at + field]
            if (point == 0) break
            appendCodePoint(point)
        }
    }

    /** AWT's extended modifiers of SDL's key modifier state [mod] (KMOD_*). */
    fun modifiersEx(mod: Int): Int =
        (if (mod and (KMOD_LSHIFT or KMOD_RSHIFT) != 0) InputEvent.SHIFT_DOWN_MASK else 0) or
            (if (mod and (KMOD_LCTRL or KMOD_RCTRL) != 0) InputEvent.CTRL_DOWN_MASK else 0) or
            (if (mod and (KMOD_LALT or KMOD_RALT) != 0) InputEvent.ALT_DOWN_MASK else 0) or
            (if (mod and (KMOD_LGUI or KMOD_RGUI) != 0) InputEvent.META_DOWN_MASK else 0)

    private const val KMOD_LSHIFT = 0x0001
    private const val KMOD_RSHIFT = 0x0002
    private const val KMOD_LCTRL = 0x0040
    private const val KMOD_RCTRL = 0x0080
    private const val KMOD_LALT = 0x0100
    private const val KMOD_RALT = 0x0200
    private const val KMOD_LGUI = 0x0400
    private const val KMOD_RGUI = 0x0800
    private const val DELETE = 0x7F
    private const val SCANCODE_MASK = 1 shl 30
}

/**
 * The HDR stream window's keys while Steam's on-screen keyboard may be typing ([typing]): SDL reports a key's press, then the text it
 * typed. While the keyboard is open a key that types a character goes only as that text (StreamInput.onText), so [pass] drops its press
 * and release, unless Ctrl, Alt or the Windows key is held (a shortcut); a key whose press went as a key is released as one, whatever
 * [typing] says by then.
 */
internal class TypedKeys(private val typing: () -> Boolean) {
    private val dropped = HashSet<Int>()

    /** Whether the key of SDL [scancode] going [down] or up goes on as a key; [printable] and [shortcut] as SdlKeys reads them. */
    fun pass(scancode: Int, printable: Boolean, down: Boolean, shortcut: Boolean): Boolean {
        if (!down) return !dropped.remove(scancode)
        if (printable && !shortcut && typing()) {
            dropped += scancode
            return false
        }
        dropped -= scancode
        return true
    }
}
