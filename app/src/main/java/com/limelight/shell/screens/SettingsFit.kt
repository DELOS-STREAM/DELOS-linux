package com.limelight.shell.screens

import com.limelight.shell.ui.RoomShare
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.compact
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
 *   top to the content area's bottom; every value row stacks (its value in a selector pill under its name) while any of them does not fit
 *   its name and its value on one line (`LocalRowValueUnder`, `ui/RowValueFit.kt · RowStack`), a switch or an action's chevron stays at the right, and Debug info's rows leave their
 *   description to the panel.
 */
internal object SettingsFit {
    enum class Variant { WIDE, DOCK, BESIDE }

    /** The whole rows the dock arrangement has to show at the tab's start; with fewer the panel moves beside the list. */
    const val MIN_WHOLE_ROWS = 3

    /**
     * The wide layout's description panel: 520 stage px on the Odin (its share of the content between the 150 px side margins), and
     * that same share of a wider stage's content, so a tablet's or a 21:9 panel's help grows with the room instead of leaving it all to
     * the list (L15, owner 2026-12-18: free room is used).
     */
    const val WIDE_PANEL = 520f
    const val WIDE_PANEL_SHARE = WIDE_PANEL / (1920f - 2f * SettingsLayout.TITLE_X)

    /** The wide panel's width on a stage [stageWidth] wide whose content keeps [margin] at each side, whole pixels. */
    fun widePanel(stageWidth: Float, margin: Float = SettingsLayout.TITLE_X): Float =
        maxOf(WIDE_PANEL, ((stageWidth - 2f * margin) * WIDE_PANEL_SHARE).roundToInt().toFloat())

    /**
     * Tablet A, "Live help panel" (owner, 2026-12-18, #306; prototype `build/tablet-proto/settings.html`, A): where the content area is
     * clearly taller than the Odin's ([RoomShare.tablet]) the wide panel takes [TABLET_PANEL_SHARE] of the content's width: room for the
     * help and, under it, a large live preview of the rows that change the game background.
     */
    const val TABLET_PANEL_SHARE = .4f

    /** Whether [stage] takes the settings family's tablet panel. */
    fun tablet(stage: StageMetrics): Boolean = RoomShare.tablet(stage.compact, SettingsLayout.area(stage).height)

    /** The wide panel on [stage]: the tablet's share first ([tablet]), else [widePanel] by the stage's width. */
    fun widePanel(stage: StageMetrics): Float =
        if (tablet(stage)) ((stage.stageWidth - 2f * SettingsLayout.TITLE_X) * TABLET_PANEL_SHARE).roundToInt().toFloat()
        else widePanel(stage.stageWidth)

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
