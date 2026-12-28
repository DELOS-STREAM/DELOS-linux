@file:JvmName("TvDevice")
package com.limelight.shell.ui

/**
 * Whether the device is an Android TV or Google TV one (the leanback feature). A debug build can take the light look on any device for the
 * review of a change (`--ez preview_tv true`, [TvLook.preview]).
 */
fun isTvDevice(context: com.limelight.shell.platform.Context): Boolean =
    TvLook.preview || context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
