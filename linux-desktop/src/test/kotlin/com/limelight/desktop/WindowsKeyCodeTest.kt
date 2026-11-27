// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.WindowsKeyCode
import java.awt.event.KeyEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WindowsKeyCodeTest {
    @Test fun mapsTextAndNavigationKeysToMoonlightVirtualKeys() {
        assertEquals(0x41, WindowsKeyCode.fromAwt(KeyEvent.VK_A))
        assertEquals(0x30, WindowsKeyCode.fromAwt(KeyEvent.VK_0))
        assertEquals(0x0D, WindowsKeyCode.fromAwt(KeyEvent.VK_ENTER))
        assertEquals(0x25, WindowsKeyCode.fromAwt(KeyEvent.VK_LEFT))
        assertEquals(0x70, WindowsKeyCode.fromAwt(KeyEvent.VK_F1))
        assertEquals(0xBF, WindowsKeyCode.fromAwt(KeyEvent.VK_SLASH))
        assertNull(WindowsKeyCode.fromAwt(KeyEvent.VK_UNDEFINED))
    }
}
