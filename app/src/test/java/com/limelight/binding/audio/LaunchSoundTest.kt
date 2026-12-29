package com.limelight.binding.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

/** The game is heard only when its picture is seen, and never stays silent (owner, 2026-12-29). */
class LaunchSoundTest {
    private val s = 1_000_000_000L

    @Test fun itRisesEvenlyToTheEar() {
        for (from in listOf(0f, .36f, .66f)) {
            fun at(x: Float) = LaunchSound.rise(from + (1 - from) * x, from)
            assertEquals(0f, at(-.1f), 0f)
            assertEquals(0f, at(0f), 0f)
            assertEquals(1f, at(1f), 0f)
            assertEquals("half way half as loud", -10f, 20 * log10(at(.5f)), .1f)
            // Loudness: the amplitude to the power of .6
            val steps = (0..10).map { at(it / 10f).toDouble().pow(.6) }
            steps.zipWithNext { a, b -> assertEquals(.1, b - a, .001) }
        }
        assertEquals(1f, LaunchSound.rise(Float.NaN, .5f), 0f)
    }

    @Test fun aLoaderThatCannotDrawIsOverheardAfterItsBound() {
        // Hidden, in a small window, on a display that went, or made again: nobody opens it any more
        val hold = LaunchSound.hold()
        assertEquals("an XBOX sends its sound before the connection counts as standing", 0f, LaunchSound.gain(500 * s))
        hold.connected(1000 * s)
        hold.connected(1010 * s)
        assertEquals(0f, LaunchSound.gain(1000 * s + LaunchSound.LONGEST_NS - 1))
        assertEquals(1f, LaunchSound.gain(1000 * s + LaunchSound.LONGEST_NS))
    }

    @Test fun anEndedStreamStaysQuietAndHoldsNothingAfterwards() {
        val hold = LaunchSound.hold()
        hold.ends(10 * s)
        assertEquals(0f, LaunchSound.gain(11 * s))
        assertEquals(1f, LaunchSound.gain(10 * s + LaunchSound.ENDS_NS))
    }

    @Test fun aLoaderOfTheActivityBeforeHasNoSay() {
        val old = LaunchSound.hold()
        val now = LaunchSound.hold()
        old.full()
        assertEquals(0f, LaunchSound.gain(0))
        now.full()
        assertEquals(1f, LaunchSound.gain(0))
        now.opening(.1f, .5f)
        assertEquals("nothing takes it back", 1f, LaunchSound.gain(0))
    }

    @Test fun everyChannelRisesWithoutAStep() {
        for (channels in listOf(2, 6, 8)) {
            val hold = LaunchSound.hold()
            val fade = LaunchFade()
            fun block(frames: Int = 240) = ShortArray(frames * channels) { 20_000 }.also { fade.apply(it, channels, 48_000, 0) }
            assertTrue(block().all { it.toInt() == 0 })
            // Full at once, as after a quiet return: 50 ms long, in blocks of 5
            hold.full()
            var last = 0
            var frames = 0
            while (last < 20_000) {
                val out = block()
                for (f in 0 until 240) {
                    val now = out[f * channels].toInt()
                    assertTrue("$channels channels: $last to $now", now >= last && abs(now - last) <= 10)
                    for (c in 1 until channels) assertEquals(now, out[f * channels + c].toInt())
                    last = now
                }
                frames += 240
            }
            assertEquals(2400, frames)
            assertTrue(block().all { it.toInt() == 20_000 })
        }
    }

    @Test fun withoutALoaderNoSampleIsTouched() {
        LaunchSound.hold().full()
        val samples = shortArrayOf(1, -2, Short.MAX_VALUE, Short.MIN_VALUE)
        LaunchFade().apply(samples, 2, 48_000, 0)
        assertArrayEquals(shortArrayOf(1, -2, Short.MAX_VALUE, Short.MIN_VALUE), samples)
    }
}
