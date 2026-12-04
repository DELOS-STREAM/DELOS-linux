package com.limelight.shell.ui

import android.content.pm.PackageManager
import android.hardware.input.InputManager
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Handler
import com.limelight.shell.platform.Looper

/** Whether the device has a touch screen (the input a device without any input yet is taken to use). */
internal fun hasTouchscreen(context: Context): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)

/** Calls [changed] on the main thread whenever an input device connects, disconnects or changes. */
internal fun watchInputDevices(context: Context, changed: () -> Unit) {
    val manager = context.getSystemService(Context.INPUT_SERVICE) as InputManager
    manager.registerInputDeviceListener(object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = changed()
        override fun onInputDeviceRemoved(deviceId: Int) = changed()
        override fun onInputDeviceChanged(deviceId: Int) = changed()
    }, Handler(Looper.getMainLooper()))
}
