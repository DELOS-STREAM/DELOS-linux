package com.limelight.shell.companion

import com.limelight.shell.StreamStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure parts of the companion screen: burn-in policy, statistics throttle, buttons, impact summary and readout. */
class CompanionLogicTest {
    // ---- Burn-in ----

    @Test fun shiftStartsInPlaceAndMovesEveryPeriod() {
        assertEquals(CompanionBurnIn.Shift(0, 0), CompanionBurnIn.shiftAt(0))
        assertEquals(CompanionBurnIn.Shift(0, 0), CompanionBurnIn.shiftAt(CompanionBurnIn.SHIFT_PERIOD_MS - 1))
        assertEquals(CompanionBurnIn.Shift(1, 0), CompanionBurnIn.shiftAt(CompanionBurnIn.SHIFT_PERIOD_MS))
    }

    @Test fun shiftVisitsEveryPointOfTheGridOnceAndRepeats() {
        val period = CompanionBurnIn.SHIFT_PERIOD_MS
        val cycle = (0 until 9).map { CompanionBurnIn.shiftAt(it * period) }
        assertEquals(9, cycle.toSet().size)
        assertTrue(cycle.all { it.x in -1..1 && it.y in -1..1 })
        assertEquals(cycle, (9 until 18).map { CompanionBurnIn.shiftAt(it * period) })
        // Neighbouring positions are one step apart at most: no jump across the grid
        (cycle + cycle.first()).zipWithNext().forEach { (a, b) -> assertTrue(Math.abs(a.x - b.x) <= 1 && Math.abs(a.y - b.y) <= 1) }
    }

    @Test fun shiftIgnoresANegativeClock() {
        assertEquals(CompanionBurnIn.Shift(0, 0), CompanionBurnIn.shiftAt(-5))
    }

    // ---- Idle dimming (the setting) ----

    private val on1 = CompanionDim.Policy(enabled = true, minutes = 1)

    @Test fun dimmingDefaultsToOnAfterOneMinute() {
        assertEquals(CompanionDim.Policy(true, 1), CompanionDim.Policy())
        assertEquals(60_000L, CompanionDim.Policy().delayMs)
    }

    @Test fun dimsExactlyAfterTheChosenDelayWithoutATouch() {
        for (minutes in CompanionDim.MINUTES) {
            val policy = CompanionDim.Policy(true, minutes)
            val delay = minutes * 60_000L
            assertEquals(delay, policy.delayMs)
            assertFalse(CompanionDim.dimmed(policy, 1_000, 1_000 + delay - 1))
            assertTrue(CompanionDim.dimmed(policy, 1_000, 1_000 + delay))
            // A touch restarts the timeout
            assertFalse(CompanionDim.dimmed(policy, 1_000 + delay, 1_000 + delay + 10))
        }
    }

    @Test fun neverDimsWhileTheSettingIsOffWhateverTheDelayAndTheRest() {
        for (minutes in CompanionDim.MINUTES) {
            val off = CompanionDim.Policy(false, minutes)
            assertNull(off.delayMs)
            assertFalse(CompanionDim.dimmed(off, 0, Long.MAX_VALUE / 2))
        }
    }

    @Test fun theDelayStepsThroughTheFourChoicesAndWraps() {
        assertEquals(listOf(1, 2, 5, 10), CompanionDim.MINUTES)
        assertEquals(2, CompanionDim.step(1, +1))
        assertEquals(5, CompanionDim.step(2, +1))
        assertEquals(10, CompanionDim.step(5, +1))
        assertEquals(1, CompanionDim.step(10, +1))
        assertEquals(10, CompanionDim.step(1, -1))
        assertEquals(on1.minutes, CompanionDim.step(CompanionDim.step(1, +1), -1))
    }

    @Test fun anUnknownDelayStepsFromTheFirstChoice() {
        assertEquals(2, CompanionDim.step(3, +1))
    }

    // ---- Statistics throttle ----

    @Test fun throttleLetsTheFirstThroughAndAtMostTwoPerSecond() {
        val throttle = StatsThrottle()
        assertTrue(throttle.accept(10_000))
        assertFalse(throttle.accept(10_100))
        assertFalse(throttle.accept(10_499))
        assertTrue(throttle.accept(10_500))
        assertFalse(throttle.accept(10_600))
        assertTrue(throttle.accept(11_000))
    }

    @Test fun throttleCountsFromTheLastAcceptedSnapshotNotTheLastOffered() {
        val throttle = StatsThrottle()
        assertTrue(throttle.accept(0))
        // Offered every 100 ms for 2 s: 4 get through
        assertEquals(4, (1..20).count { throttle.accept(it * 100L) })
    }

    @Test fun throttleRestarts() {
        val throttle = StatsThrottle()
        assertTrue(throttle.accept(0))
        throttle.reset()
        assertTrue(throttle.accept(1))
    }

    // ---- Buttons ----

    @Test fun buttonsFollowWhatRunsOnThePc() {
        assertEquals(listOf(ShellButton.START, ShellButton.GAME_SETTINGS), shellButtons(running = false, otherRunning = false))
        assertEquals(listOf(ShellButton.RESUME, ShellButton.GAME_SETTINGS), shellButtons(running = true, otherRunning = false))
        assertEquals(
            listOf(ShellButton.RESUME_OTHER, ShellButton.QUIT_AND_START, ShellButton.GAME_SETTINGS),
            shellButtons(running = false, otherRunning = true),
        )
        // This game running wins over "another game": a PC runs one game
        assertEquals(listOf(ShellButton.RESUME, ShellButton.GAME_SETTINGS), shellButtons(running = true, otherRunning = true))
    }

    // ---- Impact ----

    // ---- Readout ----

    @Test fun readoutFormatsTheStatisticsLikeThePanel() {
        val stats = StreamStats(1920, 1080, 119.94f, 120f, 119.9f, "HEVC", true, "decoder", null, 0f, 5, 1, 2.14f, 0f, -1f, -1f, -1f, 4400f)
        val readout = StatsReadout.of(stats)
        assertEquals("119.9", readout.fps)
        assertEquals("5 ms", readout.network)
        assertEquals("2.1 ms", readout.decode)
        assertEquals("1920 \u00d7 1080 \u00b7 120 FPS \u00b7 HEVC HDR", readout.picture)
    }

    @Test fun readoutBeforeTheFirstSnapshotIsDashes() {
        assertEquals(StatsReadout.EMPTY, StatsReadout.of(null))
        assertNull(StatsReadout.EMPTY.picture)
    }

    @Test fun sliderSnapsToTheStepAndStaysInRange() {
        assertEquals(5, snapSliderValue(0f, 5, 100, 5))
        assertEquals(100, snapSliderValue(1f, 5, 100, 5))
        assertEquals(100, snapSliderValue(3f, 5, 100, 5))
        assertEquals(5, snapSliderValue(-1f, 5, 100, 5))
        assertEquals(55, snapSliderValue(.52f, 5, 100, 5))
        assertEquals(151, snapSliderValue(.5f, 1, 300, 1))
    }
}
