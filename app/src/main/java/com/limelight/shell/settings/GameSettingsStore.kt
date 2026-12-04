package com.limelight.shell.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import com.limelight.DelosStreamActivity
import com.limelight.nvstream.StreamConfiguration
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.data.ProfileStore
import com.limelight.utils.ExternalDisplayControlActivity
import com.limelight.utils.RumblePreferences
import java.util.UUID

/** Sparse overrides belong to a user, PC and app. Unchanged options keep following the user profile. */
class GameSettingsStore(private val base: SharedPreferences, pc: String, appId: Int) {
    private val prefix = prefixFor(pc, appId)
    val preferences: SharedPreferences = object : ValueOverlay(base, { overrides() }), BitrateOverrideState {
        override val hasBitrateOverride: Boolean get() = isCustom("seekbar_bitrate_kbps")
        override fun edit(): SharedPreferences.Editor = GameEditor(base.edit())
        override fun contains(key: String) =
            if (key.startsWith(CODEC_BITRATE_PREFIX)) base.contains(prefix + key) else super.contains(key)
        override fun getInt(key: String, defValue: Int) =
            if (key.startsWith(CODEC_BITRATE_PREFIX)) base.getInt(prefix + key, defValue) else super.getInt(key, defValue)
    }

    /** This game's stored overrides by stored key (a key of [KEYS]). */
    fun overrides(): Map<String, *> = base.all.filterKeys { it.startsWith(prefix) }
        .mapKeys { it.key.removePrefix(prefix) }.filterKeys { it in KEYS }

    /** The rows ([ROW_KEYS]) this game overrides, in the screen's order: what the badges and "N custom settings" count. */
    fun customRows(): Set<String> = ROW_KEYS.filterTo(LinkedHashSet()) { isCustom(it) }

    /**
     * Whether this game has its own value for [key], a row or a stored key. Rumble feel and its stored rumble keys are one
     * setting: any of them makes all of them the game's own.
     */
    fun isCustom(key: String) = storedKeys(rowOf(key)).any { it in KEYS && base.contains(prefix + it) }
    fun reset(key: String) {
        val row = rowOf(key)
        if (storedKeys(row).none { it in KEYS }) return
        val editor = base.edit()
        storedKeys(row).forEach { editor.remove(prefix + it) }
        if (row == "seekbar_bitrate_kbps") clearCodecBitrates(editor)
        editor.apply()
    }
    fun resetAll() { preferences.edit().clear().apply() }

    /** Everything this game stores (its overrides and its private codec bitrate slots), typed, for [restoreMissing]. */
    fun backup(): Map<String, Any> = base.all.filterKeys { it.startsWith(prefix) }
        .mapNotNull { (key, value) -> value?.let { key.removePrefix(prefix) to it } }.toMap()

    /** Undo of a reset: writes the [backup] entries that are absent now. A value the user has set since stays as it is. */
    fun restoreMissing(backup: Map<String, Any>) {
        val editor = base.edit()
        backup.forEach { (key, value) ->
            if ((key in KEYS || key.startsWith(CODEC_BITRATE_PREFIX)) && !base.contains(prefix + key)) editor.putSetting(prefix + key, value)
        }
        editor.apply()
    }

    /** Writes [values] (keys of [KEYS]) as this game's overrides in one write; nothing else is touched. */
    fun save(values: Map<String, Any>) {
        require(values.keys.all { it in KEYS }) { "Not a per-game setting: ${values.keys - KEYS}" }
        val editor = base.edit()
        values.forEach { (key, value) -> editor.putSetting(prefix + key, value) }
        editor.apply()
    }

    private fun clearCodecBitrates(editor: SharedPreferences.Editor) {
        val slots = prefix + CODEC_BITRATE_PREFIX
        base.all.keys.forEach { key -> if (key.startsWith(slots)) editor.remove(key) }
    }

