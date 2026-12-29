// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.binding.video.LaunchArrival
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The launch's arrival over the HDR picture (DELOS-linux#7): the loader's progress becomes LaunchArrival's pose in the HDR window,
 * ready once the window drew a picture with it and complete once it drew one plainly after the end.
 */
class HdrArrivalTest {
    private val pushed = mutableListOf<HdrArrival.Pose?>()
    private var serial = 0L
    private var drawn = 0L
    private val arrival = HdrArrival(push = { pushed += it; ++serial }, drawn = { drawn }, log = {})

    @Test fun readyOnceAPosedPictureIsDrawnAndCompleteOnceAPlainOneIsDrawnAfterTheEnd() {
        arrival.setProgress(0f)
        val pose = assertNotNull(pushed.last())
        val expected = FloatArray(LaunchArrival.POSE_FLOATS).also { LaunchArrival.writePose(0f, it) }
        assertEquals(expected[LaunchArrival.SCALE_X], pose.scaleX)
        assertEquals(expected[LaunchArrival.CHROMATIC], pose.chromatic)
        // Not ready before the window drew it
        assertFalse(arrival.ready)
        drawn = serial
        assertTrue(arrival.ready)
        // Behind the opaque tunnel the plain picture is enough, and is asked for once
        arrival.setProgress(.1f)
        arrival.setProgress(.2f)
        assertNull(pushed.last())
        assertEquals(2, pushed.size)
        assertTrue(arrival.ready)
        assertFalse(arrival.complete)
        arrival.setProgress(LaunchArrival.DRAWN_FROM)
        assertNotNull(pushed.last())
        arrival.setProgress(0.8f)
        arrival.setProgress(1f)
        assertNull(pushed.last())
        assertFalse(arrival.complete)
        drawn = serial
        assertTrue(arrival.complete)
        // After the end the loader's further steps change nothing
        val count = pushed.size
        arrival.setProgress(1f)
        arrival.setProgress(0.9f)
        assertEquals(count, pushed.size)
    }

    @Test fun aStopBeforeTheEndTakesThePoseAwayAndIsNotReady() {
        arrival.setProgress(0.7f)
        drawn = serial
        assertTrue(arrival.ready)
        arrival.reportError("timed out")
        assertNull(pushed.last())
        assertFalse(arrival.ready)
        assertFalse(arrival.complete)
    }
}
