package com.limelight.shell.side

import androidx.compose.runtime.BroadcastFrameClock
import com.limelight.shell.side.PlatformSide.PC
import com.limelight.shell.side.PlatformSide.PLAYSTATION
import com.limelight.shell.side.PlatformSide.XBOX
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The backgrounds' change between three sides: only the topmost one fades, over an opaque one, so the dark base never shows through. */
class SideFadesTest {
    private val clock = BroadcastFrameClock()
    private val scope = CoroutineScope(Dispatchers.Unconfined + clock)
    private var now = 0L
    private var turn: Job? = null

    private fun SideFades.turn(side: PlatformSide, millis: Int = 700) { turn?.cancel(); turn = scope.launch { turnTo(side, millis) } }
    private fun run(millis: Int, each: () -> Unit = {}) = repeat(millis / 10) { now += 10_000_000; clock.sendFrame(now); each() }
    private fun SideFades.alphas() = PlatformSide.entries.map(::alpha)

    /** Going down from the top there is an opaque layer before the base, with at most one half-transparent one over it. */
    private fun SideFades.assertNoGap(message: String) {
        val top = PlatformSide.entries.reversed().map(::alpha).filter { it > 0f }
        assertEquals("$message: ${alphas()}", 1f, top.dropWhile { it < 1f }.first(), 0f)
        assertTrue("$message: ${alphas()}", top.takeWhile { it < 1f }.size <= 1)
    }

    @Test fun everyChangeFadesOneLayerOverAnOpaqueOne() {
        for (from in PlatformSide.entries) for (to in PlatformSide.entries) if (from != to) {
            val fades = SideFades(from)
            fades.turn(to)
            run(800) { fades.assertNoGap("$from to $to") }
            assertEquals("$from to $to", PlatformSide.entries.map { if (it == to || it == PC) 1f else 0f }, fades.alphas())
            // The others are gone, not drawn under it
            assertEquals("$from to $to", to != PC, fades.covered(PC))
        }
    }

    @Test fun thePcAndPlayStationFadeAsTheyAlwaysDid() {
        val fades = SideFades(PC)
        fades.turn(PLAYSTATION)
        run(350)
        val half = fades.alpha(PLAYSTATION)
        assertTrue("$half", half > .3f && half < .95f)
        assertFalse(fades.covered(PC))
        run(400)
        assertTrue(fades.covered(PC))
        fades.turn(PC)
        run(20)
        assertFalse(fades.covered(PC))
        run(750)
        assertEquals(0f, fades.alpha(PLAYSTATION), 0f)
    }

    @Test fun aTurnGoesOnFromWhatShows() {
        val fades = SideFades(PC)
        fades.turn(PLAYSTATION)
        run(300)
        val shown = fades.alpha(PLAYSTATION)
        fades.turn(PC)
        run(10)
        assertTrue(fades.alpha(PLAYSTATION) in .01f..shown)
        run(800)
        assertEquals(listOf(1f, 0f, 0f), fades.alphas())
        fades.turn(XBOX)
        run(300)
        fades.turn(PLAYSTATION)
        run(900)
        assertEquals(listOf(1f, 1f, 0f), fades.alphas())
    }

    @Test fun withoutTimeItIsThereAtOnce() {
        val fades = SideFades(PC)
        fades.turn(XBOX, 0)
        assertEquals(listOf(1f, 0f, 1f), fades.alphas())
        fades.turn(PLAYSTATION, 0)
        assertEquals(listOf(1f, 1f, 0f), fades.alphas())
    }

    @Test fun aSwipeMovesEachBackgroundWithItsPage() {
        for ((position, alphas) in listOf(0f to listOf(1f, 0f, 0f), .25f to listOf(1f, .25f, 0f), 1f to listOf(1f, 1f, 0f), 1.5f to listOf(1f, 1f, .5f), 2f to listOf(1f, 0f, 1f),
            // Round from the last side to the first and back: straight to it, the middle one never shows
            2.25f to listOf(1f, 0f, .75f), 3f to listOf(1f, 0f, 0f), -.25f to listOf(1f, 0f, .25f), -1f to listOf(1f, 0f, 1f)))
            assertEquals("$position", alphas, (0..2).map { SideFades.swiped(it, position, 3) })
        assertEquals(.75f, SideFades.swiped(1, 1.25f, 2), 0f)
        assertEquals(.25f, SideFades.swiped(1, -.25f, 2), 0f)
    }
}
