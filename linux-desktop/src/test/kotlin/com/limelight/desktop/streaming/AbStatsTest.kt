// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.desktop.WindowOptions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class AbStatsTest {
    @Test fun theSummaryAveragesEachMetricAndKeepsItsWorstSample() {
        val summary = AbSummary()
        summary.add(mapOf("drawnFps" to 60.0, "frameWaitMs" to 10.0, "cpuPct" to 40.0))
        summary.add(mapOf("drawnFps" to 50.0, "frameWaitMs" to 14.0))
        summary.add(emptyMap())
        assertEquals(2, summary.count)
        assertEquals(55.0, summary.average("drawnFps"))
        // Worst: the lowest frame rate, the highest wait; a metric only one sample had is that sample
        assertEquals(50.0, summary.worst("drawnFps"))
        assertEquals(14.0, summary.worst("frameWaitMs"))
        assertEquals(40.0, summary.average("cpuPct"))
        assertNull(summary.average("rttMs"))
        assertEquals("summary duration=12.5s samples=2 drops=3 stalls=1 drawnFps.avg=55.0 drawnFps.worst=50.0 frameWaitMs.avg=12.0 " +
            "frameWaitMs.worst=14.0 cpuPct.avg=40.0 cpuPct.worst=40.0", summary.line(12.5, 3, 1))
        assertEquals("summary duration=1.00s samples=2", summary.line(1.0, null, null).substringBefore(" drawnFps"))
    }

    @Test fun fiveSecondWindowsAverageAndCountStalls() {
        val windows = AbWindows(streamFps = 60.0)
        repeat(4) { assertNull(windows.add(mapOf("drawnFps" to 60.0, "decodeMs" to 2.0))) }
        // A second that drew fewer than half the stream's frames is a stall
        val sample = windows.add(mapOf("drawnFps" to 20.0, "decodeMs" to 7.0))!!
        assertEquals(52.0, sample.getValue("drawnFps"))
        assertEquals(3.0, sample.getValue("decodeMs"))
        assertEquals(1, windows.stalls)
        assertNull(windows.add(mapOf("drawnFps" to 60.0)))
    }

    @Test fun anUnavailableMetricDoesNotPullTheSampleDown() {
        val windows = AbWindows(streamFps = 60.0)
        // Two seconds decoded nothing (a stall): their decoding time is unavailable, not 0 ms
        windows.add(mapOf("drawnFps" to 60.0, "decodeMs" to 4.0))
        windows.add(mapOf("drawnFps" to 0.0))
        windows.add(mapOf("drawnFps" to 0.0))
        windows.add(mapOf("drawnFps" to 60.0, "decodeMs" to 4.0))
        val sample = windows.add(mapOf("drawnFps" to 60.0, "decodeMs" to 4.0))!!
        assertEquals(4.0, sample.getValue("decodeMs"))
        assertEquals(2, windows.stalls)
    }

    @Test fun cpuUseIsUserAndSystemTicksOverWallTime() {
        // A command with spaces and a parenthesis; utime 250, stime 50 (fields 14 and 15)
        val stat = "4242 (DELOS (main) x) S 1 2 3 4 5 6 7 8 9 10 250 50 0 0 20 0 30 0 99 0"
        assertEquals(300L, ProcessCpu.parseTicks(stat))
        assertNull(ProcessCpu.parseTicks("4242 (x) S 1 2"))
        // 150 ticks at 100 Hz in 5 s: 30 % of one core
        assertEquals(30.0, ProcessCpu.percent(300, 450, 0, 5_000_000_000, 100)!!, 1e-9)
        assertNull(ProcessCpu.percent(300, 450, 5, 5, 100))
    }

    @Test fun abStreamRunsOnlyTheDesktopForSeconds() {
        val run = WindowOptions.parse(arrayOf("--ab-stream", "120", "--fullscreen")).abStream!!
        assertEquals(120, run.seconds)
        assertEquals("Desktop", run.app)
        assertEquals(false, run.menu)
        assertEquals(true, WindowOptions.parse(arrayOf("--ab-stream", "30", "--ab-menu")).abStream!!.menu)
        assertNull(WindowOptions.parse(arrayOf("--fullscreen")).abStream)
    }

    @Test fun abStreamRefusesAnyOtherAppAndBadValues() {
        assertEquals("Returnal", WindowOptions.parse(arrayOf("--ab-stream", "60", "--app", "Returnal")).abStream!!.app)
        assertFailsWith<IllegalArgumentException> { WindowOptions.parse(arrayOf("--ab-stream", "60", "--app", " ")) }
        // The worker engine is gone: --engine is an unknown option now
        assertFailsWith<IllegalStateException> { WindowOptions.parse(arrayOf("--ab-stream", "60", "--engine", "worker")) }
        assertFailsWith<IllegalStateException> { WindowOptions.parse(arrayOf("--ab-stream")) }
        assertFailsWith<IllegalArgumentException> { WindowOptions.parse(arrayOf("--ab-stream", "2")) }
        // --app means nothing without a run
        assertFailsWith<IllegalArgumentException> { WindowOptions.parse(arrayOf("--app", "Desktop")) }
        assertFailsWith<IllegalArgumentException> { WindowOptions.parse(arrayOf("--ab-menu")) }
    }
}
