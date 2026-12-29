// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.preferences.PreferenceConfiguration as Prefs

internal enum class WindowPacingMode {
    LATENCY, BALANCED, ORDERED, FAST, PHASE_LOCK;

    companion object {
        /** Android StreamDisplayPlanner.java:294–313, after the display mode has been chosen. */
        fun select(preference: Int, fps: Float, refresh: Int): Pair<WindowPacingMode, Float> = when (preference) {
            Prefs.FRAME_PACING_BALANCED -> BALANCED to fps
            Prefs.FRAME_PACING_MAX_SMOOTHNESS -> ORDERED to fps
            Prefs.FRAME_PACING_FAST_VSYNC -> FAST to fps
            Prefs.FRAME_PACING_PHASE_LOCK -> PHASE_LOCK to fps
            Prefs.FRAME_PACING_CAP_FPS -> when {
                fps < refresh -> ORDERED to fps
                fps > refresh + 3 || refresh <= 49 -> BALANCED to fps
                else -> ORDERED to (refresh - 1).toFloat()
            }
            else -> LATENCY to fps
        }

        /**
         * The pacing preference a [pyroWave] stream runs with: Android's PyroWave renderer presents each frame as it is decoded and its
         * settings never offer Fast V-Sync or Phase lock with it (SettingsCapabilities), so a stored one of those is minimum latency.
         */
        fun forCodec(preference: Int, pyroWave: Boolean): Int =
            if (pyroWave && (preference == Prefs.FRAME_PACING_FAST_VSYNC || preference == Prefs.FRAME_PACING_PHASE_LOCK))
                Prefs.FRAME_PACING_MIN_LATENCY else preference

        /** The refresh rate of [window]'s screen, else of the default one. */
        fun displayRefreshHz(window: java.awt.Window? = null): Int = runCatching {
            (window?.graphicsConfiguration?.device ?: java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice).displayMode.refreshRate
        }.getOrDefault(0).takeIf { it > 0 } ?: 60
    }
}
