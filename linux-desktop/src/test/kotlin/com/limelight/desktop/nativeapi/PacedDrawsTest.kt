// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A window that draws a stream through [PacedDraws] on a simulated clock, under a compositor that shows at each refresh the last draw
 * finished [LATCH] before it (gamescope, KWin). Jitter and stalls are the same in every run.
 */
class PacedDrawsTest {
    private class Refreshes(private val first: Long, override val periodNanos: Long) : DisplayRefreshes {
        override val alive = true
        override fun nextAfter(now: Long): Long = DisplayVBlank.firstAfter(first, periodNanos, now)
        override fun stop() = Unit
    }

    private class Shown(val drawsPerSecond: Double, val lost: Double, val repeated: Double, val delayMs: Double) {
        override fun toString() = "%.1f draws/s, lost %.2f/s, repeated %.2f/s, decoded to shown %.1f ms"
            .format(java.util.Locale.US, drawsPerSecond, lost, repeated, delayMs)
    }

    /** [redraws]: something in the window changes all the time (the mouse, the menu, an animation), so a draw follows a draw. */
    private fun run(fps: Int, hz: Int, jitterMs: Double, redraws: Boolean, stalls: Boolean = false, mode: WindowPacingMode = WindowPacingMode.LATENCY,
                    measured: Boolean = true): Shown {
        val pacing = StreamPacing<Long> { it }
        pacing.configure(mode, hz, fps, 4)
        val period = 1_000_000_000L / hz
        val frames = fps * 60
        val random = Random(68)
        val origin = System.nanoTime() // Of both the display and the modes' own clocks (StreamPacing.configure)
        var last = origin
        // The host's clock drifts by three refreshes over the run: every phase against the refresh comes up
        val arrivals = LongArray(frames) { k ->
            val late = (random.nextDouble() - .5) * 2 * jitterMs * 1e6 + if (stalls && random.nextInt(100) == 0) 5e6 + random.nextDouble() * 20e6 else 0.0
            maxOf(last + 50_000L, origin + 100_000_000L + k * 1_000_000_000L / fps + 3 * k * period / frames + late.toLong()).also { last = it }
        }
        var now = origin
        var arrived = 0
        var asked = redraws
        fun advance(to: Long) {
            while (arrived < frames && arrivals[arrived] <= to) {
                pacing.publish(arrived + 1L, arrived % 4, arrivals[arrived], arrived * 1_000_000L / fps)
                arrived++
                asked = true
            }
            now = maxOf(now, to)
        }
        val draws = PacedDraws(pacing, now = { now }, await = { newerThan, until ->
            while (pacing.newestId <= newerThan && now < until) {
                // A thread wakes a little after the time it waited for
                if (arrived < frames && arrivals[arrived] <= until) advance(arrivals[arrived]) else advance(until + 80_000L)
            }
        })
        draws.clock(hz)
        if (measured) draws.readVBlanks(Refreshes(origin, period))
        val finished = ArrayList<Pair<Long, Long>>() // When a draw was over, its picture
        var timer = Long.MAX_VALUE // The window's one-shot timer for a queued picture
        while (arrived < frames || timer != Long.MAX_VALUE || asked && !redraws) {
            if (!asked) advance(minOf(timer, if (arrived < frames) arrivals[arrived] + 300_000L else Long.MAX_VALUE))
            asked = redraws
            draws.beforeDraw()
            val picture = draws.picture()
            picture?.let(pacing::drawn)
            advance(now + 1_500_000L)
            finished += now to (picture ?: 0L)
            // Swing's timer: whole milliseconds, rounded up, and a little late
            timer = draws.drawn()?.let { now + maxOf(1L, (it - now + 999_999L) / 1_000_000L) * 1_000_000L + 200_000L } ?: Long.MAX_VALUE
        }
        var draw = -1
        var shown = 0L
        var lost = 0L
        var repeated = 0
        var delay = 0L
        var pictures = 0
        for (time in origin..finished.last().first step period) {
            while (draw + 1 < finished.size && finished[draw + 1].first <= time - LATCH) draw++
            val picture = finished.getOrNull(draw)?.second ?: continue
            if (picture <= 0L) continue
            if (picture == shown) repeated++ else {
                lost += picture - shown - 1
                delay += time - arrivals[picture.toInt() - 1]
                pictures++
                shown = picture
            }
        }
        val seconds = (arrivals.last() - arrivals.first()) / 1e9
        return Shown(finished.size / seconds, lost / seconds, repeated / seconds, delay / 1e6 / pictures)
    }

