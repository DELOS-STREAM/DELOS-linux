package com.limelight.shell.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** [smoothWheelScrolling] fed real scroll events: a page with a wide row of covers and a narrow row in it. */
class WheelScrollSceneTest {
    private val page = ScrollState(0)
    private val wide = ScrollState(0)
    private val narrow = ScrollState(0)
    private val scene = ImageComposeScene(400, 300, Density(1f)) {
        Column(Modifier.fillMaxSize().smoothWheelScrolling(page).verticalScroll(page)) {
            Box(Modifier.height(100.dp))
            // y 100..200
            Row(Modifier.fillMaxWidth().height(100.dp).smoothWheelScrolling(wide, vertical = false).horizontalScroll(wide)) { Box(Modifier.size(2000.dp, 100.dp)) }
            // y 200..300, x 0..100: less than half the window wide
            Row(Modifier.width(100.dp).height(100.dp).smoothWheelScrolling(narrow, vertical = false).horizontalScroll(narrow)) { Box(Modifier.size(2000.dp, 100.dp)) }
            Box(Modifier.height(2000.dp))
        }
    }
    private var time = 0L

    @BeforeTest
    fun start() {
        WheelFinger.reset()
        WheelScroller.reset()
        frame()
    }

    @AfterTest
    fun close() {
        scene.close()
        WheelScroller.reset()
    }

    private fun frame() {
        time += 16
        scene.render(time * 1_000_000)
    }

    private fun settle() = repeat(120) { frame() }

    private fun scroll(at: Offset, dy: Float, dx: Float = 0f) {
        scene.sendPointerEvent(PointerEventType.Scroll, at, scrollDelta = Offset(dx, dy), timeMillis = time, type = PointerType.Mouse)
        frame()
    }

    @Test
    fun `a notch over the page glides it one wheel line`() {
        scroll(Offset(200f, 50f), 1f)
        frame()
        assertTrue(page.value in 1..25, "glides, no jump: ${page.value}")
        settle()
        assertEquals(Motion.WHEEL_LINE.toInt(), page.value)
        assertEquals(0, wide.value)
    }

    @Test
    fun `a plain notch over a wide row scrolls the row sideways, not the page`() {
        scroll(Offset(200f, 150f), 1f)
        settle()
        assertEquals(Motion.WHEEL_LINE.toInt(), wide.value)
        assertEquals(0, page.value)
    }

    @Test
    fun `a plain notch over a narrow row scrolls the page`() {
        scroll(Offset(50f, 250f), 1f)
        settle()
        assertEquals(0, narrow.value)
        assertEquals(Motion.WHEEL_LINE.toInt(), page.value)
    }

    @Test
    fun `fast notches add up and accelerate`() {
        // The notches' own boost (WheelBoost, tested in WheelSpringTest) for the same times: the spring runs all of it
        val boost = WheelBoost()
        var lines = 0.0
        repeat(4) {
            lines += boost.notch(1.0, time / 1000.0)
            scroll(Offset(200f, 50f), 1f)
            time += 14
        }
        settle()
        assertTrue(lines > 4.5, "notches 30 ms apart accelerate: $lines lines")
        assertTrue(kotlin.math.abs(page.value - lines * Motion.WHEEL_LINE) <= 1, "${page.value}")
    }

    @Test
    fun `a touchpad's fractions stay the platform's, and a whole step right after them too`() {
        repeat(5) { scroll(Offset(200f, 50f), .25f) }
        assertTrue(page.value > 0, "the platform scrolls the touchpad")
        scroll(Offset(200f, 50f), 1f)
        assertEquals(null, WheelScroller.claimed, "a whole step amid the touchpad's went to the spring")
        // A wheel's notch once the touchpad has rested glides on the spring from wherever the touchpad left the page
        settle()
        val rest = page.value
        scroll(Offset(200f, 50f), 1f)
        settle()
        // The page's whole pixels: the touchpad's scroll can leave it a fraction of one
        assertTrue(kotlin.math.abs(page.value - (rest + Motion.WHEEL_LINE.toInt())) <= 1, "${page.value} from $rest")
    }

    @Test
    fun `a notch with Ctrl held stays the platform's`() {
        scene.sendPointerEvent(PointerEventType.Scroll, Offset(200f, 50f), scrollDelta = Offset(0f, 1f), timeMillis = time,
            type = PointerType.Mouse, keyboardModifiers = PointerKeyboardModifiers(isCtrlPressed = true))
        frame()
        assertEquals(null, WheelScroller.claimed)
    }
}
