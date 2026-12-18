package com.limelight.binding.input.razer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * DualSense haptics as Kishi V3 Pro XL Sensa HD frames: synthetic 6 kHz units through [SensaAnalyser] and
 * [RazerHapticsStream]. Ported 1:1 from DELOS for Apple's SensaAnalyserTests.swift.
 */
class SensaAnalyserTest {
    /** Builds stereo units from a per-sample function: by default 6 kHz units of 90 frames (15 ms, as a PS5 sends them). */
    private class Signal(val rate: Double = SensaAnalyser.INPUT_RATE, val framesPerUnit: Int = 90) {
        var sample = 0
        fun units(count: Int, value: (Double) -> Pair<Double, Double>): List<ByteArray> = List(count) {
            val pcm = ByteArray(framesPerUnit * 4)
            for (f in 0 until framesPerUnit) {
                val (left, right) = value(sample / rate)
                for ((k, v) in listOf(left, right).withIndex()) {
                    val s = v.coerceIn(-32768.0, 32767.0).roundToInt()
                    pcm[f * 4 + k * 2] = (s and 0xFF).toByte()
                    pcm[f * 4 + k * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                }
                sample++
            }
            pcm
        }
    }

    private fun sine(hertz: Double, amplitude: Double): (Double) -> Double = { t -> amplitude * sin(2 * PI * hertz * t) }

    /** Plays [units] two per frame, as a 30 ms tick takes them; returns every frame. */
    private fun play(analyser: SensaAnalyser, units: List<ByteArray>): List<SensaFrame> =
        units.chunked(2).map { chunk -> chunk.forEach { analyser.feed(it) }; analyser.nextFrame() }

    @Test fun aSineFindsItsFrequencyIndex() {
        for (hertz in listOf(50.0, 80.0, 105.0, 130.0, 180.0, 250.0, 300.0, 380.0)) {
            val frames = play(SensaAnalyser(), Signal().units(12) { t -> sine(hertz, 8000.0)(t) to sine(hertz, 6000.0)(t) })
            val expected = RazerHaptics.frequencyIndex(hertz)
            for (frame in frames.takeLast(2)) {
                for (pair in frame.left + frame.right) {
                    assertTrue("$hertz Hz gave index ${pair.frequency}, expected $expected", abs(pair.frequency - expected) <= 1)
                    assertTrue(pair.amplitude > 0)
                }
            }
        }
    }

    @Test fun theIndexFormulaIsTheMeasuredOne() {
        assertEquals(0, RazerHaptics.frequencyIndex(29.49))
        assertEquals(10, RazerHaptics.frequencyIndex(59.0))
        assertEquals(94, RazerHaptics.frequencyIndex(303.0))
        assertEquals(127, RazerHaptics.frequencyIndex(399.3))
        assertEquals(127, RazerHaptics.frequencyIndex(1000.0))
        assertEquals(0, RazerHaptics.frequencyIndex(10.0))
        assertEquals(215.9, RazerHaptics.hertz(64), 0.1)
    }

    @Test fun theAmplitudeCurveUsesFourToFortyAndCompressesTheTop() {
        assertEquals(0, RazerHaptics.amplitudeCode(0.0))
        assertEquals(4, RazerHaptics.amplitudeCode(0.001))
        assertEquals(40, RazerHaptics.amplitudeCode(0.85))
        assertEquals(63, RazerHaptics.amplitudeCode(1.0))
        assertEquals(63, RazerHaptics.amplitudeCode(2.0))
        val codes = (1..20).map { RazerHaptics.amplitudeCode(it * 0.05) }
        assertEquals(codes.sorted(), codes)
    }

    @Test fun theEnvelopeFollowsEachKeyframe() {
        // 7.5 ms steps of a 100 Hz tone rising 2000, 4000, 6000, 8000 in every 30 ms
        val frames = play(SensaAnalyser(), Signal().units(16) { t ->
            val step = (t * 1000 / 7.5).toInt() % 4
            val level = sine(100.0, (step + 1) * 2000.0)(t)
            level to level
        })
        for (frame in frames.takeLast(4)) {
            val amplitudes = frame.left.map { it.amplitude }
            assertTrue("$amplitudes", amplitudes == amplitudes.sorted() && amplitudes.toSet().size == 4)
        }
    }

    @Test fun pulsesInsideAFrameStayPulses() {
        // On for 7.5 ms, off for 7.5 ms: keyframes 1 and 3 vibrate, 2 and 4 are silent
        val frames = play(SensaAnalyser(), Signal().units(16) { t ->
            val on = (t * 1000 / 7.5).toInt() % 2 == 0
            (if (on) sine(130.0, 8000.0)(t) else 0.0) to 0.0
        })
        for (frame in frames.takeLast(4)) {
            assertTrue(frame.left[0].amplitude > 0 && frame.left[2].amplitude > 0)
            assertTrue(frame.left[1].amplitude == 0 && frame.left[3].amplitude == 0)
            assertTrue(frame.right.all { it.amplitude == 0 })
        }
    }

