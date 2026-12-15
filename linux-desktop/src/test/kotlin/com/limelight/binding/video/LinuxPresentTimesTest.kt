// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.function.LongUnaryOperator

/** The statistics overlay's present readings from the compositor's estimate (#162): trace, Render + sync and judder. */
class LinuxPresentTimesTest {
    private val ms = 1_000_000L

    /** The compositor shows a frame at the next 10 ms refresh after its swap. */
    private fun refreshEvery10Ms() = LongUnaryOperator { swapped -> (swapped / (10 * ms) + 1) * 10 * ms }

    @Test fun withoutAnEstimateNothingIsMeasured() {
        val presents = LinuxPresentTimes()
        presents.swapped(1, 0, 1 * ms, 2 * ms)
        assertNull(presents.take())
    }

    @Test fun eachSwapIsShownAtTheNextRefreshAndTimedFromItsDrawStart() {
        val presents = LinuxPresentTimes().apply { estimate = refreshEvery10Ms() }
        // Drawn at 1, 11 and 31 ms (the refresh at 30 ms was missed), each swapped 2 ms later: shown at 10, 20 and 40 ms
        presents.swapped(1, 0, 1 * ms, 3 * ms)
        presents.swapped(2, 0, 11 * ms, 13 * ms)
        presents.swapped(3, 0, 31 * ms, 33 * ms)
        val window = presents.take()!!
        assertArrayEquals(floatArrayOf(10f, 20f), window.intervalsMs, 1e-4f)
        // Draw start to present: 9 ms each
        assertEquals(9f, window.renderMs, 1e-4f)
        // The render time is the window's: the next window without frames has none, the trace stays
        val next = presents.take()!!
        assertEquals(-1f, next.renderMs)
        assertArrayEquals(floatArrayOf(10f, 20f), next.intervalsMs, 1e-4f)
    }

    @Test fun judderCountsTheMissedRefreshesPerSecond() {
        // At 100 fps: 10 + 20 + 10 ms holds one missed frame in 40 ms, 25 per second
        assertEquals(25f, LinuxPresentTimes.judderPerSecond(floatArrayOf(10f, 20f, 10f), 100)!!, 1e-4f)
        assertEquals(0f, LinuxPresentTimes.judderPerSecond(floatArrayOf(10f, 10f), 100)!!, 1e-4f)
        assertNull(LinuxPresentTimes.judderPerSecond(floatArrayOf(10f), 100))
        assertNull(LinuxPresentTimes.judderPerSecond(floatArrayOf(10f, 10f), 0))
    }
    @Test fun clientTimeRunsFromTheCompleteFrameToTheSwapAndCountsAPictureOnce() {
        val presents = LinuxPresentTimes().apply { estimate = refreshEvery10Ms() }
        presents.swapped(1, 14 * ms, 17 * ms, 18 * ms, 10 * ms)
        // Eight ms from the completed unit to the swap's return: neither the six ms from decoded availability nor the refresh at 20 ms
        assertEquals(8f, presents.take()!!.completeToSwapMs, 0.001f)
        presents.swapped(1, 14 * ms, 27 * ms, 28 * ms, 10 * ms)
        assertEquals(-1f, presents.take()!!.completeToSwapMs, 0f)
        presents.swapped(2, 34 * ms, 37 * ms, 38 * ms, 30 * ms)
        assertEquals(8f, presents.take()!!.completeToSwapMs, 0.001f)
    }

    @Test fun aVsyncSwapWithoutAnEstimateStillEndsTheClientTimeButLeavesNoTrace() {
        val presents = LinuxPresentTimes()
        presents.swapped(1, 14 * ms, 17 * ms, 25 * ms, 10 * ms)
        val window = presents.take()!!
        assertEquals(15f, window.completeToSwapMs, 0.001f)
        assertEquals(0, window.intervalsMs.size)
        assertEquals(-1f, window.renderMs)
    }

    @Test fun missingAndImpossibleCompletionTimesStayUnavailableForSdrAndHdr() {
        for (complete in listOf(0L, -1L, 18 * ms, 30 * ms)) {
            val presents = LinuxPresentTimes()
            presents.presented(1, 14 * ms, 17 * ms, 20 * ms, complete, 19 * ms)
            assertEquals(-1f, presents.take()!!.completeToSwapMs, 0f)
        }
        val hdr = LinuxPresentTimes()
        hdr.presented(1, 14 * ms, 17 * ms, 20 * ms, 10 * ms, 19 * ms)
        assertEquals(9f, hdr.take()!!.completeToSwapMs, 0.001f)
    }
}
