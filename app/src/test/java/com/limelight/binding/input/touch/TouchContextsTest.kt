package com.limelight.binding.input.touch

import com.limelight.nvstream.input.MouseInput
import com.limelight.preferences.PreferenceConfiguration
import org.junit.Assert.assertEquals
import org.junit.Test

/** What a finger does to the PC's mouse in the touch contexts Android and DELOS for Linux share. */
class TouchContextsTest {
    private val mouse = RecordingMouse()
    private val timer = ManualTimer()
    private val area = object : TouchArea {
        override fun getWidth() = 1280
        override fun getHeight() = 720
    }

    @Test
    fun aLongPressIsARightClick() {
        val finger = AbsoluteTouchContext(mouse, 0, area, false, timer)
        finger.setPointerCount(1)
        finger.touchDownEvent(100, 100, 0, true)
        timer.advance(700)
        finger.touchUpEvent(100, 100, 700)

        assertEquals(listOf("position 100,100", "down 1", "up 1", "down 3", "up 3"), mouse.events)
    }

    @Test
    fun aQuickTapIsALeftClickReleasedAMomentLater() {
        val finger = AbsoluteTouchContext(mouse, 0, area, false, timer)
        finger.setPointerCount(1)
        finger.touchDownEvent(200, 300, 0, true)
        finger.touchUpEvent(200, 300, 50)
        assertEquals(listOf("position 200,300", "down 1"), mouse.events)

        timer.advance(100)
        assertEquals(listOf("position 200,300", "down 1", "up 1"), mouse.events)
    }

    @Test
    fun aSecondFingerScrollsAndCancelsTheFirst() {
        val first = AbsoluteTouchContext(mouse, 0, area, false, timer)
        val second = AbsoluteTouchContext(mouse, 1, area, false, timer)
        listOf(first, second).forEach { it.setPointerCount(1) }
        first.touchDownEvent(100, 100, 0, true)
        listOf(first, second).forEach { it.setPointerCount(2) }
        second.touchDownEvent(300, 100, 10, true)
        second.touchMoveEvent(300, 140, 20)
        timer.advance(1_000)

        assertEquals(listOf("scroll 120"), mouse.events)
    }

    @Test
    fun theGamingTrackpadMovesTheMouseByTheFingersMotion() {
        val prefs = PreferenceConfiguration().apply {
            touchPadSensitivity = 100
            touchPadYSensitity = 100
        }
        val finger = RelativeTouchContext(mouse, 0, 1280, 720, area, prefs, timer)
        finger.setPointerCount(1)
        finger.touchDownEvent(100, 100, 0, true)
        finger.touchMoveEvent(160, 70, 30)

        assertEquals(listOf("move 60,-30"), mouse.events)
    }

    private class RecordingMouse : MouseInput {
        val events = mutableListOf<String>()
        override fun sendMouseMove(deltaX: Short, deltaY: Short) { events += "move $deltaX,$deltaY" }
        override fun sendMousePosition(x: Short, y: Short, referenceWidth: Short, referenceHeight: Short) { events += "position $x,$y" }
        override fun sendMouseMoveAsMousePosition(deltaX: Short, deltaY: Short, referenceWidth: Short, referenceHeight: Short) {
            events += "move-as-position $deltaX,$deltaY"
        }
        override fun sendMouseButtonDown(mouseButton: Byte) { events += "down $mouseButton" }
        override fun sendMouseButtonUp(mouseButton: Byte) { events += "up $mouseButton" }
        override fun sendMouseHighResScroll(scrollAmount: Short) { events += "scroll $scrollAmount" }
        override fun sendMouseHighResHScroll(scrollAmount: Short) { events += "hscroll $scrollAmount" }
    }

    /** A timer whose time moves only when the test says so. */
    private class ManualTimer : TouchTimer {
        private class Pending(val action: Runnable, val at: Long)

        private var now = 0L
        private val pending = mutableListOf<Pending>()

        override fun post(action: Runnable) = postDelayed(action, 0)
        override fun postDelayed(action: Runnable, delayMs: Long) { pending += Pending(action, now + delayMs) }
        override fun removeCallbacks(action: Runnable) { pending.removeAll { it.action === action } }
        override fun removeAll() = pending.clear()

        fun advance(ms: Long) {
            val end = now + ms
            while (true) {
                val next = pending.filter { it.at <= end }.minByOrNull { it.at } ?: break
                pending.remove(next)
                now = next.at
                next.action.run()
            }
            now = end
        }
    }
}
