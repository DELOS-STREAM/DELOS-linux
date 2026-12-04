// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.OnSharedPreferenceChangeListener
import com.limelight.shell.platform.SharedPreferences

/**
 * The Display settings row "Open in full screen" (DELOS for Linux only, preference [KEY]) and the window's saved full-screen flag
 * ([DesktopSettingsModel], which F11 and the frame's button change too) kept equal, the way AppLanguage mirrors the Language row:
 * the saved flag is the truth, the current profile's row shows it, and choosing in the row switches the window and the next start.
 */
internal class FullscreenSetting(private val profiles: ProfileStore, private val model: DesktopSettingsModel) {
    private var settings: SharedPreferences? = null
    private val listener = OnSharedPreferenceChangeListener { prefs, key ->
        if (key == KEY && prefs.getBoolean(KEY, model.settings.fullscreen) != model.settings.fullscreen) model.toggleFullscreen()
    }

    /** Follows the current profile's settings (call again when another profile applies). */
    fun bind() {
        settings?.unregisterOnSharedPreferenceChangeListener(listener)
        val current = profiles.settings()
        settings = current
        mirror()
        current.registerOnSharedPreferenceChangeListener(listener)
    }

    /** Writes the saved flag into the row when they differ (at start, after F11). */
    fun mirror() {
        val current = settings ?: return
        val fullscreen = model.settings.fullscreen
        if (!current.contains(KEY) || current.getBoolean(KEY, fullscreen) != fullscreen) current.edit().putBoolean(KEY, fullscreen).apply()
    }

    fun close() {
        settings?.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        /** The row's preference key (preferences.xml, Display tab; hidden on Android). */
        const val KEY = "checkbox_window_fullscreen"
    }
}
