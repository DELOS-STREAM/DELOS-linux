package com.limelight.shell.ui

import com.limelight.shell.ui.WheelPaging.Move
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WheelPagingTest {
    private val paging = WheelPaging()
    private var now = 0L
    private val moves = ArrayList<Move>()

    private fun scroll(delta: Float) {
        moves += paging.scroll(delta)
    }

    private fun frames(ms: Long) {
        val end = now + ms
        while (now < end) {
            now += 8
            moves += paging.frame(now)
        }
    }

    /** A pause that ends the swipe: [WheelPaging.QUIET_MS] from the first frame after its last scroll. */
    private fun pause() = frames(WheelPaging.QUIET_MS + 16)

    /** One swipe: [count] scrolls of [delta] notches a frame apart. */
    private fun burst(delta: Float, count: Int) = repeat(count) {
        scroll(delta)
        frames(16)
    }

    private fun pages() = moves.filterIsInstance<Move.Page>().map { it.direction }.filter { it != 0 }
    private fun follows() = moves.filterIsInstance<Move.Follow>().map { it.part }

    @Test
    fun `the item follows the finger across one whole item`() {
        repeat(4) { scroll(1f) }
        assertEquals(listOf(.2f, .4f, .6f, .8f), follows())
        scroll(1f)
        assertEquals(Move.Page(1), moves.last())
    }

    @Test
    fun `a fast swipe with the Deck's spin pages exactly once`() {
        burst(.4f, 80)
        // The Steam Deck's flywheel on X11: whole notches, thinning out towards the end but never pausing for a whole gap
        listOf(40L, 80L, 120L, 160L, 200L, WheelPaging.QUIET_MS - 16).forEach { gap ->
            scroll(1f)
            frames(gap)
        }
        pause()
        assertEquals(listOf(1), pages())
        assertTrue(follows().all { it in 0f..1f })
        assertFalse(paging.active)
    }

    @Test
    fun `a swipe that ends past the commit share pages, a shorter one goes back`() {
        burst(-.25f, 10)
        pause()
        assertEquals(listOf(-1), pages())
        moves.clear()
        burst(.25f, 6)
        pause()
        assertEquals(emptyList<Int>(), pages())
        assertEquals(Move.Page(0), moves.filterIsInstance<Move.Page>().single())
    }

    @Test
    fun `two swipes apart by the pause page twice`() {
        burst(.3f, 30)
        pause()
        burst(.3f, 30)
        pause()
        assertEquals(listOf(1, 1), pages())
    }

    @Test
    fun `a swipe that pauses for less than the gap stays one swipe`() {
        burst(.1f, 15)
        frames(WheelPaging.QUIET_MS - 24)
        burst(.1f, 15)
        pause()
        // 3 notches in all: past the commit share, one page
        assertEquals(listOf(1), pages())
    }

    /** A finger stroke of [count] moves of [notches], each with the accelerated wheel's own (larger) scroll beside it. */
    private fun stroke(notches: Float, count: Int) = repeat(count) {
        moves += paging.travel(notches)
        scroll(notches * 4)
        frames(16)
    }

    @Test
    fun `a new touch swipes again at once while the last swipe still spins`() {
        moves += paging.touch(true)
        stroke(1f, 9)
        moves += paging.touch(false)
        // The Deck's spin goes on after the lift: swallowed, until the finger comes back
        burst(1f, 5)
        moves += paging.touch(true)
        stroke(1f, 9)
        assertEquals(listOf(1, 1), pages())
    }

    @Test
    fun `the finger, not the accelerated wheel, moves the item and most of the pad pages`() {
        moves += paging.touch(true)
        stroke(1f, 4)
        // Half the item after half of [FINGER_SWIPE], though the wheel beside it turned four times as far
        assertEquals(.5f, follows().last(), 1e-4f)
        assertEquals(emptyList<Int>(), pages())
        // A finger that rests does not end the swipe: only its lift does
        frames(WheelPaging.QUIET_MS * 2)
        assertEquals(emptyList<Int>(), pages())
        stroke(1f, 4)
        assertEquals(listOf(1), pages())
    }

    @Test
    fun `a lift ends the swipe there and its spin moves nothing`() {
        moves += paging.touch(true)
        stroke(-1f, 5)
        moves += paging.touch(false)
        // past the commit share: it pages at the lift, not after the pause
        assertEquals(listOf(-1), pages())
        burst(1f, 10)
        pause()
        assertEquals(listOf(-1), pages())
    }

    @Test
    fun `the item eases to a share of the swipe and does not jump with it`() {
        val ease = FollowEase()
        ease.target = .5f
        val first = ease.step(16)
        // One frame moves it only part of the way, never past where it rests
        assertTrue(first > 0f && first < .5f * FollowEase.SHARE)
        var shown = first
        repeat(60) { shown = ease.step(16) }
        assertEquals(.5f * FollowEase.SHARE, shown, 1e-3f)
        assertFalse(ease.moving)
    }

    @Test
    fun `a short stroke lifted early goes back`() {
        moves += paging.touch(true)
        stroke(1f, 3)
        moves += paging.touch(false)
        assertEquals(Move.Page(0), moves.filterIsInstance<Move.Page>().single())
    }

    @Test
    fun `a single tilt-wheel notch does not page, a turn of several does`() {
        scroll(1f)
        pause()
        assertEquals(emptyList<Int>(), pages())
        burst(1f, 3)
        pause()
        assertEquals(listOf(1), pages())
    }
}
