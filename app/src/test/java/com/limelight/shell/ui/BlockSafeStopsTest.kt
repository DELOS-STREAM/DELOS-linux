package com.limelight.shell.ui

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Gradients never reach Skia with three or four intervals (DELOS-STREAM/DELOS-linux#12) and still look the same. */
class BlockSafeStopsTest {
    private val glow = Color(0xFFF7B731).copy(alpha = .45f)
    private val accent = Color(0xFFF7B731)
    private val accent2 = Color(0xFF7C5CFF)

    @Test fun thePortalRingsGlowGetsFiveIntervalsAndTheSameColours() {
        val ring = arrayOf(0f to Color.Transparent, .55f to Color.Transparent, .78f to glow, 1f to Color.Transparent)
        val safe = blockSafeStops(*ring)
        assertTrue("intervals: ${safe.size - 1}", safe.size - 1 >= 5)
        assertSameGradient(ring, safe, tolerance = 0f)
    }

    @Test fun implicitFlatEndsCountAndAreKept() {
        // The flash: Skia adds a flat transparent interval after .7
        val flash = arrayOf(0f to accent, .45f to accent2, .7f to Color.Transparent)
        val safe = blockSafeStops(*flash)
        assertTrue("intervals: ${safe.size - 1}", safe.size - 1 >= 5)
        assertEquals(0f, safe.first().first)
        assertEquals(1f, safe.last().first)
        assertSameGradient(flash, safe, tolerance = 0f)
    }

    @Test fun withoutAFlatIntervalTheMiddleStopLiesOnTheGradient() {
        val ribbon = arrayOf(0f to accent.copy(alpha = 0f), .3f to accent.copy(alpha = .3f), .7f to accent2.copy(alpha = .3f),
            1f to accent.copy(alpha = 0f))
        val safe = blockSafeStops(*ribbon)
        assertTrue("intervals: ${safe.size - 1}", safe.size - 1 >= 5)
        // A stop's colour is stored in 8 bits a channel
        assertSameGradient(ribbon, safe, tolerance = 1f / 255f)
    }

    @Test fun twoAndFiveIntervalsStayAsTheyAre() {
        val two = arrayOf(0f to glow, .75f to Color.Transparent)
        assertTrue(blockSafeStops(*two).contentEquals(two))
        val five = arrayOf(0f to Color.Transparent, .2f to glow, .4f to Color.Transparent, .6f to glow, .8f to Color.Transparent,
            1f to glow)
        assertTrue(blockSafeStops(*five).contentEquals(five))
    }

    /** Skia's colour of [stops] at 0–1: clamped at the ends, channel by channel in between (unpremultiplied). */
    private fun colourAt(stops: Array<out Pair<Float, Color>>, t: Float): FloatArray {
        if (t <= stops.first().first) return channels(stops.first().second)
        for (i in 0 until stops.size - 1) {
            val (p0, c0) = stops[i]
            val (p1, c1) = stops[i + 1]
            if (t <= p1 && p1 > p0) {
                val f = (t - p0) / (p1 - p0)
                val a = channels(c0)
                val b = channels(c1)
                return FloatArray(4) { a[it] + (b[it] - a[it]) * f }
            }
        }
        return channels(stops.last().second)
    }

    private fun channels(c: Color) = floatArrayOf(c.red, c.green, c.blue, c.alpha)

    private fun assertSameGradient(before: Array<out Pair<Float, Color>>, after: Array<out Pair<Float, Color>>, tolerance: Float) {
        for (step in 0..1000) {
            val t = step / 1000f
            val a = colourAt(before, t)
            val b = colourAt(after, t)
            for (ch in 0 until 4) assertEquals("t=$t channel $ch", a[ch], b[ch], tolerance + 1e-5f)
        }
    }
}
