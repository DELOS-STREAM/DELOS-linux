package com.limelight.shell.ui

import com.limelight.shell.platform.Context

/** DELOS for Linux never runs on an Android TV: the TV optimisations stay off. */
@Suppress("UNUSED_PARAMETER")
fun isTvDevice(context: Context): Boolean = false
