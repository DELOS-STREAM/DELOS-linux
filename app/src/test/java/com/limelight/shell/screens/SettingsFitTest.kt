package com.limelight.shell.screens

import com.limelight.shell.screens.SettingsFit.Variant
import com.limelight.shell.ui.StageInsets
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StageShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the settings family puts the help beside its list (variant C of `build/layout-protos2/b/p5-settings.html`, owner 2026-12-15) and
 * when it keeps today's layout, on the prototype's stages at the interface sizes 100, 115, 120 and 130 %.
 */
class SettingsFitTest {
    private val scales = listOf(1f, 1.15f, 1.2f, 1.3f)

    private fun stage(width: Float, height: Float, scale: Float, shape: StageShape = StageShape.COMPACT, safe: StageInsets = StageInsets()) =
        StageMetrics(dpPerPx = .43f, textScale = scale, stageWidth = width, stageHeight = height, shape = shape, safe = safe)

    /** Where each screen's first row starts, as the screens ask [SettingsFit.variant]. */
    private fun variants(stage: StageMetrics) = mapOf(
        "settings" to SettingsFit.variant(stage, SettingsLayout.listTop(stage) + 14f + SettingsLayout.SECTION_HEADING),
        "playstation" to SettingsFit.variant(stage, SettingsLayout.listTop(stage) + 14f),
        "game" to SettingsFit.variant(stage, GameSettingsLayout.listTop(stage) + GameSettingsLayout.COMPACT_LIST_INNER_TOP),
        "debug" to SettingsFit.variant(stage, DebugLayout.compactListTop(stage) + 14f + SettingsLayout.SECTION_HEADING),
    )

    /** 16:9 never takes a compact arrangement: its list and 520 px panel stay as they were at every size, 120 % included. */
    @Test fun sixteenByNineKeepsItsWideLayoutAtEverySize() {
        for (scale in scales) for (shape in listOf(StageShape.STANDARD, StageShape.WIDE, StageShape.TALL)) {
            variants(stage(1920f, 1080f, scale, shape)).forEach { (screen, variant) -> assertEquals("$screen $shape at $scale", Variant.WIDE, variant) }
        }
    }

    /** The AYN Thor's lower screen (1099 × 957) shows two whole rows above the dock at every size: Settings and Debug info put the help beside. */
    @Test fun theThorLowerScreenPutsTheHelpBesideTheList() {
        for (scale in scales) {
            val thor = stage(1099f, 957f, scale)
            val v = variants(thor)
            assertEquals("settings at $scale", Variant.BESIDE, v["settings"])
            assertEquals("debug at $scale", Variant.BESIDE, v["debug"])
            assertEquals("playstation at $scale", Variant.BESIDE, v["playstation"])
        }
    }

    /** The 1:1 stage (1116 × 1116) shows three whole rows above the dock from 115 %: it keeps the dock there. */
    @Test fun theSquareStageKeepsTheDockWhereThreeRowsFit() {
        for (scale in listOf(1.15f, 1.2f, 1.3f)) {
            val square = stage(1116f, 1116f, scale)
            assertEquals("settings at $scale", Variant.DOCK, variants(square)["settings"])
            assertEquals("debug at $scale", Variant.DOCK, variants(square)["debug"])
        }
    }

    /** The breakpoint is the dock's whole rows: the variant is DOCK exactly when it shows three of them, on every compact stage and size. */
    @Test fun theDockStaysExactlyWhereItShowsThreeWholeRows() {
        val compact = listOf(1099f to 957f, 1116f to 1116f, 1051f to 1051f, 1488f to 893f, 1191f to 893f, 1108f to 831f, 1082f to 722f)
        for ((w, h) in compact) for (scale in scales) {
            val s = stage(w, h, scale)
            val rowsTop = SettingsLayout.listTop(s) + 14f + SettingsLayout.SECTION_HEADING
            val whole = HelpDockLayout.wholeRows(s.stageHeight, rowsTop, SettingsLayout.bottom(s), SettingsLayout.tallRow(s))
            assertEquals("${w}x$h at $scale shows $whole", if (whole >= 3) Variant.DOCK else Variant.BESIDE, SettingsFit.variant(s, rowsTop))
        }
        // A taller interface size never brings the dock back on a stage that left it
        for ((w, h) in compact) {
            val beside = scales.map { SettingsFit.variant(stage(w, h, it), SettingsLayout.listTop(stage(w, h, it)) + 14f + SettingsLayout.SECTION_HEADING) == Variant.BESIDE }
            assertEquals("${w}x$h", beside.sorted(), beside)
        }
    }

    /** The panel is 40 % of the content between the margins (the cutout's margin included): 401 px on the Thor, leaving the list 574 px. */
    @Test fun thePanelBesideIsFortyPercentOfTheContent() {
        val thor = stage(1099f, 957f, 1.2f)
        assertEquals(401f, SettingsFit.panelWidth(thor), 0f)
        assertEquals(574f, thor.stageWidth - 2f * SettingsLayout.margin(thor) - SettingsFit.panelWidth(thor) - SettingsFit.PANEL_GAP, 0f)
        val cut = stage(1099f, 957f, 1.2f, safe = StageInsets(left = 40f))
        assertEquals(((1099f - 2f * (48f + 40f)) * .4f).let { Math.round(it).toFloat() }, SettingsFit.panelWidth(cut), 0f)
        assertTrue(SettingsFit.panelWidth(cut) < SettingsFit.panelWidth(thor))
    }
}
