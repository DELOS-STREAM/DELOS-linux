// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.desktop.storage.LinuxDesktopSettings

/** One model for Settings, F11 and the next session's launch preferences. */
class DesktopSettingsModel(initial: LinuxDesktopSettings, private val save: (LinuxDesktopSettings) -> Unit) {
    var settings by mutableStateOf(initial)
        private set

    fun update(updated: LinuxDesktopSettings) {
        save(updated)
        settings = updated
    }

    fun toggleFullscreen() = update(settings.copy(fullscreen = !settings.fullscreen))
}
