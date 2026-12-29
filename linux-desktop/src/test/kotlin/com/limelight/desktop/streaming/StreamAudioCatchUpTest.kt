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
 * core's queue (cbAudioSubmit leaves out a packet with more than 40 ms behind it) and the sound server's (linux_audio_renderer.cpp:
 * 40 ms, playback starts with 20 ms, a write waits for room).
 */
class StreamAudioCatchUpTest {
    private val perMs = 48

    /** What a replay heard: when the server ran dry (ms), the least sound waiting per second (ms), the packets that were shortened. */
    private class Heard(val dry: List<Int>, val lowest: List<Float>, val changed: Int)

    /** Packets sent every 5 ms arrive at [arrival] (ms). */
    private fun replay(seconds: Int, arrival: (Int) -> Double): Heard {
        var now = 0
        val catchUp = StreamAudioCatchUp(perMs * 1000, 1) { now.toLong() }
        val core = ArrayDeque<ShortArray>()
        var blocked: ShortArray? = null
        var queued = 0
        var playing = false
        var ranDry = false
        var sent = 0
        var changed = 0
        val dry = ArrayList<Int>()
        val lowest = FloatArray(seconds) { Float.MAX_VALUE }
        while (now < seconds * 1000) {
            if (playing && queued < perMs) {
                playing = false
                ranDry = true
                queued = 0
                dry += now
            }
            if (playing) queued -= perMs
            // The audio thread takes each packet as it arrives, and those behind it once its write found room
            while (true) {
                val arrived = arrival(sent * 5) <= now
                if (arrived) core += ShortArray(5 * perMs) { tone(sent * 5 * perMs + it) }.also { sent++ }
                while (blocked != null || core.isNotEmpty()) {
                    var packet = blocked
                    if (packet == null) {
                        val decoded = core.removeFirst()
                        val pending = core.size * 5
                        if (pending > 40) continue
                        val backlog = queued / perMs.toFloat() + pending
                        lowest[now / 1000] = minOf(lowest[now / 1000], backlog)
                        packet = catchUp.play(decoded, backlog, ranDry)
                        ranDry = false
                        if (packet !== decoded) changed++
                    }
                    blocked = packet
                    if (40 * perMs - queued < packet.size) break
                    queued += packet.size
                    blocked = null
                    if (queued >= 20 * perMs) playing = true
                }
                if (!arrived) break
            }
            now++
        }
        return Heard(dry, lowest.toList(), changed)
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

    /** The game is not heard before it is seen (LaunchSound). */
    @Test fun aStartIsSilentBehindItsLoaderAndRisesWithTheOpening() {
        val hold = com.limelight.binding.audio.LaunchSound.hold()
        try {
            val catchUp = StreamAudioCatchUp(48_000, 2)
            fun loudest() = catchUp.play(ShortArray(480) { 10_000 }, 40f, false).maxOf { it.toInt() }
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
