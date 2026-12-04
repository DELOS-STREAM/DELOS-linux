// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

/**
 * Android's key codes as the Windows virtual keys the PC gets: KeyboardTranslator.translate's table (app/.../binding/input/
 * KeyboardTranslator.java, the "poor man's mapping"), ported 1:1 with its values, for the keys the Delos keyboard sends over the stream
 * (FullKeyboardHost.sendKey), which Android puts through that same path. 0 for a key without one.
 */
object AndroidKeyTranslator {
    fun windowsKeyCode(keyCode: Int): Int = when (keyCode) {
        in KEYCODE_0..KEYCODE_9 -> keyCode - KEYCODE_0 + VK_0
        in KEYCODE_A..KEYCODE_Z -> keyCode - KEYCODE_A + VK_A
        in KEYCODE_NUMPAD_0..KEYCODE_NUMPAD_9 -> keyCode - KEYCODE_NUMPAD_0 + VK_NUMPAD0
        in KEYCODE_F1..KEYCODE_F12 -> keyCode - KEYCODE_F1 + VK_F1
        in KEYCODE_F13..KEYCODE_F24 -> keyCode - KEYCODE_F13 + VK_F13
        KEYCODE_ALT_LEFT -> 0xA4
        KEYCODE_ALT_RIGHT -> 0xA5
        KEYCODE_BACKSLASH -> 0xdc
        KEYCODE_CAPS_LOCK -> 20
        KEYCODE_CLEAR -> 12
        KEYCODE_COMMA -> 0xbc
        KEYCODE_CTRL_LEFT -> 0xA2
        KEYCODE_CTRL_RIGHT -> 0xA3
        KEYCODE_DEL -> 8
        KEYCODE_ENTER -> 0x0d
        KEYCODE_PLUS, KEYCODE_EQUALS -> 0xbb
        KEYCODE_ESCAPE -> 27
        KEYCODE_FORWARD_DEL -> 0x2e
        KEYCODE_INSERT -> 0x2d
        KEYCODE_LEFT_BRACKET -> 0xdb
        KEYCODE_META_LEFT -> 0x5b
        KEYCODE_META_RIGHT -> 0x5c
        KEYCODE_MENU -> 0x5d
        KEYCODE_MINUS -> 0xbd
        KEYCODE_MOVE_END -> 35
        KEYCODE_MOVE_HOME -> 36
        KEYCODE_NUM_LOCK -> 144
        KEYCODE_PAGE_DOWN -> 34
        KEYCODE_PAGE_UP -> 33
        KEYCODE_PERIOD -> 0xbe
        KEYCODE_RIGHT_BRACKET -> 0xdd
        KEYCODE_SCROLL_LOCK -> 145
        KEYCODE_SEMICOLON -> 0xba
        KEYCODE_SHIFT_LEFT -> 0xA0
        KEYCODE_SHIFT_RIGHT -> 0xA1
        KEYCODE_SLASH -> 0xbf
        KEYCODE_SPACE -> 32
        // KeyboardTranslator.VK_PRINTSCREEN: Java's value, kept as Android sends it
        KEYCODE_SYSRQ -> 154
        KEYCODE_TAB -> 9
        KEYCODE_DPAD_LEFT -> 37
        KEYCODE_DPAD_RIGHT -> 39
        KEYCODE_DPAD_UP -> 38
        KEYCODE_DPAD_DOWN -> 40
        KEYCODE_GRAVE -> 192
        KEYCODE_APOSTROPHE -> 0xde
        KEYCODE_BREAK -> 19
        KEYCODE_NUMPAD_DIVIDE -> 0x6F
        KEYCODE_NUMPAD_MULTIPLY -> 0x6A
        KEYCODE_NUMPAD_SUBTRACT -> 0x6D
        KEYCODE_NUMPAD_ADD -> 0x6B
        KEYCODE_NUMPAD_DOT -> 0x6E
        KEYCODE_PRINT -> 0x2A
        KEYCODE_SCREENSHOT -> 0x2C
        else -> 0
    }

