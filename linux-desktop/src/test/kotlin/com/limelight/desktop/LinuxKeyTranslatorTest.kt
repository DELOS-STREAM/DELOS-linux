// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.AndroidKeyTranslator
import com.limelight.desktop.input.HostKey
import com.limelight.desktop.input.HostKeys
import com.limelight.desktop.input.LinuxKeyTranslator
import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LinuxKeyTranslatorTest {
    /** The X key code of the kernel's evdev [code]. */
    private fun x(code: Int) = code + LinuxKeyTranslator.X_KEYCODE_OFFSET

    @Test fun aKeyGoesByItsPlaceSoTheLayoutOfThePcTypesWhatTheKeySays() {
        // A German keyboard's Z sits where a US keyboard has Y (evdev KEY_Y): the PC, in German, types z from the US Y's place
        assertEquals(HostKey.Virtual(0x59, normalized = true), LinuxKeyTranslator.translate(x(21), KeyEvent.VK_Z, KeyEvent.KEY_LOCATION_STANDARD, 'z'))
        // Czech ě on the US 2 key, German ß and + keys, a dead acute: all keys AWT has no US code for still reach the PC by their place
        assertEquals(HostKey.Virtual(0x32, normalized = true), LinuxKeyTranslator.translate(x(3), KeyEvent.VK_UNDEFINED, KeyEvent.KEY_LOCATION_STANDARD, 'ě'))
        assertEquals(HostKey.Virtual(0xBD, normalized = true), LinuxKeyTranslator.translate(x(12), KeyEvent.VK_UNDEFINED, KeyEvent.KEY_LOCATION_STANDARD, 'ß'))
        assertEquals(HostKey.Virtual(0xDD, normalized = true), LinuxKeyTranslator.translate(x(27), KeyEvent.VK_PLUS, KeyEvent.KEY_LOCATION_STANDARD, '+'))
        assertEquals(HostKey.Virtual(0xBB, normalized = true),
            LinuxKeyTranslator.translate(x(13), KeyEvent.VK_DEAD_ACUTE, KeyEvent.KEY_LOCATION_STANDARD, KeyEvent.CHAR_UNDEFINED))
        // The key between left Shift and Z of European keyboards
        assertEquals(HostKey.Virtual(0xE2, normalized = true), LinuxKeyTranslator.translate(x(86), KeyEvent.VK_LESS, KeyEvent.KEY_LOCATION_STANDARD, '<'))
    }

    @Test fun printScreenMenuAndTheKeypadsEnterAndSlashAreTheirOwnKeys() {
        assertEquals(HostKey.Virtual(0x2C, normalized = true), LinuxKeyTranslator.translate(x(99), KeyEvent.VK_PRINTSCREEN, 0, KeyEvent.CHAR_UNDEFINED))
        assertEquals(HostKey.Virtual(0x5D, normalized = true), LinuxKeyTranslator.translate(x(127), KeyEvent.VK_CONTEXT_MENU, 0, KeyEvent.CHAR_UNDEFINED))
        assertEquals(HostKey.Virtual(0x0D, normalized = true), LinuxKeyTranslator.translate(x(96), KeyEvent.VK_ENTER, KeyEvent.KEY_LOCATION_NUMPAD, '\n'))
        assertEquals(HostKey.Virtual(0x6F, normalized = true), LinuxKeyTranslator.translate(x(98), KeyEvent.VK_DIVIDE, KeyEvent.KEY_LOCATION_NUMPAD, '/'))
        assertEquals(HostKey.Virtual(0xA5, normalized = true), LinuxKeyTranslator.translate(x(100), KeyEvent.VK_ALT_GRAPH, KeyEvent.KEY_LOCATION_RIGHT, KeyEvent.CHAR_UNDEFINED))
    }

    @Test fun aKeyWithoutAKnownPlaceGoesByItsNameElseAsText() {
        // A spare X key code a tool bound to a keysym (Steam's on-screen keyboard, xdotool): AWT's code, named by this computer's layout
        assertEquals(HostKey.Virtual(0x0D, normalized = false), LinuxKeyTranslator.translate(x(700), KeyEvent.VK_ENTER, KeyEvent.KEY_LOCATION_STANDARD, '\n'))
        assertEquals(HostKey.Virtual(0x41, normalized = false), LinuxKeyTranslator.translate(0, KeyEvent.VK_A, KeyEvent.KEY_LOCATION_STANDARD, 'a'))
        // ... or the character it types, as UTF-8
        assertEquals(HostKey.Text("ř"), LinuxKeyTranslator.translate(x(700), KeyEvent.VK_UNDEFINED, KeyEvent.KEY_LOCATION_STANDARD, 'ř'))
        assertEquals(HostKey.Text("€"), LinuxKeyTranslator.translate(0, KeyEvent.VK_UNDEFINED, KeyEvent.KEY_LOCATION_UNKNOWN, '€'))
        // Nothing for a dead key or a control character without a code
        assertNull(LinuxKeyTranslator.translate(0, KeyEvent.VK_DEAD_CIRCUMFLEX, KeyEvent.KEY_LOCATION_STANDARD, KeyEvent.CHAR_UNDEFINED))
        assertNull(LinuxKeyTranslator.translate(0, KeyEvent.VK_UNDEFINED, KeyEvent.KEY_LOCATION_UNKNOWN, '\u0007'))
    }

    @Test fun whileSteamsKeyboardIsOpenEveryTypedCharacterGoesAsText() {
        fun steam(evdev: Int, char: Char, awt: Int = KeyEvent.VK_UNDEFINED, shortcut: Boolean = false) =
            LinuxKeyTranslator.translate(x(evdev), awt, KeyEvent.KEY_LOCATION_STANDARD, char, steamKeyboard = true, shortcut = shortcut)
        // gamescope's own keymap puts ě, ř, ß on KEY_1, KEY_2, ... for a moment: by their place a Czech PC typed + and ě
        assertEquals(HostKey.Text("ě"), steam(2, 'ě'))
        assertEquals(HostKey.Text("ß"), steam(4, 'ß'))
        // @ is Shift+2 of gamescope's US keymap (a Czech PC typed 2), 2 the key 2 (ě there), y the key Y (z on a German PC)
        assertEquals(HostKey.Text("@"), steam(3, '@', KeyEvent.VK_AT))
        assertEquals(HostKey.Text("2"), steam(3, '2', KeyEvent.VK_2))
        assertEquals(HostKey.Text("y"), steam(21, 'y', KeyEvent.VK_Y))
        assertEquals(HostKey.Text(" "), steam(57, ' ', KeyEvent.VK_SPACE))
        // Enter and Backspace are keys; a shortcut keeps its keys
        assertEquals(HostKey.Virtual(0x0D, normalized = true), steam(28, '\n', KeyEvent.VK_ENTER))
        assertEquals(HostKey.Virtual(0x08, normalized = true), steam(14, '\b', KeyEvent.VK_BACK_SPACE))
        assertEquals(HostKey.Virtual(0x56, normalized = true), steam(47, 'v', KeyEvent.VK_V, shortcut = true))
        // Closed, a keyboard's keys go by their place, so a game reads them held (a Czech keyboard's ě key is the PC's 2 key)
        assertEquals(HostKey.Virtual(0x32, normalized = true), LinuxKeyTranslator.translate(x(3), KeyEvent.VK_UNDEFINED, KeyEvent.KEY_LOCATION_STANDARD, 'ě'))
        assertEquals(HostKey.Virtual(0x57, normalized = true), LinuxKeyTranslator.translate(x(17), KeyEvent.VK_W, KeyEvent.KEY_LOCATION_STANDARD, 'w'))
    }

    @Test fun aKeyThatWentDownAsAKeyIsReleasedAsAKey() {
        var open = false
        val keys = HostKeys { open }
        // W held in a game, then Steam's keyboard opens: the PC must still let go of W
        assertEquals(HostKey.Virtual(0x57, normalized = true), keys.translate(x(17), KeyEvent.VK_W, KeyEvent.KEY_LOCATION_STANDARD, 'w', pressed = true, shortcut = false))
        open = true
        assertEquals(HostKey.Virtual(0x57, normalized = true), keys.translate(x(17), KeyEvent.VK_W, KeyEvent.KEY_LOCATION_STANDARD, 'w', pressed = false, shortcut = false))
        // A character that went as text: its release is text too (sends nothing)
        assertEquals(HostKey.Text("ě"), keys.translate(x(2), KeyEvent.VK_UNDEFINED, KeyEvent.KEY_LOCATION_STANDARD, 'ě', pressed = true, shortcut = false))
        assertEquals(HostKey.Text("ě"), keys.translate(x(2), KeyEvent.VK_UNDEFINED, KeyEvent.KEY_LOCATION_STANDARD, 'ě', pressed = false, shortcut = false))
    }

    @Test fun theXKeyCodeIsReadFromTheEvent() {
        val event = KeyEvent(object : java.awt.Component() {}, KeyEvent.KEY_PRESSED, 0L, 0, KeyEvent.VK_A, 'a')
        // AWT shows its raw code only in paramString; a synthetic event has none
        assertEquals(0, LinuxKeyTranslator.rawCode(event.paramString()))
        assertEquals(38, LinuxKeyTranslator.rawCode("KEY_PRESSED,keyCode=65,keyText=A,keyChar='a',keyLocation=KEY_LOCATION_STANDARD,rawCode=38,primaryLevelUnicode=97,scancode=0,extendedKeyCode=0x41"))
        assertEquals(0, LinuxKeyTranslator.rawCode("KEY_PRESSED,keyCode=65"))
    }

    @Test fun theDelosKeyboardsKeysAreAndroidsVirtualKeys() {
        // KeyboardTranslator.translate's table, ported value for value
        assertEquals(0x51, AndroidKeyTranslator.windowsKeyCode(45)) // KEYCODE_Q
        assertEquals(0x30, AndroidKeyTranslator.windowsKeyCode(7)) // KEYCODE_0
        assertEquals(0x70, AndroidKeyTranslator.windowsKeyCode(131)) // KEYCODE_F1
        assertEquals(0x7C, AndroidKeyTranslator.windowsKeyCode(326)) // KEYCODE_F13
        assertEquals(0xA2, AndroidKeyTranslator.windowsKeyCode(113)) // KEYCODE_CTRL_LEFT
        assertEquals(0x08, AndroidKeyTranslator.windowsKeyCode(67)) // KEYCODE_DEL: Backspace
        assertEquals(0x2E, AndroidKeyTranslator.windowsKeyCode(112)) // KEYCODE_FORWARD_DEL
        assertEquals(0xC0, AndroidKeyTranslator.windowsKeyCode(68)) // KEYCODE_GRAVE
        assertEquals(0, AndroidKeyTranslator.windowsKeyCode(96)) // KEYCODE_BUTTON_A: no key
        // Android's plus key is the US =/+ key with Shift
        assertEquals(0xBB, AndroidKeyTranslator.windowsKeyCode(81))
        assertEquals(0x01 or 0x02, AndroidKeyTranslator.applyKeySpecificModifiers(81, 0x02))
        assertEquals(0x02, AndroidKeyTranslator.applyKeySpecificModifiers(70, 0x02))
    }
}
