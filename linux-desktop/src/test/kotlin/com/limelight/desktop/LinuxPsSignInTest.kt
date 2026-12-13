// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.LinuxPsSignIn.PadAction
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sony's sign-in page in its window works with a pad alone: the Steam Deck in Game Mode has no mouse by default (DELOS-linux#37). */
class LinuxPsSignInTest {
    @Test
    fun theDpadMovesThroughThePageAPressesAndBGoesBack() {
        assertEquals(PadAction.NEXT, LinuxPsSignIn.padAction(ShellKeys.KEYCODE_DPAD_DOWN))
        assertEquals(PadAction.PREVIOUS, LinuxPsSignIn.padAction(ShellKeys.KEYCODE_DPAD_UP))
        assertEquals(PadAction.LEFT, LinuxPsSignIn.padAction(ShellKeys.KEYCODE_DPAD_LEFT))
        assertEquals(PadAction.RIGHT, LinuxPsSignIn.padAction(ShellKeys.KEYCODE_DPAD_RIGHT))
        assertEquals(PadAction.PRESS, LinuxPsSignIn.padAction(ShellKeys.KEYCODE_BUTTON_A))
        assertEquals(PadAction.BACK, LinuxPsSignIn.padAction(ShellKeys.KEYCODE_BUTTON_B))
        assertEquals("Y types: Steam's on-screen keyboard", PadAction.KEYBOARD, LinuxPsSignIn.padAction(ShellKeys.KEYCODE_BUTTON_Y))
        assertNull(LinuxPsSignIn.padAction(ShellKeys.KEYCODE_BUTTON_X))
    }

    @Test
    fun aHeldDpadKeepsMovingButAHeldButtonActsOnce() {
        assertTrue(LinuxPsSignIn.repeats(PadAction.NEXT))
        assertTrue(LinuxPsSignIn.repeats(PadAction.LEFT))
        assertFalse("A held A must not submit the page again and again", LinuxPsSignIn.repeats(PadAction.PRESS))
        assertFalse("A held B must not leave the sign-in after one step back", LinuxPsSignIn.repeats(PadAction.BACK))
    }

    @Test
    fun withoutTheSignInWindowThePadsStayWithTheShell() {
        val press = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, ShellKeys.KEYCODE_BUTTON_A, 0)
        assertFalse(LinuxPsSignIn.showing)
        assertFalse(LinuxPsSignIn.padKey(press))
    }
}
