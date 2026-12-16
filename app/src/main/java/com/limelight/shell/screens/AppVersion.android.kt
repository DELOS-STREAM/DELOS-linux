package com.limelight.shell.screens

import com.limelight.BuildConfig
import com.limelight.shell.platform.ShellText

/** The version Settings > About shows: DELOS's one version, the same on every platform (desktop: AppVersion.kt). */
@Suppress("UNUSED_PARAMETER")
internal fun appVersionLabel(res: ShellText): String = BuildConfig.VERSION_NAME
