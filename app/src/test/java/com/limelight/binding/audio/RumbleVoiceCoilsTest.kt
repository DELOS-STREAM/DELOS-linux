package com.limelight.binding.audio

import com.limelight.utils.RumblePresets
import com.limelight.utils.RumbleTranslator
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

class RumbleVoiceCoilsTest {
    @Test fun `carriers are 80 and 160 Hz with silent speaker channels`() {
        val samples = ShortArray(4800 * 4)
        RumbleVoiceCoilWaveform().render(samples, 65535, 65535)
        var leftCrossings = 0
        var rightCrossings = 0
        for (frame in 0 until 4800) {
            assertEquals(0, samples[frame * 4].toInt())
            assertEquals(0, samples[frame * 4 + 1].toInt())
            if (frame >= 48) {
                val left = (sin(2 * PI * 80 * frame / 48000) * 32767).roundToInt()
                val right = (sin(2 * PI * 160 * frame / 48000) * 32767).roundToInt()
                assertTrue(abs(left - samples[frame * 4 + 2]) <= 1)
                assertTrue(abs(right - samples[frame * 4 + 3]) <= 1)
            }
            if (frame > 0) {
                if (samples[(frame - 1) * 4 + 2] <= 0 && samples[frame * 4 + 2] > 0) leftCrossings++
                if (samples[(frame - 1) * 4 + 3] <= 0 && samples[frame * 4 + 3] > 0) rightCrossings++
            }
        }
        assertEquals(8, leftCrossings)
        assertEquals(16, rightCrossings)
    }

    @Test fun `amplitudes scale independently and a change ramps over one millisecond`() {
        val samples = ShortArray(240 * 4)
        val wave = RumbleVoiceCoilWaveform()
        wave.render(samples, 32768, 16384)
        for (frame in 0 until 240) {
            val ramp = minOf(frame + 1, 48) / 48.0
            val left = (sin(2 * PI * 80 * frame / 48000) * 32767 * 32768 / 65535 * ramp).roundToInt()
            val right = (sin(2 * PI * 160 * frame / 48000) * 32767 * 16384 / 65535 * ramp).roundToInt()
            assertTrue(abs(left - samples[frame * 4 + 2]) <= 1)
            assertTrue(abs(right - samples[frame * 4 + 3]) <= 1)
        }
        assertFalse(wave.silent)
        wave.render(samples, 0, 0)
        assertTrue(wave.silent)
        for (frame in 48 until 240) {
            assertEquals(0, samples[frame * 4 + 2].toInt())
            assertEquals(0, samples[frame * 4 + 3].toInt())
        }
        wave.render(samples, 0, 0)
        assertArrayEquals(ShortArray(samples.size), samples)
    }

    @Test fun `five millisecond chunks preserve carrier phase`() {
        val full = ShortArray(2400 * 4)
        RumbleVoiceCoilWaveform().render(full, 65535, 32768)
        val wave = RumbleVoiceCoilWaveform()
        val chunk = ShortArray(240 * 4)
        val joined = ShortArray(full.size)
        repeat(10) { index ->
            wave.render(chunk, 65535, 32768)
            chunk.copyInto(joined, index * chunk.size)
        }
        assertArrayEquals(full, joined)
    }

    @Test fun `zero motors and zero intensity produce silence`() {
        val samples = ShortArray(240 * 4) { 123 }
        val wave = RumbleVoiceCoilWaveform()
        wave.render(samples, 0, 0)
        assertArrayEquals(ShortArray(samples.size), samples)
        val level = RumbleTranslator.motor(65535, RumblePresets.HAPTIC.profile, RumbleTranslator.State(), 0)
        val muted = RumbleTranslator.intensity(level, 0) * 257
        wave.render(samples, muted, muted)
        assertArrayEquals(ShortArray(samples.size), samples)
    }

    @Test fun `Haptic envelope transient and intensity reach PCM unchanged`() {
        val state = RumbleTranslator.State()
        val profile = RumblePresets.HAPTIC.profile
        val attack = RumbleTranslator.motor(0x4000, profile, state, 0)
        assertEquals(165, attack)
        assertEquals(attack, RumbleTranslator.motor(0x4000, profile, state, 39))
        val held = RumbleTranslator.motor(0x4000, profile, state, 40)
        assertEquals(127, held)
        val scaled = RumbleTranslator.intensity(held, 50) * 257
        val samples = ShortArray(1200 * 4)
        RumbleVoiceCoilWaveform().render(samples, scaled, 0)
        val peak = (samples.indices.filter { it % 4 == 2 }).maxOf { abs(samples[it].toInt()) }
        assertTrue(abs(peak - 32767 * 63 / 255) <= 1)
        assertTrue(samples.indices.filter { it % 4 == 3 }.all { samples[it].toInt() == 0 })
    }

    @Test fun `only enabled USB DualSense PC Haptic without native waveform synthesizes`() {
        // Exhaust all six decisions, not just one negative example per condition.
        for (mask in 0 until 64) {
            val usb = mask and 1 != 0
            val pc = mask and 2 != 0
            val feel = mask and 4 != 0
            val enabled = mask and 8 != 0
            val native = mask and 16 != 0
            val audio = mask and 32 != 0
            assertEquals("decision mask $mask", mask == 47,
                RumbleVoiceCoils.shouldSynthesize(usb, pc, feel, enabled, native, audio))
        }
    }

    @Test fun `native arrival disables synthesis even when later packets are silent`() {
        var nativeReceived = false
        assertTrue(RumbleVoiceCoils.shouldSynthesize(true, true, true, true, nativeReceived, true))
        nativeReceived = true
        repeat(3) {
            assertFalse(RumbleVoiceCoils.shouldSynthesize(true, true, true, true, nativeReceived, true))
        }
    }
}
