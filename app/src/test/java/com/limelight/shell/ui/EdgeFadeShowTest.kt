package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** An edge's strength follows the scroll left to its end ([EdgeFadeShow.strength]); only a jump eases on a timer ([EdgeFadeShow.jumps]). */
class EdgeFadeShowTest {
    private val zone = 300f

    @Test
    fun anEdgeIsGoneAtItsEndAndWholeAZoneAway() {
        assertEquals(0f, EdgeFadeShow.strength(0f, zone), 0f)
        assertEquals(1f, EdgeFadeShow.strength(zone, zone), 0f)
        assertEquals(1f, EdgeFadeShow.strength(5000f, zone), 0f)
        // A lazy row's end that is not laid out yet is far away
        assertEquals(1f, EdgeFadeShow.strength(Float.MAX_VALUE, zone), 0f)
    }

    @Test
    fun theStrengthThinsOutSteadilyAsTheRowGlidesIntoItsEnd() {
        var previous = 1f
        for (left in 290 downTo 0 step 10) {
            val now = EdgeFadeShow.strength(left.toFloat(), zone)
            assertTrue("strength rose at $left px left", now <= previous)
            // A glide's step of 10 px never reads as a jump
            assertFalse(EdgeFadeShow.jumps(previous, now))
            previous = now
        }
        // Eased: half the zone left shows more than half the fade
        assertTrue(EdgeFadeShow.strength(zone / 2, zone) > .5f)
    }

    @Test
    fun aRowThatDoesNotScrollShowsNoEdge() {
        // Nothing to scroll: no distance left at either end
        assertEquals(0f, EdgeFadeShow.strength(0f, 0f), 0f)
    }

    @Test
    fun aJumpAcrossTheZoneIsAJump() {
        assertTrue(EdgeFadeShow.jumps(1f, 0f))
        assertTrue(EdgeFadeShow.jumps(0f, EdgeFadeShow.strength(zone, zone)))
    }
}
