package com.limelight.binding.input

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.input.ControllerPacket as Host
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.shadows.Pads
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowInputDevices
import com.limelight.shadows.ShadowMoonBridge
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyByte
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.`when`
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A controller that goes lifts its touchpad's fingers, and one that is the mouse leaves what the rest of its player holds. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class, ShadowGameManager::class, ShadowInputDevices::class])
internal class PadLeavesNothingHeldTest : PadOnAStream() {
    private data class Touch(val player: Int, val type: Byte, val finger: Int)

    private val touches = mutableListOf<Touch>()
    private var refused = false
    private var time = 0L

    @After fun unplug() = ShadowInputDevices.CONNECTED.clear()

    /** Two pads that have played, without [several] one player. */
    private fun stream(several: Boolean = false) {
        prefs.multiController = several
        prefs.gamepadTouchpadAsMouse = false
        for (id in 1..2) Pads.connect(id, "DualSense Wireless Controller", 0x054c, 0x0ce6, touchpad = true)
        start(NvConnection::class.java)
        `when`(conn.sendControllerTouchEvent(anyByte(), anyByte(), anyInt(), anyFloat(), anyFloat(), anyFloat())).thenAnswer {
            if (refused) MoonBridge.LI_ERR_UNSUPPORTED else { touches += Touch((it.arguments[0] as Byte).toInt(), it.getArgument(1), it.getArgument(2)); 0 }
        }
        for (id in 1..2) { press(id, KeyEvent.KEYCODE_BUTTON_R1); let(id, KeyEvent.KEYCODE_BUTTON_R1) }
        sent.clear()
    }

    private fun key(pad: Int, action: Int, code: Int) = KeyEvent(time, time, action, code, 0, 0, pad, 0, 0, InputDevice.SOURCE_GAMEPAD)
        .also { time += 1000; shadowOf(it).setDevice(InputDevice.getDevice(pad)) }

    private fun press(pad: Int, code: Int) = handler.handleButtonDown(key(pad, KeyEvent.ACTION_DOWN, code))
    private fun let(pad: Int, code: Int) = handler.handleButtonUp(key(pad, KeyEvent.ACTION_UP, code))

