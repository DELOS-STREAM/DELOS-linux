package com.limelight.shell.screens

import com.limelight.shell.screens.SettingsFit.Variant
import com.limelight.shell.ui.StageInsets
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanel
import com.limelight.shell.ui.TestPanels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the settings family puts the help beside its list (variant C of `build/layout-protos2/b/p5-settings.html`, owner 2026-12-15) and
 * when it keeps today's layout, on the prototype's stages and on every shape at every interface size.
 */
class SettingsFitTest {
    @Test
    fun aTabletsPanelTakesFortyPercentOfTheContent() {
        // The 11 in iPad Pro at 120 % and 145 % of the Odin's size (build/tablet-proto, Settings A)
        for ((width, height) in TestPanels.TABLETS) {
            val stage = StageMetrics(1f, width, height, StageShape.TALL)
            assertTrue("$width", SettingsFit.tablet(stage))
            val panel = SettingsFit.widePanel(stage)
            assertEquals("$width", (width - 2f * SettingsLayout.TITLE_X) * SettingsFit.TABLET_PANEL_SHARE, panel, 1f)
            assertTrue("$width", panel > SettingsFit.widePanel(width))
        }
        // Never on the Odin (100 / 120 %), a phone or Thor: today's panel
        for ((panel, sizes) in TestPanels.notTablet) for (size in sizes) {
            val stage = panel.metrics(size)
            assertFalse("$panel at $size", SettingsFit.tablet(stage))
            assertEquals("$panel at $size", SettingsFit.widePanel(stage.stageWidth), SettingsFit.widePanel(stage), 0f)
        }
    }

    private fun stage(width: Float, height: Float, shape: StageShape = StageShape.COMPACT, safe: StageInsets = StageInsets()) =
        StageMetrics(dpPerPx = .43f, stageWidth = width, stageHeight = height, shape = shape, safe = safe)

    private val panels = TestPanels.ALL + TestPanel("21:9", 2520f, 1080f, 369f) + TestPanel("DDS top", 1200f, 720f, 300f) +
        TestPanel("DDS bottom", 960f, 720f, 300f)

    /** Where each screen's first row starts, as the screens ask [SettingsFit.variant]. */
    private fun variants(stage: StageMetrics) = mapOf(
        "settings" to SettingsFit.variant(stage, SettingsLayout.listTop(stage) + 14f + SettingsLayout.SECTION_HEADING),
        "playstation" to SettingsFit.variant(stage, SettingsLayout.listTop(stage) + 14f),
        "game" to SettingsFit.variant(stage, GameSettingsLayout.listTop(stage) + GameSettingsLayout.COMPACT_LIST_INNER_TOP),
        "debug" to SettingsFit.variant(stage, DebugLayout.compactListTop(stage) + 14f + SettingsLayout.SECTION_HEADING),
    )

    /** 16:9 never takes a compact arrangement: its list and 520 px panel stay as they were; so does every stage that is not compact. */
    @Test fun sixteenByNineKeepsItsWideLayoutAtEverySize() {
        for (shape in listOf(StageShape.STANDARD, StageShape.WIDE, StageShape.TALL)) {
            variants(stage(1920f, 1080f, shape)).forEach { (screen, variant) -> assertEquals("$screen $shape", Variant.WIDE, variant) }
        }
        for (panel in panels) for (size in TestPanels.SIZES) {
            val stage = panel.metrics(size)
            if (stage.shape == StageShape.COMPACT) continue
            variants(stage).forEach { (screen, variant) -> assertEquals("$screen $panel at $size", Variant.WIDE, variant) }
        }
    }

    /** The AYN Thor's lower screen (1099 × 957) shows two whole rows above the dock: Settings and Debug info put the help beside. */
    @Test fun theThorLowerScreenPutsTheHelpBesideTheList() {
        val v = variants(stage(1099f, 957f))
        assertEquals("settings", Variant.BESIDE, v["settings"])
        assertEquals("debug", Variant.BESIDE, v["debug"])
        assertEquals("playstation", Variant.BESIDE, v["playstation"])
    }

    /** The breakpoint is the dock's whole rows: the variant is DOCK exactly when it shows three of them, on every compact stage and size. */
    @Test fun theDockStaysExactlyWhereItShowsThreeWholeRows() {
        val compact = listOf(1099f to 957f, 1116f to 1116f, 1051f to 1051f, 1488f to 893f, 1191f to 893f, 1108f to 831f, 1082f to 722f).map { (w, h) -> stage(w, h) } +
            panels.flatMap { panel -> TestPanels.SIZES.map { panel.metrics(it) } }.filter { it.shape == StageShape.COMPACT }
        for (s in compact) {
            val rowsTop = SettingsLayout.listTop(s) + 14f + SettingsLayout.SECTION_HEADING
            val whole = HelpDockLayout.wholeRows(s.stageHeight, rowsTop, SettingsLayout.bottom(s), SettingsLayout.tallRow(s))
            assertEquals("${s.stageWidth}x${s.stageHeight} shows $whole", if (whole >= 3) Variant.DOCK else Variant.BESIDE, SettingsFit.variant(s, rowsTop))
        }
        // A larger interface size (a smaller stage) never brings the dock back on a panel that left it
        for (panel in TestPanels.SMALL) {
            val beside = TestPanels.SIZES.map { panel.metrics(it) }.map { SettingsFit.variant(it, SettingsLayout.listTop(it) + 14f + SettingsLayout.SECTION_HEADING) == Variant.BESIDE }
            assertEquals("$panel", beside.sorted(), beside)
        }
    }

    /** The panel is 40 % of the content between the margins (the cutout's margin included): 401 px on the Thor, leaving the list 574 px. */
    @Test fun thePanelBesideIsFortyPercentOfTheContent() {
        val thor = stage(1099f, 957f)
        assertEquals(401f, SettingsFit.panelWidth(thor), 0f)
        assertEquals(574f, thor.stageWidth - 2f * SettingsLayout.margin(thor) - SettingsFit.panelWidth(thor) - SettingsFit.PANEL_GAP, 0f)
        val cut = stage(1099f, 957f, safe = StageInsets(left = 40f))
        assertEquals(((1099f - 2f * (48f + 40f)) * .4f).let { Math.round(it).toFloat() }, SettingsFit.panelWidth(cut), 0f)
        assertTrue(SettingsFit.panelWidth(cut) < SettingsFit.panelWidth(thor))
    }

    @Test
    fun theGameSettingsListEndsAtTheWidePanelOnEveryStage() {
        // The Odin, a 21:9 panel, a TV and an iPad Pro: the panel grows, the list gives way (it ran under the panel on a TV, 2026-12-24)
        for ((width, height) in listOf(1920f to 1080f, 2520f to 1080f, 2400f to 1350f, 2405f to 1680f)) {
            val stage = com.limelight.shell.ui.StageMetrics(1f, width, height, com.limelight.shell.ui.StagePlanner.classify(width, height))
            val a = GameSettingsLayout.arrangement(stage, hideDescription = false)
            val panelLeft = width - SettingsLayout.TITLE_X - SettingsFit.widePanel(stage)
            assertEquals("$width x $height", panelLeft - GameSettingsLayout.WIDE_GAP, a.listX + a.listWidth, .01f)
        }
        val odin = com.limelight.shell.ui.StageMetrics(1f, 1920f, 1080f, com.limelight.shell.ui.StagePlanner.classify(1920f, 1080f))
        assertEquals(1080f, GameSettingsLayout.arrangement(odin, hideDescription = false).listWidth, .01f)
    }
}
