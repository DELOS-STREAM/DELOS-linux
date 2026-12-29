package com.limelight.binding.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AbStatsTest {
    private val second = 1_000_000_000L

    private fun window(released: Int, frameWaitMs: Float?, presentMs: Float?) = AbFrames.Window(
        second, released, released, 0, if (presentMs != null) released else 0, 0,
        StageSummary(released, 2f, 3f, 4f), StageSummary(released, 0.1f, 0.2f, 0.3f),
        frameWaitMs?.let { StageSummary(released, it, it * 2, it * 3) },
        presentMs?.let { StageSummary(released, it, it, it) }, presentMs?.let { StageSummary(released, it + 5, it + 6, it + 7) },
    )

    private val network = AbRecorder.Network(receivedFps = 60.0, lossPct = null, rttMs = 0, rttVarMs = 0, hostMs = null)

    @Test fun aSampleEveryFiveWindowsLeavesOutWhatWasNotMeasured() {
        val lines = ArrayList<String>()
        val recorder = AbRecorder(60.0, null) { lines += it }
        repeat(4) { recorder.window(window(60, 1f, null), network, 55f, nowNanos = (it + 1) * second) }
        assertTrue(lines.isEmpty())
        recorder.window(window(60, 3f, null), network, 55f, nowNanos = 5 * second)
        assertEquals(1, lines.size)
        val line = lines.single()
        assertTrue(line, line.startsWith("[A/B android] sample receivedFps=60.0 decodedFps=60.0 drawnFps=60.0 onePercentLowFps=55.0"))
        assertTrue(line, line.contains("frameWaitMs=1.40 frameWaitP95Ms=2.80"))
        // No presentation (the upscaler's output), no round trip, no loss figure: unavailable, so not in the line at all
        assertFalse(line, line.contains("presentMs"))
        assertFalse(line, line.contains("rttMs"))
        assertFalse(line, line.contains("lossPct"))
        assertFalse(line, line.contains("cpuPct"))
    }

    @Test fun theSummaryComesOnceWithDropsAndStalls() {
        val lines = ArrayList<String>()
        val recorder = AbRecorder(60.0, null) { lines += it }
        recorder.summary(drops = 3, nowNanos = second)
        assertTrue("nothing to summarise before a window", lines.isEmpty())
        // One window draws under half the stream's rate: a stall
        recorder.window(window(20, 1f, 8f), network, -1f, nowNanos = 2 * second)
        repeat(4) { recorder.window(window(60, 1f, 8f), network, -1f, nowNanos = (it + 3) * second) }
        recorder.summary(drops = 3, nowNanos = 11 * second)
        recorder.summary(drops = 4, nowNanos = 12 * second)
        val summary = lines.last()
        assertEquals(2, lines.size)
        assertTrue(summary, summary.startsWith("[A/B android] summary duration=10.0s samples=1 drops=3 stalls=1"))
        assertTrue(summary, summary.contains("presentMs.avg=8.00 presentMs.worst=8.00 toPresentMs.avg=13.0"))
        assertFalse("an unknown 1 % low is left out", summary.contains("onePercentLowFps"))
    }

    @Test fun aGameThatArrivesAtThirtyUnderSixtyIsNoStall() {
        val lines = ArrayList<String>()
        val recorder = AbRecorder(60.0, null) { lines += it }
        recorder.streamRate(30.0)
        repeat(5) { recorder.window(window(29, 1f, 8f), network, -1f, nowNanos = (it + 1) * second) }
        recorder.window(window(14, 1f, 8f), network, -1f, nowNanos = 6 * second)
        recorder.summary(drops = 0, nowNanos = 6 * second)
        assertTrue(lines.last(), lines.last().contains(" stalls=1"))
    }

    @Test fun theNetworkFiguresAreKeptWhenKnown() {
        val values = AbRecorder.values(window(60, null, null),
            AbRecorder.Network(receivedFps = null, lossPct = 0.5, rttMs = 4, rttVarMs = 1, hostMs = 2.5), 58f)
        assertNull(values["receivedFps"])
        assertNull(values["frameWaitMs"])
        assertEquals(0.5, values["lossPct"]!!, 1e-9)
        assertEquals(4.0, values["rttMs"]!!, 1e-9)
        assertEquals(1.0, values["rttVarMs"]!!, 1e-9)
        assertEquals(2.5, values["hostMs"]!!, 1e-9)
    }

    @Test fun theWorstSampleIsTheLowestRateAndTheHighestTime() {
        val summary = AbSummary()
        summary.add(mapOf("drawnFps" to 60.0, "frameWaitMs" to 1.0))
        summary.add(mapOf("drawnFps" to 50.0, "frameWaitMs" to 3.0))
        assertEquals(50.0, summary.worst("drawnFps")!!, 1e-9)
        assertEquals(3.0, summary.worst("frameWaitMs")!!, 1e-9)
        assertEquals(2.0, summary.average("frameWaitMs")!!, 1e-9)
    }

    @Test fun cpuTicksAreReadAfterTheCommandName() {
        // A command name may hold spaces and parentheses
        val stat = "1234 (Video (Renderer) x) S 1 2 3 4 5 6 7 8 9 10 150 50 0 0 20 0"
        assertEquals(200L, ProcessCpu.parseTicks(stat))
        assertNull(ProcessCpu.parseTicks("1234 (short) S 1 2"))
        assertEquals(50.0, ProcessCpu.percent(0, 100, 0, 2 * second, 100)!!, 1e-9)
        assertNull(ProcessCpu.percent(0, 100, 5, 5, 100))
    }
}
