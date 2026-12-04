// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.SdlKeys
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
}
