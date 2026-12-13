// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.LinuxPsSignIn.PadAction
import com.limelight.desktop.input.XTouch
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
        assertFalse("Without the window a finger stays with the shell", LinuxPsSignIn.touch(XTouch(XTouch.BEGIN, 1, 10.0, 10.0, 0)))
    }

    @Test
    fun aFingerThatLiftsWhereItWentDownTapsThere() {
        val finger = PageFinger()
        assertNull(finger.touch(XTouch.BEGIN, 4, 100.0, 200.0))
        assertNull("A tremble within the slop is no scroll", finger.touch(XTouch.UPDATE, 4, 103.0, 202.0))
        assertEquals(PageFinger.Gesture.Tap(103.0, 202.0), finger.touch(XTouch.END, 4, 103.0, 202.0))
    }

    @Test
    fun aMovingFingerScrollsThePageWithItAndTapsNothing() {
        val finger = PageFinger()
        finger.touch(XTouch.BEGIN, 4, 100.0, 300.0)
        assertEquals("The content follows the finger up", PageFinger.Gesture.Scroll(0.0, -40.0), finger.touch(XTouch.UPDATE, 4, 100.0, 260.0))
        assertEquals(PageFinger.Gesture.Scroll(0.0, -10.0), finger.touch(XTouch.UPDATE, 4, 100.0, 250.0))
        assertNull("A scroll's lift presses nothing", finger.touch(XTouch.END, 4, 100.0, 250.0))
    }

    @Test
    fun onlyTheFirstFingerCountsUntilItLifts() {
        val finger = PageFinger()
        finger.touch(XTouch.BEGIN, 4, 100.0, 100.0)
        assertNull(finger.touch(XTouch.BEGIN, 5, 500.0, 500.0))
        assertNull("The second finger's lift taps nothing", finger.touch(XTouch.END, 5, 500.0, 500.0))
        assertEquals(PageFinger.Gesture.Tap(100.0, 100.0), finger.touch(XTouch.END, 4, 100.0, 100.0))
        finger.touch(XTouch.BEGIN, 5, 300.0, 300.0)
        assertEquals("The next finger counts once the first lifted", PageFinger.Gesture.Tap(300.0, 300.0), finger.touch(XTouch.END, 5, 300.0, 300.0))
    }
}
