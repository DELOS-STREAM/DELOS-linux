// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HdrArrivalTest {
    private var presented = 0L
    private val arrival = HdrArrival({ presented }) {}

    @Test fun theArrivalIsReadyOnceAFrameWentThroughItAndCompleteOnceAFrameFollowedItsEnd() {
        presented = 5
        arrival.setProgress(0.2f)
        assertFalse(arrival.ready)
        assertNotNull(arrival.pose())
        presented = 6
        assertTrue(arrival.ready)
        arrival.setProgress(1f)
        assertFalse(arrival.complete)
        assertNull(arrival.pose())
        presented = 7
        assertTrue(arrival.complete)
        // A completed arrival does not start again
        arrival.setProgress(0.5f)
        assertEquals(1f, arrival.progress)
    }

    @Test fun stoppingBeforeTheEndStartsItOverAndAnErrorEndsIt() {
        arrival.setProgress(0.5f)
        arrival.setProgress(-1f)
        presented = 3
        assertFalse(arrival.ready)
        arrival.reportError("no effect")
        arrival.setProgress(0.5f)
        assertNull(arrival.pose())
        assertFalse(arrival.ready)
        assertFalse(arrival.complete)
        assertEquals("no effect", arrival.error)
    }

    @Test fun theVideoBlurBoxMatchesTheWindowBlurVarianceAndNoBlurIsNone() {
        assertEquals(1f, videoBlurBox(0f))
        val radius = 20f
        val sigma = 0.57735f * radius + 0.5f
        val box = videoBlurBox(radius)
        assertEquals(sigma * sigma, (box * box - 1f) / 12f, 0.01f)
    }
}
