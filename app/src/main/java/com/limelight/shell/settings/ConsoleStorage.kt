package com.limelight.shell.settings

import com.limelight.ps.PsPrefs
import com.limelight.shell.StatsSize
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.OnSharedPreferenceChangeListener
import com.limelight.shell.platform.PreferenceManager
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.SharedPreferencesEditor
import com.limelight.utils.RumblePreferences
import com.limelight.xbox.XboxPrefs

/**
 * The settings of a console's streams: its own file, with the rows that are one value for every platform ([SettingScopes.global]) read from
 * and written to the player's profile. Everything that opens a console's settings gets this view, so its stream, its menu and its settings
 * screen see one value.
 *
 * Before the rows were shared, each console's file held its own value of [KEPT] rows. Where that differed from any profile's when
 * the file was carried over ([changes]), it stays in the file and is read before the profile's, so an update changes nobody's stream; the first
 * change of the row on any side is the one value from then on ([settle]).
 */
internal object ConsoleStorage {
    /** The file was carried over; one from before (brought back from a backup too) lacks it. */
    const val SHARED = "ui_shared_settings"

    /** The global rows a console's stream read from its own file, with the value it had where the file held none. */
    private val KEPT: Map<String, Any> = mapOf(
        CameraCutout.KEY to CameraCutout.WHOLE, IGNORE_LIMITS_KEY to false, StatsSize.KEY to StatsSize.DEFAULT,
        "checkbox_multi_controller" to true, "checkbox_enable_joyconfix" to false, "checkbox_usb_driver" to true,
    )

    /** The settings kept in the console's file [own], carried over when needed; [fresh]: the file was made just now. */
    fun open(context: Context, own: SharedPreferences, fresh: Boolean): SharedPreferences {
        val profile = ProfileStore.currentSettings(context)
        StoredSettings.rewrite(own) { stored -> if (stored[SHARED] == true) emptyMap() else changes(stored, profiles(context), fresh) }
        return ConsolePreferences(own, profile) { keys ->
            StreamProfileStore.keep(context, keys)
            settle(context, keys)
        }
    }

    /** What every profile holds; without one the default preferences. */
    private fun profiles(context: Context): List<Map<String, *>> =
        StoredSettings.profileIds(PreferenceManager.getDefaultSharedPreferences(context.applicationContext)).ifEmpty { setOf(null) }.map { ProfileStore.settingsOf(context, it).all }

    /**
     * What to write into a console's [stored] settings (null: delete the key) next to the [profiles]' ones. Its streams had its own values whoever
     * played, so one that differs from any profile's stays. The gamepad's rumble strength was the playing profile's and becomes the console's own:
     * at once where the profiles agree, else with the first change of its row. A [fresh] file starts with the shared values as they are.
     */
    private fun changes(stored: Map<String, *>, profiles: List<Map<String, *>>, fresh: Boolean): Map<String, Any?> {
        val changes = LinkedHashMap<String, Any?>()
        for (key in stored.keys) if (SettingScopes.global(key)) changes[key] = null
        if (!fresh) for ((key, default) in KEPT) {
            val console = stored[key] ?: default
            if (profiles.any { console != (it[key] ?: default) }) changes[key] = console
        }
        changes[RumblePreferences.INTENSITY] = profiles.map { it[RumblePreferences.INTENSITY] ?: RumblePreferences.INTENSITY_DEFAULT }.distinct().singleOrNull()
        changes[SHARED] = true
        return changes
    }

    /** The player changed the shared rows [keys]: no console keeps a value of its own for them any more. */
    fun settle(context: Context, keys: Collection<String>) {
        val shared = keys.filter { it in KEPT }
        if (shared.isEmpty()) return
        for (file in listOf(PsPrefs.FILE, PsPrefs.FILE_PS4, XboxPrefs.FILE)) {
            val own = context.applicationContext.getSharedPreferences(file, Context.MODE_PRIVATE)
            val held = shared.filter(own::contains)
            // A file that was not carried over yet still says what its console did
            if (held.isNotEmpty() && own.getBoolean(SHARED, false)) own.edit().apply { held.forEach(::remove) }.apply()
        }
    }

    /** Whether [prefs] are a console's. */
    @JvmStatic fun isConsole(prefs: SharedPreferences?): Boolean = prefs is ConsolePreferences
}

/**
 * [own] with the shared rows of [profile]; [changed] hears which of them were written. The gamepad's rumble strength is read from the profile as well
 * until the console has its own ([ConsoleStorage.changes]).
 */
private class ConsolePreferences(private val own: SharedPreferences, private val profile: SharedPreferences, private val changed: (Set<String>) -> Unit) : SharedPreferences {
    private fun fromProfile(key: String): Boolean = SettingScopes.global(key) || key == RumblePreferences.INTENSITY
    private fun of(key: String): SharedPreferences = if (fromProfile(key) && !own.contains(key)) profile else own

    override fun getAll(): Map<String, *> = profile.all.filterKeys(::fromProfile) + own.all
    override fun contains(key: String): Boolean = of(key).contains(key)
    override fun getString(key: String, defValue: String?): String? = of(key).getString(key, defValue)
    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = of(key).getStringSet(key, defValues)
    override fun getInt(key: String, defValue: Int): Int = of(key).getInt(key, defValue)
    override fun getLong(key: String, defValue: Long): Long = of(key).getLong(key, defValue)
    override fun getFloat(key: String, defValue: Float): Float = of(key).getFloat(key, defValue)
    override fun getBoolean(key: String, defValue: Boolean): Boolean = of(key).getBoolean(key, defValue)

    override fun registerOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener) {
        own.registerOnSharedPreferenceChangeListener(listener)
        profile.registerOnSharedPreferenceChangeListener(listener)
    }

    override fun unregisterOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener) {
        own.unregisterOnSharedPreferenceChangeListener(listener)
        profile.unregisterOnSharedPreferenceChangeListener(listener)
    }

    override fun edit(): SharedPreferencesEditor = Editor()

    /** Each key goes to where it is read; the profile is only written when a shared row is. */
    private inner class Editor : SharedPreferencesEditor {
        private val mine = own.edit()
        private var theirs: SharedPreferencesEditor? = null
        private val shared = LinkedHashSet<String>()

        private fun put(key: String, value: Any?) = apply {
            if (SettingScopes.global(key)) {
                shared += key
                (theirs ?: profile.edit().also { theirs = it }).putSetting(key, value)
            } else mine.putSetting(key, value)
        }

        override fun putString(key: String, value: String?) = put(key, value)
        override fun putStringSet(key: String, values: MutableSet<String>?) = put(key, values)
        override fun putInt(key: String, value: Int) = put(key, value)
        override fun putLong(key: String, value: Long) = put(key, value)
        override fun putFloat(key: String, value: Float) = put(key, value)
        override fun putBoolean(key: String, value: Boolean) = put(key, value)
        override fun remove(key: String) = put(key, null)
        /** The console's own settings; the player's shared ones stay. */
        override fun clear() = apply { mine.clear() }

        override fun commit(): Boolean {
            val written = (theirs?.commit() ?: true) and mine.commit()
            told()
            return written
        }

        override fun apply() {
            theirs?.apply()
            mine.apply()
            told()
        }

        private fun told() { if (shared.isNotEmpty()) changed(shared.toSet()) }
    }
}
