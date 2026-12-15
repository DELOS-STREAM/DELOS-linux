package com.limelight.shell.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The media viewer's wheel paging ([wheelPagingBy]) fed real scroll events: one swipe with all its momentum is one page. */
class WheelPagingSceneTest {
    private val pages = ArrayList<Int>()
    private val follows = ArrayList<Float>()
    private val scene = ImageComposeScene(400, 300, Density(1f)) {
        Box(Modifier.fillMaxSize().wheelPagingBy(STEP, onFollow = { follows += it }, onPage = { pages += it }))
    }
    private var time = 0L

    @BeforeTest
    fun start() = frame()

    @AfterTest
    fun close() = scene.close()

    private fun frame() {
        time += 16
        scene.render(time * 1_000_000)
    }

    private fun scroll(dx: Float, dy: Float = 0f) {
        scene.sendPointerEvent(PointerEventType.Scroll, Offset(200f, 150f), scrollDelta = Offset(dx, dy), timeMillis = time, type = PointerType.Mouse)
        frame()
    }

    /** Frames for [ms] milliseconds without a scroll. */
    private fun quiet(ms: Long) = repeat((ms / 16 + 2).toInt()) { frame() }

    @Test
    fun `the Steam Deck's fast swipe with its spin pages exactly once`() {
        // The left trackpad as a plain wheel: fractions while the finger moves, then whole notches of the spin, a frame apart
        repeat(12) { scroll(.15f) }
        repeat(60) { scroll(1f) }
        quiet(WheelPaging.QUIET_MS)
        assertEquals(listOf(1), pages.filter { it != 0 })
        assertTrue(follows.all { it in 0f..STEP * WheelPaging.FOLLOW }, "followed too far: $follows")
    }

    @Test
    fun `two swipes a pause apart page twice and noise moves nothing`() {
        repeat(20) { scroll(-.3f) }
        quiet(WheelPaging.QUIET_MS)
        repeat(3) { scroll(.1f) }
        quiet(WheelPaging.QUIET_MS)
        repeat(20) { scroll(-.3f) }
        quiet(WheelPaging.QUIET_MS)
        assertEquals(listOf(-1, 0, -1), pages)
    }

    @Test
    fun `each tilt-wheel notch a pause apart pages and an upright scroll passes by`() {
        scroll(1f)
        quiet(WheelPaging.QUIET_MS)
        scroll(1f)
        scroll(0f, 1f)
        quiet(WheelPaging.QUIET_MS)
        scroll(0f, 1f)
        quiet(WheelPaging.QUIET_MS)
        assertEquals(listOf(1, 1), pages)
    }

    private companion object {
        const val STEP = 64f
    }
}
