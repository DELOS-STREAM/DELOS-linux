// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.diag.DiagLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The diagnostic log's watch of the controllers (DELOS-STREAM/DELOS-linux#49): each change once, never at every poll. */
class InputWatchdogTest {
    @Test fun aLoopThatKeepsBeatingIsNeverReported() {
        val watch = StallWatch(limitMs = 2_000)
        for (now in 0L..10_000L step 500) assertNull(watch.check(now, lastBeat = now - 4))
    }

    @Test fun aStallIsReportedOnceAndItsEndOnceWithHowLongTheLoopStoodStill() {
        val watch = StallWatch(limitMs = 2_000)
        assertNull(watch.check(now = 1_500, lastBeat = 1_000))
        assertEquals(StallWatch.Change.Stalled(2_000), watch.check(now = 3_000, lastBeat = 1_000))
        assertNull("Still stuck: told once", watch.check(now = 3_500, lastBeat = 1_000))
        assertNull(watch.check(now = 60_000, lastBeat = 1_000))
        assertEquals(StallWatch.Change.Recovered(60_004), watch.check(now = 61_000, lastBeat = 61_004))
        assertNull("Beating again", watch.check(now = 61_500, lastBeat = 61_496))
        assertEquals("A later stall is told again", StallWatch.Change.Stalled(2_500), watch.check(now = 64_000, lastBeat = 61_500))
    }

    @Test fun aBacklogInSdlsQueueIsToldOnceWithWhatFillsItAndOnceWhenItClears() {
        val lines = ArrayList<Pair<DiagLevel, String>>()
        val watch = SdlQueueWatch { level, line -> lines += level to line }
        watch.note(intArrayOf(0))
        watch.note(intArrayOf(3, 0x200, 3))
        assertTrue("A few leftovers are no backlog", lines.isEmpty())
        watch.note(intArrayOf(600, 0x1100, 598, 0x200, 2))
        watch.note(intArrayOf(1000, 0x1100, 998, 0x200, 2))
        assertEquals(1, lines.size)
        assertEquals(DiagLevel.WARN, lines[0].first)
        assertTrue(lines[0].second, lines[0].second.contains("0x1100 x598, 0x200 x2"))
        watch.note(intArrayOf(0))
        watch.note(intArrayOf(0))
        assertEquals(DiagLevel.INFO, lines.last().first)
        assertEquals(2, lines.size)
    }

    @Test fun aShutDownQueueIsTold() {
        val lines = ArrayList<String>()
        val watch = SdlQueueWatch { _, line -> lines += line }
        watch.note(null)
        assertTrue("No SDL: nothing to tell", lines.isEmpty())
        watch.note(intArrayOf(-1))
        watch.note(intArrayOf(-1))
        assertEquals(1, lines.size)
        assertTrue(lines[0], lines[0].contains("shut down"))
    }
}
