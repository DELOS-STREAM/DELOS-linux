// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.shell.platform.ShellKeys
import java.awt.event.KeyEvent
import javax.swing.JPanel
import org.junit.Assert.assertEquals
import org.junit.Test

/** The keyboard's repeats: the PC gets a key's first press only, so no other key's press may count as one. */
class HeldKeysTest {
    private val keys = HeldKeys()

    private fun key(awt: Int, android: Int, down: Boolean, now: Long): HeldKeys.Press {
        val event = KeyEvent(JPanel(), if (down) KeyEvent.KEY_PRESSED else KeyEvent.KEY_RELEASED, now, 0, awt, KeyEvent.CHAR_UNDEFINED,
            KeyEvent.KEY_LOCATION_STANDARD)
        return keys.event(HeldKeys.id(android, event), down, now)
    }

    @Test fun aHeldKeyRepeatsUntilItGoesUp() {
        assertEquals(0, key(KeyEvent.VK_W, ShellKeys.KEYCODE_W, true, 10).repeatCount)
        assertEquals(1, key(KeyEvent.VK_W, ShellKeys.KEYCODE_W, true, 40).repeatCount)
        val second = key(KeyEvent.VK_W, ShellKeys.KEYCODE_W, true, 70)
        assertEquals(listOf(2L, 10L), listOf(second.repeatCount.toLong(), second.downTime))
        assertEquals(10L, key(KeyEvent.VK_W, ShellKeys.KEYCODE_W, false, 80).downTime)
        assertEquals(0, key(KeyEvent.VK_W, ShellKeys.KEYCODE_W, true, 90).repeatCount)
    }

    /** Android has no code for the keypad's plus and minus here: the second one pressed over the held first never reached the game. */
    @Test fun twoKeysAndroidHasNoCodeForAreTwoKeys() {
        assertEquals(0, key(KeyEvent.VK_ADD, ShellKeys.KEYCODE_UNKNOWN, true, 10).repeatCount)
        assertEquals(0, key(KeyEvent.VK_SUBTRACT, ShellKeys.KEYCODE_UNKNOWN, true, 20).repeatCount)
        assertEquals(1, key(KeyEvent.VK_ADD, ShellKeys.KEYCODE_UNKNOWN, true, 30).repeatCount)
    }

    /** Alt+Tab: Alt's release goes to the window switcher, and the next Alt in the game did nothing. */
    @Test fun aKeyHeldAsTheFocusLeftIsPressedAnewAfterwards() {
        key(KeyEvent.VK_ALT, ShellKeys.KEYCODE_ALT_LEFT, true, 10)
        keys.focusLost()
        assertEquals(0, key(KeyEvent.VK_ALT, ShellKeys.KEYCODE_ALT_LEFT, true, 5_000).repeatCount)
    }
}
