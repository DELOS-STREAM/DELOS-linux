package com.limelight.binding.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioStallsTest {
    /** Packets of 5 ms for [seconds], with a pause of [pauseMs] at the end of every second; its packets come at once after it. */
    private fun AudioStalls.run(from: Int, seconds: Int, pauseMs: Int) {
        for (second in 0 until seconds) for (ms in 0 until 1000 step 5) {
            val came = if (pauseMs > 5 && ms >= 1000 - pauseMs) 995 else ms
            packet((from + second) * 1000L + came)
        }
    }

    @Test fun pausesThatRepeatAreCoveredUntilTheyStop() {
        val stalls = AudioStalls()
        stalls.run(0, 2, 110)
        assertEquals("two are chance", 0, stalls.reserveMs)
        stalls.run(2, 3, 110)
        assertTrue("${stalls.reserveMs}", stalls.reserveMs in 110..125)
        stalls.run(5, 25, 0)
        assertTrue(stalls.reserveMs > 0)
        stalls.run(30, 10, 0)
        assertEquals(0, stalls.reserveMs)
    }

    @Test fun aSteadyNetworkAndOutagesKeepNoSoundBack() {
        for (pause in listOf(0, 25, 400)) assertEquals("$pause ms", 0, AudioStalls().apply { run(0, 20, pause) }.reserveMs)
    }

    @Test fun theReserveHasALimit() = assertEquals(150, AudioStalls().apply { run(0, 5, 190) }.reserveMs)

    /** An output with a blocking write plays from the queue through a pause: the packets are taken evenly, and only the queue tells. */
    @Test fun aPauseIsSeenBehindABlockingWrite() {
        val stalls = AudioStalls()
        for (second in 0 until 4) for (ms in 0 until 1000 step 5) stalls.packet(second * 1000L + ms, if (ms in 885..990) 110 - (ms - 880) else 110)
        assertTrue("${stalls.reserveMs}", stalls.reserveMs in 110..130)
    }
}
