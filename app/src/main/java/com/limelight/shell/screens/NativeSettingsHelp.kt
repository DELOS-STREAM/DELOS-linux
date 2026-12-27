package com.limelight.shell.screens

import com.limelight.shell.platform.ShellText
import com.limelight.R
import com.limelight.display.MainScreenChoice
import com.limelight.display.SecondDisplayOverride
import com.limelight.shell.companion.CompanionDim
import com.limelight.shell.ui.RowValue

/** Choice-specific help for native shell rows; the row remains the source of its current value. */
internal object NativeSettingsHelp {
    /**
     * The row's panel text: the selected choice's label with its own [choiceHelp] (a [choice] text) alone, never followed by the
     * row's shared [description] (owner, 2026-12-01: every choice has its own complete text); the description where there is
     * no choice or no text for it.
     */
    fun details(description: String, value: RowValue, choiceHelp: String): String {
        val selected = value as? RowValue.Choice ?: return description
        return if (choiceHelp.isBlank()) description else "${selected.label}\n$choiceHelp"
    }

    /**
     * What the choice [id] of the native row [key] does. The ids are the enum names of the choice (`ClockFormat`,
     * `BackgroundKind`, `StatsPosition`, `Palette`, `ThemeChoice`) or, for the two-way rows, `reduced` / `full` and `none` / `pc`
     * (a default device or no default device).
     */
    fun choice(res: ShellText, key: String, id: String): String {
        val text = when (key) {
            "ui_dark" -> when (id) {
                "AUTO" -> R.string.settings_native_help_theme_auto
                "LIGHT" -> R.string.settings_native_help_theme_light
                else -> R.string.settings_native_help_theme_dark
            }
            "ui_clock" -> when (id) {
                "SYSTEM" -> R.string.settings_native_help_clock_system
                "H12" -> R.string.settings_native_help_clock_12
                else -> R.string.settings_native_help_clock_24
            }
            "ui_reduced_motion" -> if (id == "reduced") R.string.settings_native_help_motion_reduced else R.string.settings_native_help_motion_full
            "ui_background" -> backgrounds[id]
            "ui_palette" -> palettes[id]
            "ui_stats_position" -> statsPositions[id]
            SecondDisplayOverride.KEY -> secondDisplays[id]
            MainScreenChoice.KEY -> mainScreens[id]
            CompanionDim.KEY_ENABLED -> if (id == "on") R.string.settings_native_help_companion_dim_on else R.string.settings_native_help_companion_dim_off
            "ui_default_pc" -> if (id == "none") R.string.settings_native_help_default_pc_none else R.string.settings_native_help_default_pc_set
            else -> null
        }
        return text?.let(res::getString).orEmpty()
    }

    private val backgrounds = mapOf(
        "AURORA" to R.string.settings_native_help_background_aurora,
        "TIDE" to R.string.settings_native_help_background_tide,
        "SILK" to R.string.settings_native_help_background_silk,
        "CONTOUR" to R.string.settings_native_help_background_contour,
        "NEBULA" to R.string.settings_native_help_background_nebula,
        "PLASMA" to R.string.settings_native_help_background_plasma,
        "LAVA" to R.string.settings_native_help_background_lava,
        "CAUSTICS" to R.string.settings_native_help_background_caustics,
        "BOKEH" to R.string.settings_native_help_background_bokeh,
        "ORBIT" to R.string.settings_native_help_background_orbit,
        "STILL" to R.string.settings_native_help_background_still,
    )

    private val statsPositions = mapOf(
        "TOP_LEFT" to R.string.settings_native_help_stats_top_left,
        "TOP_RIGHT" to R.string.settings_native_help_stats_top_right,
        "BOTTOM_LEFT" to R.string.settings_native_help_stats_bottom_left,
        "BOTTOM_RIGHT" to R.string.settings_native_help_stats_bottom_right,
    )

    private val palettes = mapOf(
        "DELOS" to R.string.settings_native_help_palette_delos,
        "EMBER" to R.string.settings_native_help_palette_ember,
        "ROSE" to R.string.settings_native_help_palette_rose,
        "ORCHID" to R.string.settings_native_help_palette_orchid,
        "DUSK" to R.string.settings_native_help_palette_dusk,
        "IRIS" to R.string.settings_native_help_palette_iris,
        "GRAPHITE" to R.string.settings_native_help_palette_graphite,
        "MINT" to R.string.settings_native_help_palette_mint,
    )

    private val secondDisplays = mapOf(
        "AUTOMATIC" to R.string.settings_native_help_second_display_automatic,
        "EXTERNAL" to R.string.settings_native_help_second_display_external,
        "BUILT_IN" to R.string.settings_native_help_second_display_built_in,
    )

    private val mainScreens = mapOf(
        "AUTOMATIC" to R.string.settings_native_help_main_screen_automatic,
        "SWAPPED" to R.string.settings_native_help_main_screen_swapped,
    )
}