    @Test fun anOnsetKicksAtTheStrongestLowPoint() {
        val analyser = SensaAnalyser()
        val signal = Signal()
        play(analyser, signal.units(8) { 0.0 to 0.0 })
        val frame = play(analyser, signal.units(2) { t -> sine(300.0, 4000.0)(t) to 0.0 })[0]
        val kick = RazerHaptics.frequencyIndex(SensaResponse.MICROPHONE.strongest(0, 40.0, 160.0))
        assertEquals(kick, frame.left[0].frequency)
        assertTrue(frame.left[0].amplitude > frame.left[3].amplitude)
    }

    @Test fun silenceAndFaintNoiseAreGated() {
        val analyser = SensaAnalyser()
        val signal = Signal()
        for (unit in signal.units(4) { 0.0 to 0.0 }) assertFalse(analyser.feed(unit))
        assertFalse(analyser.nextFrame().audible())
        // Under 1 % of full level
        for (unit in signal.units(4) { t -> sine(100.0, 60.0)(t) to 0.0 }) assertFalse(analyser.feed(unit))
        assertFalse(analyser.nextFrame().audible())
        assertFalse(analyser.nextFrame().audible())
        assertTrue(analyser.isIdle)
    }

    @Test fun unitsThatStopFadeOutWithinTwoFrames() {
        val analyser = SensaAnalyser()
        val frames = play(analyser, Signal().units(6) { t -> sine(60.0, 8000.0)(t) to 0.0 })
        assertTrue(frames.all { it.audible() })
        // No more units: two frames hold the last level, fading, then silence
        val held = analyser.nextFrame()
        assertTrue(held.audible())
        assertTrue(held.left[3].amplitude < held.left[0].amplitude)
        analyser.nextFrame()
        assertFalse(analyser.nextFrame().audible())
        assertTrue(analyser.isIdle)
    }

    @Test fun theStrengthScalesAndZeroSilences() {
        fun amplitudes(strength: Int): List<Int> {
            val analyser = SensaAnalyser()
            analyser.strength = strength
            return play(analyser, Signal().units(8) { t -> sine(80.0, 4000.0)(t) to 0.0 }).last().left.map { it.amplitude }
        }
        val full = amplitudes(100)
        val half = amplitudes(50)
        assertTrue(full.zip(half).all { (f, h) -> f > h && h > 0 })
        assertTrue(amplitudes(0).all { it == 0 })
    }

    @Test fun everyFramePassesTheIpadDriversValidator() {
        val random = Random(7)
        val units = Signal().units(60) { t ->
            (sine(70 + 300 * t, 9000.0)(t) + random.nextInt(-3000, 3001)) to sine(250.0, 20000 * sin(t * 7))(t)
        }
        for (frame in play(SensaAnalyser(), units)) {
            assertTrue(isStreamFrame(RazerHaptics.report(frame.left, frame.right)))
            assertTrue(decode(frame.twoBandReport())!!.all { it.size == 2 })
        }
        // Out-of-range keyframes are clamped, missing ones silent
        assertTrue(isStreamFrame(RazerHaptics.report(arrayOf(RazerPair(99, 300)), arrayOf(RazerPair(-1, -5)))))
        assertTrue(isStreamFrame(RazerHaptics.silentReport()))
    }

    @Test fun keyframesAreWrittenInOrder() {
        val pairs = arrayOf(RazerPair(63, 10), RazerPair(0, 35), RazerPair(32, 94), RazerPair(1, 127))
        val report = RazerHaptics.report(pairs, pairs.reversedArray())
        val reader = BitReader(report.copyOfRange(5, 20))
        assertEquals(30, reader.read(7))
        for (channel in listOf(pairs, pairs.reversedArray())) {
            assertEquals(1, reader.read(1))
            for (pair in channel) {
                assertEquals(pair.amplitude, reader.read(6))
                assertEquals(pair.frequency, reader.read(7))
            }
            assertEquals(0, reader.read(2))
        }
    }

