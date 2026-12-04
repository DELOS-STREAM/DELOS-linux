package com.limelight.binding.audio

import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class DualSenseSamplesTest {
    private fun pcm(vararg samples: Int): ByteArray = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
        samples.forEach { putShort(it.toShort()) }
    }.array()

    private fun silentSpeakers(out: ShortArray, frames: Int = out.size / 4) {
        repeat(frames) { i -> assertEquals(0, out[i * 4].toInt()); assertEquals(0, out[i * 4 + 1].toInt()) }
    }

    @Test fun `console haptics upsample eightfold into actuators three and four at unity gain`() {
        val samples = DualSenseSamples()
        val out = samples.upsample(pcm(8000, -16000))
        assertEquals(32, out.size)
        silentSpeakers(out)
        repeat(8) { i ->
            assertEquals((i + 1) * 1000, out[i * 4 + 2].toInt())
            assertEquals((i + 1) * -2000, out[i * 4 + 3].toInt())
        }
        assertEquals(16000, samples.peak)
    }

    @Test fun `interpolation continues across units and reuses equal sized storage`() {
        val samples = DualSenseSamples()
        val first = samples.upsample(pcm(8000, -8000))
        val second = samples.upsample(pcm(0, 0))
        assertSame(first, second)
        assertEquals(7000, second[2].toInt())
        assertEquals(-7000, second[3].toInt())
        assertEquals(0, second[30].toInt())
        assertEquals(0, second[31].toInt())
        silentSpeakers(second)
    }

    @Test fun `native 48 kHz is not resampled amplified or sign swapped`() {
        val samples = DualSenseSamples()
        val out = samples.native(pcm(-32768, 32767, 0x1234, -2), 2)
        assertArrayEquals(shortArrayOf(0, 0, -32768, 32767, 0, 0, 0x1234, -2), out)
        assertSame(out, samples.native(pcm(1, 2), 1))
        assertEquals(1, out[2].toInt())
        assertEquals(2, out[3].toInt())
        silentSpeakers(out)
    }

    @Test fun `full scale interpolation never wraps and incomplete stereo pairs are ignored`() {
        val samples = DualSenseSamples()
        val first = samples.upsample(pcm(-32768, 32767) + byteArrayOf(1, 2, 3))
        assertEquals(32, first.size)
        assertEquals(-32768, first[30].toInt())
        assertEquals(32767, first[31].toInt())
        assertEquals(32768, samples.peak)
        val next = samples.upsample(pcm(32767, -32768))
        for (i in 0..7) {
            assertTrue(next[i * 4 + 2].toInt() in -32768..32767)
            assertTrue(next[i * 4 + 3].toInt() in -32768..32767)
        }
        assertEquals(32767, next[30].toInt())
        assertEquals(-32768, next[31].toInt())
        assertEquals(0, DualSenseSamples().upsample(byteArrayOf(1, 2, 3)).size)
    }
}
