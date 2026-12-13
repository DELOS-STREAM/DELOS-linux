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
        /** False while the writes fail (a frame refused while the last one is still pending). */
        var accepting = true
        var silentCalls = 0
        val answered = mutableListOf<Int>()
        override fun send(report: ByteArray): Boolean { sent += report; return accepting }
        override fun startTicks() { ticking = true }
        override fun stopTicks() { ticking = false }
        override fun silent() { silentCalls++ }
        override fun answering(unanswered: Int) { answered += unanswered }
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
    fun aPadThatStopsAnsweringIsReportedOnceAndKeepsGettingFrames() {
        stream.setLevels(200, 200)
        repeat(20) { stream.tick() }
        assertEquals(21, transport.sent.size)
        assertArrayEquals(RazerHaptics.report(200, 200), transport.sent.last())
        assertTrue(transport.ticking)
        assertEquals(1, transport.silentCalls)
        assertEquals(0, transport.deadCalls)
    }

    /**
     * A Kishi V3 Pro XL stopped answering everything after a few changes of its own vibration strength and woke when a stick
     * moved (iPad, 2026-12-13); the stream had given up after ten frames, so the pad stayed still until it was replugged.
     */
    @Test
    fun aPadThatPausesRumblesAgainWithItsNextEcho() {
        stream.setLevels(200, 200)
        repeat(5) { tickAndEcho() }
        // A second of rumble without an answer, the writes failing
        transport.accepting = false
        repeat(33) { stream.tick() }
        transport.accepting = true
        stream.setLevels(90, 40)
        tickAndEcho()
        assertEquals(listOf(34), transport.answered)
        assertArrayEquals(RazerHaptics.report(90, 40), transport.sent.last())
        repeat(50) { tickAndEcho() }
        assertTrue(transport.ticking)
        assertEquals(1, transport.silentCalls)
        assertEquals(0, transport.deadCalls)
        // The next pause is reported again
        repeat(RazerHaptics.SILENT_AFTER_UNANSWERED + 1) { stream.tick() }
        assertEquals(2, transport.silentCalls)
    }

    @Test
    fun aPadSilentThroughTenSecondsOfRumbleIsReportedForRepluggingOncePerSilence() {
        stream.setLevels(200, 200)
        repeat(RazerHaptics.DEAD_AFTER_UNANSWERED + 100) { stream.tick() }
        assertEquals(1, transport.deadCalls)
        assertTrue(transport.ticking)
        // A rumble that stops and starts again in the same silence is not reported again
        stream.setLevels(0, 0)
        stream.setLevels(200, 200)
        assertEquals(1, transport.deadCalls)
        // Once the pad has answered, a new long silence is
        stream.echo()
        repeat(RazerHaptics.DEAD_AFTER_UNANSWERED + 1) { stream.tick() }
        assertEquals(2, transport.deadCalls)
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

    /** A click of two frames. */
    private val click = RazerHaptics.clickFrames(RazerClickKind.FIRM, true)

    private fun assertSent(vararg reports: ByteArray) {
        assertEquals(reports.size, transport.sent.size)
        reports.forEachIndexed { i, report -> assertArrayEquals(report, transport.sent[i]) }
    }

    @Test
    fun aClickWhileIdlePlaysItsFramesBackToBackAndTheSilentFrame() {
        assertEquals(2, click.size)
        stream.playOnce(click)
        assertSent(click[0])
        assertTrue(transport.ticking)
        tickAndEcho()
        assertSent(*click)
        tickAndEcho()
        assertSent(*click, RazerHaptics.silentReport())
        assertFalse(transport.ticking)
        tickAndEcho()
        assertEquals(3, transport.sent.size)
    }

    @Test
    fun aClickDuringRumbleTakesItsFramesAndTheRumbleGoesOn() {
        stream.setLevels(128, 128)
        stream.playOnce(click)
        tickAndEcho()
        tickAndEcho()
        tickAndEcho()
        val rumble = RazerHaptics.report(128, 128)
        assertSent(rumble, *click, rumble)
        assertTrue(transport.ticking)
    }

    @Test
    fun aRumbleStoppingBeforeAWaitingClickStillPlaysIt() {
        stream.setLevels(128, 128)
        stream.playOnce(click)
        stream.setLevels(0, 0)
        tickAndEcho()
        tickAndEcho()
        tickAndEcho()
        assertSent(RazerHaptics.report(128, 128), *click, RazerHaptics.silentReport())
        assertFalse(transport.ticking)
    }

    @Test
    fun aNewerClickReplacesTheFramesStillWaiting() {
        val tick = RazerHaptics.clickFrames(RazerClickKind.TICK, true)
        stream.playOnce(click)
        stream.playOnce(tick)
        tickAndEcho()
        tickAndEcho()
        assertSent(click[0], *tick, RazerHaptics.silentReport())
    }

    @Test
    fun aClosedStreamPlaysNoClick() {
        stream.close()
        stream.playOnce(click)
        assertTrue(transport.sent.isEmpty())
    }
}
