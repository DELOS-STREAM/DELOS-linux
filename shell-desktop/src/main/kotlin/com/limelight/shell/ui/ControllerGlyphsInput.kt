package com.limelight.shell.ui

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.InputDevice

/** Whether the host has registered a touch screen ([InputDevice.add]): a handheld's screen. */
@Suppress("UNUSED_PARAMETER")
internal fun hasTouchscreen(context: Context): Boolean =
    InputDevice.getDeviceIds().any { InputDevice.getDevice(it)?.supportsSource(InputDevice.SOURCE_TOUCHSCREEN) == true }

/** Calls [changed] on the UI thread whenever the host adds, changes or removes an input device. */
@Suppress("UNUSED_PARAMETER")
internal fun watchInputDevices(context: Context, changed: () -> Unit) = InputDevice.addListener { changed() }
