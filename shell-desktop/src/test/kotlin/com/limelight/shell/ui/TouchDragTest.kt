package com.limelight.shell.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A cover's swipe up into its game info ([detectTouchVerticalDrag]) answers a finger only, never a mouse or a wheel. */
@OptIn(InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
class TouchDragTest {
    private val log = ArrayList<String>()
    private var travel = 0f
    private val scene = ImageComposeScene(200, 400, Density(1f)) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) {
            detectTouchVerticalDrag(
                onDragStart = { log += "start" },
                onDragEnd = { log += "end" },
                onDragCancel = { log += "cancel" },
            ) { _, amount -> travel += amount }
        })
    }
    private var time = 0L

    @AfterTest
    fun close() = scene.close()

    private fun touch(type: PointerEventType, y: Float) {
        time += 16
        scene.sendPointerEvent(type, listOf(ComposeScenePointer(PointerId(1), Offset(100f, y), type != PointerEventType.Release, PointerType.Touch)), timeMillis = time)
        scene.render(time * 1_000_000)
    }

    private fun mouse(type: PointerEventType, y: Float, pressed: Boolean, scroll: Offset = Offset.Zero) {
        time += 16
        scene.sendPointerEvent(type, Offset(100f, y), scrollDelta = scroll, timeMillis = time, type = PointerType.Mouse,
            buttons = PointerButtons(isPrimaryPressed = pressed),
            button = if (type == PointerEventType.Press || type == PointerEventType.Release) PointerButton.Primary else null)
        scene.render(time * 1_000_000)
    }

    @Test
    fun `a finger's swipe up is a drag`() {
        touch(PointerEventType.Press, 300f)
        for (y in 280 downTo 100 step 20) touch(PointerEventType.Move, y.toFloat())
        touch(PointerEventType.Release, 100f)
        assertEquals(listOf("start", "end"), log)
        assertTrue(travel < -150f, "travel $travel")
    }

    @Test
    fun `a mouse's drag up is none`() {
        mouse(PointerEventType.Press, 300f, pressed = true)
        for (y in 280 downTo 100 step 20) mouse(PointerEventType.Move, y.toFloat(), pressed = true)
        mouse(PointerEventType.Release, 100f, pressed = false)
        assertEquals(emptyList<String>(), log)
        assertEquals(0f, travel)
    }

    @Test
    fun `a trackpad's scroll is none`() {
        repeat(20) { mouse(PointerEventType.Scroll, 200f, pressed = false, scroll = Offset(0f, .3f)) }
        assertEquals(emptyList<String>(), log)
    }
}
