package com.limelight.shell.screens

import com.limelight.shell.ui.Motion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import kotlin.math.abs
import kotlinx.coroutines.launch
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

    @Test fun theContentFollowsTheFingerDampedAndHoldsBackWhereThereIsNoTab() {
        // Behind the finger, the same way, and never further than the damped share of the width
        assertEquals(-300f * TabSwipe.FOLLOW, TabSwipe.offset(-300f, width, both), 1e-3f)
        assertTrue(TabSwipe.offset(-300f, width, both) > -300f)
        assertEquals(width * TabSwipe.FOLLOW, TabSwipe.offset(1600f, width, both), 1e-3f)
        assertEquals(0f, TabSwipe.offset(0f, width, both), 0f)
        // No tab to the left (the first of a row that does not wrap): a right drag holds back more, a left one follows
        val noPrevious: (Int) -> Boolean = { it > 0 }
        assertEquals(400f * TabSwipe.RUBBER, TabSwipe.offset(400f, width, noPrevious), 1e-3f)
        assertTrue(abs(TabSwipe.offset(400f, width, noPrevious)) < abs(TabSwipe.offset(-400f, width, noPrevious)))
    }

    @Test fun theContentFadesOnlyALittleUnderTheFinger() {
        // Dragged as far as the finger can take it, it is still mostly there
        assertTrue(TabSwipe.alpha(TabSwipe.offset(-width, width, both), width) >= .7f)
        assertTrue(TabSwipe.alpha(TabSwipe.offset(-width * TabSwipe.COMMIT, width, both), width) < 1f)
    }

    @Test fun theTurnComesFromTheSideTheSwipeOrTheStepWent() {
        // A swipe or a shoulder step says its way, whatever the places are (the wrap of a two-tab row too)
        assertEquals(1, TabSwipe.travel(from = 1, to = 0, count = 2, wraps = true, hint = 1))
        assertEquals(-1, TabSwipe.travel(from = 0, to = 1, count = 2, wraps = true, hint = -1))
        // A tap further on comes from the right, one back from the left, however far
        assertEquals(1, TabSwipe.travel(from = 1, to = 5, count = 8, wraps = true))
        assertEquals(-1, TabSwipe.travel(from = 6, to = 2, count = 8, wraps = true))
        // R1 on the last tab of a row that wraps goes on to the right to the first, L1 on the first to the left to the last
        assertEquals(1, TabSwipe.travel(from = 7, to = 0, count = 8, wraps = true))
        assertEquals(-1, TabSwipe.travel(from = 0, to = 7, count = 8, wraps = true))
        // A row that does not wrap: the places alone
        assertEquals(-1, TabSwipe.travel(from = 7, to = 0, count = 8, wraps = false))
        assertEquals(1, TabSwipe.travel(from = 0, to = 7, count = 8, wraps = false))
    }

    @Test fun reducedMotionAndATvCrossfadeWithoutTheSlide() {
        val full = TabSwipe.look(reducedMotion = false, tv = false)
        assertTrue(full.slides)
        assertEquals(Motion.INFO_OUT, full.outMs)
        assertEquals(Motion.FADE, full.inMs)
        val reduced = TabSwipe.look(reducedMotion = true, tv = false)
        assertFalse(reduced.slides)
        assertEquals(Motion.FADE, reduced.inMs)
        // The TV look: shorter than the full crossfade both ways
        val tv = TabSwipe.look(reducedMotion = false, tv = true)
        assertFalse(tv.slides)
        assertTrue(tv.outMs + tv.inMs < reduced.outMs + reduced.inMs)
    }

    /** A frame every 16 ms that lets the test look between frames. */
    private val frames = object : androidx.compose.runtime.MonotonicFrameClock {
        var now = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            kotlinx.coroutines.yield()
            now += 16_000_000L
            return onFrame(now)
        }
    }

    private fun <T> turning(block: suspend kotlinx.coroutines.CoroutineScope.() -> T): T = kotlinx.coroutines.runBlocking(frames) { block() }

    private val full = TabSwipe.look(reducedMotion = false, tv = false)

    @Test fun theOldContentLeavesAgainstTheTravelBeforeTheNewOneShows() = turning {
        val turn = TabTurn("stream")
        val job = launch { turn.turn("display", travel = 1, look = full, slidePx = 32f) }
        repeat(4) { kotlinx.coroutines.yield() }
        // Leaving: still the old tab's content, fading, on its way left (the new one comes from the right)
        assertEquals("stream", turn.shown)
        assertTrue(turn.fade.value < 1f)
        assertTrue(turn.offset.value < 0f)
        job.join()
        // In: the new tab's content, whole and in place
        assertEquals("display", turn.shown)
        assertEquals(1f, turn.fade.value, 1e-3f)
        assertEquals(0f, turn.offset.value, 1e-3f)
    }

    @Test fun theSwipeLetGoIsTakenOnFromWhereTheFingerLeftIt() = turning {
        val turn = TabTurn(0)
        turn.offset.snapTo(-300f)
        val job = launch { turn.turn(1, travel = 1, look = full, slidePx = 32f) }
        repeat(4) { kotlinx.coroutines.yield() }
        // It goes on the way the finger went, never back towards the middle first
        assertTrue(turn.offset.value < -300f)
        job.join()
        assertEquals(1, turn.shown)
        assertEquals(0f, turn.offset.value, 1e-3f)
    }

    @Test fun reducedMotionTurnsInPlace() = turning {
        val turn = TabTurn(0)
        val job = launch { turn.turn(1, travel = -1, look = TabSwipe.look(reducedMotion = true, tv = false), slidePx = 32f) }
        repeat(4) { kotlinx.coroutines.yield() }
        assertEquals(0f, turn.offset.value, 0f)
        assertTrue(turn.fade.value < 1f)
        job.join()
        assertEquals(1, turn.shown)
        assertEquals(1f, turn.fade.value, 1e-3f)
    }

    @Test fun theLeavingContentIsOnlyDrawnUntilTheNewTabIsIn() = turning {
        val turn = TabTurn(0)
        assertFalse(turn.leaving)
        // R1: tab 1 is selected while tab 0's content still leaves; the focus and taps wait (FocusTransferTarget(holds), tabSwipe)
        turn.selected = 1
        assertTrue(turn.leaving)
        val job = launch { turn.turn(1, travel = 1, look = full, slidePx = 32f) }
        repeat(4) { kotlinx.coroutines.yield() }
        assertTrue(turn.leaving)
        job.join()
        // The new tab's content is in: its rows take the focus
        assertFalse(turn.leaving)
    }

    @Test fun aTabSelectedAgainWhileItLeavesComesBackInPlace() = turning {
        val turn = TabTurn(0)
        val job = launch { turn.turn(1, travel = 1, look = full, slidePx = 32f) }
        repeat(4) { kotlinx.coroutines.yield() }
        job.cancel()
        turn.turn(0, travel = -1, look = full, slidePx = 32f)
        assertEquals(0, turn.shown)
        assertEquals(1f, turn.fade.value, 1e-3f)
        assertEquals(0f, turn.offset.value, 1e-3f)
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
