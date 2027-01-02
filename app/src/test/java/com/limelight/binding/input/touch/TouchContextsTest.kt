package com.limelight.binding.input.touch

import com.limelight.nvstream.input.MouseInput
import com.limelight.preferences.PreferenceConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    private fun relative(prefs: PreferenceConfiguration.() -> Unit = {}): List<RelativeTouchContext> =
        PreferenceConfiguration().apply { touchPadSensitivity = 100; prefs() }.let { p -> List(2) { RelativeTouchContext(mouse, it, 2560, 1440, area, p, timer) } }

    private fun List<TouchContext>.fingers(count: Int) = forEach { it.setPointerCount(count) }
    private fun heard() = mouse.events.toList().also { mouse.events.clear() }

    @Test
    fun aTapOnTheGamingTrackpadClicksWithAsManyFingers() {
        val fingers = relative()
        val (first, second) = fingers
        fingers.fingers(1)
        first.touchDownEvent(100, 100, 0, true)
        first.touchUpEvent(105, 100, 100)
        assertEquals(listOf("down 1"), heard())
        timer.advance(100)
        assertEquals(listOf("up 1"), heard())
        first.touchDownEvent(100, 100, 1000, true)
        fingers.fingers(2)
        second.touchDownEvent(300, 100, 1010, true)
        second.touchUpEvent(300, 100, 1100)
        fingers.fingers(1)
        first.touchUpEvent(100, 100, 1110)
        timer.advance(100)
        assertEquals("one click of the right button, none of the left", listOf("down 3", "up 3"), heard())
        // Too long for a tap, too short for a drag
        first.touchDownEvent(100, 100, 2000, true)
        first.touchUpEvent(100, 100, 2400)
        assertEquals(emptyList<String>(), heard())
    }

    @Test
    fun aFingerHeldStillDragsAndACancelLetsGo() {
        val fingers = relative()
        fingers.fingers(1)
        val first = fingers[0]
        first.touchDownEvent(100, 100, 0, true)
        timer.advance(650)
        first.touchMoveEvent(110, 100, 700)
        first.touchUpEvent(110, 100, 750)
        assertEquals("twice as far on a screen twice as large", listOf("down 1", "move 20,0", "up 1"), heard())
        first.touchDownEvent(100, 100, 1000, true)
        timer.advance(650)
        first.cancelTouch()
        first.touchUpEvent(100, 100, 1700)
        assertEquals(listOf("down 1", "up 1"), heard())
        // Moved before the time is up: no drag begins later
        first.touchDownEvent(100, 100, 2000, true)
        first.touchMoveEvent(150, 100, 2100)
        timer.advance(1000)
        assertEquals(listOf("move 100,0"), heard())
    }

    @Test
    fun twoFingersScrollOnTheGamingTrackpadAndASmallCreepIsKept() {
        val fingers = relative()
        fingers.fingers(2)
        val (first, second) = fingers
        first.touchDownEvent(100, 100, 0, true)
        second.touchDownEvent(300, 100, 0, true)
        first.touchMoveEvent(100, 110, 10)
        assertEquals("still a tap", emptyList<String>(), heard())
        first.touchMoveEvent(100, 130, 20)
        second.touchMoveEvent(300, 130, 20)
        assertEquals(listOf("scroll 200"), heard())
        // On a PC smaller than the screen one pixel is less than one: it adds up instead of getting lost
        val slow = RelativeTouchContext(mouse, 0, 512, 288, area, PreferenceConfiguration().apply { touchPadSensitivity = 100 }, timer)
        slow.setPointerCount(1)
        slow.touchDownEvent(100, 100, 0, true)
        for (x in 101..108) slow.touchMoveEvent(x, 100, 10)
        assertEquals("eight pixels of 0.4, rounded", 4, heard().count { it == "move 1,0" })
    }

    @Test
    fun theLaptopTouchpadTurnsItsAxesAndLetsGoOfADragThatIsCancelled() {
        val finger = TrackpadContext(mouse, 0, timer, true, 100)
        finger.setPointerCount(1)
        finger.touchDownEvent(100, 100, 0, true)
        finger.touchMoveEvent(108, 100, 100)
        assertEquals(listOf("move 0,8"), heard())
        finger.cancelTouch()
        assertTrue(finger.isCancelled)
        finger.touchMoveEvent(200, 100, 200)
        finger.touchUpEvent(200, 100, 210)
        assertEquals(emptyList<String>(), heard())
        // Tap, then hold: the button is down when Android takes the touch away
        finger.touchDownEvent(100, 100, 1000, true)
        finger.touchUpEvent(100, 100, 1050)
        finger.touchDownEvent(100, 100, 1100, true)
        finger.touchMoveEvent(100, 140, 1200)
        finger.cancelTouch()
        val events = heard()
        assertEquals("down 1", events.first())
        assertEquals("$events", "up 1", events.last())
    }

    @Test
    fun twoFingersSideWaysScrollSideWaysAndGoOnWhenFlicked() {
        val fingers = List(2) { TrackpadContext(mouse, it, timer) }
        fingers.fingers(1)
        fingers[0].touchDownEvent(100, 100, 0, true)
        fingers.fingers(2)
        fingers[1].touchDownEvent(200, 100, 0, true)
        for (i in 1..5) fingers[1].touchMoveEvent(200 + i * 40, 100, i * 10L)
        val scrolled = heard()
        assertTrue("$scrolled", scrolled.size >= 3 && scrolled.all { it.startsWith("hscroll -") })
        fingers[1].touchUpEvent(400, 100, 50)
        timer.advance(100)
        val after = heard()
        assertTrue("$after", after.size > 3 && after.all { it.startsWith("hscroll -") })
        // The finger that is left does not pull the pointer while the scroll ends
        fingers.fingers(1)
        fingers[0].touchDownEvent(100, 100, 200, false)
        heard()
        fingers[0].touchMoveEvent(140, 100, 210)
        assertEquals(emptyList<String>(), heard())
    }

    @Test
    fun theGamingTrackpadMovesTheMouseByTheFingersMotion() {
        val prefs = PreferenceConfiguration().apply {
            touchPadSensitivity = 100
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
