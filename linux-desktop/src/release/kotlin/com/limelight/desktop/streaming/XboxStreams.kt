// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.console.ConsoleConnection
import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.data.PlaytimeTracker
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.shell.platform.SharedPreferences
import com.limelight.xbox.XboxHours

/** The half of a build that has no such stream (src/debug has the other): [NativeStream] never asks it, since XBOX_BUILT is false. */
internal object XboxStreams {
    fun install(@Suppress("UNUSED_PARAMETER") app: Context) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun settings(context: Context): SharedPreferences = none()

    @Suppress("UNUSED_PARAMETER")
    fun connection(context: Context, target: String, prefs: PreferenceConfiguration, renderer: FfmpegVideoRenderer): ConsoleConnection = none()

    @Suppress("UNUSED_PARAMETER")
    fun playtime(context: Context, target: String, intent: Intent): PlaytimeTracker? = none()

    @Suppress("UNUSED_PARAMETER")
    fun hours(context: Context, playtime: PlaytimeTracker): XboxHours? = none()

    private fun none(): Nothing = error("Not in this build")
}
