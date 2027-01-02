package com.limelight.binding.input

import android.os.Looper
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import com.limelight.binding.input.capture.InputCaptureProvider
import com.limelight.binding.input.touch.TouchContext
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shadows.ShadowMoonBridge
import com.limelight.ui.StreamContainer
import com.limelight.utils.PanZoomHandler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.RETURNS_DEFAULTS
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter
import java.time.Duration

/** What the PC gets from a mouse, a pen, fingers on the screen and a laptop's touchpad over the picture (1000 x 500). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class])
class PointersOnAStreamTest {
    private val told = mutableListOf<String>()
    private val asked = mutableListOf<String>()
    /** A PC that takes touches and pen strokes as such; an old one wants a mouse. */
    private var modern = true
    private val conn: NvConnection = mock(NvConnection::class.java) { call ->
        if (!call.method.name.startsWith("send")) RETURNS_DEFAULTS.answer(call) else {
            told += (listOf(call.method.name.removePrefix("send").removePrefix("Mouse")) + call.arguments.map { if (it is Float) "%.2f".format(java.util.Locale.ROOT, it) else "$it" }).joinToString(" ")
            if (call.method.returnType != Int::class.java) null else if (modern) 0 else MoonBridge.LI_ERR_UNSUPPORTED
        }
    }
    private val capture = mock(InputCaptureProvider::class.java).apply { `when`(isCapturingActive).thenReturn(true) }
    private val zoom = mock(PanZoomHandler::class.java)
    private val prefs = PreferenceConfiguration()
    private val picture = mock(StreamContainer::class.java).apply {
        `when`(width).thenReturn(1000); `when`(height).thenReturn(500)
        `when`(scaleX).thenReturn(1f); `when`(scaleY).thenReturn(1f)
        `when`(rootView).thenReturn(this)
    }
    private val pointer = StreamPointerHandler(RuntimeEnvironment.getApplication(), prefs, picture, zoom, object : StreamPointerHandler.Host {
        override fun conn() = conn
        override fun inputCaptureProvider() = capture
        override fun toggleKeyboard() { asked += "keyboard" }
        override fun toggleFullKeyboard() { asked += "full keyboard" }
        override fun showGameMenu() { asked += "menu" }
    })
    private var now = 1000L

    private fun event(
        action: Int, vararg at: Pair<Int, Int>, index: Int = 0, source: Int = InputDevice.SOURCE_TOUCHSCREEN, tool: Int = MotionEvent.TOOL_TYPE_FINGER,
        buttons: Int = 0, button: Int = 0, flags: Int = 0, shape: MotionEvent.PointerCoords.() -> Unit = {},
    ): MotionEvent = MotionEvent.obtain(
        now, now, action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), at.size,
        Array(at.size) { MotionEvent.PointerProperties().apply { id = it; toolType = tool } },
        Array(at.size) { MotionEvent.PointerCoords().apply { x = at[it].first.toFloat(); y = at[it].second.toFloat(); pressure = 0.5f; shape() } },
        0, buttons, 1f, 1f, 0, 0, source, flags,
    ).also { if (button != 0) ReflectionHelpers.callInstanceMethod<Any>(it, "setActionButton", ClassParameter.from(Int::class.java, button)) }

    private fun send(event: MotionEvent, on: View? = picture) = pointer.handlePointerEvent(on, event)
    private fun told() = told.toList().also { told.clear() }
    private fun pass(ms: Long) { now += ms; shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)) }

    private fun mouse(action: Int, x: Int, y: Int, buttons: Int = 0, shape: MotionEvent.PointerCoords.() -> Unit = {}) =
        send(event(action, x to y, source = InputDevice.SOURCE_MOUSE, tool = MotionEvent.TOOL_TYPE_MOUSE, buttons = buttons, shape = shape))

    @Test fun aMousePointsClicksAndScrolls() {
        prefs.mouseNavButtons = true
        mouse(MotionEvent.ACTION_HOVER_MOVE, 100, 50)
        assertEquals(listOf("Position 100 50 1000 500"), told())
        // Past the edge the pointer stays on it
        mouse(MotionEvent.ACTION_HOVER_MOVE, 1200, -5)
        assertEquals(listOf("Position 1000 0 1000 500"), told())
        listOf(MotionEvent.BUTTON_PRIMARY to 1, MotionEvent.BUTTON_TERTIARY to 2, MotionEvent.BUTTON_SECONDARY to 3, MotionEvent.BUTTON_BACK to 4,
            MotionEvent.BUTTON_FORWARD to 5).forEach { (android, pc) ->
            mouse(MotionEvent.ACTION_BUTTON_PRESS, 10, 10, android)
            mouse(MotionEvent.ACTION_BUTTON_RELEASE, 10, 10)
            assertEquals(listOf("ButtonDown $pc", "ButtonUp $pc"), told().filter { "Button" in it })
        }
        mouse(MotionEvent.ACTION_SCROLL, 10, 10) { setAxisValue(MotionEvent.AXIS_VSCROLL, -1f); setAxisValue(MotionEvent.AXIS_HSCROLL, 0.5f) }
        assertEquals(listOf("HighResScroll -120", "HighResHScroll 60"), told().filter { "Scroll" in it })
        // The side buttons are the PC's only while the player wants them there
        prefs.mouseNavButtons = false
        mouse(MotionEvent.ACTION_BUTTON_PRESS, 10, 10, MotionEvent.BUTTON_BACK)
        assertTrue(told().none { "Button" in it })
    }

    @Test fun aCapturedMouseSendsItsMotionAndAFreeOneNothing() {
        `when`(capture.eventHasRelativeMouseAxes(any())).thenReturn(true)
        `when`(capture.getRelativeAxisX(any())).thenReturn(7f)
        `when`(capture.getRelativeAxisY(any())).thenReturn(-3f)
        mouse(MotionEvent.ACTION_MOVE, 0, 0)
        prefs.absoluteMouseMode = true
        mouse(MotionEvent.ACTION_MOVE, 0, 0)
        assertEquals(listOf("Move 7 -3", "MoveAsMousePosition 7 -3 1000 500"), told())
        `when`(capture.isCapturingActive).thenReturn(false)
        assertTrue("Android would turn it into a D-pad", mouse(MotionEvent.ACTION_MOVE, 0, 0))
        assertEquals(emptyList<String>(), told())
    }

    private fun pen(action: Int, x: Int, y: Int, eraser: Boolean = false, buttons: Int = 0) = send(event(action, x to y,
        source = InputDevice.SOURCE_STYLUS, tool = if (eraser) MotionEvent.TOOL_TYPE_ERASER else MotionEvent.TOOL_TYPE_STYLUS, buttons = buttons))

    @Test fun aPenDrawsWithItsPressure() {
        pen(MotionEvent.ACTION_DOWN, 500, 250)
        pen(MotionEvent.ACTION_MOVE, 600, 250, buttons = MotionEvent.BUTTON_STYLUS_PRIMARY)
        pen(MotionEvent.ACTION_UP, 600, 250, eraser = true)
        send(event(MotionEvent.ACTION_CANCEL, 1 to 1, tool = MotionEvent.TOOL_TYPE_STYLUS))
        val strokes = told().map { it.split(" ").take(7) }
        assertEquals(listOf(
            listOf("PenEvent", "1", "1", "0", "0.50", "0.50", "0.50"), listOf("PenEvent", "3", "1", "1", "0.60", "0.50", "0.50"),
            listOf("PenEvent", "2", "2", "0", "0.60", "0.50", "0.50"), listOf("PenEvent", "7", "0", "0", "0.00", "0.00", "0.00"),
        ), strokes)
    }

    @Test fun onAnOldPcAPenIsAMouseThatHoldsStillForADoubleClick() {
        modern = false
        fun clicks(eraser: Boolean) {
            pen(MotionEvent.ACTION_DOWN, 500, 250, eraser); pass(50)
            pen(MotionEvent.ACTION_MOVE, 505, 250, eraser); pass(10)
            pen(MotionEvent.ACTION_UP, 505, 250, eraser); pass(50)
            pen(MotionEvent.ACTION_DOWN, 510, 250, eraser); pass(200)
            pen(MotionEvent.ACTION_MOVE, 600, 250, eraser); pass(10)
            pen(MotionEvent.ACTION_UP, 600, 250, eraser); pass(1000)
        }
        clicks(eraser = false)
        assertEquals(listOf("Position 500 250 1000 500", "ButtonDown 1", "ButtonUp 1", "ButtonDown 1", "Position 600 250 1000 500", "Position 600 250 1000 500", "ButtonUp 1"),
            told().filterNot { it.startsWith("Pen") })
        clicks(eraser = true)
        assertEquals(listOf("ButtonDown 3", "ButtonUp 3", "ButtonDown 3", "ButtonUp 3"), told().filter { "Button" in it })
    }

    private fun fingersOnScreen(): List<TouchContext> = List(2) { i -> mock(TouchContext::class.java).also { `when`(it.actionIndex).thenReturn(i); pointer.touchContexts()[i] = it } }

    @Test fun fingersReachAPcThatKnowsThemAndMoveTheMouseOfOneThatDoesNot() {
        prefs.enableMultiTouchScreen = true
        val (first, second) = fingersOnScreen()
        send(event(MotionEvent.ACTION_DOWN, 250 to 250))
        send(event(MotionEvent.ACTION_POINTER_DOWN, 250 to 250, 750 to 125, index = 1))
        send(event(MotionEvent.ACTION_MOVE, 500 to 250, 750 to 250))
        send(event(MotionEvent.ACTION_POINTER_UP, 500 to 250, 750 to 250, index = 1))
        send(event(MotionEvent.ACTION_CANCEL, 500 to 250))
        assertEquals(listOf("1 0 0.25 0.50", "1 1 0.75 0.25", "3 0 0.50 0.50", "3 1 0.75 0.50", "2 1 0.75 0.50", "7 0 0.00 0.00"),
            told().map { it.removePrefix("TouchEvent ").split(" ").take(4).joinToString(" ") })
        modern = false
        send(event(MotionEvent.ACTION_DOWN, 250 to 250))
        verify(first).touchDownEvent(250, 250, now, true)
        send(event(MotionEvent.ACTION_MOVE, 260 to 250, 300 to 300))
        verify(first).touchMoveEvent(260, 250, now)
        verify(second).touchMoveEvent(300, 300, now)
        // The first finger leaves: the other one goes on as the first
        send(event(MotionEvent.ACTION_POINTER_UP, 260 to 250, 300 to 300, index = 0))
        verify(first).touchUpEvent(260, 250, now)
        verify(first).touchDownEvent(300, 300, now, false)
        send(event(MotionEvent.ACTION_CANCEL, 300 to 300))
        verify(first).cancelTouch()
        verify(second).cancelTouch()
    }

    @Test fun touchesOverAZoomedPictureHitWhatIsUnderThem() {
        modern = false
        val (first) = fingersOnScreen()
        `when`(picture.scaleX).thenReturn(2f); `when`(picture.scaleY).thenReturn(2f)
        `when`(picture.x).thenReturn(-100f); `when`(picture.y).thenReturn(20f)
        send(event(MotionEvent.ACTION_DOWN, 300 to 220))
        verify(first).touchDownEvent(200, 100, now, true)
    }

    private fun tap(fingers: Int, heldMs: Long = 100) {
        val at = Array(fingers) { 100 * (it + 1) to 100 }
        send(event(MotionEvent.ACTION_DOWN, at[0]))
        for (n in 2..fingers) send(event(MotionEvent.ACTION_POINTER_DOWN, *at.copyOf(n).requireNoNulls(), index = n - 1))
        pass(heldMs)
        for (n in fingers downTo 2) send(event(MotionEvent.ACTION_POINTER_UP, *at.copyOf(n).requireNoNulls(), index = n - 1))
        send(event(MotionEvent.ACTION_UP, at[0]))
        pass(1000)
    }

    @Test fun tapsOfSeveralFingersOpenTheKeyboardsAndTheMenu() {
        prefs.enableMultiTouchScreen = true
        prefs.enableMultiTouchGestures = true
        fingersOnScreen()
        for (n in 3..5) tap(n)
        assertEquals(listOf("keyboard", "full keyboard", "menu"), asked.toList())
        // Fingers that rest on the screen, and two of them, belong to the game
        asked.clear()
        tap(3, heldMs = 400)
        tap(2)
        assertEquals(emptyList<String>(), asked.toList())
    }

    @Test fun inTheZoomModeFingersMoveThePicture() {
        prefs.enableMultiTouchScreen = true
        fingersOnScreen()
        pointer.toggleZoomMode()
        val finger = event(MotionEvent.ACTION_DOWN, 1 to 1)
        assertTrue(pointer.isZoomModeEnabled && send(finger))
        verify(zoom).handleTouchEvent(finger)
        assertEquals(emptyList<String>(), told())
        pointer.toggleZoomMode()
        send(finger)
        assertEquals(1, told().size)
    }

    private fun pad(action: Int, vararg at: Pair<Int, Int>, index: Int = 0) { send(event(action, *at, index = index, source = InputDevice.SOURCE_TOUCHPAD), null) }

    private fun touchpad() { prefs.trackpadSensitivity = 100; pointer.createTrackpadContexts() }

    @Test fun aTouchpadMovesThePointerAndClicks() {
        touchpad()
        pad(MotionEvent.ACTION_DOWN, 100 to 100); pass(50)
        pad(MotionEvent.ACTION_UP, 100 to 100)
        assertEquals(listOf("ButtonDown 1"), told())
        pass(300)
        assertEquals(listOf("ButtonUp 1"), told())
        // Two fingers: the right button
        pad(MotionEvent.ACTION_DOWN, 100 to 100)
        pad(MotionEvent.ACTION_POINTER_DOWN, 100 to 100, 200 to 100, index = 1); pass(50)
        pad(MotionEvent.ACTION_POINTER_UP, 100 to 100, 200 to 100, index = 1)
        assertEquals(listOf("ButtonDown 3"), told()); pass(300)
        pad(MotionEvent.ACTION_UP, 100 to 100)
        assertEquals(listOf("ButtonUp 3"), told()); pass(300)
        // Slowly across: eight pixels at once are eight, and a finger that stopped leaves no flick behind
        pad(MotionEvent.ACTION_DOWN, 100 to 100)
        for (x in 108..180 step 8) { pass(50); pad(MotionEvent.ACTION_MOVE, x to 100) }
        assertEquals(List(10) { "Move 8 0" }, told())
        pass(300)
        pad(MotionEvent.ACTION_UP, 180 to 100); pass(500)
        assertEquals(emptyList<String>(), told())
    }

    @Test fun aFlickGoesOnAndAFingerStopsIt() {
        touchpad()
        pad(MotionEvent.ACTION_DOWN, 100 to 100)
        for (x in 140..300 step 40) { pass(10); pad(MotionEvent.ACTION_MOVE, x to 100) }
        pad(MotionEvent.ACTION_UP, 300 to 100)
        told()
        pass(100)
        val on = told().map { it.split(" ")[1].toInt() }
        assertTrue("$on", on.size > 3 && on.zipWithNext().all { (a, b) -> b <= a + 1 } && on.all { it > 0 })
        pad(MotionEvent.ACTION_DOWN, 300 to 100); pass(100)
        assertEquals(emptyList<String>(), told())
    }

    @Test fun twoFingersScrollAndAHeldTapDrags() {
        touchpad()
        pad(MotionEvent.ACTION_DOWN, 100 to 100)
        pad(MotionEvent.ACTION_POINTER_DOWN, 100 to 100, 200 to 100, index = 1)
        for (y in 120..200 step 20) { pass(50); pad(MotionEvent.ACTION_MOVE, 100 to y, 200 to y) }
        val scrolls = told()
        assertTrue("$scrolls", scrolls.size >= 2 && scrolls.all { it.startsWith("HighResScroll ") && it.split(" ")[1].toInt() > 0 })
        pass(300)
        pad(MotionEvent.ACTION_POINTER_UP, 100 to 200, 200 to 200, index = 1)
        pad(MotionEvent.ACTION_UP, 100 to 200); pass(500)
        told()
        // Tap, then down again at once: the button stays down while the finger moves
        pad(MotionEvent.ACTION_DOWN, 100 to 100); pass(50)
        pad(MotionEvent.ACTION_UP, 100 to 100); pass(50)
        pad(MotionEvent.ACTION_DOWN, 100 to 100)
        for (x in 108..140 step 8) { pass(50); pad(MotionEvent.ACTION_MOVE, x to 100) }
        pass(300)
        pad(MotionEvent.ACTION_UP, 140 to 100); pass(500)
        assertEquals(listOf("ButtonDown 1") + List(5) { "Move 8 0" } + "ButtonUp 1", told())
    }

    @Test fun theScreenAsATrackpadKeepsTheTapsOfSeveralFingers() {
        modern = false
        prefs.touchscreenTrackpad = true
        prefs.enableMultiTouchScreen = true
        prefs.enableMultiTouchGestures = true
        fingersOnScreen()
        tap(3)
        tap(4)
        assertFalse("menu" in asked)
        assertEquals(listOf("keyboard", "full keyboard"), asked.distinct())
    }

    @Test fun aClickOfTwoFingersOnACapturedTouchpadIsTheRightButton() {
        `when`(capture.eventHasRelativeMouseAxes(any())).thenReturn(true)
        fun click(action: Int, buttons: Int) = send(event(action, 1 to 1, 2 to 2, source = InputDevice.SOURCE_TOUCHPAD, buttons = buttons, button = MotionEvent.BUTTON_PRIMARY), null)
        click(MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.BUTTON_PRIMARY)
        click(MotionEvent.ACTION_BUTTON_RELEASE, 0)
        assertEquals(listOf("ButtonDown 3", "ButtonUp 3"), told())
    }

    /** A laptop's touchpad without capture: Android gives its fingers as a mouse's. */
    private fun free(action: Int, x: Int, y: Int, source: Int = InputDevice.SOURCE_MOUSE) = send(event(action, x to y, source = source))

    @Test fun aFreeTouchpadPointsAndDragsAfterALongPress() {
        modern = false
        touchpad()
        prefs.trackpadDragDropThreshold = 250
        free(MotionEvent.ACTION_HOVER_MOVE, 100, 100)
        assertEquals(listOf("Position 100 100 1000 500"), told())
        // A tap comes as a hover that ends and begins again: short it is the left button, a little longer (two fingers) the right one
        for ((ms, button) in listOf(10L to 1, 60L to 3)) {
            free(MotionEvent.ACTION_HOVER_EXIT, 100, 100); pass(ms)
            free(MotionEvent.ACTION_HOVER_ENTER, 100, 100); pass(500)
            assertEquals(listOf("ButtonDown $button", "ButtonUp $button"), told())
        }
        // Held in one place it drags until it is let go
        free(MotionEvent.ACTION_DOWN, 100, 100); pass(300)
        free(MotionEvent.ACTION_MOVE, 101, 100); pass(20)
        free(MotionEvent.ACTION_MOVE, 300, 100); pass(20)
        free(MotionEvent.ACTION_UP, 300, 100)
        assertEquals(listOf("ButtonDown 1", "Position 300 100 1000 500", "ButtonUp 1"), told())
        // Moved away before that it only points
        pass(500)
        free(MotionEvent.ACTION_DOWN, 100, 100); pass(300)
        free(MotionEvent.ACTION_MOVE, 300, 100); pass(20)
        free(MotionEvent.ACTION_UP, 300, 100)
        assertEquals(listOf("Position 300 100 1000 500"), told())
    }

    @Test fun samsungsDesktopTapsWithItsOwnButtons() {
        modern = false
        touchpad()
        prefs.trackpadDragDropThreshold = 250
        val deX = 12290
        free(MotionEvent.ACTION_DOWN, 100, 100, deX); pass(60)
        free(MotionEvent.ACTION_UP, 100, 100, deX)
        assertEquals("a tap is the left button however long it is", listOf("ButtonDown 1", "ButtonUp 1"), told())
    }

    @Test fun aSlowerTouchOnTheRightHalfTurnsTheCameraSlower() {
        prefs.enableMultiTouchScreen = true
        prefs.enableTouchSensitivity = true
        prefs.touchSensitivity = 50
        fingersOnScreen()
        fun x() = told().last().split(" ")[3]
        send(event(MotionEvent.ACTION_DOWN, 600 to 250))
        send(event(MotionEvent.ACTION_MOVE, 600 to 250))
        send(event(MotionEvent.ACTION_MOVE, 800 to 250))
        assertEquals("0.70", x())
        send(event(MotionEvent.ACTION_UP, 800 to 250))
        // The left half steers as it is
        send(event(MotionEvent.ACTION_DOWN, 100 to 250))
        send(event(MotionEvent.ACTION_MOVE, 100 to 250))
        send(event(MotionEvent.ACTION_MOVE, 300 to 250))
        assertEquals("0.30", x())
    }
}
