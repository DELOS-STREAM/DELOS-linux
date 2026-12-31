package com.limelight.binding.input.geranos

import com.limelight.shell.data.deletePreferences
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.PreferenceManager
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.settings.StoredSettings
import kotlin.math.roundToInt

/**
 * Carries what was set for the free on-screen gamepad (until 1.7) over to DELOS Geranos and deletes it (owner, 2026-12-29;
 * [StoredSettings]). The size of DELOS Geranos itself went the same way when 100 % became what suits the screen
 * (owner, 2026-12-30): a size the player had set stays as large in the hand, 100 stays 100.
 */
object GeranosMigration {
    private const val SHOWN = "checkbox_show_onscreen_controls"
    private const val OPACITY = "seekbar_osc_opacity"
    private const val OPACITY_DEFAULT = 90
    private const val VIBRATION = "checkbox_vibrate_osc"
    /** Hidden while a gamepad is there; on by default. */
    private const val HIDE = "checkbox_hide_osc_when_has_gamepad"
    private val OLD_KEYS = listOf(
        SHOWN, OPACITY, VIBRATION, HIDE, "checkbox_enable_analog_stick_new", "checkbox_only_show_L3R3", "checkbox_show_guide_button",
        "seekbar_osc_free_analog_stick_opacity",
    )

    /** The size in percent of one size for every screen. */
    private const val SIZE = "seekbar_geranos_size"

    /** [GeranosLayout.base] of this device's screen, for [SIZE]; set before the first [run] or [migrate]. */
    @JvmStatic
    var base = 1f

    /** The preferences file of the moved buttons, a profile's own with its prefix. */
    private const val LAYOUT = "OSC"

    /** Everything of the PC side: the default preferences, every profile's, the linked stream profiles and the stored layouts. */
    @JvmStatic
    fun run(context: Context) {
        StoredSettings.rewrite(context, ::changes)
        deletePreferences(context, LAYOUT)
        for (id in StoredSettings.profileIds(PreferenceManager.getDefaultSharedPreferences(context))) deletePreferences(context, "ui_layout_${id}_$LAYOUT")
    }

    /** A console's file of settings. It has no mouse: a camera set to it, as its stream menu once offered, has no row there to undo it. */
    fun migrate(prefs: SharedPreferences) = StoredSettings.rewrite(prefs) { stored ->
        changes(stored) + if (stored[GeranosPrefs.CAMERA] == "mouse") mapOf(GeranosPrefs.CAMERA to null) else emptyMap()
    }

    /**
     * What to write into [stored] settings, null for a key to delete. In the settings themselves and in every game's overrides: the old
     * gamepad on or off is DELOS Geranos on or off unless that was chosen already; the old opacity and vibration are taken over where the player had
     * changed them (a profile stores every default, a game only what was changed), but not under a DELOS Geranos that is on already, whose
     * values the player sees.
     */
    internal fun changes(stored: Map<String, *>): Map<String, Any?> {
        val changes = LinkedHashMap<String, Any?>()
        for (scope in StoredSettings.scopes(stored, listOf(SIZE))) {
            changes[scope + SIZE] = null
            (stored[scope + SIZE] as? Number)?.let { if (scope + GeranosPrefs.SIZE !in stored) changes[scope + GeranosPrefs.SIZE] = sized(it.toInt()) }
        }
        for (scope in StoredSettings.scopes(stored, OLD_KEYS)) {
            val game = scope.isNotEmpty()
            fun take(key: String, value: Any) { if (scope + key !in stored) changes[scope + key] = value }
            val opacity = (stored[scope + OPACITY] as? Number)?.toInt()?.coerceIn(0, 100)?.takeIf { game || it != OPACITY_DEFAULT }
            if (stored[scope + GeranosPrefs.ENABLED] != true && stored[GeranosPrefs.ENABLED] != true) {
                (stored[scope + SHOWN] as? Boolean)?.let { take(GeranosPrefs.ENABLED, it) }
                opacity?.let { take(GeranosPrefs.OPACITY, it) }
                (stored[scope + HIDE] as? Boolean)?.takeIf { game || !it }?.let { take(GeranosPrefs.ONLY_WITHOUT, it) }
                (stored[scope + VIBRATION] as? Boolean)?.takeIf { game || !it }?.let {
                    // One switch was both the tick of a button and the game's rumble
                    take(GeranosPrefs.HAPTICS, it)
                    take(GeranosPrefs.RUMBLE, it)
                }
            }
            for (key in OLD_KEYS) if (scope + key in stored) changes[scope + key] = null
        }
        return changes
    }

    /** The old [percent] as one of [base], on the slider's steps and in its range. */
    private fun sized(percent: Int): Int =
        if (percent == 100) 100 else ((percent / base / 5).roundToInt() * 5).coerceIn(GeranosPrefs.SIZES)
}
