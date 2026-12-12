// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import kotlin.test.Test
import kotlin.test.assertEquals

/** The picture's pan and zoom as Android's PanZoomHandler keeps it. */
class PanZoomTest {
    @Test
    fun pinchZoomsAroundTheFingersAndPanningStopsAtTheEdges() {
        val zoom = PanZoom(topMode = false).apply { resize(1000f, 500f) }
        // Two fingers spread to twice their distance around (250, 125): that point stays under them
        zoom.fingers(listOf(200f to 125f, 300f to 125f), listOf(150f to 125f, 350f to 125f))
        assertEquals(2f, zoom.scale)
        assertEquals(-250f, zoom.x)
        assertEquals(-125f, zoom.y)
        // Dragging far to the right ends at the left edge
        zoom.fingers(listOf(500f to 250f), listOf(1500f to 250f))
        assertEquals(0f, zoom.x)
        // Never below 1x; at 1x the picture is in the middle again
        zoom.zoom(0.1f, 0f, 0f)
        assertEquals(1f, zoom.scale)
        assertEquals(0f, zoom.x)
        assertEquals(0f, zoom.y)
    }

    @Test
    fun aRememberedZoomIsKeptWithinTheWindowOnceItsSizeIsKnown() {
        val zoom = PanZoom(topMode = true)
        zoom.restore(3f, 500f, -5000f)
        zoom.resize(1000f, 500f)
        assertEquals(3f, zoom.scale)
        assertEquals(0f, zoom.x)
        assertEquals(-1000f, zoom.y)
    }
}
