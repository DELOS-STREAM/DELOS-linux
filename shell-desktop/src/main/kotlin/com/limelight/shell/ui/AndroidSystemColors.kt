package com.limelight.shell.ui

import com.limelight.shell.platform.Context

/** Material You is Android's own: a desktop has neither the switch nor the look (owner, 2026-12-31). */
val systemColorsOffered: Boolean = false

/** Linux desktops have no Material You wallpaper palette: no system hues (as Android before 12). */
@Suppress("UNUSED_PARAMETER")
fun systemAccentHue(context: Context): SystemHues? = null
