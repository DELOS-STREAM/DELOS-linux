package com.limelight.ps

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.limelight.nvstream.NvConnectionListener
import com.limelight.nvstream.input.ControllerPacket
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.mockito.ArgumentMatchers.anyShort
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import java.util.concurrent.TimeUnit

/**
 * What the console receives from the controllers DELOS knows, before any session exists: the button mapping of a PlayStation pad
 * and of a handheld (Select tap = touchpad click, held = Create), which pad plays, gyro aiming, motion and touchpad pointers.
 * The controller state that would go to the console is read from the connection (no console needed).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PsConnectionInputTest {
    private val connection = PsConnection(ApplicationProvider.getApplicationContext(), "no-console", PreferenceConfiguration())

    private fun state(): PsControllerState =
        PsConnection::class.java.getDeclaredField("pad").apply { isAccessible = true }.get(connection) as PsControllerState

    private fun input(pad: Int = 0, buttons: Int = 0, lt: Int = 0, rt: Int = 0, lx: Int = 0, ly: Int = 0, rx: Int = 0, ry: Int = 0) =
        connection.sendControllerInput(pad.toShort(), 1, buttons, lt.toByte(), rt.toByte(), lx.toShort(), ly.toShort(), rx.toShort(), ry.toShort())

    private fun playStationPad(number: Int = 0) =
        connection.sendControllerArrivalEvent(number.toByte(), 1, MoonBridge.LI_CTYPE_PS, 0, 0)

    @Test fun aPlayStationPadKeepsItsOwnButtonsTriggersAndSticks() {
        playStationPad()
        input(buttons = ControllerPacket.A_FLAG or ControllerPacket.BACK_FLAG or ControllerPacket.TOUCHPAD_FLAG, lt = 200, rt = 10, lx = 1000, ly = 2000)
        val s = state()
        assertEquals(PsButton.CROSS.mask or PsButton.SHARE.mask or PsButton.TOUCHPAD.mask, s.buttons)
        assertEquals(200, s.l2)
        assertEquals(10, s.r2)
        assertEquals(1000, s.lx.toInt())
        assertEquals("the console's y points down", -2000, s.ly.toInt())
    }

    @Test fun aHandheldsSelectTapIsATouchpadClickAndAHoldIsCreate() {
        input(buttons = ControllerPacket.BACK_FLAG)
        assertEquals("Select alone is not Create", 0, state().buttons and PsButton.SHARE.mask)
        input(buttons = 0)
        assertEquals(PsButton.TOUCHPAD.mask, state().buttons and PsButton.TOUCHPAD.mask)
        shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        assertEquals("the click is let go", 0, state().buttons and PsButton.TOUCHPAD.mask)

        input(buttons = ControllerPacket.BACK_FLAG)
        shadowOf(Looper.getMainLooper()).idleFor(600, TimeUnit.MILLISECONDS)
        assertEquals(PsButton.SHARE.mask, state().buttons and PsButton.SHARE.mask)
        input(buttons = 0)
        assertEquals(0, state().buttons and (PsButton.SHARE.mask or PsButton.TOUCHPAD.mask))
    }

    @Test fun anotherPadTakesOverOnlyWhenItIsUsed() {
        input(pad = 0, buttons = ControllerPacket.A_FLAG)
        input(pad = 1, lt = 10, lx = 3000)   // resting: not used
        assertEquals(PsButton.CROSS.mask, state().buttons)
        input(pad = 1, buttons = ControllerPacket.B_FLAG)
        assertEquals(PsButton.CIRCLE.mask, state().buttons)
        input(pad = 0, rx = 20000)           // a big stick move takes it back
        assertEquals(20000, state().rx.toInt())
        assertEquals(0, connection.sendControllerMotionEvent(1, MoonBridge.LI_MOTION_TYPE_ACCEL, 0f, 0f, 9.80665f))
        assertEquals("the idle pad's motion is ignored", 0f, state().accelZ, 0f)
    }

    @Test fun motionArrivesInRadiansAndG() {
        connection.sendControllerMotionEvent(0, MoonBridge.LI_MOTION_TYPE_ACCEL, 0f, 9.80665f, 0f)
        assertEquals(1f, state().accelY, 1e-4f)
        connection.sendControllerMotionEvent(0, MoonBridge.LI_MOTION_TYPE_GYRO, 180f, 0f, 0f)
        connection.sendControllerMotionEvent(0, MoonBridge.LI_MOTION_TYPE_GYRO, 180f, 0f, 0f)
        assertEquals(Math.PI.toFloat(), state().gyroX, 1e-4f)
        assertEquals("the orientation stays a unit quaternion", 1f, state().let {
            it.orientX * it.orientX + it.orientY * it.orientY + it.orientZ * it.orientZ + it.orientW * it.orientW }, 1e-3f)
    }

    @Test fun gyroAimingMovesTheRightStickOnlyWhenItApplies() {
        connection.setGyroAimMode("always")
        assertTrue(connection.gyroAimAvailable)
        input()
        connection.sendControllerMotionEvent(0, MoonBridge.LI_MOTION_TYPE_GYRO, 0f, 0f, 30f)
        assertTrue("turning aims sideways", state().rx > 6000)
        connection.sendControllerMotionEvent(0, MoonBridge.LI_MOTION_TYPE_GYRO, 0f, 0f, 0.5f)
        assertEquals("sensor noise does not aim", 0, state().rx.toInt())

        connection.setGyroAimMode("aim")
        connection.sendControllerMotionEvent(0, MoonBridge.LI_MOTION_TYPE_GYRO, -20f, 0f, 0f)
        assertEquals("without L2 nothing aims", 0, state().ry.toInt())
        input(lt = 200)
        assertTrue("L2 held: tilting aims", state().ry.toInt() != 0)

        connection.setGyroAimMode("sideways")   // not a mode: ignored
        assertEquals("aim", connection.gyroAimMode)
        connection.setGyroAimMode("off")
        assertFalse(connection.gyroAimAvailable)
        assertEquals("turning aiming off drops the gyro's part", 0, state().ry.toInt())

        connection.setGyroAimSensitivity(true, 10_000)
        assertEquals(PsPrefs.GYRO_AIM_MAX, connection.gyroAimSensitivity(true))
        connection.setGyroAimSensitivity(false, 0)
        assertEquals(PsPrefs.GYRO_AIM_MIN, connection.gyroAimSensitivity(false))
    }

    @Test fun aButtonHeldOnAScreenAndThePadsOwnNeverTouchEachOther() {
        playStationPad()
        input(buttons = ControllerPacket.A_FLAG)
        connection.holdButton(PsButton.SHARE, true)
        assertEquals("the pad's button stays", PsButton.CROSS.mask or PsButton.SHARE.mask, connection.outgoing().buttons)
        input(buttons = 0, lx = 5000)
        assertEquals("the pad's next report does not let it go", PsButton.SHARE.mask, connection.outgoing().buttons)

        // Both hold the same button: it is down until both have let go
        input(buttons = ControllerPacket.PLAY_FLAG)
        connection.holdButton(PsButton.OPTIONS, true)
        connection.holdButton(PsButton.SHARE, false)
        connection.holdButton(PsButton.OPTIONS, false)
        assertEquals(PsButton.OPTIONS.mask, connection.outgoing().buttons)
        input(buttons = 0)
        assertEquals(0, connection.outgoing().buttons)
    }

    @Test fun aFingerOnAScreensTouchpadEndsEvenAfterAnotherPadTookOver() {
        connection.touchpadContact(MoonBridge.LI_TOUCH_EVENT_DOWN, 0x70, .5f, .5f)
        input(pad = 1, buttons = ControllerPacket.A_FLAG)
        assertEquals("another pad takes over without touching it", listOf(0x70), state().touches.map { it.id })
        connection.touchpadContact(MoonBridge.LI_TOUCH_EVENT_UP, 0x70, .5f, .5f)
        assertTrue(state().touches.isEmpty())
    }

    @Test fun touchpadPointersAreConsoleCoordinates() {
        connection.sendControllerTouchEvent(0, MoonBridge.LI_TOUCH_EVENT_DOWN, 1, 0.5f, 1f, 1f)
        connection.sendControllerTouchEvent(0, MoonBridge.LI_TOUCH_EVENT_DOWN, 2, 2f, -1f, 1f)
        assertEquals(listOf(PsTouch(1, 959, 1079), PsTouch(2, 1919, 0)), state().touches)
        connection.sendControllerTouchEvent(0, MoonBridge.LI_TOUCH_EVENT_UP, 1, 0f, 0f, 0f)
        assertEquals(listOf(2), state().touches.map { it.id })
        connection.sendControllerTouchEvent(0, MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, 0, 0f, 0f, 0f)
        assertTrue(state().touches.isEmpty())
        assertEquals(0, connection.sendControllerTouchEvent(3, MoonBridge.LI_TOUCH_EVENT_DOWN, 1, 0f, 0f, 0f))
        assertTrue(state().touches.isEmpty())
    }

    @Test fun aMovedFingerKeepsItsPlaceAndACancelledOneLeavesTheOthers() {
        connection.sendControllerTouchEvent(0, MoonBridge.LI_TOUCH_EVENT_DOWN, 1, 0f, 0f, 1f)
        connection.sendControllerTouchEvent(0, MoonBridge.LI_TOUCH_EVENT_DOWN, 2, 1f, 0f, 1f)
        connection.sendControllerTouchEvent(0, MoonBridge.LI_TOUCH_EVENT_MOVE, 1, 0.5f, 0f, 1f)
        assertEquals(listOf(PsTouch(1, 959, 0), PsTouch(2, 1919, 0)), state().touches)
        connection.sendControllerTouchEvent(0, MoonBridge.LI_TOUCH_EVENT_HOVER, 1, 0f, 0f, 0f)
        assertEquals("a finger above the pad touches nothing", 959, state().touches.first().x)
        connection.sendControllerTouchEvent(0, MoonBridge.LI_TOUCH_EVENT_CANCEL, 1, 0f, 0f, 0f)
        assertEquals(listOf(2), state().touches.map { it.id })
    }

    @Test fun whatAPadHeldEndsWhenAnotherOneTakesOver() {
        playStationPad(1)
        input(pad = 0, buttons = ControllerPacket.BACK_FLAG)
        shadowOf(Looper.getMainLooper()).idleFor(600, TimeUnit.MILLISECONDS)
        assertEquals("the handheld's Select is held: Create", PsButton.SHARE.mask, state().buttons)
        input(pad = 1, buttons = ControllerPacket.A_FLAG)
        assertEquals(PsButton.CROSS.mask, state().buttons)
        input(pad = 0, buttons = 0)
        input(pad = 1, buttons = 0)
        assertEquals("nothing would let Create go any more", 0, state().buttons)

        input(pad = 0, buttons = ControllerPacket.BACK_FLAG)
        input(pad = 1, buttons = ControllerPacket.A_FLAG)
        shadowOf(Looper.getMainLooper()).idleFor(600, TimeUnit.MILLISECONDS)
        assertEquals("nor does its timer press it", PsButton.CROSS.mask, state().buttons)
    }

    @Test fun aFingerOnAPadsTouchpadEndsEvenAfterAnotherPadTookOver() {
        playStationPad()
        connection.sendControllerTouchEvent(0, MoonBridge.LI_TOUCH_EVENT_DOWN, 1, .5f, .5f, 1f)
        input(pad = 1, buttons = ControllerPacket.A_FLAG)
        connection.sendControllerTouchEvent(0, MoonBridge.LI_TOUCH_EVENT_UP, 1, .5f, .5f, 0f)
        assertTrue(state().touches.isEmpty())
    }

    /** Not to be seen on the thread of the interface, but for the console's own thread, which the test plays there. */
    private var overtaken = false

    private fun List<String>.reaches(count: Int): List<String> {
        val end = System.nanoTime() + 5_000_000_000L
        while (size < count && System.nanoTime() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
        return toList()
    }

    /** The rumble as it reaches the pads of a running stream: "pad strength". [meanwhile] happens while a strong one is on its way. */
    private fun rumble(meanwhile: () -> Unit = {}): List<String> {
        val told = java.util.Collections.synchronizedList(ArrayList<String>())
        val listener = mock(NvConnectionListener::class.java)
        doAnswer { call ->
            if (call.getArgument<Short>(1) != 0.toShort()) meanwhile()
            else assertFalse("the interface and every key wait", Looper.getMainLooper().thread == Thread.currentThread() && !overtaken)
            told += "${call.getArgument<Short>(0)} ${call.getArgument<Short>(1).toInt() and 0xFFFF}"
        }.`when`(listener).rumble(anyShort(), anyShort(), anyShort())
        fun set(name: String, value: Any) = PsConnection::class.java.getDeclaredField(name).apply { isAccessible = true }.set(connection, value)
        set("listener", listener)
        set("started", true)
        return told
    }

    /** A USB pad's motors take up to 100 ms to answer, and every other controller waits for the state that is being sent. */
    @Test fun aTakeoverDoesNotWaitForTheOldPadsMotors() {
        val told = rumble()
        input(pad = 1, buttons = ControllerPacket.A_FLAG)
        assertEquals(listOf("0 0"), told.reaches(1))
    }

    @Test fun aRumbleOvertakenByATakeoverEnds() {
        overtaken = true
        val told = rumble { input(pad = 1, buttons = ControllerPacket.A_FLAG) }
        val fromConsole = PsConnection::class.java.declaredMethods.first { it.name == "streamListener" }.apply { isAccessible = true }
            .invoke(connection, mock(PsStreamRequest::class.java), false) as PsStreamListener
        fromConsole.onRumble(255, 0)
        assertEquals("0 0", told.reaches(3).last())
    }
}
