package com.limelight.binding.input.geranos

import com.limelight.shell.platform.SharedPreferences

/** The stored choices of DELOS Geranos (Settings → Controls), kept like every other stream setting: per profile, or per game. */
object GeranosPrefs {
    /** The switch: DELOS Geranos instead of the free on-screen layout. */
    const val ENABLED = "checkbox_geranos"
    const val LAYOUT = "list_geranos_layout"
    const val MAIN = "list_geranos_main"
    const val CAMERA = "list_geranos_camera"
    const val SENSITIVITY = "seekbar_geranos_sensitivity"
    const val INVERT = "checkbox_geranos_invert"
    const val DEAD_ZONE = "seekbar_geranos_dead_zone"
    const val SIZE = "seekbar_geranos_size"
    const val OPACITY = "seekbar_geranos_opacity"
    const val OPACITY_DEFAULT = 75
    const val TOGGLES = "checkbox_geranos_toggle"
    const val HAPTICS = "checkbox_geranos_haptics"
    const val PINS = "list_geranos_pins"

    /** Every row of DELOS Geranos in its order, with what it is when nothing is stored (as `preferences.xml`). */
    val DEFAULTS: Map<String, Any> = linkedMapOf(
        ENABLED to false, LAYOUT to "clean", PINS to "none", MAIN to "a", CAMERA to "stick", SENSITIVITY to 100, INVERT to false, DEAD_ZONE to 25,
        SIZE to 100, OPACITY to OPACITY_DEFAULT, TOGGLES to true, HAPTICS to true,
    )
    val KEYS: Set<String> get() = DEFAULTS.keys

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
            size = number(SIZE, 80..130),
            floor = number(DEAD_ZONE, 0..40),
            toggles = values[TOGGLES] == true,
        )
    }

    /** The rows that show with [values], in their order: the switch alone while it is off. */
    fun rows(values: Map<String, *>): List<String> = KEYS.filter { shows(it, values) }

    /**
     * Whether a settings row shows while DELOS Geranos is on or off (owner, 2026-12-22): on, everything of the free layout is hidden and its own
     * rows show; off, only its switch. What only one layout uses shows with that layout.
     */
    fun shows(key: String, values: Map<String, *>): Boolean {
        val on = values[ENABLED] == true
        val layout = values[LAYOUT] ?: "clean"
        return when (key) {
            in FREE_LAYOUT -> !on
            LAYOUT, SIZE, OPACITY, HAPTICS -> on
            MAIN, CAMERA, SENSITIVITY, INVERT, TOGGLES -> on && layout != "gamepad"
            DEAD_ZONE -> on && layout != "gamepad" && values[CAMERA] != "mouse"
            PINS -> on && layout == "clean"
            else -> true
        }
    }

    /** The rows of the free on-screen layout. */
    private val FREE_LAYOUT = setOf(
        "checkbox_show_onscreen_controls", "seekbar_osc_opacity", "checkbox_vibrate_osc", "checkbox_hide_osc_when_has_gamepad", "checkbox_only_show_L3R3", "checkbox_show_guide_button",
        "checkbox_enable_analog_stick_new", "seekbar_osc_free_analog_stick_opacity", "option_reset_osc_preference",
    )
}
