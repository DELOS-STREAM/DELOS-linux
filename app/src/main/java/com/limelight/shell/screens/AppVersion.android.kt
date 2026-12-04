package com.limelight.shell.screens

import com.limelight.BuildConfig
import com.limelight.shell.platform.ShellText

/** The version Settings > About shows: Android's versionName (desktop: AppVersion.kt adds DELOS for Linux's preview number). */
@Suppress("UNUSED_PARAMETER")
internal fun appVersionLabel(res: ShellText): String = BuildConfig.VERSION_NAME
