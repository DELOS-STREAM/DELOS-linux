// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.SdlKeys
import com.limelight.desktop.input.SteamKeyboardRoot
import com.limelight.desktop.input.TypedKeys
import com.limelight.desktop.input.WindowsKeyCode
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The HDR stream window's keys (SDL's) reach the PC as the DELOS window's (AWT's) do. */
class SdlKeysTest {
    @Test fun lettersFollowTheLayoutAndTheRestTheirPlace() {
        // AZERTY: the key in QWERTY's A place types 'q'; the PC gets Q, as from the DELOS window
        assertEquals(SdlKeys.AwtKey(KeyEvent.VK_Q), SdlKeys.toAwt(scancode = 4, keycode = 'q'.code))
        // A layout without Latin letters (SDL's key code is no ASCII letter): the place decides
        assertEquals(SdlKeys.AwtKey(KeyEvent.VK_A), SdlKeys.toAwt(scancode = 4, keycode = 0x0444))
        // AZERTY's number row types '&', a game still reads 1
        assertEquals(0x31, SdlKeys.toAwt(scancode = 30, keycode = '&'.code)?.let { WindowsKeyCode.fromAwt(it.code, it.location) })
    }

    @Test fun theKeypadAndTheRightModifiersKeepTheirLocation() {
        val enter = SdlKeys.toAwt(scancode = 88, keycode = 0x40000058)!!
        assertEquals(SdlKeys.AwtKey(KeyEvent.VK_ENTER, KeyEvent.KEY_LOCATION_NUMPAD), enter)
        assertEquals(0x63, SdlKeys.toAwt(scancode = 91, keycode = 0x4000005b)?.let { WindowsKeyCode.fromAwt(it.code, it.location) })
        // Right Shift is VK_RSHIFT for the PC, left Ctrl VK_LCONTROL
        assertEquals(0xA1, SdlKeys.toAwt(scancode = 229, keycode = 0x400000e5)?.let { WindowsKeyCode.fromAwt(it.code, it.location) })
        assertEquals(0xA2, SdlKeys.toAwt(scancode = 224, keycode = 0x400000e0)?.let { WindowsKeyCode.fromAwt(it.code, it.location) })
        assertNull(SdlKeys.toAwt(scancode = 0, keycode = 0))
    }

    @Test fun modifiersAreAwtsOwn() {
        // KMOD_LCTRL | KMOD_RALT | KMOD_LSHIFT: Ctrl+Alt+Shift, the client's combos
        assertEquals(InputEvent.CTRL_DOWN_MASK or InputEvent.ALT_DOWN_MASK or InputEvent.SHIFT_DOWN_MASK,
            SdlKeys.modifiersEx(0x0040 or 0x0200 or 0x0001))
        assertEquals(0, SdlKeys.modifiersEx(0x1000)) // Num Lock is no modifier
    }

    @Test fun whileSteamsKeyboardIsOpenTheKeysThatTypeGoOnlyAsTheirText() {
        var open = true
        val keys = TypedKeys { open }
        // @ from Steam's keyboard: Shift and 2 with Shift; Shift goes on, the 2 only as the text "@" SDL reports after it
        assertEquals(true, keys.pass(225, SdlKeys.printable(0x400000E1), down = true, shortcut = false))
        assertEquals(false, keys.pass(31, SdlKeys.printable('2'.code), down = true, shortcut = false))
        assertEquals(false, keys.pass(31, SdlKeys.printable('2'.code), down = false, shortcut = false))
        // Enter, Backspace and a shortcut stay keys
        assertEquals(true, keys.pass(40, SdlKeys.printable('\r'.code), down = true, shortcut = false))
        assertEquals(true, keys.pass(42, SdlKeys.printable(8), down = true, shortcut = false))
        assertEquals(true, keys.pass(25, SdlKeys.printable('v'.code), down = true, shortcut = SdlKeys.shortcut(0x0040)))
        // Closed: a docked Deck's keyboard plays; W held while the keyboard opens is still let go of on the PC
        open = false
        assertEquals(true, keys.pass(26, SdlKeys.printable('w'.code), down = true, shortcut = false))
        open = true
        assertEquals(true, keys.pass(26, SdlKeys.printable('w'.code), down = false, shortcut = false))
    }

    @Test fun theWindowsTextIsItsCodePoints() {
        val events = intArrayOf(8, 'ě'.code, '@'.code, 0x1F600, 0, 0, 0)
        assertEquals("ě@\uD83D\uDE00", SdlKeys.text(events, 0))
        assertEquals("abcdef", SdlKeys.text(intArrayOf(0, 0, 0, 0, 0, 0, 0, 8) + "abcdef".map { it.code }, 7))
    }

    @Test fun steamsKeyboardIsOpenWhileItsOverlayWindowHoldsTheTouchKeyboardFocus() {
        val root = SteamKeyboardRoot()
        val modes = mutableMapOf(0x1e00035L to 0L)
        var scans = 0
        fun open(children: LongArray, now: Long) = root.open(children, now, { scans++; it in modes }, { modes[it] })
        val windows = longArrayOf(0xa00035, 0x1e00035, 0x400007)
        assertEquals(false, open(windows, 0))
        modes[0x1e00035] = 2
        assertEquals(true, open(windows, 100))
        val scansOnce = scans
        assertEquals(true, open(windows, 200))
        assertEquals(scansOnce, scans) // the overlay window is kept, not looked for again
        // Steam restarts with a new window: found at the next scan
        modes.clear()
        modes[0x2200035L] = 2
        val restarted = longArrayOf(0xa00035, 0x2200035)
        assertEquals(false, open(restarted, 300))
        assertEquals(true, open(restarted, 300 + SteamKeyboardRoot.SCAN_MS))
        // The games' root has no overlay window: looked at only every SCAN_MS
        val games = SteamKeyboardRoot()
        var looked = 0
        repeat(10) { games.open(longArrayOf(0x800008), it * 100L, { looked++; false }, { null }) }
        assertEquals(1, looked)
    }
}
