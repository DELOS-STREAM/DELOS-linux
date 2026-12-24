// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.PadEvent
import com.limelight.desktop.input.PadInput
import com.limelight.desktop.input.ShellKeyMap
import com.limelight.shell.GlobalKeys
import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.ui.HoldPace
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A pad's held direction from SDL's button ([PadInput]) to what the window's focus gets ([ShellKeyPath]). */
class HeldDirectionTest {
    private val keys = GlobalKeys()
    /** Every key that got as far as the focus. */
    private val reached = ArrayList<KeyEvent>()
    private val path = ShellKeyPath(keys) { reached += it; false }
    private val pad = PadInput().apply { handle(PadEvent.Added(0, 0x045e, 0x0b13, "Xbox Wireless Controller"), 0) }

    @After fun tearDown() {
        HoldPace.sliders = 0
        HoldPace.release()
    }

    private fun feed(out: List<PadInput.Output>, typing: Boolean) = out.filterIsInstance<PadInput.Output.Key>().forEach { key ->
        val before = reached.size
        val forwarded = path.forward(key.event, typing) { it }
        assertEquals("The window gets a key exactly when the focus was asked", reached.size > before, forwarded != null)
    }

    private fun press(button: Int, down: Boolean, now: Long, typing: Boolean = false) =
        feed(pad.handle(PadEvent.Button(0, button, down), now), typing)

    /** The times of the steps while [button] is held for [ms], the controllers polled every [poll] ms. */
    private fun held(button: Int, ms: Long = 1300, poll: Long = 5, typing: Boolean = false): List<Long> {
        press(button, true, 0, typing)
        for (now in poll..ms step poll) feed(pad.tick(now), typing)
        return reached.filter { it.action == KeyEvent.ACTION_DOWN }.map { it.eventTime }
    }

    @Test fun aHeldDpadStepsEvery150Ms() {
        assertEquals(listOf(0L, 400L, 550L, 700L, 850L, 1000L, 1150L, 1300L), held(ShellKeyMap.SDL_DPAD_RIGHT))
        assertTrue(HoldPace.holding)
        press(ShellKeyMap.SDL_DPAD_RIGHT, false, 1310)
        assertEquals("The release reaches the focus", KeyEvent.ACTION_UP, reached.last().action)
        assertFalse(HoldPace.holding)
    }

    @Test fun singlePressesAreNeverDropped() {
        for (i in 0 until 10) {
            press(ShellKeyMap.SDL_DPAD_DOWN, true, i * 40L)
            press(ShellKeyMap.SDL_DPAD_DOWN, false, i * 40L + 20)
        }
        assertEquals(20, reached.size)
        assertFalse(HoldPace.holding)
    }

    @Test fun aFocusedSliderKeepsThePadsPaceSideways() {
        HoldPace.sliders = 1
        assertEquals(listOf(0L) + (400L..1300L step PadInput.KEY_REPEAT_DELAY_MS), held(ShellKeyMap.SDL_DPAD_LEFT))
    }

    @Test fun aTextFieldsCursorKeepsThePadsPace() {
        assertEquals(listOf(0L) + (400L..1300L step PadInput.KEY_REPEAT_DELAY_MS), held(ShellKeyMap.SDL_DPAD_LEFT, typing = true))
    }

    @Test fun recordingAButtonGetsEveryKey() {
        val recorded = ArrayList<KeyEvent>()
        keys.capture = { recorded += it; true }
        held(ShellKeyMap.SDL_DPAD_UP)
        assertEquals(1 + 19, recorded.size)
        assertTrue(reached.isEmpty())
        assertFalse(HoldPace.holding)
    }

    @Test fun aKeyboardsWalkKeysHeldStepAtTheSamePace() {
        val asPad = { e: KeyEvent -> KeyEvent(e.downTime, e.eventTime, e.action, ShellKeys.KEYCODE_DPAD_RIGHT, e.repeatCount) }
        // X repeats a held key every 40 ms
        (listOf(0L) + (600L..1200L step 40)).forEachIndexed { i, t ->
            path.forward(KeyEvent(0, t, KeyEvent.ACTION_DOWN, ShellKeys.KEYCODE_D, i), typing = false, asShellKey = asPad)
        }
        assertEquals(listOf(0L, 600L, 760L, 920L, 1080L), reached.map { it.eventTime })
    }
}
