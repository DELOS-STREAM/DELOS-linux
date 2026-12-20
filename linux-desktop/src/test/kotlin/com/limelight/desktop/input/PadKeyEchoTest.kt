// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.desktop.input.PadKeyEcho.Source.KEYBOARD
import com.limelight.desktop.input.PadKeyEcho.Source.PAD
import com.limelight.shell.platform.ShellKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Steam's desktop layout sends the Deck's D-pad, A and B as keys too: the shell takes each press once (owner, 2026-12-20). */
class PadKeyEchoTest {
    private val right = ShellKeys.KEYCODE_DPAD_RIGHT

    @Test fun theArrowSteamSendsForAPadPressIsDropped() {
        val echo = PadKeyEcho()
        assertTrue(echo.pass(PAD, right, down = true, now = 1_000))
        assertFalse(echo.pass(KEYBOARD, right, down = true, now = 1_008))
        assertTrue(echo.pass(PAD, right, down = false, now = 1_090))
        assertFalse(echo.pass(KEYBOARD, right, down = false, now = 1_097))
        // The next press is one move again, not two
        assertTrue(echo.pass(PAD, right, down = true, now = 1_400))
        assertFalse(echo.pass(KEYBOARD, right, down = true, now = 1_405))
    }

    @Test fun whenTheKeyArrivesFirstThePadsCopyIsTheOneDropped() {
        val echo = PadKeyEcho()
        assertTrue(echo.pass(KEYBOARD, right, down = true, now = 1_000))
        assertFalse(echo.pass(PAD, right, down = true, now = 1_004))
        assertTrue(echo.pass(KEYBOARD, right, down = false, now = 1_080))
        assertFalse(echo.pass(PAD, right, down = false, now = 1_083))
    }

    @Test fun aHeldPadMovesAtItsOwnPaceWhileTheKeyboardsRepeatsAreDropped() {
        val echo = PadKeyEcho()
        assertTrue(echo.pass(PAD, right, down = true, now = 0))
        assertFalse(echo.pass(KEYBOARD, right, down = true, now = 6))
        for (t in 600L..2_000L step 33) assertFalse("X's autorepeat at $t", echo.pass(KEYBOARD, right, down = true, now = t))
        assertTrue(echo.pass(PAD, right, down = true, now = 700))
    }

    @Test fun enterAndEscapeAreTheCopiesOfAAndB() {
        val echo = PadKeyEcho()
        assertTrue(echo.pass(PAD, ShellKeys.KEYCODE_BUTTON_A, down = true, now = 0))
        assertFalse(echo.pass(KEYBOARD, ShellKeys.KEYCODE_ENTER, down = true, now = 5))
        assertTrue(echo.pass(PAD, ShellKeys.KEYCODE_BUTTON_B, down = true, now = 10))
        assertFalse(echo.pass(KEYBOARD, ShellKeys.KEYCODE_ESCAPE, down = true, now = 15))
    }

    @Test fun withoutACopyEverySourceWorksAsBefore() {
        val echo = PadKeyEcho()
        // Game Mode: the pad alone, fast taps
        for (t in 0L..1_000L step 100) {
            assertTrue(echo.pass(PAD, right, down = true, now = t))
            assertTrue(echo.pass(PAD, right, down = false, now = t + 40))
        }
        // A keyboard alone, long after
        assertTrue(echo.pass(KEYBOARD, right, down = true, now = 5_000))
        assertTrue(echo.pass(KEYBOARD, right, down = false, now = 5_050))
        // A pad press well after the keyboard's is the player's own second press
        assertTrue(echo.pass(KEYBOARD, right, down = true, now = 6_000))
        assertTrue(echo.pass(KEYBOARD, right, down = false, now = 6_050))
        assertTrue(echo.pass(PAD, right, down = true, now = 6_400))
    }

    @Test fun keysWithoutATwinAlwaysPass() {
        val echo = PadKeyEcho()
        assertTrue(echo.pass(PAD, ShellKeys.KEYCODE_BUTTON_X, down = true, now = 0))
        assertTrue(echo.pass(KEYBOARD, ShellKeys.KEYCODE_BUTTON_X, down = true, now = 1))
        assertEquals(null, PadKeyEcho.same(ShellKeys.KEYCODE_SPACE))
    }
}
