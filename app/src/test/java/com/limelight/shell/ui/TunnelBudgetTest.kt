package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TunnelBudgetTest {
    private val budget = TunnelBudget(ALL)
    private var now = 1_000_000_000L

    /**
     * A flight of [seconds] on a display of [hz], as the renderer's thread sees it: the window asks for a frame at every refresh, one that is
     * asked for while another one waits is left out. [cost]: what a frame takes, in ms, by its number and the particles. The counts drawn.
     */
    private fun fly(seconds: Float, hz: Int = 60, opening: Boolean = false, begin: Boolean = true, cost: (Int, Int) -> Float): List<Int> {
        if (begin) budget.begin()
        val refresh = 1_000_000_000L / hz
        val end = now + (seconds * 1e9f).toLong()
        val counts = ArrayList<Int>()
        var asked = now
        while (asked < end) {
            val start = maxOf(now, asked)
            // The first request after the last frame was taken stands; the later ones up to now were left out
            val left = (start - asked) / refresh
            budget.frame(start, left > 0, opening)
            counts += budget.count
            now = start + (cost(counts.size, budget.count) * 1e6f).toLong()
            asked += (left + 1) * refresh
        }
        now = maxOf(now, asked)
        return counts
    }

    private fun assertWhole(counts: List<Int>) {
        assertTrue(counts.all { it == ALL })
        assertFalse(budget.calm)
    }

    @Test fun aDeviceThatKeepsUpHasItAll() {
        assertWhole(fly(60f) { _, _ -> 5f })
        assertWhole(fly(60f) { _, _ -> 14f })
        assertWhole(fly(60f, hz = 120) { _, _ -> 5f })
    }

    @Test fun nowAndThenALateFrameTellsNothing() = assertWhole(fly(60f) { i, _ -> if (i % 20 == 0) 30f else 6f })

    @Test fun oneLongFrameTellsNothing() = assertWhole(fly(20f) { i, _ -> if (i == 200) 1_500f else 6f })

    @Test fun aColdShaderTellsNothing() = assertWhole(fly(20f) { i, _ -> if (i <= 3) 700f else 6f })

    @Test fun aBusyMomentNeverEndsTheTunnel() {
        // Nine tenths of a second at ten frames a second, again and again
        repeat(5) { fly(12f) { i, _ -> if (i in 200..208) 100f else 6f }; assertFalse(budget.calm) }
    }

    @Test fun aFastDisplayAloneNeverEndsTheTunnel() {
        // 70 frames a second on 120 Hz: fewer particles, as ever, but it flies
        assertEquals(ALL / 4, fly(60f, hz = 120) { _, _ -> 14f }.last())
        assertFalse(budget.calm)
    }

    @Test fun aSlowDisplayIsNotASlowTunnel() = assertWhole(fly(60f, hz = 24) { _, _ -> 20f })

    @Test fun fortyFramesASecondFlyWithFewerParticles() {
        assertEquals(ALL / 4, fly(60f) { _, _ -> 25f }.last())
        assertFalse(budget.calm)
    }

    @Test fun aSlowDeviceLosesParticlesInSmallStepsAndNoMoreThanItMust() {
        // It keeps up with 6000
        val counts = fly(30f) { _, count -> if (count > 6_000) 20f else 12f }
        assertTrue("never a visible jump", (listOf(ALL) + counts).zipWithNext().all { (a, b) -> b <= a && a - b <= ALL / 20 })
        assertTrue("${counts.last()}", counts.last() in 4_000..6_000)
        assertFalse(budget.calm)
    }

    @Test fun twentyFramesASecondFirstLoseTheParticlesThenTheTunnel() {
        fly(2.5f) { _, _ -> 50f }
        assertFalse("not before fewer particles were tried", budget.calm)
        fly(4f, begin = false) { _, _ -> 50f }
        assertTrue(budget.calm)
    }

    /** The particles were the cost: without them it holds. */
    @Test fun aDeviceThatFewerParticlesHelpKeepsItsTunnel() {
        fly(60f) { _, count -> if (count > 4_000) 50f else 15f }
        assertFalse(budget.calm)
    }

    @Test fun hundredsOfMillisecondsEndItSoon() {
        for ((ms, seconds) in listOf(100f to 3.5f, 187f to 4f, 450f to 6f)) {
            val slow = TunnelBudgetTest()
            slow.fly(1.5f) { _, _ -> ms }
            assertFalse("$ms ms: not at the first look", slow.budget.calm)
            slow.fly(seconds - 1.5f, begin = false) { _, _ -> ms }
            assertTrue("$ms ms", slow.budget.calm)
        }
    }

    @Test fun shortFlightsAddUp() {
        fly(2.5f) { _, _ -> 187f }
        assertFalse(budget.calm)
        fly(2.5f) { _, _ -> 187f }
        assertTrue(budget.calm)
    }

    @Test fun theNextFlightAfterOneGivenUpIsJudgedAnew() {
        fly(4f) { _, _ -> 187f }
        assertTrue(budget.calm)
        fly(2.5f) { _, _ -> 187f }
        assertFalse("one slow look of its own is not enough", budget.calm)
        budget.begin()
        fly(6f) { _, _ -> 5f }
        assertFalse(budget.calm)
        assertTrue(budget.held)
    }

    @Test fun onlyAFlightLongEnoughHasHeldThePace() {
        fly(1f) { _, _ -> 5f }
        assertFalse(budget.held)
        fly(4f, opening = true) { _, _ -> 5f }
        assertFalse("what has opened costs nothing", budget.held)
        fly(4f) { _, _ -> 187f }
        assertFalse(budget.held)
        fly(4f) { _, _ -> 14f }
        assertTrue(budget.held)
    }

    @Test fun neverInTheOpeningIntoTheStream() {
        fly(20f, opening = true) { _, _ -> 187f }
        assertFalse(budget.calm)
    }

    @Test fun theNextFlightTriesOneStepMoreAgain() {
        fly(60f) { _, _ -> 25f }
        assertEquals("not all at once", 4_545f, fly(3f) { _, _ -> 5f }.last().toFloat(), 100f)
        repeat(6) { budget.begin() }
        assertEquals("busy only for a while", ALL, budget.count)
    }

    private companion object {
        const val ALL = 12_000
    }
}
