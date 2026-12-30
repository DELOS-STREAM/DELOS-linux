package com.limelight.shell.settings

import com.limelight.profiles.ProfilesManager
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.PreferenceManager
import com.limelight.shell.platform.SharedPreferences
import org.json.JSONArray

/**
 * Every place an older version stored a PC's settings in, for a migration of their keys. A migration is a pure function from what is stored to
 * what to write (null: delete the key) and has no "done" flag: only the old keys say that something is left to do, so a second run changes
 * nothing and a profile file brought back from a backup of an older version is carried over as well.
 */
internal object StoredSettings {
    /** The default preferences, every profile's file and the linked stream profiles. */
    fun rewrite(context: Context, changes: (Map<String, *>) -> Map<String, Any?>) {
        val shared = PreferenceManager.getDefaultSharedPreferences(context)
        rewrite(shared, changes)
        for (id in profileIds(shared)) rewrite(context.getSharedPreferences("ui_profile_$id", Context.MODE_PRIVATE), changes)
        val manager = ProfilesManager.getInstance()
        for (profile in manager.profiles) {
            val options = profile.options ?: continue
            val changed = changes(options)
            if (changed.isEmpty()) continue
            profile.options = LinkedHashMap(options).apply { for ((key, value) in changed) if (value == null) remove(key) else put(key, value) }
            manager.update(profile)
        }
    }

    /** One file of settings: a profile's with its per-game overrides, or a console's. */
    fun rewrite(prefs: SharedPreferences, changes: (Map<String, *>) -> Map<String, Any?>) {
        val changed = changes(prefs.all)
        if (changed.isEmpty()) return
        prefs.edit().apply { for ((key, value) in changed) putSetting(key, value) }.apply()
    }

    /**
     * Where [stored] settings hold one of the [old] keys: "" for the settings themselves, a game's prefix for its overrides. The settings
     * themselves come first.
     */
    fun scopes(stored: Map<String, *>, old: List<String>): Set<String> = stored.keys.mapNotNull { key ->
        old.firstOrNull(key::endsWith)?.let(key::removeSuffix)?.takeIf { it.isEmpty() || it.startsWith(GameSettingsStore.GAME_PREFIX) }
    }.sortedBy { it.length }.toCollection(LinkedHashSet())

    /** The profiles, and those deleted in the last run, whose files go at this start. */
    fun profileIds(shared: SharedPreferences): Set<String> = runCatching {
        val users = JSONArray(shared.getString("ui_profiles", "[]"))
        (0 until users.length()).mapTo(HashSet()) { users.getJSONObject(it).getString("id") }
    }.getOrDefault(emptySet<String>()) + shared.getStringSet("ui_profiles_deleted", emptySet()).orEmpty()
}