    /**
     * StreamKeyHandler.applyKeySpecificModifiers: the PC's keyboard has one US =/+ key, so Android's plus key needs Shift on it. [modifiers]
     * are Moonlight's flags (KeyboardPacket.MODIFIER_*).
     */
    fun applyKeySpecificModifiers(keyCode: Int, modifiers: Int): Int = if (keyCode == KEYCODE_PLUS) modifiers or MODIFIER_SHIFT else modifiers

    private const val MODIFIER_SHIFT = 0x01
    private const val VK_0 = 48
    private const val VK_A = 65
    private const val VK_NUMPAD0 = 96
    private const val VK_F1 = 112
    private const val VK_F13 = 0x7C

    // Android's KeyEvent.KEYCODE_* values
    private const val KEYCODE_0 = 7
    private const val KEYCODE_9 = 16
    private const val KEYCODE_DPAD_UP = 19
    private const val KEYCODE_DPAD_DOWN = 20
    private const val KEYCODE_DPAD_LEFT = 21
    private const val KEYCODE_DPAD_RIGHT = 22
    private const val KEYCODE_CLEAR = 28
    private const val KEYCODE_A = 29
    private const val KEYCODE_Z = 54
    private const val KEYCODE_COMMA = 55
    private const val KEYCODE_PERIOD = 56
    private const val KEYCODE_ALT_LEFT = 57
    private const val KEYCODE_ALT_RIGHT = 58
    private const val KEYCODE_SHIFT_LEFT = 59
    private const val KEYCODE_SHIFT_RIGHT = 60
    private const val KEYCODE_TAB = 61
    private const val KEYCODE_SPACE = 62
    private const val KEYCODE_ENTER = 66
    private const val KEYCODE_DEL = 67
    private const val KEYCODE_GRAVE = 68
    private const val KEYCODE_MINUS = 69
    private const val KEYCODE_EQUALS = 70
    private const val KEYCODE_LEFT_BRACKET = 71
    private const val KEYCODE_RIGHT_BRACKET = 72
    private const val KEYCODE_BACKSLASH = 73
    private const val KEYCODE_SEMICOLON = 74
    private const val KEYCODE_APOSTROPHE = 75
    private const val KEYCODE_SLASH = 76
    private const val KEYCODE_PLUS = 81
    private const val KEYCODE_MENU = 82
    private const val KEYCODE_PAGE_UP = 92
    private const val KEYCODE_PAGE_DOWN = 93
    private const val KEYCODE_ESCAPE = 111
    private const val KEYCODE_FORWARD_DEL = 112
    private const val KEYCODE_CTRL_LEFT = 113
    private const val KEYCODE_CTRL_RIGHT = 114
    private const val KEYCODE_CAPS_LOCK = 115
    private const val KEYCODE_SCROLL_LOCK = 116
    private const val KEYCODE_META_LEFT = 117
    private const val KEYCODE_META_RIGHT = 118
    private const val KEYCODE_SYSRQ = 120
    private const val KEYCODE_BREAK = 121
    private const val KEYCODE_MOVE_HOME = 122
    private const val KEYCODE_MOVE_END = 123
    private const val KEYCODE_INSERT = 124
    private const val KEYCODE_F1 = 131
    private const val KEYCODE_F12 = 142
    private const val KEYCODE_NUM_LOCK = 143
    private const val KEYCODE_NUMPAD_0 = 144
    private const val KEYCODE_NUMPAD_9 = 153
    private const val KEYCODE_NUMPAD_DIVIDE = 154
    private const val KEYCODE_NUMPAD_MULTIPLY = 155
    private const val KEYCODE_NUMPAD_SUBTRACT = 156
    private const val KEYCODE_NUMPAD_ADD = 157
    private const val KEYCODE_NUMPAD_DOT = 158
    private const val KEYCODE_SCREENSHOT = 318
    private const val KEYCODE_PRINT = 323
    private const val KEYCODE_F13 = 326
    private const val KEYCODE_F24 = 337
}
