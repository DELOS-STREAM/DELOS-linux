package com.limelight.shell.settings

import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.SharedPreferences

/**
 * Carries the rows of Settings → Controls that became one over ([StoredSettings]): a speed with a horizontal and a vertical value keeps the
 * horizontal one for both, and the two switches of the device's vibration and of its gyroscope become one choice
 * ([PreferenceConfiguration.DEVICE_OFF], `DEVICE_FALLBACK`, `DEVICE_ALWAYS`).
 */
object ControlsMigration {
    /** The vertical speeds; the horizontal keys keep the one value. */
    private val VERTICAL = listOf("seekbar_trackpad_sensitivity_y", "seekbar_touchpad_sensitivity_y_opacity", "seekbar_touch_sensitivity_opacity_y")

    /** Two switches and the choice they became. [forces]: the second switch acted without the first one. */
    private class Switches(val fallback: String, val always: String, val choice: String, val forces: Boolean)

    private val PAIRS = listOf(
        Switches("checkbox_vibrate_fallback", "checkbox_enable_device_rumble", PreferenceConfiguration.DEVICE_VIBRATION_PREF_STRING, forces = true),
        Switches("checkbox_gamepad_motion_fallback", "checkbox_force_device_motion", PreferenceConfiguration.DEVICE_MOTION_PREF_STRING, forces = false),
    )

    private val OLD_KEYS = VERTICAL + PAIRS.flatMap { listOf(it.fallback, it.always) }

    /** Everything of the PC side. */
    @JvmStatic
    fun run(context: Context) = StoredSettings.rewrite(context, ::changes)

    /** One file of settings: a profile's with its per-game overrides, or a console's. */
    fun migrate(prefs: SharedPreferences) = StoredSettings.rewrite(prefs, ::changes)

    /**
     * What to write into [stored] settings, null for a key to delete. A game that had overridden one switch of a pair gets the choice its
     * two effective switches meant, the other one the profile's. A choice that is stored already wins.
     */
    internal fun changes(stored: Map<String, *>): Map<String, Any?> {
        val changes = LinkedHashMap<String, Any?>()
        for (scope in StoredSettings.scopes(stored, OLD_KEYS)) {
            for (pair in PAIRS) {
                if (scope + pair.fallback !in stored && scope + pair.always !in stored || scope + pair.choice in stored) continue
                // Without the old switch the settings themselves may hold the choice already: the switch it stands for
                val profile = stored[pair.choice] as? String
                fun on(key: String, meant: Boolean) = stored[scope + key] as? Boolean ?: stored[key] as? Boolean ?: meant
                val fallback = on(pair.fallback, profile != null && profile != PreferenceConfiguration.DEVICE_OFF)
                val always = on(pair.always, profile == PreferenceConfiguration.DEVICE_ALWAYS)
                changes[scope + pair.choice] = when {
                    always && (fallback || pair.forces) -> PreferenceConfiguration.DEVICE_ALWAYS
                    fallback -> PreferenceConfiguration.DEVICE_FALLBACK
                    else -> PreferenceConfiguration.DEVICE_OFF
                }
            }
            for (key in OLD_KEYS) if (scope + key in stored) changes[scope + key] = null
        }
        return changes
    }
}
