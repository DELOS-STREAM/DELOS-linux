package com.limelight.shell.ui

import android.content.pm.PackageManager
import android.hardware.input.InputManager
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Handler
import com.limelight.shell.platform.Looper

/** Whether the device has a touch screen (the input a device without any input yet is taken to use). */
internal fun hasTouchscreen(context: Context): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)

/** What a device without any input yet and no gamepad is taken to use: touch with a touch screen, else the controller (a TV and its remote). */
internal fun noInputKind(context: Context): InputKind = if (hasTouchscreen(context)) InputKind.TOUCH else InputKind.CONTROLLER

/** Calls [changed] on the main thread whenever an input device connects, disconnects or changes. */
internal fun watchInputDevices(context: Context, changed: () -> Unit) {
    val manager = context.getSystemService(Context.INPUT_SERVICE) as InputManager
    manager.registerInputDeviceListener(object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = changed()
        override fun onInputDeviceRemoved(deviceId: Int) = changed()
        override fun onInputDeviceChanged(deviceId: Int) = changed()
    }, Handler(Looper.getMainLooper()))
}

/** Whether a keyboard with letters or a mouse is connected (the tutorial's Keyboard and mouse card). */
internal fun hasKeyboardOrMouse(@Suppress("UNUSED_PARAMETER") context: Context): Boolean = android.view.InputDevice.getDeviceIds().any { id ->
    val device = android.view.InputDevice.getDevice(id) ?: return@any false
    !device.isVirtual && (InputKinds.isKeyboard(device) || device.supportsSource(android.view.InputDevice.SOURCE_MOUSE))
}

/**
 * Whether a real keyboard or mouse is connected now (the tutorial's "Connected" badge): as [hasKeyboardOrMouse], but a device a
 * handheld's firmware makes up (the Odin's "ODIN Station Virtual Mouse", always there) is none the player plugged in.
 */
internal fun keyboardOrMouseConnected(@Suppress("UNUSED_PARAMETER") context: Context): Boolean = android.view.InputDevice.getDeviceIds().any { id ->
    val device = android.view.InputDevice.getDevice(id) ?: return@any false
    !device.isVirtual && !device.name.contains("virtual", ignoreCase = true) && // l10n-ignore
        (InputKinds.isKeyboard(device) || device.supportsSource(android.view.InputDevice.SOURCE_MOUSE))
}

/** Whether the device's own controls are a gamepad (a handheld: the Odin, a Retroid), not one connected to it (Android 10 or later tells). */
internal fun hasBuiltInPad(@Suppress("UNUSED_PARAMETER") context: Context): Boolean = android.os.Build.VERSION.SDK_INT >= 29 &&
    android.view.InputDevice.getDeviceIds().any { id ->
        val device = android.view.InputDevice.getDevice(id) ?: return@any false
        !device.isVirtual && !device.isExternal && PadDescriptor.isGamepad(device)
    }

/** Whether this is a Steam Deck (its L4 is the stream's Guide): never on Android. */
@Suppress("UNUSED_PARAMETER")
internal fun isSteamDeck(context: Context): Boolean = false
