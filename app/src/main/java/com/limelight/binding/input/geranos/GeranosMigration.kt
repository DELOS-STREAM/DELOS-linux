package com.limelight.binding.input.geranos

import com.limelight.preferences.PreferenceConfiguration
import com.limelight.profiles.ProfilesManager
import com.limelight.shell.data.deletePreferences
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.PreferenceManager
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.settings.GameSettingsStore
import com.limelight.shell.settings.putSetting
import org.json.JSONArray

/**
 * Carries what was set for the free on-screen gamepad (until 1.7) over to DELOS Geranos and deletes it (owner, 2026-12-29). There is no
 * "done" flag: only the old keys say that something is left to do, so a second run changes nothing and a profile file brought back from a
 * backup of an older version is carried over as well.
 */
object GeranosMigration {
    private const val SHOWN = "checkbox_show_onscreen_controls"
    private const val OPACITY = "seekbar_osc_opacity"
    private const val OPACITY_DEFAULT = 90
    private const val VIBRATION = "checkbox_vibrate_osc"
    private const val FREE_STICK = "checkbox_enable_analog_stick_new"
    private val OLD_KEYS = listOf(
        SHOWN, OPACITY, VIBRATION, FREE_STICK, "checkbox_hide_osc_when_has_gamepad", "checkbox_only_show_L3R3", "checkbox_show_guide_button",
        "seekbar_osc_free_analog_stick_opacity",
    )

    /** The preferences file of the moved buttons, a profile's own with its prefix (`ProfileLayouts`). */
    private const val LAYOUT = "OSC"

    /** Everything of the PC side: the default preferences, every profile's, the linked stream profiles and the stored layouts. */
    @JvmStatic
    fun run(context: Context) {
        val shared = PreferenceManager.getDefaultSharedPreferences(context)
        migrate(shared)
        deletePreferences(context, LAYOUT)
        for (id in profileIds(shared)) {
            migrate(context.getSharedPreferences("ui_profile_$id", Context.MODE_PRIVATE))
            deletePreferences(context, "ui_layout_${id}_$LAYOUT")
        }
        val manager = ProfilesManager.getInstance()
        for (profile in manager.profiles) {
            val options = profile.options ?: continue
            val changes = changes(options)
            if (changes.isEmpty()) continue
            profile.options = LinkedHashMap(options).apply { for ((key, value) in changes) if (value == null) remove(key) else put(key, value) }
            manager.update(profile)
        }
    }

    /** One file of settings: a profile's with its per-game overrides, or a console's. */
    fun migrate(prefs: SharedPreferences) {
        val changes = changes(prefs.all)
        if (changes.isEmpty()) return
        prefs.edit().apply { for ((key, value) in changes) putSetting(key, value) }.apply()
    }

    /**
     * What to write into [stored] settings, null for a key to delete. In the settings themselves and in every game's overrides: the old
     * gamepad on or off is DELOS Geranos on or off unless that was chosen already; the old opacity and vibration are taken over where the player had
     * changed them (a profile stores every default, a game only what was changed), but not under a DELOS Geranos that is on already, whose
     * values the player sees. The key grid used the opacity and the floating sticks as well and keeps them under its own keys.
     */
    internal fun changes(stored: Map<String, *>): Map<String, Any?> {
        val scopes = stored.keys.mapNotNullTo(LinkedHashSet(), ::scopeOf)
        if (scopes.isEmpty()) return emptyMap()
        val changes = LinkedHashMap<String, Any?>()
        for (scope in scopes) {
            val game = scope.isNotEmpty()
            fun take(key: String, value: Any) { if (scope + key !in stored) changes[scope + key] = value }
            val opacity = (stored[scope + OPACITY] as? Number)?.toInt()?.coerceIn(0, 100)?.takeIf { game || it != OPACITY_DEFAULT }
            if (stored[scope + GeranosPrefs.ENABLED] != true && stored[GeranosPrefs.ENABLED] != true) {
                (stored[scope + SHOWN] as? Boolean)?.let { take(GeranosPrefs.ENABLED, it) }
                opacity?.let { take(GeranosPrefs.OPACITY, it) }
                (stored[scope + VIBRATION] as? Boolean)?.takeIf { game || !it }?.let {
                    // One switch was both the tick of a button and the game's rumble
                    take(GeranosPrefs.HAPTICS, it)
                    take(GeranosPrefs.RUMBLE, it)
                }
            }
            if (!game) {
                opacity?.let { take(PreferenceConfiguration.KEY_GRID_OPACITY, it) }
                if (stored[FREE_STICK] == true) take(PreferenceConfiguration.KEY_GRID_FREE_STICK, true)
            }
            for (key in OLD_KEYS) if (scope + key in stored) changes[scope + key] = null
        }
        return changes
    }

    /** What stands before the old key that [key] ends with: nothing in the settings themselves, a game's prefix in its overrides; null for any other key. */
    private fun scopeOf(key: String): String? {
        val old = OLD_KEYS.firstOrNull(key::endsWith) ?: return null
        return key.removeSuffix(old).takeIf { it.isEmpty() || it.startsWith(GameSettingsStore.GAME_PREFIX) }
    }

    /** The profiles, and those deleted in the last run, whose files go at this start. */
    private fun profileIds(shared: SharedPreferences): Set<String> = runCatching {
        val users = JSONArray(shared.getString("ui_profiles", "[]"))
        (0 until users.length()).mapTo(HashSet()) { users.getJSONObject(it).getString("id") }
    }.getOrDefault(emptySet<String>()) + shared.getStringSet("ui_profiles_deleted", emptySet()).orEmpty()
}
