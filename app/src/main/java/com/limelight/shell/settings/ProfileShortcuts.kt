package com.limelight.shell.settings

import com.limelight.shell.platform.Context
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.PreferenceManager
import com.limelight.profiles.ProfilesManager
import com.limelight.shell.data.deletePreferences
import org.json.JSONArray

/** Every profile's private copy of the imported key combinations ([com.limelight.utils.SpecialKeys]); classic Artemis profiles keep their old storage. */
object ProfileShortcuts {
    private const val FILE = "specialPrefs"

    /** The combinations of the active profile. */
    @JvmStatic fun preferences(context: Context): SharedPreferences {
        val active = ProfilesManager.getInstance().active?.uuid?.toString()
        val users = PreferenceManager.getDefaultSharedPreferences(context).getString("ui_profiles", "[]")
        val user = active?.takeIf { id -> runCatching {
            val json = JSONArray(users)
            (0 until json.length()).any { json.getJSONObject(it).getString("id") == id }
        }.getOrDefault(false) }
        return storage(context, user)
    }

    fun initialize(context: Context, id: String, settings: SharedPreferences) {
        if (!settings.getBoolean("ui_layouts_initialized", false)) {
            copy(context, null, id)
            settings.edit().putBoolean("ui_layouts_initialized", true).apply()
        }
    }

    fun copy(context: Context, from: String?, into: String) {
        val values = storage(context, from).all
        storage(context, into).edit().apply {
            clear()
            values.forEach { (key, value) -> putSetting(key, value) }
        }.apply()
    }

    /** Removes a deleted user's combinations. */
    fun delete(context: Context, id: String) {
        storage(context, id).edit().clear().commit()
        deletePreferences(context, name(id))
    }

    private fun name(id: String?) = if (id == null) FILE else "ui_layout_${id}_$FILE"

    private fun storage(context: Context, id: String?) = context.getSharedPreferences(name(id), Context.MODE_PRIVATE)
}
