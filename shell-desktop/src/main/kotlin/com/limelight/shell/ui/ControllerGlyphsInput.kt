package com.limelight.shell.ui

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.InputDevice

/** Whether the host has registered a touch screen ([InputDevice.add]): a handheld's screen. */
@Suppress("UNUSED_PARAMETER")
internal fun hasTouchscreen(context: Context): Boolean =
    InputDevice.getDeviceIds().any { InputDevice.getDevice(it)?.supportsSource(InputDevice.SOURCE_TOUCHSCREEN) == true }

/**
 * What a computer without any input yet and no gamepad is taken to use: touch with a touch screen, else the mouse and the keyboard
 * (owner, 2026-12-04). A connected gamepad wins before this ([InputKind.resolve]), so a Steam Deck starts with its buttons.
 */
internal fun noInputKind(context: Context): InputKind = if (hasTouchscreen(context)) InputKind.TOUCH else InputKind.POINTER

/** Calls [changed] on the UI thread whenever the host adds, changes or removes an input device. */
@Suppress("UNUSED_PARAMETER")
internal fun watchInputDevices(context: Context, changed: () -> Unit) = InputDevice.addListener { changed() }
