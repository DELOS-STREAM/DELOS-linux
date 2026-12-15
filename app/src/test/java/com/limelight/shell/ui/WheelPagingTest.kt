package com.limelight.shell.ui

import com.limelight.shell.ui.WheelPaging.Move
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class WheelPagingTest {
    private val paging = WheelPaging(STEP)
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

    /** One fast swipe: [count] scrolls of [delta] notches a frame apart. */
    private fun burst(delta: Float, count: Int) = repeat(count) {
        scroll(delta)
        frames(16)
    }

    private fun pages() = moves.filterIsInstance<Move.Page>().map { it.direction }.filter { it != 0 }

    @Test
    fun `a fast swipe of many scrolls pages exactly once`() {
        burst(.4f, 80)
        // The Steam Deck's flywheel on X11: whole notches, thinning out towards the end but never pausing for a whole gap
        listOf(40L, 80L, 120L, 160L, 200L, WheelPaging.QUIET_MS - 16).forEach { gap ->
            scroll(1f)
            frames(gap)
        }
        pause()
        assertEquals(listOf(1), pages())
        assertFalse(paging.active)
    }

    @Test
    fun `a burst of whole notches pages once`() {
        burst(-3f, 20)
        pause()
        assertEquals(listOf(-1), pages())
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
        burst(.3f, 30)
        frames(WheelPaging.QUIET_MS - 24)
        burst(.3f, 30)
        pause()
        assertEquals(listOf(1), pages())
    }

    @Test
    fun `scroll noise under the threshold moves nothing and the item goes back to rest`() {
        burst(.1f, 3)
        burst(-.05f, 2)
        pause()
        assertEquals(emptyList<Int>(), pages())
        assertEquals(Move.Page(0), moves.filterIsInstance<Move.Page>().single())
        assertFalse(paging.active)
    }

    @Test
    fun `the item follows a swipe only a little before it pages`() {
        scroll(.4f)
        scroll(.4f)
        val follows = moves.filterIsInstance<Move.Follow>().map { it.pixels }
        assertEquals(listOf(.4f * STEP * WheelPaging.FOLLOW, .8f * STEP * WheelPaging.FOLLOW), follows)
        scroll(.4f)
        assertEquals(Move.Page(1), moves.last())
    }

    @Test
    fun `each tilt-wheel notch a pause apart pages`() {
        scroll(1f)
        pause()
        scroll(1f)
        pause()
        scroll(-1f)
        pause()
        assertEquals(listOf(1, 1, -1), pages())
    }

    private companion object {
        const val STEP = 64f
    }
}
