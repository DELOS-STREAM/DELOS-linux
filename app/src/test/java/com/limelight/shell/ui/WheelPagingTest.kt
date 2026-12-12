package com.limelight.shell.ui

import com.limelight.shell.ui.WheelPaging.Move
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class WheelPagingTest {
    private val paging = WheelPaging(STEP)
    private var now = 0L
    private val moves = ArrayList<Move>()

    private fun scroll(delta: Float, held: Boolean = false, coasting: Boolean = false, touch: Int = 0) {
        moves += paging.scroll(delta, held, coasting, touch)
    }

    private fun frames(ms: Long, held: Boolean = false, coasting: Boolean = false, touch: Int = 0) {
        val end = now + ms
        while (now < end) {
            now += 16
            moves += paging.frame(now, held, coasting, touch)
        }
    }

    private fun pages() = moves.filterIsInstance<Move.Page>().map { it.direction }

    @Test
    fun `a trackpad swipe and the wheel's spin after it page exactly once`() {
        // The Steam Deck's flywheel: small steps while the finger is down, then the spin after the lift
        repeat(12) {
            scroll(.15f, held = true, touch = 1)
            frames(8, held = true, touch = 1)
        }
        repeat(40) {
            scroll(.3f, coasting = true, touch = 1)
            frames(16, coasting = true, touch = 1)
        }
        frames(300, touch = 1)
        assertEquals(listOf(1), pages())
        assertFalse(paging.active)
    }

    @Test
    fun `the row follows a swipe only a little before it pages`() {
        scroll(.4f, held = true, touch = 1)
        scroll(.4f, held = true, touch = 1)
        val follows = moves.filterIsInstance<Move.Follow>().map { it.pixels }
        assertEquals(listOf(.4f * STEP * WheelPaging.FOLLOW, .8f * STEP * WheelPaging.FOLLOW), follows)
        scroll(.4f, held = true, touch = 1)
        assertEquals(Move.Page(1), moves.last())
    }

    @Test
    fun `a lift ends a swipe that has not paged yet`() {
        scroll(-.5f, held = true, touch = 3)
        frames(500, held = true, touch = 3)
        assertEquals(emptyList<Int>(), pages())
        frames(16, touch = 3)
        assertEquals(listOf(-1), pages())
    }

    @Test
    fun `a touch too short goes back to the item at rest`() {
        scroll(.1f, held = true, touch = 1)
        frames(16, touch = 1)
        assertEquals(listOf(0), pages())
    }

    @Test
    fun `a new touch during the spin is a new swipe`() {
        scroll(1.2f, held = true, touch = 1)
        scroll(.5f, coasting = true, touch = 1)
        scroll(1.2f, held = true, touch = 2)
        assertEquals(listOf(1, 1), pages())
    }

    @Test
    fun `without a reported finger a pause ends a swipe and its momentum moves nothing`() {
        // A touchpad elsewhere: one burst, its momentum fading without a pause
        var delta = .3f
        repeat(60) {
            scroll(delta)
            frames(16)
            delta *= .95f
        }
        frames(200)
        assertEquals(listOf(1), pages())
        scroll(-.3f)
        frames(200)
        assertEquals(listOf(1, -1), pages())
    }

    @Test
    fun `each notch of a mouse's tilt wheel pages`() {
        scroll(1f)
        scroll(1f)
        scroll(-1f)
        assertEquals(listOf(1, 1, -1), pages())
        assertFalse(paging.active)
    }

    @Test
    fun `the spin of a swipe made elsewhere moves nothing`() {
        repeat(10) {
            scroll(.5f, coasting = true, touch = 4)
            frames(16, coasting = true, touch = 4)
        }
        frames(200, touch = 4)
        assertEquals(emptyList<Int>(), pages())
        assertFalse(paging.active)
    }

    private companion object {
        const val STEP = 64f
    }
}
