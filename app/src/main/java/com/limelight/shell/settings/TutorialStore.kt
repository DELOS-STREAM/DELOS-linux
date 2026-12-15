package com.limelight.shell.settings

import com.limelight.shell.platform.Context

/**
 * Completion belongs to the device, not to whichever profile is currently selected. It is kept as the [TutorialStore.CURRENT] version
 * of the tutorial the player finished or skipped: a new tutorial (1.7.0's, owner 2026-12-16) raises it, so a player who saw an older
 * one gets the new one once, at the next start, and never again after it ([seen]).
 */
class TutorialStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("delos_tutorial", Context.MODE_PRIVATE)

    /** The version of the tutorial seen last (0: none); the flag of the first tutorial counts as its version 1. */
    val version: Int get() = versionOf(prefs.getInt(KEY_VERSION, 0), prefs.getBoolean(KEY_SEEN, false))

    /** Whether the current tutorial was finished or skipped. */
    val seen: Boolean get() = version >= CURRENT

    fun markSeen() {
        prefs.edit().putInt(KEY_VERSION, CURRENT).putBoolean(KEY_SEEN, true).apply()
    }

    companion object {
        /** The tutorial's version: 1 the first (2026-11-24), 2 the five-lesson remaster of 1.7.0. */
        const val CURRENT = 2

        private const val KEY_VERSION = "tutorial_version"
        private const val KEY_SEEN = "tutorial_seen"

        /** The version a device has seen: the stored one, or 1 where only the first tutorial's flag is set. */
        fun versionOf(stored: Int, legacySeen: Boolean): Int = maxOf(stored, if (legacySeen) 1 else 0)
    }
}