    /** Capture the effective values for this launch, including inherited values. Never activate a profile. */
    fun snapshot(): Bundle = Bundle().apply {
        val effective = preferences.all
        KEYS.forEach { key ->
            when (val value = effective[key]) {
                is String -> putString(key, value)
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
                is Float -> putFloat(key, value)
            }
        }
    }

    private inner class GameEditor(private val editor: SharedPreferences.Editor) : SharedPreferences.Editor {
        private fun put(key: String, value: Any?) = apply {
            require(key in KEYS || key.startsWith(CODEC_BITRATE_PREFIX)) { "Not a per-game setting: $key" }
            editor.putSetting(prefix + key, value)
        }
        override fun putString(key: String, value: String?) = put(key, value)
        override fun putStringSet(key: String, values: MutableSet<String>?) = put(key, values)
        override fun putInt(key: String, value: Int) = put(key, value)
        override fun putLong(key: String, value: Long) = put(key, value)
        override fun putFloat(key: String, value: Float) = put(key, value)
        override fun putBoolean(key: String, value: Boolean) = put(key, value)
        override fun remove(key: String) = put(key, null)
        override fun clear() = apply {
            KEYS.forEach { editor.remove(prefix + it) }
            clearCodecBitrates(editor)
        }
        override fun commit() = editor.commit()
        override fun apply() = editor.apply()
    }

