package com.limelight.shell.screens

import com.limelight.shell.platform.ShellText
import com.limelight.R
import com.limelight.shell.StatsPosition
import com.limelight.shell.settings.FrameBudgetHistory
import com.limelight.shell.settings.GameSettingsStore
import com.limelight.shell.settings.OscOpacity
import com.limelight.shell.settings.SettingChoice
import com.limelight.shell.settings.SettingKind
import com.limelight.shell.settings.SettingSpec
import com.limelight.shell.settings.SettingsCatalog
import com.limelight.shell.settings.SettingsHelp
import com.limelight.shell.settings.SettingsTab
import com.limelight.shell.settings.choiceLabel
import com.limelight.shell.settings.TouchOnlySettings
import java.util.Locale

/** Pure rules of the per-game settings screen (the composables only draw them). */

/** The banner chip: how many of this game's settings differ from the profile. */
internal fun customSettingsLabel(res: ShellText, count: Int): String =
    if (count <= 0) res.getString(R.string.settings_game_follows_profile) else res.getQuantityString(R.plurals.settings_game_custom_count, count, count)

/** How many of [keys] (a tab's settings) the game overrides; [custom] is the game's custom rows. */
internal fun customCount(custom: Set<String>, keys: Collection<String>): Int = keys.count { it in custom }

/** How many custom rows each of [GameSettingsStore.TABS] has, in that order. */
internal fun customCounts(custom: Set<String>): List<Int> = GameSettingsStore.TABS.map { customCount(custom, GameSettingsStore.rowKeys(it)) }

/** The panel's summary while no row is focused: where the custom settings are ([counts] per tab, Stream, Display, Audio, Controls), or what makes a setting custom. */
internal fun customSummary(res: ShellText, counts: List<Int>): String =
    if (counts.sum() == 0) res.getString(R.string.settings_game_summary_none)
    else res.getString(R.string.settings_game_summary, counts[0], counts[1], counts[2], counts[3])

/**
 * The rows of [tab] as the global settings show them: the same sections, order and kinds ([GameSettingsStore.rowKeys]), without the
 * rows this device hides ([hidden], the capability rules) and, without a touchscreen, the touch-only rows ([TouchOnlySettings]). Two rows are the global
 * screen's own rows rather than catalog rows: the on-screen controls' opacity (its native row's title and range) and the statistics corner.
 */
internal fun gameSettingRows(res: ShellText, catalog: SettingsCatalog, tab: SettingsTab, hidden: Set<String>, touchscreen: Boolean,
                             values: Map<String, *> = emptyMap<String, Any>()): List<SettingSpec> =
    GameSettingsStore.rowKeys(tab).mapNotNull { key ->
        when (key) {
            StatsPosition.KEY -> SettingSpec(key, res.getString(R.string.settings_native_stats_position_title),
                SettingsHelp.description(res, key, res.getString(R.string.settings_native_stats_position_description)), "",
                res.getString(R.string.settings_native_section_statistics), SettingsTab.DISPLAY, SettingKind.CHOICE, StatsPosition.TOP_LEFT.name,
                StatsPosition.entries.map { SettingChoice(res.getString(it.labelRes), it.name) })
            else -> catalog.all.firstOrNull { it.key == key }?.let { spec ->
                if (key == OscOpacity.KEY) spec.copy(label = res.getString(R.string.settings_native_osc_opacity_title),
                    min = OscOpacity.MIN, max = OscOpacity.MAX, step = OscOpacity.STEP, divisor = 1, unit = " %") else spec
            }
        }
    }.filter { spec ->
        // Rows that only apply to another codec or upscaler mode are left out, as in Settings
        spec.key !in hidden && TouchOnlySettings.shown(spec, touchscreen) && com.limelight.shell.settings.rowShownFor(spec.key, values)
    }

/** The focused row's help: the global settings' details; the statistics corner explains its choice like its native row (its own text alone). */
internal fun gameSettingDetails(res: ShellText, spec: SettingSpec, values: Map<String, *>, choices: List<SettingChoice>,
                                budget: FrameBudgetHistory = FrameBudgetHistory.NONE, decoderNote: String? = null): String {
    if (spec.key != StatsPosition.KEY) return SettingsHelp.details(res, spec, values, choices, budget, decoderNote)
    val value = values[spec.key] as? String ?: StatsPosition.TOP_LEFT.name
    val help = NativeSettingsHelp.choice(res, spec.key, value)
    return if (help.isBlank()) spec.description else "${spec.choiceLabel(res, value, choices)}\n$help"
}

/** The parts that are present, joined with the middle dot ("From profile · Recommended: 225 Mbps"). */
internal fun dotJoin(res: ShellText, vararg parts: String?): String =
    parts.filterNotNull().reduceOrNull { joined, next -> res.getString(R.string.settings_screen_dot_join, joined, next) }.orEmpty()

/** [value] of [spec] as its row shows it (the profile's value in "Profile: …"), like the row's own value label. */
internal fun profileValueLabel(res: ShellText, spec: SettingSpec, value: Any?, choices: List<SettingChoice>): String = when (spec.kind) {
    SettingKind.TOGGLE -> res.getString(if (value == true) R.string.settings_game_value_on else R.string.settings_game_value_off)
    SettingKind.CHOICE -> spec.choiceLabel(res, value, choices)
    SettingKind.SLIDER -> {
        val number = (value as? Number)?.toInt() ?: spec.min
        val label = if (number % spec.divisor == 0) (number / spec.divisor).toString()
        else String.format(res.configuration.locales[0], "%.1f", number.toDouble() / spec.divisor)
        "$label${spec.unit}"
    }
    else -> textValueLabel(res, spec.key, value)
}

/**
 * A typed-in value as its row shows it, with its unit (owner, 2026-12-01: every value names its unit): the custom frame rate in FPS,
 * the custom bitrate in Mbps, the custom resolution as "1920 × 1080". Empty when nothing is set.
 */
internal fun textValueLabel(res: ShellText, key: String, value: Any?): String {
    val text = value?.toString().orEmpty().trim()
    if (text.isEmpty()) return ""
    return when (key) {
        "custom_refresh_rate" -> res.getString(R.string.settings_value_fps, text)
        "edit_diy_bitrate" -> "$text ${res.getString(R.string.suffix_seekbar_bitrate_mbps)}"
        "edit_diy_w_h" -> com.limelight.shell.settings.AspectRatios.name(text)
        else -> text
    }
}
