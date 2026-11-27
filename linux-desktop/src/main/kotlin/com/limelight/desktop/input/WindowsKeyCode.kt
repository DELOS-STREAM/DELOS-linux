// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import java.awt.event.KeyEvent

/** Maps AWT key codes to the Win32 VK codes expected by Moonlight's keyboard protocol. */
object WindowsKeyCode {
    fun fromAwt(code: Int): Int? = when (code) {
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
        KeyEvent.VK_LEFT -> 0x25
        KeyEvent.VK_UP -> 0x26
        KeyEvent.VK_RIGHT -> 0x27
        KeyEvent.VK_DOWN -> 0x28
        KeyEvent.VK_SHIFT -> 0x10
        KeyEvent.VK_CONTROL -> 0x11
        KeyEvent.VK_ALT -> 0x12
        KeyEvent.VK_META -> 0x5B
        KeyEvent.VK_CAPS_LOCK -> 0x14
        KeyEvent.VK_PRINTSCREEN -> 0x2C
        KeyEvent.VK_PAUSE -> 0x13
        KeyEvent.VK_CONTEXT_MENU -> 0x5D
        in KeyEvent.VK_0..KeyEvent.VK_9 -> code
        in KeyEvent.VK_A..KeyEvent.VK_Z -> code
        in KeyEvent.VK_F1..KeyEvent.VK_F12 -> 0x70 + (code - KeyEvent.VK_F1)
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
        KeyEvent.VK_BACK_QUOTE -> 0xC0
        else -> null
    }
}