    companion object {
        /**
         * Rows that stay app-wide (owner, 2026-11-29): interface sounds and haptics, how the stream menu opens (its buttons, the
         * swipe and Back opens the game bar, whose help depends on the buttons), the second screen of this device, actions and
         * links, and the hidden key-layout settings. "Use external display" and "Claim all USB devices" describe the device, not a
         * game, and are read where no game is known (the launch choosing a screen, the USB driver service), so they stay app-wide
         * too. The on-screen controls' opacity is hidden in the catalog only because Controls shows it as its own row, so it stays
         * per game.
         */
        val APP_WIDE: Set<String> = setOf(
            "ui_sounds", "ui_haptics", "ui_stream_menu_buttons", "ui_stream_menu_swipe", PreferenceConfiguration.BACK_GAME_BAR_PREF_STRING,
            "display_second_role", "display_main_screen", "display_companion_dim", "display_companion_dim_minutes",
            "checkbox_enable_fullexdisplay", "checkbox_usb_bind_all",
            "link_test", "link_use_recommended", "import_special_button_file", "option_help_custom_keys", "option_reset_osc_preference",
        ) + (PhoneOnlySettings.KEYS - OscOpacity.KEY)

        /** The tabs a game can override, in the order of the global settings; Appearance, Covers, Devices and About stay app-wide. */
        val TABS = listOf(SettingsTab.STREAM, SettingsTab.DISPLAY, SettingsTab.AUDIO, SettingsTab.CONTROLS)

        /** A tab's per-game rows: every row of it in the global settings ([SettingsLayout], same sections and order) but the [APP_WIDE] ones. */
        fun rowKeys(tab: SettingsTab): List<String> =
            SettingsLayout.sections.filter { it.tab == tab }.flatMap { it.keys }.filter { it !in APP_WIDE }

        val STREAM_KEYS = rowKeys(SettingsTab.STREAM)
        val DISPLAY_KEYS = rowKeys(SettingsTab.DISPLAY)
        val AUDIO_KEYS = rowKeys(SettingsTab.AUDIO)
        val CONTROLS_KEYS = rowKeys(SettingsTab.CONTROLS)
        val ROW_KEYS = STREAM_KEYS + DISPLAY_KEYS + AUDIO_KEYS + CONTROLS_KEYS

        /** What Rumble feel stores: it has no value of its own, it is the saved rumble preset ([RumblePreferences.feelValue]). */
        val RUMBLE_FEEL_KEYS = listOf(
            RumblePreferences.ENABLED, RumblePreferences.GAIN, RumblePreferences.CURVE, RumblePreferences.MIN_AMPLITUDE, RumblePreferences.KICK_MS,
            RumblePreferences.LOW_WEIGHT, RumblePreferences.HIGH_WEIGHT, RumblePreferences.SMOOTHING, RumblePreferences.TECHNIQUE,
            RumblePreferences.PULSE_ON_MS, RumblePreferences.PULSE_OFF_MS, RumblePreferences.PRESET,
        )

        /** The stored keys behind a row. */
        fun storedKeys(row: String): List<String> = if (row == RumblePreferences.FEEL) RUMBLE_FEEL_KEYS else listOf(row)

        /** The row a stored key belongs to. */
        fun rowOf(key: String): String = if (key in RUMBLE_FEEL_KEYS) RumblePreferences.FEEL else key

        /** Every stored per-game key: what the store keeps, the launch snapshot carries and the stream reads through [overlay]. */
        val KEYS: Set<String> = ROW_KEYS.flatMapTo(LinkedHashSet(), ::storedKeys)
        private const val EXTRA = "com.limelight.shell.GAME_SETTINGS"

        private const val GAME_PREFIX = "ui_game_"

        /** The length of the UUID in [pcPrefix] and the underscore after it. */
        private const val UUID_PART = 36 + 1

        private fun pcPrefix(pc: String) = "$GAME_PREFIX${UUID.nameUUIDFromBytes(pc.toByteArray(Charsets.UTF_8))}_"

        /**
         * How many games (a PC and an app id) have at least one real per-game setting (a key of [KEYS]) in [all], a profile's stored preferences:
         * the profile page's "N game overrides". Reads the keys only, so it is cheap; the private codec bitrate slots alone do not count.
         */
        fun overriddenGameCount(all: Map<String, *>): Int = all.keys.mapNotNullTo(HashSet()) { key ->
            if (!key.startsWith(GAME_PREFIX) || key.length <= GAME_PREFIX.length + UUID_PART) return@mapNotNullTo null
            val rest = key.substring(GAME_PREFIX.length + UUID_PART)
            val appId = rest.substringBefore('_', "")
            if (appId.isEmpty() || rest.substringAfter('_', "") !in KEYS) null else key.substring(0, GAME_PREFIX.length + UUID_PART) + appId
        }.size
        private fun prefixFor(pc: String, appId: Int) = "${pcPrefix(pc)}${appId}_"

        /**
         * The ids of [appIds] with at least one real per-game setting (a key of [KEYS], like the settings screen's "N custom
         * settings") in [all], a profile's stored preferences; the private codec bitrate slots alone do not count.
         */
        fun customAppIds(all: Map<String, *>, pc: String, appIds: Collection<Int>): Set<Int> =
            appIds.filterTo(HashSet()) { id -> prefixFor(pc, id).let { prefix -> KEYS.any { (prefix + it) in all } } }

        /** Removes every override of every app on [pc] from [base] (a PC that Delos forgets). */
        fun purge(base: SharedPreferences, pc: String) {
            val prefix = pcPrefix(pc)
            val stale = base.all.keys.filter { it.startsWith(prefix) }
            if (stale.isNotEmpty()) base.edit().apply { stale.forEach { remove(it) } }.apply()
        }

        /**
         * The store of the game this stream Activity was launched for, from the identity its launch intent
         * carries. Null when the intent has no launch snapshot or no PC and app id (an old or foreign intent).
         */
        @JvmStatic fun forLaunch(game: DelosStreamActivity): GameSettingsStore? {
            val intent = game.intent ?: return null
            val pc = intent.getStringExtra(DelosStreamActivity.EXTRA_PC_UUID)?.takeIf { it.isNotEmpty() } ?: return null
            val appId = intent.getIntExtra(DelosStreamActivity.EXTRA_APP_ID, StreamConfiguration.INVALID_APP_ID)
            if (appId == StreamConfiguration.INVALID_APP_ID || !intent.hasExtra(EXTRA)) return null
            return GameSettingsStore(ProfileStore.currentSettings(game), pc, appId)
        }

        /** External-display launches wrap the actual DelosStreamActivity intent; attach the snapshot to that inner intent. */
        fun attach(intent: Intent, snapshot: Bundle) {
            @Suppress("DEPRECATION")
            val nested = intent.getParcelableExtra<Intent>(ExternalDisplayControlActivity.EXTRA_LAUNCH_INTENT)
            if (nested != null) {
                attach(nested, snapshot)
                intent.putExtra(ExternalDisplayControlActivity.EXTRA_LAUNCH_INTENT, nested)
            } else intent.putExtra(EXTRA, Bundle(snapshot))
        }

        /**
         * Delos: only the stream Activity sees its launch snapshot, including through wrapped contexts, and so does the control
         * screen of an external-display launch (its nested stream intent carries the snapshot).
         */
        @JvmStatic fun overlay(context: Context, base: SharedPreferences): SharedPreferences {
            var current = context
            while (current is ContextWrapper && current !is Activity) {
                val next = current.baseContext
                if (next === current) break
                current = next
            }
            @Suppress("DEPRECATION")
            val intent = when (current) {
                is DelosStreamActivity -> current.intent
                is ExternalDisplayControlActivity -> current.intent?.getParcelableExtra<Intent>(ExternalDisplayControlActivity.EXTRA_LAUNCH_INTENT)
                else -> null
            }
            val snapshot = intent?.getBundleExtra(EXTRA) ?: return base
            @Suppress("DEPRECATION")
            val values = KEYS.mapNotNull { key ->
                val value = snapshot.get(key)
                if (validType(key, value)) key to value else null
            }.toMap()
            return ValueOverlay(base) { values }
        }

        /** Whether a snapshot [value] has the type the stream reads [key] with; anything else is ignored. */
        private fun validType(key: String, value: Any?): Boolean = when (key) {
            "pref_low_latency_frame_balance", "onscreen_keyboard_autofit", RumblePreferences.ENABLED -> value is Boolean
            RumblePreferences.INTENSITY, RumblePreferences.MIN_AMPLITUDE, RumblePreferences.KICK_MS,
            RumblePreferences.PULSE_ON_MS, RumblePreferences.PULSE_OFF_MS -> value is Int
            RumblePreferences.GAIN, RumblePreferences.CURVE, RumblePreferences.LOW_WEIGHT, RumblePreferences.HIGH_WEIGHT,
            RumblePreferences.SMOOTHING -> value is Float
            else -> when {
                key.startsWith("checkbox_") -> value is Boolean
                key.startsWith("seekbar_") -> value is Int
                else -> value is String
            }
        }
    }
}

