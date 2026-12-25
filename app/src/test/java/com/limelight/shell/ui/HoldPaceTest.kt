package com.limelight.shell.ui

import com.limelight.shell.platform.KeyEvent
import com.limelight.shell.platform.ShellKeys
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HoldPaceTest {
    private val pace = HoldPace()

    @After fun tearDown() { HoldPace.sliders = 0; pace.drops(ShellKeys.KEYCODE_DPAD_LEFT, KeyEvent.ACTION_UP, 0, 0) }

    /** The steps of [key] held for [ms], repeated like Android: first after 400 ms, then every 50 ms. */
    private fun held(key: Int, ms: Long): List<Long> =
        (listOf(0L) + (400L..ms step 50)).filterIndexed { i, t -> !pace.drops(key, KeyEvent.ACTION_DOWN, i, t) }

    @Test fun aHeldDirectionStepsAtOneSteadyPace() {
        for (key in listOf(ShellKeys.KEYCODE_DPAD_RIGHT, ShellKeys.KEYCODE_DPAD_UP)) {
            val steps = HoldPace().let { p -> (listOf(0L) + (400L..1300L step 50)).filterIndexed { i, t -> !p.drops(key, KeyEvent.ACTION_DOWN, i, t) } }
            assertEquals(0L, steps[0])
            assertEquals(400L, steps[1])
            assertEquals(setOf(HoldPace.STEP_MS), steps.drop(1).zipWithNext { a, b -> b - a }.toSet())
        }
    }

    @Test fun pressesHoweverFastAllCount() {
        for (t in 0L..300L step 30) assertFalse(pace.drops(ShellKeys.KEYCODE_DPAD_LEFT, KeyEvent.ACTION_DOWN, 0, t))
    }

    @Test fun releasesAndOtherKeysPass() {
        pace.drops(ShellKeys.KEYCODE_DPAD_LEFT, KeyEvent.ACTION_DOWN, 0, 0)
        assertFalse(pace.drops(ShellKeys.KEYCODE_DPAD_LEFT, KeyEvent.ACTION_UP, 0, 10))
        assertFalse(pace.drops(ShellKeys.KEYCODE_BUTTON_A, KeyEvent.ACTION_DOWN, 3, 10))
    }

    @Test fun aFocusedSliderKeepsTheSystemsPaceSideways() {
        HoldPace.sliders = 1
        assertEquals(13, held(ShellKeys.KEYCODE_DPAD_RIGHT, 950).size)
        HoldPace.sliders = 1
        assertEquals(5, held(ShellKeys.KEYCODE_DPAD_DOWN, 950).size)
    }

    @Test fun theFocusRunsOnlyWhileADirectionRepeats() {
        pace.drops(ShellKeys.KEYCODE_DPAD_RIGHT, KeyEvent.ACTION_DOWN, 0, 0)
        assertFalse(HoldPace.holding)
        pace.drops(ShellKeys.KEYCODE_DPAD_RIGHT, KeyEvent.ACTION_DOWN, 1, 400)
        assertTrue(HoldPace.holding)
        pace.drops(ShellKeys.KEYCODE_DPAD_RIGHT, KeyEvent.ACTION_DOWN, 2, 450)
        assertTrue(HoldPace.holding)
        pace.drops(ShellKeys.KEYCODE_DPAD_RIGHT, KeyEvent.ACTION_UP, 0, 460)
        assertFalse(HoldPace.holding)
    }

    @Test fun aRunThatReachedItsEndRestsThoughTheButtonStaysDown() {
        val right = ShellKeys.KEYCODE_DPAD_RIGHT
        pace.drops(right, KeyEvent.ACTION_DOWN, 0, 0)
        pace.drops(right, KeyEvent.ACTION_DOWN, 1, 400)
        HoldPace.end()
        assertFalse(HoldPace.holding)
        // The repeats go on, those the pace drops too
        for (i in 2..9) { pace.drops(right, KeyEvent.ACTION_DOWN, i, 400L + i * 50); assertFalse(HoldPace.holding) }
        pace.drops(right, KeyEvent.ACTION_UP, 0, 900)
        pace.drops(right, KeyEvent.ACTION_DOWN, 0, 1000)
        pace.drops(right, KeyEvent.ACTION_DOWN, 1, 1400)
        assertTrue(HoldPace.holding)
    }
}