    @Test fun theDeepBodyPlaysUnderTheDetailAsASecondBand() {
        // A 300 Hz tone has no low content: the detail keeps 300 Hz, the body plays at the channel's strongest low point
        val frame = play(SensaAnalyser(), Signal().units(8) { t -> sine(300.0, 8000.0)(t) to sine(300.0, 8000.0)(t) }).last()
        val bands = decode(frame.twoBandReport())!!
        val detail = RazerHaptics.frequencyIndex(300.0)
        val low = RazerHaptics.frequencyIndex(95.0)
        for (channel in bands) {
            assertTrue(channel[0].all { abs(it.frequency - detail) <= 1 && it.amplitude > 0 })
            assertTrue(channel[1].all { it.frequency <= low && it.amplitude > 0 })
            // Under the detail, not over it
            assertTrue(channel[0].zip(channel[1]).all { (d, b) -> d.amplitude >= b.amplitude })
        }
    }

    @Test fun lowContentGivesTheBodyItsOwnPitch() {
        val frame = play(SensaAnalyser(), Signal().units(8) { t ->
            (6000 * sin(2 * PI * 300 * t) + 5000 * sin(2 * PI * 70 * t)) to 0.0
        }).last()
        assertTrue(frame.leftBody.all { abs(it.frequency - RazerHaptics.frequencyIndex(70.0)) <= 2 && it.amplitude > 0 })
        assertTrue(frame.left.all { abs(it.frequency - RazerHaptics.frequencyIndex(300.0)) <= 1 })
        assertTrue(frame.rightBody.all { it.amplitude == 0 })
    }

    @Test fun theDriverTakesOneOrTwoBandsAndNothingElse() {
        val pairs = Array(4) { RazerPair(20, 40) }
        assertTrue(isStreamFrame(RazerHaptics.report(arrayOf(pairs, pairs), arrayOf(pairs))))
        assertTrue(isStreamFrame(RazerHaptics.report(arrayOf(pairs, pairs), arrayOf(pairs, pairs))))
        assertFalse(isStreamFrame(RazerHaptics.report(arrayOf(pairs, pairs, pairs), arrayOf(pairs))))
        val wrongLength = RazerHaptics.report(arrayOf(pairs, pairs), arrayOf(pairs, pairs))
        wrongLength[1] = 0x13
        assertFalse(isStreamFrame(wrongLength))
        val transient = RazerHaptics.report(pairs, pairs)
        transient[19] = (transient[19].toInt() or 0x08).toByte() // the right channel's transients bit: bit 116 of the frame (7 + 2 × 55 - 1)
        assertFalse(isStreamFrame(transient))
    }

    /** A PC's Vibepollo units (48 kHz, 240 frames every 5 ms) play as the same keyframes as a console's 6 kHz units. */
    @Test fun aPcsFortyEightKilohertzUnitsPlayAsAConsolesDo() {
        for (hertz in listOf(60.0, 130.0, 300.0)) {
            fun lastFrame(signal: Signal, unitsPerFrame: Int): SensaFrame {
                val analyser = SensaAnalyser()
                val rate = signal.rate.toInt()
                var frame = analyser.nextFrame()
                repeat(6) {
                    signal.units(unitsPerFrame) { t -> sine(hertz, 8000.0)(t) to 0.0 }.forEach { analyser.feed(it, rate) }
                    frame = analyser.nextFrame()
                }
                return frame
            }
            val console = lastFrame(Signal(), 2)
            val pc = lastFrame(Signal(48000.0, 240), 6)
            val expected = RazerHaptics.frequencyIndex(hertz)
            assertTrue(pc.left.all { abs(it.frequency - expected) <= 1 && it.amplitude > 0 })
            assertTrue(pc.left.zip(console.left).all { (p, c) -> abs(p.amplitude - c.amplitude) <= 2 })
            assertTrue(pc.right.all { it.amplitude == 0 })
        }
    }

    // The stream

    private class FakeTransport : RazerHapticsStream.Transport {
        val sent = mutableListOf<ByteArray>()
        var ticking = false
        override fun send(report: ByteArray): Boolean { sent += report; return true }
        override fun startTicks() { ticking = true }
        override fun stopTicks() { ticking = false }
        override fun silent() {}
        override fun answering(unanswered: Int) {}
        override fun dead() {}
    }

    @Test fun aWaveformStreamsFramesAndStopsWithOneSilentFrame() {
        val transport = FakeTransport()
        val stream = RazerHapticsStream(transport)
        val signal = Signal()
        // Silent units send nothing
        for (unit in signal.units(4) { 0.0 to 0.0 }) stream.playWaveform(unit, 6000, 100)
        assertTrue(transport.sent.isEmpty() && !transport.ticking)
        val units = signal.units(8) { t -> sine(60.0, 8000.0)(t) to sine(300.0, 8000.0)(t) }
        for (pair in units.indices step 2) {
            stream.playWaveform(units[pair], 6000, 100)
            stream.playWaveform(units[pair + 1], 6000, 100)
            if (transport.ticking) stream.tick()
        }
        assertTrue(transport.ticking)
        val playing = transport.sent.size
        assertTrue(playing >= 4)
        val silent = RazerHaptics.silentReport()
        assertTrue(transport.sent.all { isStreamFrame(it) && !it.contentEquals(silent) })
        // Units stop: the held level fades, then one silent frame and no more ticks
        repeat(4) { if (transport.ticking) stream.tick() }
        assertFalse(transport.ticking)
        assertArrayEquals(silent, transport.sent.last())
        assertTrue(transport.sent.size <= playing + 3)
        val count = transport.sent.size
        stream.tick()
        for (unit in signal.units(2) { 0.0 to 0.0 }) stream.playWaveform(unit, 6000, 100)
        assertEquals(count, transport.sent.size)
    }

