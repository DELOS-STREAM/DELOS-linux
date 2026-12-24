// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RefreshFramePacingTest {
    private companion object { const val MS = 1_000_000L }
    private val period = 8_333_333L
    @Test fun capFpsMatchesAndroidsDisplayRateBranches() {
        val cap = com.limelight.preferences.PreferenceConfiguration.FRAME_PACING_CAP_FPS
        assertEquals(WindowPacingMode.ORDERED to 59f, WindowPacingMode.select(cap, 60f, 60))
        assertEquals(WindowPacingMode.ORDERED to 60f, WindowPacingMode.select(cap, 60f, 120))
        assertEquals(WindowPacingMode.BALANCED to 120f, WindowPacingMode.select(cap, 120f, 60))
        assertEquals(WindowPacingMode.BALANCED to 49f, WindowPacingMode.select(cap, 49f, 49))
    }

    @Test fun nanoPacesAfterStableArrivalsAndRebasesAfterAPtsJump() {
        val nano = NanoFramePacing(60, 120)
        val frameNs = 16_666_666L
        for (frame in 0..5) assertEquals(0L, nano.target(first + frame * frameNs, frame * 16_667L))
        val entered = nano.target(first + 6 * frameNs, 6 * 16_667L)
        assertEquals(first + 7 * frameNs, entered)
        nano.presented(entered)
        assertEquals(first + 8 * frameNs, nano.target(first + 7 * frameNs, 1_000_000L))
    }

    private val first = 1_000_000_000L
    private val latch = first - 3_000_000L

    /** Android RefreshReleaseTest.aBalancedFrameThatComesEarlyWaitsForItsRefreshAndOnlyABurstReplacesTheWaitingOne. */
    @Test fun aBalancedFrameThatComesEarlyWaitsForItsRefreshAndOnlyABurstReplacesTheWaitingOne() {
        val policy = RefreshFramePacing(newest = true, frameIntervalNs = 13 * MS)
        policy.publish(100 * MS, 96 * MS, 16 * MS)
        assertEquals(100 * MS, policy.target(90 * MS))
        // Early, before the first frame's refresh: it waits for the next refresh instead of dropping the first (#324)
        assertEquals(116 * MS, policy.target(95 * MS))
        // A third frame in the same refresh would wait more than a frame: it takes the waiting frame's refresh
        assertEquals(116 * MS, policy.target(95 * MS + 500_000L))
    }

    /** Android RefreshReleaseTest.balancedKeepsAnEvenCadenceForSixtyFramesOnAHundredTwentyHertzDisplay. */
    @Test fun balancedKeepsAnEvenCadenceForSixtyFramesOnAHundredTwentyHertzDisplay() {
        val policy = RefreshFramePacing(newest = true, frameIntervalNs = 1_000_000_000L / 60)
        policy.publish(100 * MS, 98 * MS, 8 * MS)
        assertEquals(100 * MS, policy.target(97 * MS))
        // An early frame would land on the very next refresh: it waits for the one after
        assertEquals(116 * MS, policy.target(99 * MS))
    }

    /** Arrival jitter of up to [spreadMs] either way, the same in every run (Android RefreshReleaseTest.jitterNs). */
    private fun jitterNs(k: Int, spreadMs: Double): Long = ((((k * 7919L) % 11) - 5) / 5.0 * spreadMs * MS).toLong()

    /**
     * Android RefreshReleaseTest.assertEvenWithoutDrops: no frame is dropped, every shown frame follows the one before by [refreshes]
     * refreshes once the cadence has settled, and no frame waits more than a stream frame beyond the first refresh it could make. The
     * host's clock drifts by one refresh over the run, so the frames' phase against the latch sweeps over every offset.
     */
    private fun assertEvenWithoutDrops(periodNs: Long, frameNs: Long, refreshes: Int, jitterMs: Double) {
        val policy = RefreshFramePacing(newest = true, frameIntervalNs = frameNs)
        policy.publish(100 * MS, 100 * MS - periodNs * 6 / 10, periodNs)
        val frames = 600
        var restarts = 0
        var shown = 0L
        for (k in 0 until frames) {
            val now = 200 * MS + k * frameNs + k * periodNs / frames + jitterNs(k, jitterMs)
            val target = policy.target(now)
            assertTrue(target != shown, "frame $k dropped the waiting one")
            assertTrue(target - now <= frameNs + periodNs + periodNs * 6 / 10 + MS, "frame $k waits ${(target - now) / 1e6} ms")
            if (shown != 0L && kotlin.math.abs(target - shown - refreshes * periodNs) > periodNs / 2) restarts++
            shown = target
        }
        assertTrue(restarts <= 2, "the cadence restarted $restarts times")
    }

    /** DELOS-android #324: 1.7.0's newest-wins Balanced dropped about 4 % of a 60 FPS stream on 60 Hz with +-2 ms jitter. */
    @Test fun sixtyFramesOnSixtyHertzWithJitterDropNothing() {
        assertEvenWithoutDrops(16_666_667L, 16_666_667L, 1, 2.0)
        assertEvenWithoutDrops(16_666_667L, 16_666_667L, 1, 5.0)
    }

    @Test fun atTheDisplayRateWithJitterNoFrameIsDroppedOrShownTwice() = assertEvenWithoutDrops(period, period, 1, 3.0)

    @Test fun sixtyFramesOnAHundredTwentyHertzKeepAnEvenCadenceUnderJitter() = assertEvenWithoutDrops(period, 16_666_667L, 2, 5.0)

    @Test fun aRejectedFrameAndAResetRestartTheCadence() {
        val policy = RefreshFramePacing(newest = true, frameIntervalNs = 2 * period)
        policy.publish(first, latch, period)
        assertEquals(first, policy.target(latch))
        assertEquals(first + 2 * period, policy.target(latch + 1))
        // The queue had no room for the second frame: the next one follows the first, still queued
        policy.reject(first)
        assertEquals(first + 2 * period, policy.target(latch + period))
        policy.reset()
        assertEquals(first + period, policy.target(latch + period))
    }

    @Test fun orderedBacklogLosesOnlyItsTailAfterHalfASecond() {
        val policy = RefreshFramePacing(newest = false, frameIntervalNs = 0)
        policy.publish(first, latch, period)
        assertEquals(first, policy.target(latch))
        assertEquals(first + period, policy.target(latch))
        assertEquals(first + 2 * period, policy.target(latch))
        var tail = 0L
        for (frame in 1..60) tail = policy.target(latch + frame * period)
        assertEquals(first + 62 * period, tail)
        assertEquals(tail, policy.target(latch + 500_000_000L))
        policy.reset()
        assertEquals(first + 61 * period, policy.target(latch + 500_000_000L))
    }

    @Test fun queuedNativeSlotsAreNotReusedUntilDroppedOrNoLongerDisplayed() {
        val queue = PacedFrameQueue<String>(capacity = 2)
        assertTrue(queue.enqueue(10, 0, "first"))
        assertTrue(queue.enqueue(20, 1, "second"))
        assertEquals(2, queue.writableSlot(0, 4))
        assertFalse(queue.enqueue(30, 2, "too far ahead"))
        assertTrue(queue.enqueue(20, 2, "newer at twenty"))
        assertEquals(1, queue.writableSlot(0, 4))
        assertNull(queue.beginDraw(9))
        queue.endDraw()
        assertEquals("first", queue.beginDraw(10))
        queue.endDraw()
        assertEquals("first", queue.beginDraw(19))
        queue.endDraw()
        assertEquals("newer at twenty", queue.beginDraw(20))
        queue.clear()
        assertEquals(-1, queue.writableSlot(2, 1))
        queue.endDraw()
        assertEquals(2, queue.writableSlot(2, 1))
    }
}
