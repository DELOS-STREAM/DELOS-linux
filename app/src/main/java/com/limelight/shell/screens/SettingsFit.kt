package com.limelight.shell.screens

import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StageShape
import kotlin.math.roundToInt

/**
 * How the settings family (Settings, PlayStation settings, per-game settings, Debug info) arranges its list and the focused row's help
 * (owner, 2026-12-15; prototype `build/layout-protos2/b/p5-settings.html`, variant C; docs/DESIGN_SYSTEM.md L6). Stage pixels.
 *
 * - [Variant.WIDE]: every shape but the compact one, the list with the 520 px description panel beside it (unchanged).
 * - [Variant.DOCK]: a compact stage whose list shows [MIN_WHOLE_ROWS] whole rows above the help dock at the tab's start
 *   ([HelpDockLayout.wholeRows]): the list at full width, the dock under it (the 1:1 stage at 115 % and more).
 * - [Variant.BESIDE]: a compact stage where the dock leaves fewer (the AYN Thor's lower screen at every interface size, the shorter
 *   panels): the panel beside the list as on 16:9, [PANEL_SHARE] of the content's width and [PANEL_GAP] from the list, from the list's
 *   top to the content area's bottom; each row's value goes under its name (`LocalRowValueUnder`), a switch or an action's chevron
 *   stays at the right, and Debug info's rows leave their description to the panel.
 */
internal object SettingsFit {
    enum class Variant { WIDE, DOCK, BESIDE }

    /** The whole rows the dock arrangement has to show at the tab's start; with fewer the panel moves beside the list. */
    const val MIN_WHOLE_ROWS = 3

    /** The panel beside a compact list: this share of the content's width (between the side margins), this far from the list's box. */
    const val PANEL_SHARE = .4f
    const val PANEL_GAP = 28f

    /**
     * The variant of a list whose first row starts at [rowsTop] (under its tabs or title and the first section's heading) on [stage]:
     * the dock's whole rows are counted with the tallest row the list can hold ([SettingsLayout.tallRow]) above the dock
     * [HelpDockLayout.height] gives that list, so they follow the interface size.
     */
    fun variant(stage: StageMetrics, rowsTop: Float): Variant = when {
        stage.shape != StageShape.COMPACT -> Variant.WIDE
        HelpDockLayout.wholeRows(stage.stageHeight, rowsTop, SettingsLayout.bottom(stage), SettingsLayout.tallRow(stage)) >= MIN_WHOLE_ROWS -> Variant.DOCK
        else -> Variant.BESIDE
    }

    /** The width of the panel beside a compact list ([Variant.BESIDE]): [PANEL_SHARE] of the content between the side margins, whole pixels. */
    fun panelWidth(stage: StageMetrics): Float =
        ((stage.stageWidth - 2f * SettingsLayout.margin(stage)) * PANEL_SHARE).roundToInt().toFloat()
}
