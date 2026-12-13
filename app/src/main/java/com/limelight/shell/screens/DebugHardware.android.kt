package com.limelight.shell.screens

import android.hardware.Sensor
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.VibrationEffect
import android.view.InputDevice
import android.view.MotionEvent
import com.limelight.R
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Handler
import com.limelight.shell.platform.Looper
import com.limelight.shell.platform.ShellText
import com.limelight.shell.ui.Symbols
import com.limelight.utils.DeviceUtils

/** A connected game controller as the debug screen lists it: Android's InputDevice. */
internal typealias DebugPad = InputDevice

/** A vibration motor the debug screen tests: Android's Vibrator. */
internal typealias DebugVibrator = android.os.Vibrator

/** The system's version for the debug screen's first row: its name and API level. */
internal fun systemVersionLine(): String = "${DeviceUtils.getSDKVersionName()} · API ${Build.VERSION.SDK_INT}" // l10n-ignore

/** The debug screen's first row: the system's [name] (a brand, never translated), its [icon] and what the row tells ([description]). */
internal class SystemRow(val name: String, val icon: String, val description: Int)

internal fun systemRow(): SystemRow = SystemRow("Android", Symbols.ANDROID_LOGO, R.string.debug_android_description) // l10n-ignore

/** The maker, model, board, hardware, chip ([soc] null when the system does not say) and build of the device. */
internal class BuildFacts(val maker: String, val model: String, val board: String, val hardware: String, val soc: String?, val display: String)

internal fun buildFacts(): BuildFacts = BuildFacts(
    DeviceUtils.getManufacturer(), DeviceUtils.getModel(), Build.BOARD, Build.HARDWARE,
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else null, Build.DISPLAY,
)

/** Calls [onChange] whenever a display is added, removed or changed, until the returned function is called. */
internal fun watchDisplays(context: Context, onChange: () -> Unit): () -> Unit {
    val manager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    val listener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) { onChange() }
        override fun onDisplayRemoved(displayId: Int) { onChange() }
        override fun onDisplayChanged(displayId: Int) { onChange() }
    }
    manager.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
    return { manager.unregisterDisplayListener(listener) }
}

/** Calls [onChange] whenever an input device connects, disconnects or changes, until the returned function is called. */
internal fun watchInputDevices(context: Context, onChange: () -> Unit): () -> Unit {
    val input = context.getSystemService(Context.INPUT_SERVICE) as InputManager
    val listener = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) { onChange() }
        override fun onInputDeviceRemoved(deviceId: Int) { onChange() }
        override fun onInputDeviceChanged(deviceId: Int) { onChange() }
    }
    input.registerInputDeviceListener(listener, Handler(Looper.getMainLooper()))
    return { input.unregisterInputDeviceListener(listener) }
}

/** Connected gamepads and joysticks with two stick axes, like the classic debug screen counted them. */
internal fun gamepads(): List<DebugPad> = InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }.filter { dev ->
    val sources = dev.sources
    val pad = (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD || (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
    pad && axis(dev, MotionEvent.AXIS_X) && axis(dev, MotionEvent.AXIS_Y)
}

private fun axis(dev: InputDevice, axis: Int) =
    dev.getMotionRange(axis, InputDevice.SOURCE_JOYSTICK) != null || dev.getMotionRange(axis, InputDevice.SOURCE_GAMEPAD) != null

/** Which motion sensors [dev] has, as the debug screen says it. */
internal fun sensors(res: ShellText, dev: DebugPad): String {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return res.getString(R.string.debug_sensors_unknown)
    val accelerometer = dev.sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
    val gyroscope = dev.sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
    return res.getString(
        when {
            accelerometer && gyroscope -> R.string.debug_sensors_both
            accelerometer -> R.string.debug_sensors_accelerometer
            gyroscope -> R.string.debug_sensors_gyroscope
            else -> R.string.debug_sensors_none
        },
    )
}

/** Vibrates [vibrator] at [strength] (1–255) until it is cancelled. */
internal fun rumble(vibrator: DebugVibrator, strength: Int) {
    vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(1000), intArrayOf(strength.coerceIn(1, 255)), 0))
}

/**
 * A wired Razer Kishi V3 Pro (XL) as the rumble laboratory drives it: its motors sit behind a haptics interface Android does not
 * list as a vibrator ([com.limelight.binding.input.razer.RazerHapticsOutput]), so the lab plays on it directly.
 */
internal class DebugRazer(context: Context, onChange: () -> Unit) {
    private val output = com.limelight.binding.input.razer.RazerHapticsOutput(context, onChange).also { it.start() }

    /** Whether a Kishi's haptics are open and answering. */
    val ready: Boolean get() = output.ready

    /** Whether [pad] is the Kishi this output drives. */
    fun drives(pad: DebugPad): Boolean = ready && com.limelight.binding.input.razer.RazerHaptics.isKishi(pad.vendorId, pad.productId)

    /** Plays [raw] on both motors through [playback] (the rumble feel and its strength, as in a stream). */
    fun hold(playback: com.limelight.utils.RumblePlayback, raw: Short) {
        if (ready) playback.motors(output.motors, raw, raw, 0, 0)
    }

    /** Plays [strength] (0–255, 0 stops) on both motors as it is, until the next call. */
    fun level(strength: Int) {
        val raw = (strength.coerceIn(0, 255) * 257).toShort()
        output.rumble(raw, raw)
    }

    /** Stops the rumble and releases the haptics interface. */
    fun close() = output.close()
}

/** The Kishi output of the rumble laboratory; [onChange] runs when a Kishi becomes ready or goes away. */
internal fun openRazer(context: Context, onChange: () -> Unit): DebugRazer? = DebugRazer(context, onChange)
