package com.limelight.shell.ui

import com.limelight.shell.platform.Context
import android.os.Build

/** Whether the system has Material You at all: without it DELOS offers no switch for it. */
val systemColorsOffered: Boolean = true

/** The system's Material You hues, null when there is no wallpaper palette (before Android 12). */
fun systemAccentHue(context: Context): SystemHues? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    fun hue(color: Int) = FloatArray(3).also { android.graphics.Color.colorToHSV(context.getColor(color), it) }[0]
    return SystemHues(hue(android.R.color.system_accent1_500), hue(android.R.color.system_accent3_500))
}
