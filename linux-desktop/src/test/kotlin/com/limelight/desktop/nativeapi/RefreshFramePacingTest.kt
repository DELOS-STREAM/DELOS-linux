// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RefreshFramePacingTest {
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

    @Test fun balancedReplacesTheWaitingFrameAndNeverHoldsTwice() {
        val policy = RefreshFramePacing(newest = true, minIntervalNs = 800_000_000L / 60)
        policy.publish(first, latch, period)
        assertEquals(first, policy.target(latch))
        assertEquals(first, policy.target(latch))
        assertEquals(first + 2 * period, policy.target(latch + 1))
        assertEquals(first + 2 * period, policy.target(latch + period + 1))
        assertEquals(first + 3 * period, policy.target(latch + 2 * period + 1))
    }

    @Test fun orderedBacklogLosesOnlyItsTailAfterHalfASecond() {
        val policy = RefreshFramePacing(newest = false, minIntervalNs = 0)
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
