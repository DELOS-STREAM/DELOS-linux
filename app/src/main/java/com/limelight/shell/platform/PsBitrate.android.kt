package com.limelight.shell.platform

import com.limelight.preferences.PreferenceConfiguration

internal fun psDefaultBitrate(): Int =
    PreferenceConfiguration.getDefaultBitrate("1920x1080", "60", "forceh265", false, false)
