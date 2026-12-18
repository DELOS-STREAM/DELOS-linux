package com.limelight.shell.screens

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The tab swipe's decision (docs/DESIGN_SYSTEM.md L16): which drags it takes, where the content follows the finger and which tab a let-go
 * swipe lands on. Pixels, finger travel and velocity positive to the right; a 1000 px wide content, an 8 px touch slop.
 */
class TabSwipeTest {
    private val width = 1000f
    private val slop = 8f
    private val both: (Int) -> Boolean = { true }

    @Test fun onlyAClearlySidewaysDragIsTheSwipe() {
        // Within the slop nothing is decided, whichever way the finger wobbles
        assertEquals(TabSwipe.Axis.UNDECIDED, TabSwipe.axis(6f, 7f, slop))
        assertEquals(TabSwipe.Axis.UNDECIDED, TabSwipe.axis(-8f, 0f, slop))
        // Sideways: at least twice as wide as high, either way
        assertEquals(TabSwipe.Axis.HORIZONTAL, TabSwipe.axis(20f, 10f, slop))
        assertEquals(TabSwipe.Axis.HORIZONTAL, TabSwipe.axis(-30f, -4f, slop))
        // A diagonal or a vertical drag belongs to the list's scroll
        assertEquals(TabSwipe.Axis.OTHER, TabSwipe.axis(20f, 11f, slop))
        assertEquals(TabSwipe.Axis.OTHER, TabSwipe.axis(3f, 12f, slop))
        assertEquals(TabSwipe.Axis.OTHER, TabSwipe.axis(-9f, -9f, slop))
    }

    @Test fun aFingerMovingLeftGoesToTheNextTab() {
        assertEquals(1, TabSwipe.direction(-1f))
        assertEquals(-1, TabSwipe.direction(1f))
    }

    @Test fun theContentFollowsTheFingerAndHoldsBackWhereThereIsNoTab() {
        assertEquals(-300f, TabSwipe.offset(-300f, width, both), 0f)
        assertEquals(1000f, TabSwipe.offset(1600f, width, both), 0f)
        assertEquals(0f, TabSwipe.offset(0f, width, both), 0f)
        // No tab to the left (the first of a row that does not wrap): a right drag is damped, a left one is not
        val noPrevious: (Int) -> Boolean = { it > 0 }
        assertEquals(400f * TabSwipe.RUBBER, TabSwipe.offset(400f, width, noPrevious), 1e-3f)
        assertEquals(-400f, TabSwipe.offset(-400f, width, noPrevious), 0f)
    }

    @Test fun aLongEnoughDragTurnsTheTabAndAShortOneSpringsBack() {
        assertEquals(1, TabSwipe.step(-width * TabSwipe.COMMIT, 0f, width, both))
        assertEquals(-1, TabSwipe.step(width * TabSwipe.COMMIT, 0f, width, both))
        assertEquals(0, TabSwipe.step(-width * TabSwipe.COMMIT + 5f, 0f, width, both))
        assertEquals(0, TabSwipe.step(0f, 0f, width, both))
    }

    @Test fun aFlickTurnsTheTabUnlessItGoesBack() {
        val fast = width * TabSwipe.FLING + 1f
        // A short drag let go fast goes its way
        assertEquals(1, TabSwipe.step(-40f, -fast, width, both))
        assertEquals(-1, TabSwipe.step(40f, fast, width, both))
        // A long drag flicked back towards its start stays on the tab
        assertEquals(0, TabSwipe.step(-400f, fast, width, both))
        // A slow release is the drag's distance alone
        assertEquals(1, TabSwipe.step(-400f, width * TabSwipe.FLING - 1f, width, both))
    }

    @Test fun aSideWithoutATabNeverTurns() {
        val noNext: (Int) -> Boolean = { it < 0 }
        assertEquals(0, TabSwipe.step(-900f, -5000f, width, noNext))
        assertEquals(-1, TabSwipe.step(900f, 0f, width, noNext))
    }

    @Test fun theContentFadesWithItsDistanceAndNeverPastTheFloor() {
        assertEquals(1f, TabSwipe.alpha(0f, width), 0f)
        assertEquals(1f - TabSwipe.FADE / 2f, TabSwipe.alpha(-500f, width), 1e-4f)
        assertEquals(1f - TabSwipe.FADE, TabSwipe.alpha(5000f, width), 1e-4f)
    }
}