    @Test fun levelsZeroDoNotCutAPlayingWaveform() {
        val transport = FakeTransport()
        val stream = RazerHapticsStream(transport)
        for (unit in Signal().units(2) { t -> sine(100.0, 8000.0)(t) to 0.0 }) stream.playWaveform(unit, 6000, 100)
        stream.setLevels(0, 0)
        assertTrue(transport.ticking)
        assertFalse(transport.sent.last().contentEquals(RazerHaptics.silentReport()))
    }

    @Test fun bothKishisHaveSensa() {
        assertTrue(RazerHaptics.hasSensa(RazerHaptics.VENDOR_ID, RazerHaptics.PRODUCT_KISHI_V3_PRO))
        assertTrue(RazerHaptics.hasSensa(RazerHaptics.VENDOR_ID, RazerHaptics.PRODUCT_KISHI_V3_PRO_XL))
        assertTrue(RazerHaptics.hasSensa(RazerHaptics.VENDOR_ID, RazerHaptics.PRODUCT_KISHI_V3_PRO_XL_APPLE))
        assertFalse(RazerHaptics.hasSensa(0x1532, 0x0a00))
        assertFalse(RazerHaptics.hasSensa(0x054C, 0x0CE6))
    }

    @Test fun theResponseTableInterpolatesAndCapsItsGain() {
        val response = SensaResponse(arrayOf(
            arrayOf(SensaResponse.Anchor(50.0, 0.0), SensaResponse.Anchor(200.0, -12.0)),
            arrayOf(SensaResponse.Anchor(50.0, -6.0)),
        ), 1.0, 2.0)
        assertEquals(-6.0, response.decibels(0, 100.0), 1e-9)
        assertEquals(0.0, response.decibels(0, 20.0), 0.0)
        assertEquals(-12.0, response.decibels(0, 400.0), 0.0)
        assertEquals(10.0.pow(6.0 / 20), response.gain(1, 80.0), 1e-9)
        assertEquals(2.0, response.gain(0, 400.0), 0.0)
        assertEquals(1.0, response.gain(0, 50.0), 0.0)
    }

    // The driver's rules

    private class BitReader(val bytes: ByteArray) {
        var bit = 0
        fun read(count: Int): Int {
            var value = 0
            repeat(count) {
                value = value shl 1 or ((bytes[bit / 8].toInt() shr (7 - bit % 8)) and 1)
                bit++
            }
            return value
        }
    }

    /**
     * `isStreamFrame` of the iPad's driver (DELOS for Apple's Driver/KishiDriver.cpp): 64 bytes, the stream header with a
     * length byte that counts the frame's bytes, duration 30, per channel one or two bands of four pairs, no transients,
     * zeros after.
     */
    private fun isStreamFrame(report: ByteArray): Boolean = decode(report) != null

    /** The bands of each channel of a frame the driver accepts, null when it refuses it. */
    internal fun decode(report: ByteArray): List<List<List<RazerPair>>>? {
        if (report.size != 64 || report[0].toInt() != 0x02 || report[2].toInt() != 0 || report[3].toInt() != 1 || report[4].toInt() != 0x0E) return null
        val reader = BitReader(report.copyOfRange(5, 64))
        if (reader.read(7) != 30) return null
        val channels = mutableListOf<List<List<RazerPair>>>()
        repeat(2) {
            if (reader.read(1) != 1) return null
            val bands = mutableListOf<List<RazerPair>>()
            do {
                if (bands.size >= 2) return null
                bands += List(4) { RazerPair(reader.read(6), reader.read(7)) }
            } while (reader.read(1) == 1)
            if (reader.read(1) != 0) return null
            channels += bands
        }
        val bytes = (reader.bit + 7) / 8
        if (report[1].toInt() != 4 + bytes || reader.read(bytes * 8 - reader.bit) != 0) return null
        if ((5 + bytes until 64).any { report[it].toInt() != 0 }) return null
        return channels
    }
}