    /** DELOS-linux #68: the mouse or the menu over a stream drew the window up to three times a refresh while a picture waited. */
    @Test fun aRefreshGetsOneDrawWhateverAsksForMore() {
        for ((fps, hz) in listOf(60 to 60, 60 to 90, 90 to 90, 120 to 120)) for (jitterMs in listOf(0.0, 1.0, 4.0)) for (stalls in listOf(false, true)) {
            val still = run(fps, hz, jitterMs, redraws = false, stalls = stalls)
            val busy = run(fps, hz, jitterMs, redraws = true, stalls = stalls)
            val name = "$fps FPS on $hz Hz, +-$jitterMs ms, stalls $stalls"
            println("[pacing] $name: $still; redrawn all the time: $busy")
            assertTrue(busy.drawsPerSecond <= hz * 1.01, "$name: $busy")
            assertTrue(still.drawsPerSecond <= fps * 1.01, "$name: $still")
            // What else the window draws costs no picture and no time
            assertTrue(busy.lost <= still.lost + .5, "$name: $busy, still $still")
            assertTrue(busy.delayMs <= still.delayMs + if (stalls) 3 else 1, "$name: $busy, still $still")
        }
    }

    @Test fun aStreamAsFastAsTheDisplayShowsEachPictureForOneRefresh() {
        for (redraws in listOf(false, true)) for (jitterMs in listOf(0.0, 1.0, 2.0, 4.0)) {
            val shown = run(60, 60, jitterMs, redraws)
            assertTrue(shown.lost <= .5 && shown.repeated <= .55, "+-$jitterMs ms, redraws $redraws: $shown")
        }
    }

    /** The modes with a queue hold pictures for the refresh they choose: what redraws the window meanwhile takes none of them away. */
    @Test fun theModesWithAQueueDrawOnceARefreshToo() {
        val modes = listOf(WindowPacingMode.BALANCED, WindowPacingMode.ORDERED, WindowPacingMode.FAST)
        for (mode in modes) for ((fps, hz) in listOf(60 to 60, 60 to 90, 90 to 90)) {
            val still = run(fps, hz, 1.0, redraws = false, mode = mode)
            val busy = run(fps, hz, 1.0, redraws = true, mode = mode)
            val name = "$mode, $fps FPS on $hz Hz"
            println("[pacing] $name: $still; redrawn all the time: $busy")
            // Fast V-Sync may draw before its picture is due, and again for it
            assertTrue(busy.drawsPerSecond <= hz * if (mode == WindowPacingMode.FAST) 1.15 else 1.01, "$name: $busy")
            assertTrue(busy.lost <= still.lost + .5, "$name: $busy, still $still")
            assertTrue(busy.delayMs <= still.delayMs + 1, "$name: $busy, still $still")
        }
    }

    /** After a stall every picture waits for the one before it; that refresh of delay must not stay. */
    @Test fun aStallsDelayDoesNotStay() {
        val even = run(60, 60, 1.0, redraws = false)
        val stalled = run(60, 60, 1.0, redraws = false, stalls = true)
        assertTrue(stalled.delayMs < even.delayMs + 5, "$stalled, without stalls $even")
    }

    /** Without the display's refreshes nobody knows which pictures meet: each is drawn as it comes, and an animation once a refresh. */
    @Test fun withoutTheDisplaysRefreshesEachPictureIsDrawnAsItComes() {
        assertEquals(60.0, run(60, 60, 4.0, redraws = false, measured = false).drawsPerSecond, .5)
        assertTrue(run(60, 90, 1.0, redraws = true, measured = false).drawsPerSecond <= 60 + 90)
    }

    private companion object {
        /** As gamescope on a Steam Deck. */
        const val LATCH = 4_500_000L
    }
}
