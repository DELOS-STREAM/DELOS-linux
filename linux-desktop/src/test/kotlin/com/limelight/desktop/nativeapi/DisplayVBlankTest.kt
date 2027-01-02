// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import org.junit.Assert.assertEquals
import org.junit.Test

/** The predicted refresh of a frame from the display's vblanks, for the statistics' present trace. */
class DisplayVBlankTest {
    @Test fun aFrameAfterTheLastVBlankIsShownAtTheNextOne() {
        assertEquals(110L, DisplayVBlank.firstAfter(last = 100, period = 10, now = 100))
        assertEquals(130L, DisplayVBlank.firstAfter(last = 100, period = 10, now = 125))
    }

    @Test fun aFrameTimedAfterNewerVBlanksKeepsItsOwnRefresh() {
        // The HDR window's frames are read up to a second after they were submitted: each keeps the refresh after its own submit,
        // not the newest vblank, or the trace becomes one spike per read and Render + sync about half a second
        assertEquals(100L, DisplayVBlank.firstAfter(last = 100, period = 10, now = 95))
        assertEquals(90L, DisplayVBlank.firstAfter(last = 100, period = 10, now = 85))
        assertEquals(90L, DisplayVBlank.firstAfter(last = 100, period = 10, now = 80))
        assertEquals(-890L, DisplayVBlank.firstAfter(last = 100, period = 10, now = -891))
    }

    /** Steam's frame limit changes the display's rate under a running stream; 60 Hz was no longer taken for a refresh of 90 Hz. */
    @Test fun thePeriodFollowsTheDisplayToAnotherRate() {
        for ((from, to) in listOf(90 to 60, 60 to 90, 120 to 60, 90 to 45, 60 to 60)) {
            val period = RefreshPeriod(1_000_000_000L / from)
            var time = 1_000_000_000L
            repeat(20) { time += 1_000_000_000L / from; period.tick(time) }
            repeat(5) { time += 1_000_000_000L / to; period.tick(time) }
            time += 1_000_000_000L / to
            assertEquals("$from to $to Hz", 1e9 / to, period.tick(time).toDouble(), 10_000.0)
        }
    }

    @Test fun missedVBlanksDoNotChangeThePeriod() {
        val nominal = 1_000_000_000L / 60
        val period = RefreshPeriod(nominal)
        var time = 1_000_000_000L
        for (k in 0 until 100) {
            time += nominal * if (k % 7 == 0) 3 else if (k % 5 < 2) 2 else 1
            assertEquals(nominal.toDouble(), period.tick(time).toDouble(), 10.0)
        }
    }
}
