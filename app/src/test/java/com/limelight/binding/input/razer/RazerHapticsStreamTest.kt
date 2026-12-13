package com.limelight.binding.input.razer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RazerHapticsStreamTest {
    private class FakeTransport : RazerHapticsStream.Transport {
        val sent = mutableListOf<ByteArray>()
        var ticking = false
        var deadCalls = 0
        override fun send(report: ByteArray): Boolean { sent += report; return true }
        override fun startTicks() { ticking = true }
        override fun stopTicks() { ticking = false }
        override fun dead() { deadCalls++ }
    }

    private val transport = FakeTransport()
    private val stream = RazerHapticsStream(transport)

    /** One 30 ms tick as the platform clock delivers it, and the pad's answer. */
    private fun tickAndEcho() {
        if (transport.ticking) stream.tick()
        stream.echo()
    }

    @Test
    fun nothingIsSentWhileIdle() {
        stream.setLevels(0, 0)
        stream.tick()
        stream.setLevels(3, 2) // below one 6-bit step: silence
        assertTrue(transport.sent.isEmpty())
        assertFalse(transport.ticking)
    }

    @Test
    fun rumbleStreamsFramesAndStopsWithOneSilentFrame() {
        stream.setLevels(128, 128)
        assertTrue(transport.ticking)
        repeat(3) { tickAndEcho() }
        stream.setLevels(0, 0)
        assertFalse(transport.ticking)
        assertEquals(5, transport.sent.size)
        transport.sent.take(4).forEach { assertArrayEquals(RazerHaptics.report(128, 128), it) }
        assertArrayEquals(RazerHaptics.silentReport(), transport.sent.last())
        // Idle again: a late tick and another zero send nothing
        stream.tick()
        stream.setLevels(0, 0)
        assertEquals(5, transport.sent.size)
    }

    @Test
    fun changedLevelsGoOutWithTheNextTick() {
        stream.setLevels(255, 0)
        stream.echo()
        stream.setLevels(64, 200)
        assertEquals(1, transport.sent.size)
        tickAndEcho()
        assertArrayEquals(RazerHaptics.report(64, 200), transport.sent.last())
    }

    @Test
    fun everyWriteIsAValidFrame() {
        stream.setLevels(300, -5)
        tickAndEcho()
        stream.setLevels(0, 0)
        transport.sent.forEach { report ->
            assertEquals(0x02, report[0].toInt())
            assertEquals(0x0e, report[4].toInt())
        }
        assertArrayEquals(RazerHaptics.report(255, 0), transport.sent.first())
    }

    @Test
    fun tenUnansweredFramesStopTheStreamForGood() {
        stream.setLevels(200, 200)
        repeat(20) { if (transport.ticking) stream.tick() }
        assertEquals(RazerHaptics.DEAD_AFTER_UNANSWERED, transport.sent.size)
        assertFalse(transport.ticking)
        assertEquals(1, transport.deadCalls)
        assertTrue(stream.isDead)
        // Dead until the pad is replugged (a new stream): nothing more is written, not even on a new rumble
        stream.echo()
        stream.setLevels(255, 255)
        assertEquals(RazerHaptics.DEAD_AFTER_UNANSWERED, transport.sent.size)
    }

    @Test
    fun answeredFramesKeepStreaming() {
        stream.setLevels(200, 200)
        repeat(50) { tickAndEcho() }
        assertTrue(transport.ticking)
        assertEquals(0, transport.deadCalls)
    }

    @Test
    fun closeWhileRumblingSendsTheSilentFrameAndNothingAfter() {
        stream.setLevels(100, 100)
        stream.close()
        assertFalse(transport.ticking)
        assertArrayEquals(RazerHaptics.silentReport(), transport.sent.last())
        val count = transport.sent.size
        stream.setLevels(255, 255)
        stream.tick()
        stream.close()
        assertEquals(count, transport.sent.size)
    }

    @Test
    fun closeWhileIdleSendsNothing() {
        stream.close()
        assertTrue(transport.sent.isEmpty())
    }
}
