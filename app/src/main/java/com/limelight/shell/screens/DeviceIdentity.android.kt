package com.limelight.shell.screens

import android.os.Build
import android.provider.Settings
import com.limelight.shell.platform.Context

/** The device's model as its maker names it (Build.MODEL). */
internal fun deviceModel(): String = Build.MODEL

/** The name the user gave the device (Settings › About), else its [deviceModel]. */
internal fun deviceName(context: Context): String =
    Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() } ?: Build.MODEL

/** Whether the device has a touchscreen (the system feature). */
internal fun hasTouchscreen(context: Context): Boolean =
    context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_TOUCHSCREEN)
