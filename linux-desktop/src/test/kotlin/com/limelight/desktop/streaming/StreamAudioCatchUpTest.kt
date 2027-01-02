// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * [StreamAudioCatchUp] between a network that delivers 5 ms packets and the native output's queues, on a simulated clock: the stream
 * core's queue (cbAudioSubmit leaves out what [StreamAudioCatchUp.takes] refuses) and the sound server's (linux_audio_renderer.cpp:
 * 40 ms, playback starts with 20 ms, before which the sound waiting is unknown, a write waits for room).
 */
class StreamAudioCatchUpTest {
    private val perMs = 48

    /** What a replay heard: when the server ran dry (ms), the least sound waiting per second (ms), the packets whose length changed, those left out. */
    private class Heard(val dry: List<Int>, val lowest: List<Float>, val changed: Int, val skipped: Int)

    /** Packets sent every 5 ms arrive at [arrival] (ms); the server plays [drift] faster than they are sent. */
    private fun replay(seconds: Int, drift: Double = 0.0, refill: Boolean = true, arrival: (Int) -> Double): Heard {
        var now = 0
        val catchUp = StreamAudioCatchUp(perMs * 1000, 1) { now.toLong() }
        val core = ArrayDeque<ShortArray>()
        var blocked: ShortArray? = null
        var queued = 0
        var playing = false
        var ranDry = false
        var known = false
        var sent = 0
        var changed = 0
        var skipped = 0
        var played = 0
        val dry = ArrayList<Int>()
        val lowest = FloatArray(seconds) { Float.MAX_VALUE }
        while (now < seconds * 1000) {
            val block = ((now + 1) * perMs * (1 + drift)).toInt() - played
            played += block
            if (playing && queued < block) {
                playing = false
                ranDry = true
                queued = 0
                dry += now
            }
            if (playing) queued -= block
            // The audio thread takes each packet as it arrives, and those behind it once its write found room
            while (true) {
                val arrived = arrival(sent * 5) <= now
                if (arrived) core += ShortArray(5 * perMs) { tone(sent * 5 * perMs + it) }.also { sent++ }
                while (blocked != null || core.isNotEmpty()) {
                    var packet = blocked
                    if (packet == null) {
                        val decoded = core.removeFirst()
                        val pending = core.size * 5
                        if (!catchUp.takes(pending)) { skipped++; continue }
                        val backlog = queued / perMs.toFloat() + pending
                        lowest[now / 1000] = minOf(lowest[now / 1000], backlog)
                        packet = catchUp.play(decoded, if (known) backlog else -1f, if (refill) 5f else -1f, ranDry)
                        ranDry = false
                        if (packet !== decoded) changed++
                    }
                    blocked = packet
                    if (40 * perMs - queued < packet.size) break
                    queued += packet.size
                    blocked = null
                    if (queued >= 20 * perMs) { playing = true; known = true }
                }
                if (!arrived) break
            }
            now++
        }
        return Heard(dry, lowest.toList(), changed, skipped)
    }

    private fun tone(i: Int): Short = (6000 * sin(2 * PI * 440 * i / (perMs * 1000))).toInt().toShort()

    @Test fun an80MsStallIsCaughtUpWithinAboutFiveSecondsWithoutAGap() {
        val heard = replay(20) { if (it in 5000..5080) 5080.0 else it.toDouble() }
        assertTrue("dry only during the stall: ${heard.dry}", heard.dry.isNotEmpty() && heard.dry.all { it in 5000..5080 })
        assertTrue("the stall left its sound waiting: ${heard.lowest}", heard.lowest[6] > 50)
        for (second in 11 until 20) assertTrue("second $second: ${heard.lowest}", heard.lowest[second] in 5f..20f)
    }

    /** A short stall's sound waits in the sound server's queue alone. */
    @Test fun aStallThatOnlyFillsTheServersQueueIsCaughtUpToo() {
        val heard = replay(20) { if (it in 5000..5040) 5040.0 else it.toDouble() }
        assertTrue("the stall left its sound waiting: ${heard.lowest}", heard.lowest[6] in 25f..40f)
        assertTrue("dry only during the stall: ${heard.dry}", heard.dry.all { it in 5000..5040 })
        for (second in 11 until 20) assertTrue("second $second: ${heard.lowest}", heard.lowest[second] in 5f..20f)
    }

    @Test fun aCleanStreamIsNeverTouched() {
        assertEquals(0, replay(30) { it.toDouble() }.changed)
        // Up to 8 ms of jitter, the same every time
        assertEquals(0, replay(30) { it + 8 * abs(sin(it * .977)) }.changed)
    }

    /** A server whose clock runs faster than the PC's waits for 20 ms of sound each time it ran dry. */
    @Test fun aFasterClockIsNotHeard() {
        for (drift in listOf(.002, .0005)) {
            val jitter = { it: Int -> it + abs(sin(it * .977)) }
            val before = replay(120, drift, refill = false, arrival = jitter)
            val now = replay(120, drift, arrival = jitter)
            assertTrue("drift $drift: ${before.dry}", before.dry.size >= 2)
            assertEquals("drift $drift", emptyList<Int>(), now.dry)
            assertTrue("drift $drift: ${now.lowest}", now.lowest.drop(1).all { it < 25 })
        }
    }

    /** What is sent in the last 110 ms of a second comes at its end, for 20 s. */
    @Test fun repeatedPausesAreHeardOnlyUntilTheReserveIsThereAndTheSoundIsPromptAgainAfterThem() {
        val pauses = { it: Int -> if (it < 20_000 && it % 1000 > 890) (it / 1000 + 1) * 1000.0 else it.toDouble() }
        val heard = replay(70, arrival = pauses)
        assertTrue("dry: ${heard.dry}", heard.dry.isNotEmpty() && heard.dry.all { it < 5_000 })
        assertEquals("nothing is cut off when the reserve goes", replay(20, arrival = pauses).skipped, heard.skipped)
        assertTrue("${heard.lowest}", heard.lowest.last() < 30)
    }

    /** The game is not heard before it is seen (LaunchSound). */
    @Test fun aStartIsSilentBehindItsLoaderAndRisesWithTheOpening() {
        val hold = com.limelight.binding.audio.LaunchSound.hold()
        try {
            val catchUp = StreamAudioCatchUp(48_000, 2)
            fun loudest() = catchUp.play(ShortArray(480) { 10_000 }, 40f, 5f, false).maxOf { it.toInt() }
            assertEquals(0, loudest())
            hold.opening(.7f, .36f)
            repeat(20) { loudest() }
            assertTrue(loudest() in 1..9_999)
            hold.full()
            repeat(20) { loudest() }
            assertEquals(10_000, loudest())
        } finally {
            hold.full()
        }
    }
}
