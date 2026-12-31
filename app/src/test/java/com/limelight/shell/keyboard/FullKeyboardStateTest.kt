package com.limelight.shell.keyboard

import android.os.Looper
import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** The controller's buttons on the open Full keyboard: what reaches the PC, what repeats, what latches and what closes it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class FullKeyboardStateTest {
    private val sent = ArrayList<Pair<Int, Boolean>>()
    private val host = object : FullKeyboardHost {
        lateinit var state: FullKeyboardState
        override val stickyModifiers = false
        override fun sendKey(code: Int, down: Boolean) { sent += code to down }
        override fun haptic(haptic: KeyHaptic) = Unit
        override fun close() = state.hide()
    }
    private val state = FullKeyboardState(host).also { host.state = it }

    @Before fun open() = state.show()

    private fun down(button: Int, repeat: Int = 0) = assertTrue(state.onControllerKey(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, button, repeat)))
    private fun up(button: Int) = assertTrue(state.onControllerKey(KeyEvent(0, 0, KeyEvent.ACTION_UP, button, 0)))
    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test
    fun bXL1AndR1RepeatTheirKeyWhileHeldAndStopOnRelease() {
        val keys = mapOf(
            KeyEvent.KEYCODE_BUTTON_B to KeyEvent.KEYCODE_DEL,
            KeyEvent.KEYCODE_BUTTON_X to KeyEvent.KEYCODE_SPACE,
            KeyEvent.KEYCODE_BUTTON_L1 to KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_BUTTON_R1 to KeyEvent.KEYCODE_DPAD_RIGHT,
        )
        for ((button, key) in keys) {
            sent.clear()
            down(button)
            // The system's own repeats add nothing
            down(button, repeat = 1)
            assertEquals(listOf(key to true), sent)
            idle(PAD_REPEAT_DELAY_MS + 2 * PAD_REPEAT_INTERVAL_MS)
            assertEquals(List(4) { key to true }, sent)
            up(button)
            idle(1000)
            assertEquals(List(4) { key to true } + (key to false), sent)
            assertTrue(state.open)
        }
    }

    @Test
    fun yLatchesShiftUntilItIsPressedAgain() {
        val shift = KeyEvent.KEYCODE_SHIFT_LEFT
        down(KeyEvent.KEYCODE_BUTTON_Y); up(KeyEvent.KEYCODE_BUTTON_Y)
        assertEquals(listOf(shift to true), sent)
        assertTrue(state.shifted)
        down(KeyEvent.KEYCODE_BUTTON_Y); up(KeyEvent.KEYCODE_BUTTON_Y)
        assertEquals(listOf(shift to true, shift to false), sent)
        assertFalse(state.shifted)
    }

    @Test
    fun l3DoesNothing() {
        down(KeyEvent.KEYCODE_BUTTON_THUMBL); up(KeyEvent.KEYCODE_BUTTON_THUMBL)
        assertTrue(sent.isEmpty())
        assertFalse(state.shifted)
        assertTrue(state.open)
    }

    @Test
    fun startClosesOnReleaseAndLetsGoOfTheHeldKeys() {
        down(KeyEvent.KEYCODE_BUTTON_Y); up(KeyEvent.KEYCODE_BUTTON_Y)
        down(KeyEvent.KEYCODE_BUTTON_L1)
        sent.clear()
        down(KeyEvent.KEYCODE_BUTTON_START)
        // The still held L1 repeats its press meanwhile: that is no new button
        down(KeyEvent.KEYCODE_BUTTON_L1, repeat = 3)
        assertTrue(state.open)
        up(KeyEvent.KEYCODE_BUTTON_START)
        assertFalse(state.open)
        assertEquals(setOf(KeyEvent.KEYCODE_DPAD_LEFT to false, KeyEvent.KEYCODE_SHIFT_LEFT to false), sent.toSet())
        idle(1000)
        assertEquals(2, sent.size)
    }

    @Test
    fun startPressedWithAnotherButtonDoesNotClose() {
        // Select reached the keyboard
        down(KeyEvent.KEYCODE_BUTTON_START); down(KeyEvent.KEYCODE_BUTTON_SELECT)
        up(KeyEvent.KEYCODE_BUTTON_START); up(KeyEvent.KEYCODE_BUTTON_SELECT)
        assertTrue(state.open)
        // Select completed the menu's shortcut, so the menu took it
        down(KeyEvent.KEYCODE_BUTTON_START)
        state.menuTookKey()
        up(KeyEvent.KEYCODE_BUTTON_START)
        assertTrue(state.open)
        // Alone it closes again
        down(KeyEvent.KEYCODE_BUTTON_START); up(KeyEvent.KEYCODE_BUTTON_START)
        assertFalse(state.open)
    }

    @Test
    fun aStartPressedBeforeTheKeyboardOpenedDoesNotCloseIt() {
        up(KeyEvent.KEYCODE_BUTTON_START)
        assertTrue(state.open)
    }

    private fun hat(action: Int, x: Float) {
        val now = android.os.SystemClock.uptimeMillis()
        val place = android.view.MotionEvent.PointerCoords().also { it.setAxisValue(android.view.MotionEvent.AXIS_HAT_X, x) }
        val event = android.view.MotionEvent.obtain(now, now, action, 1, arrayOf(android.view.MotionEvent.PointerProperties()), arrayOf(place),
            0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_JOYSTICK, 0)
        assertTrue(state.onControllerMotion(event))
        event.recycle()
    }

    @Test
    fun aDpadHeldAsTheFocusGoesStopsMoving() {
        state.settled()
        hat(android.view.MotionEvent.ACTION_MOVE, 1f)
        val at = state.focus
        // Android's cancel repeats where the hat was
        hat(android.view.MotionEvent.ACTION_CANCEL, 1f)
        idle(PAD_REPEAT_DELAY_MS + 5 * PAD_REPEAT_INTERVAL_MS)
        assertEquals(at, state.focus)
    }

    /** On an external display the stream menu opens over it without any focus going. */
    @Test
    fun aDpadHeldAsTheStreamMenuOpensStopsMoving() {
        state.settled()
        hat(android.view.MotionEvent.ACTION_MOVE, 1f)
        val at = state.focus
        state.letGo()
        idle(PAD_REPEAT_DELAY_MS + 5 * PAD_REPEAT_INTERVAL_MS)
        assertEquals(at, state.focus)
    }
}