/** Identifies per-game preferences and whether the active bitrate is owned or inherited. */
internal interface BitrateOverrideState {
    val hasBitrateOverride: Boolean
}

/** Reads through to the base for every non-overridden value; listeners still observe profile edits. */
private open class ValueOverlay(
    private val base: SharedPreferences,
    private val patch: () -> Map<String, *>,
) : SharedPreferences by base {
    override fun getAll(): Map<String, *> = (base.all + patch()).filterKeys { !isCodecBitrateStorageKey(it) }
    override fun contains(key: String) = patch().containsKey(key) || base.contains(key)
    override fun getString(key: String, defValue: String?): String? {
        val values = patch()
        return if (values.containsKey(key)) values[key] as? String ?: defValue else base.getString(key, defValue)
    }
    override fun getInt(key: String, defValue: Int) = (patch()[key] as? Number)?.toInt() ?: base.getInt(key, defValue)
    override fun getLong(key: String, defValue: Long) = (patch()[key] as? Number)?.toLong() ?: base.getLong(key, defValue)
    override fun getFloat(key: String, defValue: Float) = (patch()[key] as? Number)?.toFloat() ?: base.getFloat(key, defValue)
    override fun getBoolean(key: String, defValue: Boolean) = patch()[key] as? Boolean ?: base.getBoolean(key, defValue)
}