    private fun touch(pad: Int, action: Int, vararg fingers: Int) {
        val ids = Array(fingers.size) { i -> MotionEvent.PointerProperties().apply { id = fingers[i]; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val places = Array(fingers.size) { MotionEvent.PointerCoords().apply { x = 480f; y = 270f } }
        val event = MotionEvent.obtain(0, 10, action, fingers.size, ids, places, 0, 0, 1f, 1f, pad, 0, InputDevice.SOURCE_TOUCHPAD, 0)
        shadowOf(event).setDevice(InputDevice.getDevice(pad))
        handler.tryHandleTouchpadEvent(event)
    }

    private fun twoFingers(pad: Int) {
        touch(pad, MotionEvent.ACTION_DOWN, 0)
        touch(pad, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 0, 1)
    }

    private fun leave(pad: Int) {
        ShadowInputDevices.CONNECTED.remove(pad)
        handler.onInputDeviceRemoved(pad)
    }

    private fun onScreen(buttons: Int) = handler.reportOscState(buttons, 0, 0, 0, 0, 0, 0)

    private fun context(pad: Int): ControllerHandler.InputDeviceContext {
        val field = ControllerHandler::class.java.getDeclaredField("inputDeviceContexts").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        return (field.get(handler) as ControllerHandler.Contexts<ControllerHandler.InputDeviceContext>).get(pad)
    }

    @Test fun aControllerThatGoesLiftsItsFingers() {
        stream(several = true)
        twoFingers(2)
        touches.clear()
        leave(2)
        assertEquals(List(2) { Touch(1, MoonBridge.LI_TOUCH_EVENT_UP, it) }, touches)
        // At their last place
        verify(conn).sendControllerTouchEvent(1, MoonBridge.LI_TOUCH_EVENT_UP, 1, .25f, .25f, 0f)
    }

    @Test fun theFingersOfThePlayersOtherPadStay() {
        stream()
        touch(1, MotionEvent.ACTION_DOWN, 0)
        twoFingers(2)
        touches.clear()
        leave(2)
        assertEquals("finger 0 is the other pad's too", listOf(Touch(0, MoonBridge.LI_TOUCH_EVENT_UP, 1)), touches)
        touches.clear()
        leave(1)
        assertEquals(listOf(Touch(0, MoonBridge.LI_TOUCH_EVENT_UP, 0)), touches)
    }

    /** Android changes a pad with a touchpad as the pointer's capture comes and goes. */
    @Test fun aPadThatChangedStillLiftsItsFinger() {
        stream()
        touch(2, MotionEvent.ACTION_DOWN, 0)
        handler.onInputDeviceChanged(2)
        touches.clear()
        leave(2)
        assertEquals(listOf(Touch(0, MoonBridge.LI_TOUCH_EVENT_UP, 0)), touches)
    }

    /** The finger's own lift reaches the menu, or on an external display the stream: the host has it up already. */
    @Test fun theFingersLiftAsTheMenuOrTheKeyboardTakesTheInput() {
        val up = Touch(0, MoonBridge.LI_TOUCH_EVENT_UP, 0)
        val ways = mapOf<String, Pair<() -> Unit, () -> Unit>>(
            "menu" to ({ `when`(gestures.isStreamMenuOpen).thenReturn(true); handler.releaseHeld() } to { `when`(gestures.isStreamMenuOpen).thenReturn(false) }),
            "keyboard" to ({ handler.setInputSuspended(true) } to { handler.setInputSuspended(false) }),
        )
        for ((name, way) in ways) {
            stream()
            // Both pads hold the player's finger 0: it lifts once
            touch(1, MotionEvent.ACTION_DOWN, 0)
            touch(2, MotionEvent.ACTION_DOWN, 0)
            touches.clear()
            way.first()
            assertEquals(name, listOf(up), touches)
            touch(1, MotionEvent.ACTION_MOVE, 0)
            touch(1, MotionEvent.ACTION_UP, 0)
            touch(1, MotionEvent.ACTION_DOWN, 0)
            way.second()
            touch(1, MotionEvent.ACTION_MOVE, 0)
            touch(1, MotionEvent.ACTION_UP, 0)
            touch(2, MotionEvent.ACTION_MOVE, 0)
            assertEquals("$name: none of it is the game's", listOf(up), touches)
            touch(1, MotionEvent.ACTION_DOWN, 0)
            assertEquals("$name: the next one is", Touch(0, MoonBridge.LI_TOUCH_EVENT_DOWN, 0), touches.last())
            handler.destroy()
        }
    }

    @Test fun noFingerIsLiftedThatTheHostDoesNotHave() {
        val ways = mapOf<String, () -> Unit>(
            "lifted" to { touch(2, MotionEvent.ACTION_DOWN, 0); touch(2, MotionEvent.ACTION_UP, 0) },
            "cancelled" to { twoFingers(2); touch(2, MotionEvent.ACTION_CANCEL, 0, 1) },
            "refused" to { refused = true; touch(2, MotionEvent.ACTION_DOWN, 0); refused = false },
        )
        for ((name, act) in ways) {
            stream()
            act()
            touches.clear()
            leave(2)
            assertEquals(name, emptyList<Touch>(), touches)
            handler.destroy()
        }
    }

    @Test fun theMouseLeavesWhatTheRestOfThePlayerHolds() {
        for (touchControls in listOf(false, true)) {
            stream()
            if (touchControls) onScreen(Host.LEFT_FLAG) else press(1, KeyEvent.KEYCODE_DPAD_LEFT)
            context(2).toggleMouseEmulation()
            sent.clear()
            press(2, KeyEvent.KEYCODE_BUTTON_A)
            verify(conn).sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT)
            let(2, KeyEvent.KEYCODE_BUTTON_A)
            verify(conn).sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT)
            assertEquals("held through the click, touch controls $touchControls", listOf(Host.LEFT_FLAG, Host.LEFT_FLAG), sent)
            verify(conn, never()).sendMouseHScroll(anyByte())
            // Only the mouse is left
            if (touchControls) onScreen(0)
            leave(1)
            assertEquals(0, state[0])
            press(2, KeyEvent.KEYCODE_BUTTON_B)
            assertEquals(0, state[0])
            handler.destroy()
        }
    }

    @Test fun theOnScreenButtonsNeverClickForThePadThatIsTheMouse() {
        stream()
        context(2).toggleMouseEmulation()
        onScreen(Host.A_FLAG or Host.B_FLAG)
        press(2, KeyEvent.KEYCODE_BUTTON_X)
        verify(conn, never()).sendMouseButtonDown(anyByte())
        assertEquals("they are the game's", Host.A_FLAG or Host.B_FLAG, state[0])
        onScreen(0)
        assertEquals(0, state[0])
    }

    @Test fun aMouseThatGoesLetsGoOfItsClickAndOfNothingElse() {
        stream()
        press(1, KeyEvent.KEYCODE_BUTTON_Y)
        context(2).toggleMouseEmulation()
        press(2, KeyEvent.KEYCODE_BUTTON_A)
        leave(2)
        verify(conn).sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT)
        assertEquals(Host.Y_FLAG, state[0])
    }
}
