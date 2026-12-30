package com.limelight.binding.input.geranos

import com.limelight.shell.platform.SharedPreferences
import com.limelight.utils.RumblePreferences

/** The stored choices of DELOS Geranos (Settings → Controls), kept like every other stream setting: per profile, or per game. */
object GeranosPrefs {
    /** The switch of the touch gamepad. */
    const val ENABLED = "checkbox_geranos"
    /** The controls are there only while no controller is ([GeranosPresence]). */
    const val ONLY_WITHOUT = "checkbox_geranos_only_without_controller"
    const val LAYOUT = "list_geranos_layout"
    const val MAIN = "list_geranos_main"
    const val CAMERA = "list_geranos_camera"
    const val SENSITIVITY = "seekbar_geranos_sensitivity"
    const val INVERT = "checkbox_geranos_invert"
    const val DEAD_ZONE = "seekbar_geranos_dead_zone"
    /** Percent of what suits the window ([GeranosLayout.base]); until 2026-12-30 `seekbar_geranos_size`, of one size for every screen ([GeranosMigration]). */
    const val SIZE = "seekbar_geranos_scale"
    val SIZES = 80..130
    const val OPACITY = "seekbar_geranos_opacity"
    const val OPACITY_DEFAULT = 75
    const val TOGGLES = "checkbox_geranos_toggle"
    const val HAPTICS = "checkbox_geranos_haptics"
    /** The game's rumble on this device while no gamepad is there. */
    const val RUMBLE = "checkbox_geranos_rumble"
    const val PINS = "list_geranos_pins"

    /** Every row of DELOS Geranos in its order, with what it is when nothing is stored (as `preferences.xml`). */
    val DEFAULTS: Map<String, Any> = linkedMapOf(
        ENABLED to false, ONLY_WITHOUT to true, LAYOUT to "clean", PINS to "none", MAIN to "a", CAMERA to "stick", SENSITIVITY to 100, INVERT to false, DEAD_ZONE to 25,
        SIZE to 100, OPACITY to OPACITY_DEFAULT, TOGGLES to true, HAPTICS to true, RUMBLE to true,
    )
    val KEYS: Set<String> get() = DEFAULTS.keys

    /**
     * The settings of the vibration section that shape this rumble too, listed again after [RUMBLE]: one stored value, two places. By the id
     * of the second place in Settings (`SettingSpec.row`).
     */
    const val FEEL_ROW = "geranos_rumble_feel"
    const val STRENGTH_ROW = "geranos_vibrate_strength"
    const val FEEL = RumblePreferences.FEEL
    const val STRENGTH = "seekbar_vibrate_fallback_strength"
    val PLACES: Map<String, String> = linkedMapOf(FEEL_ROW to FEEL, STRENGTH_ROW to STRENGTH)

    /** The stored value of every row. */
    @JvmStatic
    fun values(prefs: SharedPreferences): Map<String, Any> = DEFAULTS.mapValues { (key, default) ->
        when (default) {
            is Boolean -> prefs.getBoolean(key, default)
            is Int -> prefs.getInt(key, default)
            else -> prefs.getString(key, null) ?: default
        }
    }

    /** The controls [values] describe; an unknown choice is the default, a number out of range its nearest limit. */
    @JvmStatic
    fun read(values: Map<String, Any>): GeranosSettings {
        fun number(key: String, range: IntRange) = (values[key] as Int).coerceIn(range) / 100f
        return GeranosSettings(
            kind = GeranosKind.entries.firstOrNull { it.name.lowercase() == values[LAYOUT] } ?: GeranosKind.CLEAN,
            camera = if (values[CAMERA] == "mouse") GeranosCamera.MOUSE else GeranosCamera.STICK,
            main = when (values[MAIN]) { "x" -> GeranosButton.X; "rt" -> GeranosButton.RT; else -> GeranosButton.A },
            pins = when (values[PINS]) {
                "shoulders" -> setOf(GeranosPin.LB, GeranosPin.RB)
                "dpad" -> setOf(GeranosPin.DPAD)
                "both" -> setOf(GeranosPin.LB, GeranosPin.RB, GeranosPin.DPAD)
                else -> emptySet()
            },
            sensitivity = number(SENSITIVITY, 40..250),
            invert = values[INVERT] == true,
            size = number(SIZE, SIZES),
            floor = number(DEAD_ZONE, 0..40),
            toggles = values[TOGGLES] == true,
        )
    }

    /** The settings that show with [values], in their order and without those the device has no use for ([hidden]): the switch alone while it is off. */
    fun rows(values: Map<String, *>, hidden: Set<String> = emptySet()): List<String> =
        (KEYS + PLACES.keys).filter { shows(it, values) }.map { PLACES[it] ?: it }.filter { it !in hidden }

    /** Whether a settings row shows while DELOS Geranos is on or off: off, only its switch. What only one layout uses shows with that layout. */
    fun shows(key: String, values: Map<String, *>): Boolean {
        val on = values[ENABLED] == true
        val layout = values[LAYOUT] ?: "clean"
        return when (key) {
            ONLY_WITHOUT, LAYOUT, SIZE, OPACITY, HAPTICS, RUMBLE -> on
            FEEL_ROW, STRENGTH_ROW -> on && values[RUMBLE] != false
            MAIN, CAMERA, SENSITIVITY, INVERT, TOGGLES -> on && layout != "gamepad"
            DEAD_ZONE -> on && layout != "gamepad" && values[CAMERA] != "mouse"
            PINS -> on && layout == "clean"
            else -> true
        }
    }
}
