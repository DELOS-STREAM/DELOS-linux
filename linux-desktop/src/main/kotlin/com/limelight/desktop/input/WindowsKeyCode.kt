// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import java.awt.event.KeyEvent

/**
 * Maps AWT key codes to the Win32 VK codes expected by Moonlight's keyboard protocol, with the left and right modifiers and the
 * keypad told apart by the key's [location] as Android's KeyboardTranslator tells them apart by key code.
 */
object WindowsKeyCode {
    fun fromAwt(code: Int, location: Int = KeyEvent.KEY_LOCATION_STANDARD): Int? {
        val right = location == KeyEvent.KEY_LOCATION_RIGHT
        return when (code) {
            KeyEvent.VK_ENTER -> 0x0D
            KeyEvent.VK_BACK_SPACE -> 0x08
            KeyEvent.VK_TAB -> 0x09
            KeyEvent.VK_ESCAPE -> 0x1B
            KeyEvent.VK_DELETE -> 0x2E
            KeyEvent.VK_INSERT -> 0x2D
            KeyEvent.VK_HOME -> 0x24
            KeyEvent.VK_END -> 0x23
            KeyEvent.VK_PAGE_UP -> 0x21
            KeyEvent.VK_PAGE_DOWN -> 0x22
            KeyEvent.VK_LEFT, KeyEvent.VK_KP_LEFT -> 0x25
            KeyEvent.VK_UP, KeyEvent.VK_KP_UP -> 0x26
            KeyEvent.VK_RIGHT, KeyEvent.VK_KP_RIGHT -> 0x27
            KeyEvent.VK_DOWN, KeyEvent.VK_KP_DOWN -> 0x28
            KeyEvent.VK_SHIFT -> when (location) { KeyEvent.KEY_LOCATION_LEFT -> 0xA0; KeyEvent.KEY_LOCATION_RIGHT -> 0xA1; else -> 0x10 }
            KeyEvent.VK_CONTROL -> when (location) { KeyEvent.KEY_LOCATION_LEFT -> 0xA2; KeyEvent.KEY_LOCATION_RIGHT -> 0xA3; else -> 0x11 }
            KeyEvent.VK_ALT -> when (location) { KeyEvent.KEY_LOCATION_LEFT -> 0xA4; KeyEvent.KEY_LOCATION_RIGHT -> 0xA5; else -> 0x12 }
            KeyEvent.VK_ALT_GRAPH -> 0xA5
            KeyEvent.VK_META, KeyEvent.VK_WINDOWS -> if (right) 0x5C else 0x5B
            KeyEvent.VK_CAPS_LOCK -> 0x14
            KeyEvent.VK_NUM_LOCK -> 0x90
            KeyEvent.VK_SCROLL_LOCK -> 0x91
            KeyEvent.VK_PRINTSCREEN -> 0x2C
            KeyEvent.VK_PAUSE -> 0x13
            KeyEvent.VK_CONTEXT_MENU -> 0x5D
            in KeyEvent.VK_0..KeyEvent.VK_9 -> code
            in KeyEvent.VK_A..KeyEvent.VK_Z -> code
            in KeyEvent.VK_NUMPAD0..KeyEvent.VK_NUMPAD9 -> 0x60 + (code - KeyEvent.VK_NUMPAD0)
            KeyEvent.VK_MULTIPLY -> 0x6A
            KeyEvent.VK_ADD -> 0x6B
            KeyEvent.VK_SUBTRACT -> 0x6D
            KeyEvent.VK_DECIMAL -> 0x6E
            KeyEvent.VK_DIVIDE -> 0x6F
            in KeyEvent.VK_F1..KeyEvent.VK_F12 -> 0x70 + (code - KeyEvent.VK_F1)
            in KeyEvent.VK_F13..KeyEvent.VK_F24 -> 0x7C + (code - KeyEvent.VK_F13)
            KeyEvent.VK_SPACE -> 0x20
            KeyEvent.VK_MINUS -> 0xBD
            KeyEvent.VK_EQUALS -> 0xBB
            KeyEvent.VK_OPEN_BRACKET -> 0xDB
            KeyEvent.VK_CLOSE_BRACKET -> 0xDD
            KeyEvent.VK_BACK_SLASH -> 0xDC
            KeyEvent.VK_SEMICOLON -> 0xBA
            KeyEvent.VK_QUOTE -> 0xDE
            KeyEvent.VK_COMMA -> 0xBC
            KeyEvent.VK_PERIOD -> 0xBE
            KeyEvent.VK_SLASH -> 0xBF
            KeyEvent.VK_BACK_QUOTE, KeyEvent.VK_DEAD_GRAVE -> 0xC0
            KeyEvent.VK_LESS -> 0xE2
            else -> null
        }
    }

    /** Moonlight's modifier flags (KeyboardPacket.MODIFIER_*) of AWT's extended modifiers. */
    fun modifiers(modifiersEx: Int): Int =
        (if (modifiersEx and java.awt.event.InputEvent.SHIFT_DOWN_MASK != 0) 0x01 else 0) or
            (if (modifiersEx and java.awt.event.InputEvent.CTRL_DOWN_MASK != 0) 0x02 else 0) or
            (if (modifiersEx and java.awt.event.InputEvent.ALT_DOWN_MASK != 0) 0x04 else 0) or
            (if (modifiersEx and java.awt.event.InputEvent.META_DOWN_MASK != 0) 0x08 else 0)
}
