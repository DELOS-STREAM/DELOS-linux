package com.limelight.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A game's rumble stream in the diagnostic log: its start and end, and a summary of the values between (RumbleLogGate). */
class RumbleLogGateTest {
    @Test fun aLongRumbleLogsItsStartASummaryEveryWindowAndItsEnd() {
        val gate = RumbleLogGate(windowMs = 5_000)
        // Silence before the game rumbles writes nothing
        assertFalse(gate.record(0, 0))
        assertTrue(gate.record(100, 0x1400))
        assertNull(gate.summary(100, flush = true))
        // 60 values a second: counted, the summary is not due before the window ends
        var t = 100L
        repeat(299) { t += 16; assertFalse(gate.record(t, if (it == 7) 0xFFFF else 0x8000)); assertNull(gate.summary(t)) }
        t = 5_100
        assertFalse(gate.record(t, 0x8000))
        assertEquals("300 more event(s) in 5000 ms, max 65535", gate.summary(t))
        // The next window starts from that summary
        assertFalse(gate.record(t + 16, 0x2000))
        assertNull(gate.summary(t + 16))
        // The end: its pending count first, then its own line
        assertTrue(gate.record(t + 32, 0))
        assertEquals("1 more event(s) in 32 ms, max 8192", gate.summary(t + 32, flush = true))
        // Repeated zeros afterwards are neither lines nor counted
        assertFalse(gate.record(t + 48, 0))
        assertNull(gate.summary(t + 10_000, flush = true))
        // A new rumble starts with a line again
        assertTrue(gate.record(t + 20_000, 1))
    }
}
