package com.limelight.shell.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A carousel with wheel paging ([wheelPagesBy]) in a real lazy row: eight 100 px items 20 px apart behind a 40 px start padding, in a
 * 400 px viewport. An item rests at the anchor every 120 px; the row ends at 620 px.
 */
class WheelPagesTest {
    private val state = LazyListState()
    private val scene = ImageComposeScene(400, 200, Density(1f)) {
        LazyRow(
            Modifier.fillMaxSize().wheelPagesBy(state, reducedMotion = false, step = STEP),
            state,
            contentPadding = PaddingValues(horizontal = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            items(8) { Box(Modifier.size(100.dp)) }
        }
    }
    private var time = 0L
    private val seen = ArrayList<Int>()

    @BeforeTest
    fun start() {
        WheelFinger.reset()
        frame()
    }

    @AfterTest
    fun close() {
        scene.close()
        WheelFinger.reset()
    }

    /** How far the row is scrolled (pixels). */
    private fun scrolled(): Int = state.layoutInfo.visibleItemsInfo.first().let { it.index * 120 - it.offset }

    private fun frame() {
        time += 16
        scene.render(time * 1_000_000)
        seen += scrolled()
    }

    private fun scroll(dx: Float) {
        scene.sendPointerEvent(PointerEventType.Scroll, Offset(200f, 100f), scrollDelta = Offset(dx, 0f), timeMillis = time, type = PointerType.Mouse)
        frame()
    }

    /** The Steam Deck's left trackpad: a swipe of small steps, the lift, the flywheel's spin after it. */
    private fun deckSwipe(direction: Float) {
        WheelFinger.down()
        repeat(12) { scroll(.15f * direction) }
        WheelFinger.up(spins = true)
        repeat(40) { scroll(.3f * direction) }
        WheelFinger.stopped()
        repeat(30) { frame() }
    }

    private fun goToEnd() {
        state.requestScrollToItem(7)
        repeat(2) { frame() }
        assertEquals(620, scrolled())
        seen.clear()
    }

    @Test
    fun `a swipe with its spin moves exactly one item`() {
        deckSwipe(1f)
        assertEquals(120, scrolled())
        assertTrue(seen.all { it in 0..120 }, "never past the next item: $seen")
        deckSwipe(1f)
        assertEquals(240, scrolled())
        deckSwipe(-1f)
        assertEquals(120, scrolled())
    }

    @Test
    fun `the row follows a swipe only a little before it pages`() {
        WheelFinger.down()
        scroll(.4f)
        scroll(.4f)
        assertEquals(.8f * STEP * WheelPaging.FOLLOW, scrolled().toFloat(), 1f)
    }

    @Test
    fun `the last item stays put`() {
        goToEnd()
        deckSwipe(1f)
        assertTrue(seen.all { it == 620 }, "moved past the end: $seen")
    }

    @Test
    fun `the first item stays put`() {
        deckSwipe(-1f)
        assertTrue(seen.all { it == 0 }, "moved past the start: $seen")
    }

    @Test
    fun `from the end a swipe back goes to the item before the one nearest the anchor`() {
        goToEnd()
        deckSwipe(-1f)
        assertEquals(480, scrolled())
    }

    @Test
    fun `each tilt-wheel notch moves one item`() {
        scroll(1f)
        scroll(1f)
        repeat(30) { frame() }
        assertEquals(240, scrolled())
    }

    @Test
    fun `a touchpad's momentum without a reported finger still moves one item`() {
        var delta = .3f
        repeat(60) {
            scroll(delta)
            delta *= .95f
        }
        repeat(30) { frame() }
        assertEquals(120, scrolled())
    }

    private companion object {
        const val STEP = 64f
    }
}
