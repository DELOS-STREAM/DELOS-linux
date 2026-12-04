package com.limelight.shell.ui

/** Whether the device is an Android TV or Google TV one (the leanback feature). */
fun isTvDevice(context: com.limelight.shell.platform.Context): Boolean =
    context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_LEANBACK)
