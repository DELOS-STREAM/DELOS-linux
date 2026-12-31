package com.limelight.ps

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PsReconnectsTest {
    private var now = 1_000L
    private val reconnects = PsReconnects { now }

    /** The console takes each session and describes none within 10 s; what it takes to open one is time of its own. */
    @Test fun aSessionTheConsoleDoesNotDescribeLeavesTheNextOneItsWholeTime() {
        assertTrue(reconnects.begin(packetSeen = true, budgetMs = 20_000))
        now += 19_000
        reconnects.undescribed()
        now += 19_000
        assertTrue("the second session", reconnects.goesOn)
        reconnects.undescribed()
        now += 19_000
        assertTrue("the third session", reconnects.goesOn)
        reconnects.undescribed()
        now += 19_000
        assertFalse("not for ever", reconnects.goesOn)
    }

    @Test fun threeQuietSessionsEndTheStreamAndAPacketStartsTheCountAgain() {
        assertTrue(reconnects.begin(packetSeen = true, budgetMs = 20_000))
        repeat(2) { assertTrue(reconnects.begin(packetSeen = false, budgetMs = 20_000)) }
        assertFalse(reconnects.begin(packetSeen = false, budgetMs = 20_000))
        assertTrue(reconnects.begin(packetSeen = true, budgetMs = 20_000))
    }
}
