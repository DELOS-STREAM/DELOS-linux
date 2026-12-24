package com.limelight.shell

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.limelight.shell.ui.InputKinds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock

/** The shell's TV remote map (GlobalKeys.remoteButton). */
class GlobalKeysRemoteTest {
    private fun key(code: Int) = GlobalKeys.remoteButton(code)

    @Test
    fun `every remote action has its key`() {
        assertEquals(KeyEvent.KEYCODE_BUTTON_X, key(KeyEvent.KEYCODE_MENU))
        assertNull(key(KeyEvent.KEYCODE_INFO)) // the TV's own info
        assertEquals(KeyEvent.KEYCODE_BUTTON_START, key(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals(KeyEvent.KEYCODE_BUTTON_R1, key(KeyEvent.KEYCODE_CHANNEL_UP))
        assertEquals(KeyEvent.KEYCODE_BUTTON_R1, key(KeyEvent.KEYCODE_PAGE_UP))
        assertEquals(KeyEvent.KEYCODE_BUTTON_L1, key(KeyEvent.KEYCODE_CHANNEL_DOWN))
        assertEquals(KeyEvent.KEYCODE_BUTTON_L1, key(KeyEvent.KEYCODE_PAGE_DOWN))
        assertEquals(KeyEvent.KEYCODE_BUTTON_Y, key(KeyEvent.KEYCODE_PROG_YELLOW))
        assertEquals(KeyEvent.KEYCODE_BUTTON_X, key(KeyEvent.KEYCODE_PROG_BLUE))
        assertEquals(KeyEvent.KEYCODE_BUTTON_SELECT, key(KeyEvent.KEYCODE_PROG_RED))
        assertEquals(KeyEvent.KEYCODE_BUTTON_START, key(KeyEvent.KEYCODE_PROG_GREEN))
    }

    @Test
    fun `navigation and standard keys are left alone`() {
        for (code in listOf(
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_A,
            KeyEvent.KEYCODE_0,
        )) {
            assertNull(key(code))
        }
    }

    @Test
    fun `tv remote detection distinguishes remotes from gamepads and keyboards`() {
        assertFalse(InputKinds.isTvRemote(null))

        val virtualDevice = mock(InputDevice::class.java).apply {
            `when`(isVirtual).thenReturn(true)
        }
        assertFalse(InputKinds.isTvRemote(virtualDevice))

        val gamepadDevice = mock(InputDevice::class.java).apply {
            `when`(isVirtual).thenReturn(false)
            `when`(sources).thenReturn(InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_KEYBOARD)
        }
        assertFalse(InputKinds.isTvRemote(gamepadDevice))

        val keyboardDevice = mock(InputDevice::class.java).apply {
            `when`(isVirtual).thenReturn(false)
            `when`(sources).thenReturn(InputDevice.SOURCE_KEYBOARD)
            `when`(keyboardType).thenReturn(InputDevice.KEYBOARD_TYPE_ALPHABETIC)
        }
        assertFalse(InputKinds.isTvRemote(keyboardDevice))

        val tvRemoteDpad = mock(InputDevice::class.java).apply {
            `when`(isVirtual).thenReturn(false)
            `when`(sources).thenReturn(InputDevice.SOURCE_DPAD or InputDevice.SOURCE_KEYBOARD)
            `when`(keyboardType).thenReturn(InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC)
        }
        assertTrue(InputKinds.isTvRemote(tvRemoteDpad))

        // Neither a remote nor a keyboard: a mouse and a touchscreen are left alone
        for (source in listOf(InputDevice.SOURCE_MOUSE, InputDevice.SOURCE_TOUCHSCREEN)) {
            val other = mock(InputDevice::class.java).apply {
                `when`(isVirtual).thenReturn(false)
                `when`(sources).thenReturn(source)
                `when`(keyboardType).thenReturn(InputDevice.KEYBOARD_TYPE_NONE)
            }
            assertFalse(InputKinds.isTvRemote(other))
        }

        // Injected keys (a virtual device) are not a remote's, whatever they look like
        val injected = mock(InputDevice::class.java).apply {
            `when`(isVirtual).thenReturn(true)
            `when`(sources).thenReturn(InputDevice.SOURCE_DPAD or InputDevice.SOURCE_KEYBOARD)
            `when`(keyboardType).thenReturn(InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC)
        }
        assertFalse(InputKinds.isTvRemote(injected))

        // A Bluetooth remote that reports the joystick source for a consumer-control axis alone (TCL RC833) is a remote...
        val joystickRemote = mock(InputDevice::class.java).apply {
            `when`(isVirtual).thenReturn(false)
            `when`(sources).thenReturn(InputDevice.SOURCE_DPAD or InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_JOYSTICK)
            `when`(keyboardType).thenReturn(InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC)
        }
        assertTrue(InputKinds.isTvRemote(joystickRemote))

        // ...while a joystick with a stick is a pad
        val stickPad = mock(InputDevice::class.java).apply {
            `when`(isVirtual).thenReturn(false)
            `when`(sources).thenReturn(InputDevice.SOURCE_DPAD or InputDevice.SOURCE_KEYBOARD or InputDevice.SOURCE_JOYSTICK)
            `when`(keyboardType).thenReturn(InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC)
            `when`(getMotionRange(MotionEvent.AXIS_X, InputDevice.SOURCE_JOYSTICK)).thenReturn(mock(InputDevice.MotionRange::class.java))
        }
        assertFalse(InputKinds.isTvRemote(stickPad))
    }

    @Test
    fun `mapped context menu right menu and tabs dispatch once on release`() {
        val actions = mutableListOf<Int>()
        val keys = GlobalKeys().apply { listener = actions::add }
        val remotes = listOf(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_PROG_BLUE,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN)
        for (remote in remotes) {
            val mapped = key(remote)!!
            val before = actions.size
            assertTrue(keys.dispatch(event(mapped, KeyEvent.ACTION_DOWN)))
            assertEquals(before, actions.size)
            assertTrue(keys.dispatch(event(mapped, KeyEvent.ACTION_UP)))
            assertEquals(before + 1, actions.size)
            assertEquals(mapped, actions.last())
        }
    }

    @Test
    fun `yellow follows Y action precedence and a canceled release never acts`() {
        val actions = mutableListOf<String>()
        val keys = GlobalKeys().apply {
            canUndo = { true }; onUndo = { actions.add("undo") }
            canSearch = { true }; onSearch = { actions.add("search") }
            canFilter = { true }; onFilter = { actions.add("filter") }
        }
        val yellow = key(KeyEvent.KEYCODE_PROG_YELLOW)!!
        assertTrue(keys.dispatch(event(yellow, KeyEvent.ACTION_DOWN)))
        assertTrue(keys.dispatch(event(yellow, KeyEvent.ACTION_UP, canceled = true)))
        assertTrue(keys.dispatch(event(yellow, KeyEvent.ACTION_UP, repeat = 1)))
        assertTrue(actions.isEmpty())
        keys.dispatch(event(yellow, KeyEvent.ACTION_UP))
        keys.canUndo = { false }
        keys.dispatch(event(yellow, KeyEvent.ACTION_UP))
        keys.canSearch = { false }
        keys.dispatch(event(yellow, KeyEvent.ACTION_UP))
        assertEquals(listOf("undo", "search", "filter"), actions)
    }

    @Test
    fun `a pad's View button that the Shield reports as Back is Select`() {
        assertEquals(KeyEvent.KEYCODE_BUTTON_SELECT, GlobalKeys.padButton(KeyEvent.KEYCODE_BACK, 314, shieldTv = true))
        assertNull(GlobalKeys.padButton(KeyEvent.KEYCODE_BACK, 305, shieldTv = true)) // the Back Android makes of an unused B
        assertNull(GlobalKeys.padButton(KeyEvent.KEYCODE_BACK, 158, shieldTv = true)) // a real Back key
        assertNull(GlobalKeys.padButton(KeyEvent.KEYCODE_BUTTON_B, 305, shieldTv = true))
        assertNull(GlobalKeys.padButton(KeyEvent.KEYCODE_BACK, 314, shieldTv = false))
    }

    private fun event(code: Int, action: Int, repeat: Int = 0, canceled: Boolean = false) =
        mock(KeyEvent::class.java).apply {
            `when`(keyCode).thenReturn(code)
            `when`(this.action).thenReturn(action)
            `when`(repeatCount).thenReturn(repeat)
            `when`(isCanceled).thenReturn(canceled)
        }
}
