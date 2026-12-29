// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.preferences.PreferenceConfiguration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A stream through [StreamPacing] as both windows drive it: a draw when a picture was decoded and one at [StreamPacing.nextDraw], each
 * for the first refresh whose deadline is ahead. The clock is simulated; jitter and phase are the same in every run.
 */
class StreamPacingTest {
    private class Shown(val steps: List<Int>, val dropped: Int) {
        /** Steps between shown pictures (in refreshes) other than [refreshes]: a picture shown too long or too short. */
        fun uneven(refreshes: Int) = steps.count { it != refreshes }
    }

    private fun run(mode: WindowPacingMode, fps: Int, hz: Int, jitterMs: Double, frames: Int = 900, setting: Int = fps, arriving: Int? = null): Shown {
        val pacing = StreamPacing<Long> { it }
        pacing.arrivalFps = { arriving }
        pacing.configure(mode, hz, setting, 4)
        val period = 1_000_000_000L / hz
        val frame = 1_000_000_000L / fps
        val grid = System.nanoTime()
        val shownAt = ArrayList<Long>()
        var drawnTotal = 0
        var next = Long.MAX_VALUE // The window's one-shot timer
        var free = grid // The drawing thread is busy until then
        fun draw(asked: Long) {
            val now = maxOf(asked, free)
            // PacedDraws.picture: the first refresh at least the slack away; the measured refreshes jitter a little
            val refresh = Math.floorDiv(now + StreamPacing.SLACK_NANOS - 1 - grid, period) + 1
            val present = grid + refresh * period + (refresh * 37 % 5 - 2) * 20_000L
            pacing.beginDraw(now, present, period)?.let { if (pacing.drawn(it) != null) { drawnTotal++; shownAt += refresh } }
            pacing.endDraw()
            free = now + 1_000_000L
            // Swing's timer: whole milliseconds, rounded up, and a little late
            next = pacing.nextDraw()?.let { free + maxOf(1L, (it - free + 999_999L) / 1_000_000L) * 1_000_000L + 200_000L } ?: Long.MAX_VALUE
        }
        for (k in 0 until frames) {
            // The host's clock drifts by one refresh over the run: every phase against the refresh comes up
            val decoded = grid + 50_000_000L + k * frame + k * period / frames + ((k * 7919L % 11 - 5) / 5.0 * jitterMs * 1e6).toLong()
            while (next < decoded) draw(next)
            val slot = pacing.writableSlot(0, 4, k % 4)
            if (slot >= 0) pacing.publish(k + 1L, slot, decoded, k * 1_000_000L / fps)
            draw(decoded + 300_000L)
        }
        while (next != Long.MAX_VALUE) draw(next)
        return Shown(shownAt.zipWithNext { a, b -> (b - a).toInt() }, frames - drawnTotal)
    }

    private fun assertEven(mode: WindowPacingMode, fps: Int, hz: Int, jitterMs: Double, unevenLimit: Int = 9) {
        val shown = run(mode, fps, hz, jitterMs)
        assertEquals(0, shown.dropped, "$fps FPS on $hz Hz, +-$jitterMs ms")
        assertTrue(shown.uneven(hz / fps) <= unevenLimit, "$fps FPS on $hz Hz, +-$jitterMs ms: ${shown.uneven(hz / fps)} uneven steps")
    }

    /** DELOS-android #324 in the DELOS and HDR windows: smooth camera pans keep every picture for the same time. */
    @Test fun balancedShowsEveryPictureEvenlyUnderJitter() {
        assertEven(WindowPacingMode.BALANCED, 60, 60, 2.0)
        assertEven(WindowPacingMode.BALANCED, 60, 60, 4.0)
        assertEven(WindowPacingMode.BALANCED, 90, 90, 2.0)
        assertEven(WindowPacingMode.BALANCED, 120, 120, 3.0)
        assertEven(WindowPacingMode.BALANCED, 60, 120, 4.0)
        // A refresh is only 4 ms here: a draw 0.3 ms after the decoder more often just misses one
        assertEven(WindowPacingMode.BALANCED, 60, 240, 4.0, unevenLimit = 18)
    }

    /** 60 FPS on 144 Hz: two and three refreshes in turn, never one or four. */
    @Test fun balancedAlternatesWhereTheRefreshIsNoMultipleOfTheStream() {
        val shown = run(WindowPacingMode.BALANCED, 60, 144, 2.0)
        assertEquals(0, shown.dropped)
        assertTrue(shown.steps.count { it !in 2..3 } <= 4, shown.steps.groupingBy { it }.eachCount().toString())
    }

    /** Balanced with FPS limit above the screen's rate runs as Balanced (StreamDisplayPlanner.java:296): a new picture every refresh. */
    @Test fun balancedWithFpsLimitShowsANewPictureEveryRefreshAboveTheScreensRate() {
        val (mode, fps) = WindowPacingMode.select(PreferenceConfiguration.FRAME_PACING_CAP_FPS, 120f, 60)
        assertEquals(WindowPacingMode.BALANCED to 120f, mode to fps)
        val shown = run(mode, 120, 60, 1.5)
        assertTrue(shown.uneven(1) <= 4, shown.steps.groupingBy { it }.eachCount().toString())
    }

    /** Balanced with FPS limit below the screen's rate shows every picture in order. */
    @Test fun balancedWithFpsLimitDropsNothingBelowTheScreensRate() {
        val (mode, fps) = WindowPacingMode.select(PreferenceConfiguration.FRAME_PACING_CAP_FPS, 60f, 120)
        assertEquals(WindowPacingMode.ORDERED to 60f, mode to fps)
        assertEquals(0, run(mode, 60, 120, 4.0).dropped)
    }

    /** A console's 30 fps game under a setting of 60 has the slack of its own rate (Android: ArrivalRate). */
    @Test fun aConsolesPacingFollowsTheRateThatArrives() {
        val known = run(WindowPacingMode.BALANCED, 30, 60, 12.0, setting = 60, arriving = 30)
        val asked = run(WindowPacingMode.BALANCED, 30, 60, 12.0, setting = 60)
        assertTrue(known.uneven(2) < asked.uneven(2) / 4, "uneven ${known.uneven(2)}, with the setting alone ${asked.uneven(2)}")
        assertEquals(0, known.dropped)
    }
}
