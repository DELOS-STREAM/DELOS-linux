package com.limelight.binding.input

import android.hardware.BatteryState
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Looper
import android.view.InputDevice
import android.view.InputEvent
import android.view.KeyEvent
import android.view.MotionEvent
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.input.ControllerPacket as Host
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.shadows.Pads
import com.limelight.shadows.ShadowGameManager
import com.limelight.shadows.ShadowInputDevices
import com.limelight.shadows.ShadowMoonBridge
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyByte
import org.mockito.ArgumentMatchers.anyFloat
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyShort
import org.mockito.Mockito.`when`
import org.mockito.Mockito.atLeastOnce
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow

/** A game sees the button the player pressed, whatever the make of the pad and the way its firmware and Android's key layout name it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], shadows = [ShadowMoonBridge::class, ShadowGameManager::class, ShadowInputDevices::class])
internal class PadsOfEveryMakeTest : PadOnAStream() {
    private val players = mutableListOf<Int>()
    private var pressed = 0L

    @After fun unplug() = ShadowInputDevices.CONNECTED.clear()

    private fun stream() {
        start(NvConnection::class.java)
        org.mockito.Mockito.doAnswer { call ->
            players += (call.arguments[0] as Short).toInt()
            hear(call.getArgument(2), call.getArgument<Byte>(3).toInt() and 0xff, call.getArgument<Byte>(4).toInt() and 0xff,
                call.getArgument<Short>(5).toInt(), call.getArgument<Short>(6).toInt(), call.getArgument<Short>(7).toInt(), call.getArgument<Short>(8).toInt())
        }.`when`(conn).sendControllerInput(anyShort(), anyShort(), anyInt(), anyByte(), anyByte(), anyShort(), anyShort(), anyShort(), anyShort())
    }

    private fun event(action: Int, device: Int, code: Int, scan: Int, source: Int = InputDevice.SOURCE_GAMEPAD) =
        KeyEvent(pressed, if (action == KeyEvent.ACTION_DOWN) pressed else pressed + 60, action, code, 0, 0, device, scan, 0, source).of(device)

    private fun <T : InputEvent> T.of(device: Int): T = apply { shadowOf(this).setDevice(InputDevice.getDevice(device)) }

    /** What the host holds while the key is down; nothing of it may stay after. */
    private fun held(device: Int, code: Int = KeyEvent.KEYCODE_UNKNOWN, scan: Int = 0): Int {
        // Long after the last one: quick presses together mean other buttons
        pressed += 1000
        handler.handleButtonDown(event(KeyEvent.ACTION_DOWN, device, code, scan))
        val down = state
        handler.handleButtonUp(event(KeyEvent.ACTION_UP, device, code, scan))
        assertEquals("$code/$scan stays down", 0, state[0] or state[1] or state[2])
        return if (down[1] != 0) LT else if (down[2] != 0) RT else down[0]
    }

    private fun scans(device: Int, vararg buttons: Pair<Int, Int>, code: Int = KeyEvent.KEYCODE_BUTTON_Z) =
        buttons.forEach { (scan, button) -> assertEquals("scan code $scan", button, held(device, code, scan)) }

    private fun moved(device: Int, source: Int, action: Int, vararg axes: Pair<Int, Float>, button: Int = 0): MotionEvent {
        val finger = MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER }
        val at = MotionEvent.PointerCoords().apply { axes.forEach { (axis, value) -> setAxisValue(axis, value) } }
        return MotionEvent.obtain(0, 10, action, 1, arrayOf(finger), arrayOf(at), 0, button, 1f, 1f, device, 0, source, 0).of(device)
    }

    private fun axes(device: Int, vararg axes: Pair<Int, Float>) {
        assertTrue(handler.handleMotionEvent(moved(device, InputDevice.SOURCE_JOYSTICK, MotionEvent.ACTION_MOVE, *axes)))
    }

    private companion object {
        const val LT = -1
        const val RT = -2
        const val FULL = 0x7FFE
    }

    @Test fun everyButtonOfAnOrdinaryPadArrivesAndEnds() {
        Pads.connect(1, "Pad", keys = setOf(KeyEvent.KEYCODE_BUTTON_MODE, KeyEvent.KEYCODE_BUTTON_SELECT))
        stream()
        mapOf(
            KeyEvent.KEYCODE_BUTTON_A to Host.A_FLAG, KeyEvent.KEYCODE_DPAD_CENTER to Host.A_FLAG, KeyEvent.KEYCODE_BUTTON_B to Host.B_FLAG,
            KeyEvent.KEYCODE_BUTTON_X to Host.X_FLAG, KeyEvent.KEYCODE_BUTTON_Y to Host.Y_FLAG, KeyEvent.KEYCODE_BUTTON_L1 to Host.LB_FLAG,
            KeyEvent.KEYCODE_BUTTON_R1 to Host.RB_FLAG, KeyEvent.KEYCODE_BUTTON_L2 to LT, KeyEvent.KEYCODE_BUTTON_R2 to RT,
            KeyEvent.KEYCODE_BUTTON_THUMBL to Host.LS_CLK_FLAG, KeyEvent.KEYCODE_BUTTON_THUMBR to Host.RS_CLK_FLAG,
            KeyEvent.KEYCODE_BUTTON_START to Host.PLAY_FLAG, KeyEvent.KEYCODE_MENU to Host.PLAY_FLAG,
            KeyEvent.KEYCODE_DPAD_UP to Host.UP_FLAG, KeyEvent.KEYCODE_DPAD_DOWN to Host.DOWN_FLAG,
            KeyEvent.KEYCODE_DPAD_LEFT to Host.LEFT_FLAG, KeyEvent.KEYCODE_DPAD_RIGHT to Host.RIGHT_FLAG,
            KeyEvent.KEYCODE_DPAD_UP_LEFT to (Host.UP_FLAG or Host.LEFT_FLAG), KeyEvent.KEYCODE_DPAD_UP_RIGHT to (Host.UP_FLAG or Host.RIGHT_FLAG),
            KeyEvent.KEYCODE_DPAD_DOWN_LEFT to (Host.DOWN_FLAG or Host.LEFT_FLAG), KeyEvent.KEYCODE_DPAD_DOWN_RIGHT to (Host.DOWN_FLAG or Host.RIGHT_FLAG),
        ).forEach { (code, button) -> assertEquals(KeyEvent.keyCodeToString(code), button, held(1, code)) }
    }

    @Test fun flippedFaceButtonsSwapInPairs() {
        Pads.connect(1, "Pad")
        prefs.flipFaceButtons = true
        stream()
        assertEquals(listOf(Host.B_FLAG, Host.A_FLAG, Host.Y_FLAG, Host.X_FLAG, Host.LB_FLAG), listOf(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_L1).map { held(1, it) })
    }

    @Test fun padsAndroidNamesWronglyPlayByTheirScanCodes() {
        prefs.enableJoyConFix = true
        Pads.connect(1, "HORIPAD", 0x0f0d, 0x00c1)
        Pads.connect(2, "Joy-Con (L)", 0x057e, 0x2006)
        Pads.connect(3, "Joy-Con (R)", 0x057e, 0x2007)
        Pads.connect(4, "ASUS ROG Kunai", 0x0b05, 0x7900)
        stream()
        scans(1, 0x130 to Host.A_FLAG, 0x131 to Host.B_FLAG, 0x132 to Host.X_FLAG, 0x133 to Host.Y_FLAG, 0x134 to Host.LB_FLAG, 0x135 to Host.RB_FLAG,
            0x136 to LT, 0x137 to RT, 0x138 to Host.BACK_FLAG, 0x139 to Host.PLAY_FLAG, 0x13A to Host.LS_CLK_FLAG, 0x13B to Host.RS_CLK_FLAG)
        scans(2, 546 to Host.LEFT_FLAG, 547 to Host.RIGHT_FLAG, 544 to Host.UP_FLAG, 545 to Host.DOWN_FLAG, 310 to Host.LB_FLAG, 312 to LT,
            314 to Host.BACK_FLAG, 317 to Host.LS_CLK_FLAG)
        scans(3, 307 to Host.Y_FLAG, 308 to Host.X_FLAG, 304 to Host.A_FLAG, 305 to Host.B_FLAG, 311 to Host.RB_FLAG, 313 to RT, 315 to Host.PLAY_FLAG,
            318 to Host.RS_CLK_FLAG)
        scans(4, 264 to Host.PLAY_FLAG, 266 to Host.PLAY_FLAG, 265 to Host.BACK_FLAG, 267 to Host.BACK_FLAG)
    }

    @Test fun anOldDualShock4DriverPlaysAsTheRealPad() {
        val axes = Pads.TWO_STICKS + listOf(MotionEvent.AXIS_RX, MotionEvent.AXIS_RY)
        Pads.connect(1, "Wireless Controller", 0x054c, 0x05c4, axes, keys = setOf(KeyEvent.KEYCODE_BUTTON_C))
        Pads.connect(2, "Wireless Controller", 0x054c, 0x09cc, axes)
        stream()
        scans(1, 304 to Host.X_FLAG, 305 to Host.A_FLAG, 306 to Host.B_FLAG, 307 to Host.Y_FLAG, 308 to Host.LB_FLAG, 309 to Host.RB_FLAG,
            312 to Host.BACK_FLAG, 313 to Host.PLAY_FLAG, 314 to Host.LS_CLK_FLAG, 315 to Host.RS_CLK_FLAG)
        // Its triggers' digital buttons come as axes as well: the button says nothing
        sent.clear()
        assertTrue(handler.handleButtonDown(event(KeyEvent.ACTION_DOWN, 1, KeyEvent.KEYCODE_BUTTON_L1, 310)))
        assertTrue(sent.isEmpty())
        scans(2, 304 to Host.A_FLAG, 305 to Host.B_FLAG, 307 to Host.Y_FLAG, 308 to Host.X_FLAG)
        // The click of its touchpad, which a Shield reports as Select
        assertEquals(Host.TOUCHPAD_FLAG, held(2, KeyEvent.KEYCODE_BUTTON_SELECT, 317))

        // RX and RY are the first pad's triggers, which rest at -1, and the second one's right stick
        axes(1, MotionEvent.AXIS_RX to 1f, MotionEvent.AXIS_RY to -1f, MotionEvent.AXIS_Z to 1f)
        assertEquals(listOf(0xff, 0, FULL), listOf(state[1], state[2], state[5]))
        axes(2, MotionEvent.AXIS_RX to 1f, MotionEvent.AXIS_Z to -1f, MotionEvent.AXIS_RZ to 1f)
        assertEquals(listOf(0, 0xff, FULL), listOf(state[1], state[2], state[5]))
    }

    @Test fun anOldXboxFirmwareAServalAndAnAdtPad() {
        Pads.connect(1, "Xbox Wireless Controller", 0x045e, 0x02e0, Pads.TWO_STICKS)
        Pads.connect(2, "Razer Serval", 0x1532, 0x0900)
        Pads.connect(3, "ADT-1", 0x18d1, 0x2c40)
        Pads.connect(4, "ASUS Gamepad", 0x0b05, 0x4500)
        Pads.connect(5, "Xbox Wireless Controller", 0x045e, 0x0b13)
        stream()
        scans(1, 306 to Host.X_FLAG, 307 to Host.Y_FLAG, 308 to Host.LB_FLAG, 309 to Host.RB_FLAG, 310 to Host.BACK_FLAG, 311 to Host.PLAY_FLAG,
            312 to Host.LS_CLK_FLAG, 313 to Host.RS_CLK_FLAG)
        // The newer firmware is named right by Android: the same scan codes change nothing
        assertEquals(Host.A_FLAG, held(5, KeyEvent.KEYCODE_BUTTON_A, 306))
        scans(2, 314 to Host.BACK_FLAG, 315 to Host.PLAY_FLAG, code = KeyEvent.KEYCODE_UNKNOWN)
        for (pad in listOf(3, 4)) {
            assertEquals(Host.PLAY_FLAG, held(pad, KeyEvent.KEYCODE_BACK))
            assertEquals(Host.BACK_FLAG, held(pad, KeyEvent.KEYCODE_BUTTON_MODE))
        }
    }

    @Test fun aPadWithoutAHatTurnsItsRawDirectionsIntoTheDpad() {
        Pads.connect(1, "Pad", axes = Pads.TWO_STICKS)
        stream()
        scans(1, 704 to Host.LEFT_FLAG, 705 to Host.RIGHT_FLAG, 706 to Host.UP_FLAG, 707 to Host.DOWN_FLAG, code = KeyEvent.KEYCODE_UNKNOWN)
        assertFalse("a key nobody knows is not the pad's", handler.handleButtonDown(event(KeyEvent.ACTION_DOWN, 1, KeyEvent.KEYCODE_UNKNOWN, 999)))
    }

    @Test fun aPadWithoutSelectOrHomeHasThemAsCombinations() {
        Pads.connect(1, "Small pad")
        Pads.connect(2, "Pad without Home", keys = setOf(KeyEvent.KEYCODE_BUTTON_SELECT))
        stream()
        fun both(device: Int, first: Int, second: Int): List<Int> {
            pressed += 1000
            sent.clear()
            for (code in listOf(first, second)) handler.handleButtonDown(event(KeyEvent.ACTION_DOWN, device, code, 0))
            val down = state[0]
            handler.handleButtonUp(event(KeyEvent.ACTION_UP, device, first, 0))
            val one = state[0]
            handler.handleButtonUp(event(KeyEvent.ACTION_UP, device, second, 0))
            return listOf(down, one, state[0])
        }
        // Start with the left shoulder is Select, with the right one Home; where there is a Select, Start with it is Home
        assertEquals(listOf(Host.BACK_FLAG, 0, 0), both(1, KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_L1))
        assertEquals(listOf(Host.SPECIAL_BUTTON_FLAG, 0, 0), both(1, KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_R1))
        assertEquals(listOf(Host.SPECIAL_BUTTON_FLAG, 0, 0), both(2, KeyEvent.KEYCODE_BUTTON_SELECT, KeyEvent.KEYCODE_BUTTON_START))
        // Alone they are what they are
        assertEquals(Host.PLAY_FLAG, held(1, KeyEvent.KEYCODE_BUTTON_START))
        assertEquals(Host.LB_FLAG, held(1, KeyEvent.KEYCODE_BUTTON_L1))
    }

    @Test fun whatIsNoPadIsNotPlayedAsOne() {
        val keyboard = Pads.connect(1, "Keyboard", axes = emptyList(), sources = InputDevice.SOURCE_KEYBOARD)
        `when`(keyboard.keyboardType).thenReturn(InputDevice.KEYBOARD_TYPE_ALPHABETIC)
        val remote = Pads.connect(2, "Remote", axes = emptyList(), sources = InputDevice.SOURCE_KEYBOARD)
        val buttons = Pads.connect(3, "Arcade stick", axes = emptyList())
        val sticks = Pads.connect(4, "Joystick", sources = InputDevice.SOURCE_JOYSTICK)
        assertEquals(listOf(false, true, true, true), listOf(keyboard, remote, buttons, sticks).map(ControllerHandler::isGameControllerDevice))
        assertTrue("a key from nowhere is offered to the pads first", ControllerHandler.isGameControllerDevice(null))
        // The remote's Back leaves the stream, a pad's Back is the game's
        stream()
        assertFalse(handler.handleButtonDown(event(KeyEvent.ACTION_DOWN, 2, KeyEvent.KEYCODE_BACK, 0)))
        assertTrue(handler.handleButtonDown(event(KeyEvent.ACTION_DOWN, 3, KeyEvent.KEYCODE_BACK, 0)))
    }

    @Test fun sticksTriggersAndHatReachTheGame() {
        Pads.connect(1, "Pad", 0x045e, 0x0b13)
        prefs.deadzonePercentage = 10
        stream()
        axes(1, MotionEvent.AXIS_X to 1f, MotionEvent.AXIS_RZ to 1f, MotionEvent.AXIS_GAS to 1f, MotionEvent.AXIS_HAT_X to -1f, MotionEvent.AXIS_HAT_Y to 1f)
        assertEquals(listOf(Host.LEFT_FLAG or Host.DOWN_FLAG, 0, 0xff, FULL, 0, 0, -FULL), state.toList())
        axes(1, MotionEvent.AXIS_HAT_X to 1f, MotionEvent.AXIS_HAT_Y to -1f, MotionEvent.AXIS_GAS to 0.1f, MotionEvent.AXIS_X to 0.05f)
        // A trigger and a stick hardly touched are at rest
        assertEquals(listOf(Host.RIGHT_FLAG or Host.UP_FLAG, 0, 0, 0, 0, 0, 0), state.toList())
        axes(1)
        // Such a pad reports its hat as keys too, and its trigger as a button: each counts once
        sent.clear()
        for (code in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_UP_LEFT,
            KeyEvent.KEYCODE_DPAD_UP_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN_LEFT, KeyEvent.KEYCODE_DPAD_DOWN_RIGHT, KeyEvent.KEYCODE_BUTTON_R2)) {
            assertTrue(handler.handleButtonDown(event(KeyEvent.ACTION_DOWN, 1, code, 0)))
            assertTrue(handler.handleButtonUp(event(KeyEvent.ACTION_UP, 1, code, 0)))
        }
        assertTrue(sent.isEmpty())
        // The stream loses the focus with a stick pushed
        axes(1, MotionEvent.AXIS_X to 1f, MotionEvent.AXIS_GAS to 1f, MotionEvent.AXIS_HAT_X to 1f)
        handler.handleMotionEvent(moved(1, InputDevice.SOURCE_JOYSTICK, MotionEvent.ACTION_CANCEL, MotionEvent.AXIS_X to 1f))
        assertEquals(List(7) { 0 }, state.toList())
    }

    @Test fun everyPadIsAPlayerOfItsOwnAndASplitPadIsOne() {
        prefs.multiController = true
        Pads.connect(1, "Pad one")
        Pads.connect(2, "Pad two")
        // A DualShock's touchpad is a device of its own, next to its sticks
        Pads.connect(8, "Sony Touchpad", 0x054c, 0x09cc, axes = emptyList(), sources = InputDevice.SOURCE_GAMEPAD, descriptor = "ds4")
        Pads.connect(9, "Sony Controller", 0x054c, 0x09cc, descriptor = "ds4")
        stream()
        fun player(device: Int): Int { held(device, KeyEvent.KEYCODE_BUTTON_A); return players.last() }
        assertEquals(listOf(0, 1, 2, 2), listOf(1, 2, 8, 9).map(::player))
        handler.onInputDeviceRemoved(1)
        Pads.connect(5, "Pad three")
        assertEquals("the free place is taken, the others keep theirs", listOf(0, 1, 2), listOf(5, 2, 9).map(::player))
    }

    @Test fun aHandheldsOwnControlsAreThePlayerOne() {
        prefs.multiController = true
        Pads.connect(1, "Pad")
        Pads.connect(2, "gpio-pad", external = false)
        stream()
        held(1, KeyEvent.KEYCODE_BUTTON_A)
        held(2, KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(setOf(0), players.toSet())
    }

    private fun arrival(device: Int): Triple<Byte, Int, Int> {
        held(device, KeyEvent.KEYCODE_BUTTON_A)
        val type = ArgumentCaptor.forClass(Byte::class.java)
        val buttons = ArgumentCaptor.forClass(Int::class.java)
        val can = ArgumentCaptor.forClass(Short::class.java)
        verify(conn, atLeastOnce()).sendControllerArrivalEvent(anyByte(), anyShort(), type.capture(), buttons.capture(), can.capture())
        return Triple(type.value, buttons.value, can.value.toInt())
    }

    @Test fun thePcHearsWhatAPadHas() {
        prefs.multiController = true
        prefs.enableBatteryReport = true
        prefs.gamepadMotionSensors = true
        prefs.gamepadMotionOtherPads = false
        val sensors = mock(SensorManager::class.java)
        `when`(sensors.getDefaultSensor(anyInt())).thenReturn(Shadow.newInstanceOf(Sensor::class.java))
        Pads.connect(1, "DualSense Wireless Controller", 0x054c, 0x0ce6, touchpad = true, sensors = sensors, keys = setOf(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_START))
        Pads.connect(2, "Xbox Wireless Controller", 0x045e, 0x0b13, axes = Pads.TWO_STICKS + Pads.HAT, sensors = sensors, keys = setOf(KeyEvent.KEYCODE_BUTTON_B))
        stream()
        val (ps, psButtons, psCan) = arrival(1)
        assertEquals(MoonBridge.LI_CTYPE_PS, ps)
        for (b in listOf(Host.A_FLAG, Host.PLAY_FLAG, Host.UP_FLAG, Host.LEFT_FLAG, Host.TOUCHPAD_FLAG)) assertTrue("button $b", psButtons and b != 0)
        assertEquals(0, psButtons and Host.X_FLAG)
        for (c in listOf(MoonBridge.LI_CCAP_ANALOG_TRIGGERS, MoonBridge.LI_CCAP_GYRO, MoonBridge.LI_CCAP_ACCEL, MoonBridge.LI_CCAP_TOUCHPAD, MoonBridge.LI_CCAP_BATTERY_STATE))
            assertTrue("capability $c", psCan and c.toInt() != 0)
        // An XBOX pad with sensors stays an XBOX pad on the PC unless the player asks for its gyroscope
        val (xbox, xboxButtons, xboxCan) = arrival(2)
        assertEquals(MoonBridge.LI_CTYPE_XBOX, xbox)
        assertEquals(Host.B_FLAG, xboxButtons and (Host.A_FLAG or Host.B_FLAG or Host.TOUCHPAD_FLAG))
        assertEquals(0, xboxCan and (MoonBridge.LI_CCAP_GYRO.toInt() or MoonBridge.LI_CCAP_ACCEL.toInt() or MoonBridge.LI_CCAP_ANALOG_TRIGGERS.toInt() or MoonBridge.LI_CCAP_TOUCHPAD.toInt()))
    }

    @Test fun aPadsGyroscopePlaysInDegreesAndStopsWhenTheGameDoesNotWantIt() {
        prefs.gamepadMotionSensors = true
        prefs.gyroSmoothing = 0
        val sensors = mock(SensorManager::class.java)
        `when`(sensors.getDefaultSensor(anyInt())).thenReturn(Shadow.newInstanceOf(Sensor::class.java))
        Pads.connect(1, "DualSense Wireless Controller", 0x054c, 0x0ce6, sensors = sensors)
        stream()
        held(1, KeyEvent.KEYCODE_BUTTON_A)
        handler.handleSetMotionEventState(0, MoonBridge.LI_MOTION_TYPE_GYRO, 100)
        val gyro = ArgumentCaptor.forClass(SensorEventListener::class.java)
        verify(sensors).registerListener(gyro.capture(), any(), anyInt())
        val told = mutableListOf<List<Float>>()
        org.mockito.Mockito.doAnswer { told += listOf<Float>(it.getArgument(2), it.getArgument(3), it.getArgument(4)); 0 }
            .`when`(conn).sendControllerMotionEvent(anyByte(), anyByte(), anyFloat(), anyFloat(), anyFloat())
        fun turn(x: Float, y: Float, z: Float) {
            val event = SensorEvent::class.java.getDeclaredConstructor(Int::class.java).apply { isAccessible = true }.newInstance(3)
            event.values[0] = x; event.values[1] = y; event.values[2] = z
            gyro.value.onSensorChanged(event)
        }
        turn(1f, 2f, -1f)
        turn(1f, 2f, -1f)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("the same values go out once", 1, told.size)
        listOf(57.29578f, 114.59156f, -57.29578f).forEachIndexed { i, v -> assertEquals(v, told[0][i], 0.001f) }
        handler.handleSetMotionEventState(0, MoonBridge.LI_MOTION_TYPE_GYRO, 0)
        verify(sensors).unregisterListener(gyro.value)
    }

    @Test fun aFingerOnThePadsTouchpadIsAFingerInTheGame() {
        Pads.connect(1, "DualSense Wireless Controller", 0x054c, 0x0ce6, touchpad = true)
        prefs.gamepadTouchpadAsMouse = false
        stream()
        val told = mutableListOf<String>()
        `when`(conn.sendControllerTouchEvent(anyByte(), anyByte(), anyInt(), anyFloat(), anyFloat(), anyFloat())).thenAnswer { told += it.arguments.drop(1).joinToString(" "); 0 }
        fun finger(action: Int, x: Float = 960f, y: Float = 270f) =
            handler.tryHandleTouchpadEvent(moved(1, InputDevice.SOURCE_TOUCHPAD, action, MotionEvent.AXIS_X to x, MotionEvent.AXIS_Y to y, MotionEvent.AXIS_PRESSURE to 0.5f))
        assertFalse("a pad that never played is no player", finger(MotionEvent.ACTION_DOWN))
        held(1, KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(finger(MotionEvent.ACTION_DOWN) && finger(MotionEvent.ACTION_MOVE, 5000f, -3f) && finger(MotionEvent.ACTION_UP) && finger(MotionEvent.ACTION_CANCEL))
        assertEquals(listOf("1 0 0.5 0.25 0.5", "3 0 1.0 0.0 0.5", "2 0 0.5 0.25 0.5", "7 0 0.0 0.0 0.0"), told)
        // As the mouse it is not the game's
        prefs.gamepadTouchpadAsMouse = true
        assertFalse(finger(MotionEvent.ACTION_DOWN))
        assertEquals(4, told.size)
    }

    @Test fun aTouchpadThatComesAsAMouseStillClicks() {
        Pads.connect(1, "DualSense Wireless Controller", 0x054c, 0x0ce6)
        stream()
        held(1, KeyEvent.KEYCODE_BUTTON_A)
        assertTrue(handler.tryHandleTouchpadEvent(moved(1, InputDevice.SOURCE_MOUSE, MotionEvent.ACTION_DOWN)))
        assertEquals(Host.TOUCHPAD_FLAG, state[0])
        assertTrue(handler.tryHandleTouchpadEvent(moved(1, InputDevice.SOURCE_MOUSE, MotionEvent.ACTION_UP)))
        assertEquals(0, state[0])
    }

    @Test fun thePcShowsThePadsBattery() {
        val states = mapOf(BatteryState.STATUS_DISCHARGING to MoonBridge.LI_BATTERY_STATE_DISCHARGING, BatteryState.STATUS_CHARGING to MoonBridge.LI_BATTERY_STATE_CHARGING,
            BatteryState.STATUS_NOT_CHARGING to MoonBridge.LI_BATTERY_STATE_NOT_CHARGING, BatteryState.STATUS_FULL to MoonBridge.LI_BATTERY_STATE_FULL,
            BatteryState.STATUS_UNKNOWN to MoonBridge.LI_BATTERY_STATE_UNKNOWN)
        prefs.multiController = true
        prefs.enableBatteryReport = true
        states.keys.forEachIndexed { i, state ->
            val battery = mock(BatteryState::class.java)
            `when`(battery.isPresent).thenReturn(true)
            `when`(battery.status).thenReturn(state)
            `when`(battery.capacity).thenReturn(if (state == BatteryState.STATUS_UNKNOWN) Float.NaN else (i + 1) / 10f)
            Pads.connect(i + 1, "Pad", battery = battery)
        }
        stream()
        states.values.forEachIndexed { i, told ->
            held(i + 1, KeyEvent.KEYCODE_BUTTON_A)
            val percent = if (told == MoonBridge.LI_BATTERY_STATE_UNKNOWN) MoonBridge.LI_BATTERY_PERCENTAGE_UNKNOWN else ((i + 1) / 10f * 100).toInt().toByte()
            verify(conn, org.mockito.Mockito.timeout(5000)).sendControllerBatteryEvent(i.toByte(), told, percent)
        }
    }

    @Test fun twoPadsOfOnePlayerAddUp() {
        prefs.multiController = false
        Pads.connect(1, "Pad one")
        Pads.connect(2, "Pad two")
        stream()
        axes(1, MotionEvent.AXIS_X to 0.5f, MotionEvent.AXIS_BRAKE to 1f)
        axes(2, MotionEvent.AXIS_X to -1f, MotionEvent.AXIS_GAS to 0.5f, MotionEvent.AXIS_HAT_X to 1f)
        handler.handleButtonDown(event(KeyEvent.ACTION_DOWN, 1, KeyEvent.KEYCODE_BUTTON_A, 0))
        // The stick pushed farther counts, every button and trigger does
        assertEquals(listOf(Host.A_FLAG or Host.RIGHT_FLAG, 0xff, 0x7f, -FULL), state.take(4))
        usb(MoonBridge.LI_CTYPE_XBOX)
        report(Host.B_FLAG, 0f, 0f)
        assertEquals(Host.A_FLAG or Host.B_FLAG or Host.RIGHT_FLAG, state[0])
        // One leaves: only what it held ends
        handler.onInputDeviceRemoved(1)
        assertEquals(listOf(Host.B_FLAG or Host.RIGHT_FLAG, 0, 0x7f, -FULL), state.take(4))
        assertEquals(setOf(0), players.toSet())
    }

    @Test fun aGameColoursTheLightOfItsOwnPlayersPad() {
        prefs.multiController = true
        fun lit(id: Int, rgb: Boolean): android.hardware.lights.LightsManager.LightsSession {
            val session = mock(android.hardware.lights.LightsManager.LightsSession::class.java)
            val light = mock(android.hardware.lights.Light::class.java)
            `when`(light.hasRgbControl()).thenReturn(rgb)
            val lights = Pads.connect(id, "DualSense Wireless Controller", 0x054c, 0x0ce6).lightsManager
            `when`(lights.lights).thenReturn(listOf(light))
            `when`(lights.openSession()).thenReturn(session)
            return session
        }
        val first = lit(1, rgb = true)
        val second = lit(2, rgb = true)
        val dark = lit(3, rgb = false)
        stream()
        for (pad in 1..3) held(pad, KeyEvent.KEYCODE_BUTTON_A)
        handler.handleSetControllerLED(1, 255.toByte(), 128.toByte(), 1)
        handler.handleSetControllerLED(2, 255.toByte(), 128.toByte(), 1)
        val asked = ArgumentCaptor.forClass(android.hardware.lights.LightsRequest::class.java)
        verify(second, org.mockito.Mockito.timeout(5000)).requestLights(asked.capture())
        assertEquals(0xFFFF8001.toInt(), asked.value.lightStates.single().color)
        verify(first, org.mockito.Mockito.never()).requestLights(any())
        verify(dark, org.mockito.Mockito.never()).requestLights(any())
    }

    /** Android shows a wired DualSense too until the driver has it, some firmwares for the whole stream. */
    @Test fun aPadTheUsbDriverPlaysIsNoSecondPlayer() {
        prefs.multiController = true
        prefs.usbDriver = true
        val wired = com.limelight.binding.input.driver.FakeUsb(0x054c, 0x0ce6).device
        `when`(wired.manufacturerName).thenReturn("Sony Interactive Entertainment")
        `when`(wired.productName).thenReturn("DualSense Wireless Controller ")
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        shadowOf(app.getSystemService(android.content.Context.USB_SERVICE) as android.hardware.usb.UsbManager).addOrUpdateUsbDevice(wired, true)
        Pads.connect(1, "Sony Interactive Entertainment DualSense Wireless Controller", 0x2020, 0x0111)
        Pads.connect(2, "DualSense Wireless Controller", 0x054c, 0x0ce6) // by Bluetooth
        stream()
        handler.setUsbClaimsDualSense(true)
        handler.handleButtonDown(event(KeyEvent.ACTION_DOWN, 1, KeyEvent.KEYCODE_BUTTON_A, 0))
        assertTrue("$players", players.isEmpty())
        held(2, KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(setOf(0), players.toSet())
    }

    @Test fun aGamesTriggersAndLightGoToItsPlayersWiredDualSense() {
        prefs.multiController = true
        stream()
        val pads = List(2) { mock(com.limelight.binding.input.driver.DualSenseController::class.java) }
        pads.forEachIndexed { i, pad ->
            `when`(pad.controllerId).thenReturn(USB_PAD + i)
            handler.deviceAdded(pad)
            handler.reportControllerState(USB_PAD + i, Host.A_FLAG, 0f, 0f, 0f, 0f, 0f, 0f)
        }
        val left = ByteArray(10) { 1 }
        val right = ByteArray(10) { 2 }
        handler.handleSetAdaptiveTriggers(1, 0x0c, 0x21, 0x26, left, right)
        handler.handleSetControllerLED(1, 3, 4, 5)
        verify(pads[1]).setAdaptiveTriggers(0x0c, 0x21, 0x26, left, right)
        verify(pads[1]).setLed(3, 4, 5)
        verify(pads[0], org.mockito.Mockito.never()).setLed(anyByte(), anyByte(), anyByte())
        // Nothing reaches a pad after the stream
        handler.stop()
        handler.handleSetControllerLED(1, 9, 9, 9)
        verify(pads[1], org.mockito.Mockito.never()).setLed(9, 9, 9)
    }
}
