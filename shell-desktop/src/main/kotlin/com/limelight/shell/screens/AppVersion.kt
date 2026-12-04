package com.limelight.shell.screens

import com.limelight.BuildConfig
import com.limelight.R
import com.limelight.shell.platform.ShellText

/**
 * The version Settings > About shows: Android's version (DELOS for Linux matches that release) and, in a DELOS for Linux build, its
 * preview number on top, e.g. "1.6.3 (Linux preview 32)". [BuildConfig.LINUX_PREVIEW] is 0 outside such a build.
 */
internal fun appVersionLabel(res: ShellText): String = versionLabel(res, BuildConfig.VERSION_NAME, BuildConfig.LINUX_PREVIEW)

internal fun versionLabel(res: ShellText, version: String, preview: Int): String =
    if (preview > 0) res.getString(R.string.settings_native_version_linux, version, preview) else version
