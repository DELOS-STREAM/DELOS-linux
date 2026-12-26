package com.limelight.ps

import org.junit.Assert.assertEquals
import org.junit.Test

/** The repeats of a button packet (protocol notes 8.3) on a clock that only the test moves. */
class PsHistoryRepeatsTest {
    private var now = 0L
    private val tasks = ArrayList<Pair<Long, Runnable>>()
    private var sequence = 0
    private val sent = ArrayList<Pair<Long, Int>>()
    private val repeats = PsHistoryRepeats({ ms, task -> tasks += now + ms to task }, { sent += now to sequence })

    private fun press() {
        sequence++
        sent += now to sequence
        repeats.sent()
    }

    private fun runUntil(end: Long) {
        while (true) {
            val due = tasks.filter { it.first <= end }.minByOrNull { it.first } ?: break
            tasks.remove(due)
            now = due.first
            due.second.run()
        }
        now = end
    }

    @Test fun onePressGoesOutAgainAfter20And50And100MsWithItsOwnNumber() {
        press()
        runUntil(1000)
        assertEquals(listOf(0L to 1, 20L to 1, 50L to 1, 100L to 1), sent)
        assertEquals("nothing keeps running", 0, tasks.size)
    }

    @Test fun aNewerEventEndsTheOlderSeries() {
        press()
        runUntil(30)
        press()
        runUntil(1000)
        assertEquals(listOf(0L to 1, 20L to 1, 30L to 2, 50L to 2, 80L to 2, 130L to 2), sent)
    }

    @Test fun aTriggerPulledSmoothlyRepeatsOnlyItsLastValue() {
        repeat(50) { press(); runUntil(now + 4) }
        runUntil(1000)
        assertEquals(50 + 3, sent.size)
        assertEquals(listOf(216L to 50, 246L to 50, 296L to 50), sent.takeLast(3))
    }
}
