package com.limelight.binding.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** [AudioBacklog] between a network, the core's queue and both of AndroidAudioRenderer's outputs, on a simulated clock. */
class AudioBacklogTest {
    private val perMs = 48
    private val packetMs = 5

    /** From the second asked on: the silence heard, the biggest step between two samples; all along: packets left out; at the end: the sound waiting. */
    private class Heard(val silentMs: Float, val biggestStep: Int, val skipped: Int, val waitingMs: Float)

    /**
     * Plays a tone whose packets, sent every 5 ms, reach the core's queue at [arrival] (ms). The output takes [blockMs] at once, [drift] faster
     * than they are sent. AAudio ([track] false) has a ring of 180 ms; AudioTrack a buffer of two blocks, filled before it plays, and a write
     * waits for room in it.
     */
    private fun replay(
        seconds: Int, track: Boolean, drift: Double = 0.0, blockMs: Int = 5, refill: Boolean = true, listenFrom: Int = 5, arrival: (Int) -> Double,
    ): Heard {
        val backlog = AudioBacklog(perMs * 1000, 1)
        val capacity = (if (track) 2 * blockMs else 180) * perMs
        val sound = ShortArray((seconds + 2) * 1100 * perMs)
        var written = 0
        var read = 0
        var playing = !track
        var underrun = false
        var lowest = -1
        val core = ArrayDeque<Int>()
        var blocked = ShortArray(0)
        var sent = 0
        var readAt = blockMs.toDouble()
        var silent = 0
        var skipped = 0
        var step = 0
        var last = 0
        for (tick in 0 until seconds * 1000 * TICKS) {
            val now = tick / TICKS.toDouble()
            while (arrival(sent * packetMs) <= now) core += sent++
            while (true) {
                val fits = if (track) min(blocked.size, capacity - (written - read)) else blocked.size
                blocked.copyInto(sound, written, 0, fits)
                written += fits
                blocked = blocked.copyOfRange(fits, blocked.size)
                if (!track) read = max(read, written - capacity)
                if (written - read >= capacity) playing = true
                if (blocked.isNotEmpty() || core.isEmpty()) break
                val packet = core.removeFirst()
                val pendingMs = core.size * packetMs
                if (!backlog.takes(pendingMs, now.toLong())) { skipped++; continue }
                val samples = ShortArray(packetMs * perMs) { (8000 * sin(2 * PI * 330 * (packet * packetMs * perMs + it) / (perMs * 1000))).toInt().toShort() }
                val waiting = if (!track) lowest / perMs.toFloat() else if (read == 0) -1f else (written - read) / perMs.toFloat() + pendingMs
                blocked = backlog.play(samples, if (track) pendingMs.toFloat() else waiting, if (refill) waiting else -1f, blockMs.toFloat(),
                    if (track) underrun else lowest == 0, now.toLong())
                underrun = false
                lowest = -1
            }
            if (now < readAt) continue
            readAt += blockMs / (1 + drift)
            if (!playing || written == 0) continue
            val count = min(blockMs * perMs, written - read)
            val listening = now >= listenFrom * 1000
            for (i in 0 until blockMs * perMs) {
                val sample = if (i < count) sound[read + i].toInt() else 0
                if (listening) step = max(step, abs(sample - last))
                last = sample
            }
            read += count
            if (count < blockMs * perMs) {
                underrun = true
                if (listening) silent += blockMs * perMs - count
            }
            lowest = if (lowest < 0) written - read else min(lowest, written - read)
        }
        return Heard(silent / perMs.toFloat(), step, skipped, (written - read + blocked.size) / perMs.toFloat() + core.size * packetMs)
    }

    private fun late(jitterMs: Double): (Int) -> Double = { it + Random(it).nextDouble() * jitterMs }

    @Test fun aFasterClockIsNotHeard() {
        for (track in listOf(false, true)) for (drift in listOf(.002, .0005)) {
            val before = replay(40, track, drift, refill = false, arrival = late(1.0))
            val now = replay(40, track, drift, arrival = late(1.0))
            val case = "track $track, drift $drift: ${before.silentMs} ms of silence before, ${now.silentMs} now, step ${now.biggestStep}, ${now.waitingMs} ms wait"
            assertTrue(case, before.silentMs > 10 * drift / .0005)
            assertTrue(case, now.silentMs < before.silentMs / 20)
            // The tone itself moves by 345 from one sample to the next; a gap is a step of up to 8000
            assertTrue(case, now.biggestStep < 960)
            assertTrue(case, now.waitingMs < 25)
        }
    }

    @Test fun aShortBlockIsEnoughForALittleJitter() {
        val heard = replay(40, false, .002, blockMs = 2, arrival = late(1.0))
        assertTrue("${heard.silentMs} ms, ${heard.waitingMs} ms wait", heard.silentMs < 2 && heard.waitingMs < 15)
    }

    @Test fun anEvenClockGainsNoDelay() {
        for (track in listOf(false, true)) {
            val heard = replay(40, track, arrival = late(3.0))
            assertTrue("track $track: ${heard.silentMs} ms, ${heard.waitingMs} ms wait", heard.silentMs < 1 && heard.waitingMs < 25)
        }
    }

    /** What is sent in the last 110 ms of a second comes at its end, for [until] seconds. */
    private fun pauses(until: Int): (Int) -> Double = { if (it < until * 1000 && it % 1000 > 890) (it / 1000 + 1) * 1000.0 else it.toDouble() }

    @Test fun repeatedPausesAreHeardOnlyUntilTheReserveIsThere() {
        for (track in listOf(false, true)) {
            val heard = replay(60, track, listenFrom = 8, arrival = pauses(60))
            assertEquals("track $track", 0f, heard.silentMs, 0f)
        }
    }

    @Test fun afterThePausesTheSoundIsPromptAgainAndNothingIsCutOff() {
        for (track in listOf(false, true)) {
            val during = replay(20, track, arrival = pauses(20)).skipped
            val heard = replay(70, track, listenFrom = 8, arrival = pauses(20))
            val case = "track $track: ${heard.silentMs} ms of silence, step ${heard.biggestStep}, ${heard.skipped} packets left out, $during of them in the pauses, ${heard.waitingMs} ms wait"
            assertEquals(case, during, heard.skipped)
            assertEquals(case, 0f, heard.silentMs, 0f)
            assertTrue(case, heard.biggestStep < 960)
            assertTrue(case, heard.waitingMs < 45)
        }
    }

    @Test fun theLongerPacketRepeatsItsStart() {
        val packet = ShortArray(240 * 2) { (if (it % 2 == 0) it / 2 * 10 else -(it / 2) * 10).toShort() }
        val longer = AudioCut.add(packet, 2, AudioCut(100, 20, 1f))
        assertEquals(340 * 2, longer.size)
        assertArrayEquals(packet.copyOf(100 * 2), longer.copyOf(100 * 2))
        assertArrayEquals(packet.copyOfRange(20 * 2, 240 * 2), longer.copyOfRange(120 * 2, 340 * 2))
        // From the packet's own next sample to its start again
        assertTrue(longer[100 * 2] > 950 && longer[119 * 2] < 250)
        for (i in 0 until 340) assertEquals(-longer[i * 2], longer[i * 2 + 1].toInt())
    }

    private companion object { const val TICKS = 4 }
}
