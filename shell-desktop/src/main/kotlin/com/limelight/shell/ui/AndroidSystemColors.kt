package com.limelight.shell.ui

import com.limelight.shell.platform.Context

/** Linux desktops have no Material You wallpaper palette: no system hues (as Android before 12). */
@Suppress("UNUSED_PARAMETER")
fun systemAccentHue(context: Context): SystemHues? = null
