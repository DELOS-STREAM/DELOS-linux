package com.limelight.shadows

import android.hardware.BatteryState
import android.hardware.SensorManager
import android.hardware.lights.LightsManager
import android.os.Vibrator
import android.os.VibratorManager
import android.view.InputDevice
import android.view.MotionEvent
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.RETURNS_DEFAULTS
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock

/** Invented input devices as Android describes them, for [ShadowInputDevices]. */
object Pads {
    private const val STICKS = InputDevice.SOURCE_GAMEPAD or InputDevice.SOURCE_JOYSTICK
    val TWO_STICKS = listOf(MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ)
    val TRIGGERS = listOf(MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_GAS)
    val HAT = listOf(MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y)

    /** Connects a device as [id]: its [axes] go from -1 to 1, [touchpad] from 0 to 1920 x 1080, [keys] are what it says it has. */
    fun connect(
        id: Int, name: String, vendor: Int = 0, product: Int = 0, axes: List<Int> = TWO_STICKS + TRIGGERS + HAT, sources: Int = STICKS,
        keys: Set<Int> = emptySet(), external: Boolean = true, touchpad: Boolean = false, sensors: SensorManager = mock(SensorManager::class.java),
        battery: BatteryState = mock(BatteryState::class.java), descriptor: String = "device $id",
    ): InputDevice {
        val device = mock(InputDevice::class.java) { call ->
            if (call.method.name == "hasKeys") BooleanArray(call.arguments.size) { call.arguments[it] in keys } else RETURNS_DEFAULTS.answer(call)
        }
        val ranges = axes.associateWith { range(it, InputDevice.SOURCE_JOYSTICK, -1f, 1f) }
        val pad = if (!touchpad) emptyMap() else mapOf(
            MotionEvent.AXIS_X to range(MotionEvent.AXIS_X, InputDevice.SOURCE_TOUCHPAD, 0f, 1920f),
            MotionEvent.AXIS_Y to range(MotionEvent.AXIS_Y, InputDevice.SOURCE_TOUCHPAD, 0f, 1080f),
            MotionEvent.AXIS_PRESSURE to range(MotionEvent.AXIS_PRESSURE, InputDevice.SOURCE_TOUCHPAD, 0f, 1f),
        )
        val all = sources or if (touchpad) InputDevice.SOURCE_TOUCHPAD else 0
        val vibrators = mock(VibratorManager::class.java)
        val lights = mock(LightsManager::class.java)
        `when`(vibrators.vibratorIds).thenReturn(IntArray(0))
        `when`(lights.lights).thenReturn(emptyList())
        `when`(device.id).thenReturn(id)
        `when`(device.name).thenReturn(name)
        `when`(device.descriptor).thenReturn(descriptor)
        `when`(device.vendorId).thenReturn(vendor)
        `when`(device.productId).thenReturn(product)
        `when`(device.sources).thenReturn(all)
        `when`(device.supportsSource(anyInt())).thenAnswer { (it.arguments[0] as Int).let { s -> all and s == s } }
        `when`(device.isExternal).thenReturn(external)
        `when`(device.keyboardType).thenReturn(InputDevice.KEYBOARD_TYPE_NON_ALPHABETIC)
        `when`(device.motionRanges).thenReturn(ranges.values.toList())
        `when`(device.getMotionRange(anyInt())).thenAnswer { ranges[it.arguments[0] as Int] }
        `when`(device.getMotionRange(anyInt(), anyInt())).thenAnswer {
            (if (it.arguments[1] == InputDevice.SOURCE_TOUCHPAD) pad else if (it.arguments[1] == InputDevice.SOURCE_JOYSTICK) ranges else emptyMap())[it.arguments[0] as Int]
        }
        `when`(device.vibrator).thenReturn(mock(Vibrator::class.java))
        `when`(device.vibratorManager).thenReturn(vibrators)
        `when`(device.sensorManager).thenReturn(sensors)
        `when`(device.lightsManager).thenReturn(lights)
        `when`(device.batteryState).thenReturn(battery)
        ShadowInputDevices.CONNECTED[id] = device
        return device
    }

    /** Connects a keyboard with letters as [id]. */
    fun keyboard(id: Int): InputDevice = connect(id, "Keyboard", axes = emptyList(), sources = InputDevice.SOURCE_KEYBOARD)
        .also { `when`(it.keyboardType).thenReturn(InputDevice.KEYBOARD_TYPE_ALPHABETIC) }

    /** Android makes them only from its own code. */
    private fun range(axis: Int, source: Int, min: Float, max: Float): InputDevice.MotionRange =
        InputDevice.MotionRange::class.java.getDeclaredConstructor(
            Int::class.java, Int::class.java, Float::class.java, Float::class.java, Float::class.java, Float::class.java, Float::class.java,
        ).apply { isAccessible = true }.newInstance(axis, source, min, max, 0f, 0f, 0f)
}
