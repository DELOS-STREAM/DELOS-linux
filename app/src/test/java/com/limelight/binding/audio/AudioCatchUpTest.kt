package com.limelight.binding.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** [AudioCatchUp] between a network that delivers packets and an output that takes blocks of 4 ms, on simulated clocks. */
class AudioCatchUpTest {
    private val rate = 48000

    /** What a replay heard: the times the output ran dry, the lowest backlog per second, and whether any packet was changed. */
    private class Heard(val dry: List<Double>, val lowest: List<Float>, val changed: Int, val sound: ShortArray, val reportedMs: Int)

    /** Packets of [packetMs] arrive at [arrival] seconds; the ring holds at most 120 ms, as the AAudio one. */
    private fun replay(seconds: Int, packetMs: Int = 5, keepMs: Float = 10f, wave: (Int) -> Double = ::music, arrival: (Double) -> Double): Heard {
        val catchUp = AudioCatchUp(keepMs, rate, 1)
        val frames = rate * packetMs / 1000
        val block = rate * 4 / 1000
        val ring = ArrayDeque<Short>()
        val out = ArrayList<Short>()
        val dry = ArrayList<Double>()
        val lowest = FloatArray(seconds) { Float.MAX_VALUE }
        var low = -1
        var changed = 0
        var started = false
        var packet = 0
        var reported = 0
        for (read in 1..seconds * rate / block) {
            val now = read * block / rate.toDouble()
            while (arrival(packet * packetMs / 1000.0) <= now) {
                val samples = ShortArray(frames) { wave(packet * frames + it).toInt().toShort() }
                val played = catchUp.play(samples, low * 1000f / rate, low == 0, (now * 1000).toLong())
                low = -1
                reported += catchUp.takeFinishedMs()
                if (played !== samples) changed++
                for (s in played) ring.addLast(s)
                while (ring.size > rate * 120 / 1000) ring.removeFirst()
                packet++
                started = true
            }
            if (ring.size < block && started) dry += now
            repeat(minOf(block, ring.size)) { out += ring.removeFirst() }
            low = if (low < 0) ring.size else minOf(low, ring.size)
            val second = minOf(seconds - 1, now.toInt())
            lowest[second] = minOf(lowest[second], ring.size * 1000f / rate)
        }
        return Heard(dry, lowest.toList(), changed, out.toShortArray(), reported)
    }

    /** A chord with a bass note, about -12 dB. */
    private fun music(i: Int): Double {
        val t = i / rate.toDouble()
        return 3000 * sin(2 * PI * 110 * t) + 2500 * sin(2 * PI * 440 * t) + 1500 * sin(2 * PI * 1320 * t)
    }

    /** All packets of a stall from [start] on, [length] seconds long, arrive at its end. */
    private fun stall(sent: Double, start: Double, length: Double) = if (sent in start..start + length) start + length else sent

    @Test fun a80MsStallIsCaughtUpWithinAboutFiveSecondsWithoutAGap() {
        val heard = replay(20) { stall(it + .006, 5.0, .08) }
        assertTrue("dry only during the stall: ${heard.dry}", heard.dry.all { it < .1 || it in 5.0..5.09 })
        assertTrue("the stall left its backlog: ${heard.lowest}", heard.lowest[6] > 50)
        assertTrue("the log says what was removed: ${heard.reportedMs}", heard.reportedMs in 40..80)
        for (second in 11 until 20) assertTrue("second $second: ${heard.lowest[second]} ms", heard.lowest[second] in 5f..20f)
    }

    @Test fun aCleanStreamIsNeverTouched() {
        assertEquals(0, replay(30) { it }.changed)
        // Up to 8 ms of jitter, the same every time
        assertEquals(0, replay(30) { it + .008 * abs(sin(it * 977)) }.changed)
    }

    @Test fun withoutABacklogThePacketItselfComesBack() {
        val catchUp = AudioCatchUp(10f, rate, 2)
        val packet = ShortArray(480) { it.toShort() }
        for (ms in 0L..60_000L step 5) assertSame(packet, catchUp.play(packet, if (ms % 1000 == 0L) 15f else 60f, false, ms))
        assertSame("an unknown backlog changes nothing", packet, catchUp.play(packet, -1f, false, 70_000))
    }

    /** A network that stalls again and again needs the backlog: a few tries, then the stream keeps it for good. */
    @Test fun regularStallsKeepTheirBacklog() {
        fun gaps(period: Double): List<Double> = replay(300) { sent ->
            val since = (sent + .006) % period
            if (sent > period && since < .06) sent + .006 - since + .06 else sent + .006
        }.dry.filter { it > 1 }.fold(ArrayList()) { all, t -> if (all.isEmpty() || t - all.last() > .1) all += t; all }
        for (period in listOf(4.0, 10.0, 25.0)) {
            val gaps = gaps(period)
            assertTrue("every $period s: $gaps", gaps.size <= 4)
        }
    }

    @Test fun theChosenConsoleBufferStays() {
        // "High": six frames of 10 ms are kept, 60 ms are nothing to catch up with
        assertEquals(0, replay(20, packetMs = 10, keepMs = 60f) { stall(it, 5.0, .06) }.changed)
        val heard = replay(20, packetMs = 10, keepMs = 20f) { stall(it, 5.0, .08) }
        assertTrue(heard.changed > 0)
        assertTrue("${heard.lowest}", heard.lowest.takeLast(8).all { it in 14f..30f })
        assertTrue(heard.dry.all { it < 5.1 })
    }

    /** A cut leaves neither a click nor another pitch: no step larger than the tone's own, and the same number of periods a second. */
    @Test fun aCutIsNotHeardInATone() {
        for (tone in listOf(110.0, 440.0, 1000.0, 3000.0)) {
            val wave = { i: Int -> 8000 * sin(2 * PI * tone * i / rate) }
            val sound = replay(12, wave = wave) { stall(it, 2.0, .08) }.sound
            val after = sound.copyOfRange(rate * 3, sound.size)
            val steps = after.indices.drop(1).maxOf { abs(after[it] - after[it - 1]) }
            assertTrue("$tone Hz: step $steps", steps <= 8000 * 2 * PI * tone / rate * 1.25 + 180)
            if (tone < 440) continue // A period longer than a cut: the bass moves by part of a period, smoothly
            val periods = after.indices.drop(1).count { after[it - 1] < 0 && after[it] >= 0 }
            assertEquals("$tone Hz", tone * after.size / rate, periods.toDouble(), tone * .02 + 2)
        }
    }

    @Test fun everyChannelIsCutAtTheSamePlace() {
        val packet = ShortArray(480 * 2) { i -> (if (i % 2 == 0) 5000 else -5000).toShort() }
        val cut = AudioCut.find(packet, rate, 2, 40f)!!
        val shorter = AudioCut.apply(packet, 2, cut)
        assertEquals(packet.size - cut.frames * 2, shorter.size)
        assertTrue(cut.frames in 96..240)
        for (i in shorter.indices) assertEquals(if (i % 2 == 0) 5000f else -5000f, shorter[i].toFloat(), 1f)
        assertEquals("nothing under 2 ms is worth a cut", null, AudioCut.find(packet, rate, 2, 1.5f))
        assertEquals("a packet too short for a cut", null, AudioCut.find(ShortArray(2 * 150), rate, 2, 40f))
    }
}
