package com.limelight.shell.screens

import com.limelight.shell.ui.BreathingPair
import com.limelight.shell.ui.BreathingTest
import com.limelight.shell.ui.FocusLook
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.PILL_HEIGHT_COMPACT
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StageShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The headers of the settings family (Settings, PlayStation settings, per-game settings, Artwork): a focused header pill or circle (Search,
 * Reset all, the Artwork toolbar's pills) and a focused tab (a TV's) keep the focus air (docs/DESIGN_SYSTEM.md, L11) from the row beside
 * them in every frame, on every shape at 100 to 130 %. On the Odin (16:9, 120 %) the focused Search pill's ring overlapped the selected tab
 * by 6 px: the tab row stood 6 px under the pill.
 */
class HeaderAirTest {
    private val scales = listOf(1f, 1.1f, 1.2f, 1.3f)

    /** Line height of the bundled Unbounded (hhea ascender + descender): 1.24 em. */
    private val unboundedInk = 1.24f

    private val shapes = listOf(
        "16:9" to Triple(1920f, 1080f, StageShape.STANDARD), "16:10" to Triple(1920f, 1200f, StageShape.TALL),
        "20:9" to Triple(2400f, 1080f, StageShape.WIDE), "21:9" to Triple(2520f, 1080f, StageShape.WIDE),
        "Thor lower" to Triple(1098.6f, 956.8f, StageShape.COMPACT), "1:1" to Triple(1050.6f, 1050.6f, StageShape.COMPACT),
        "DDS top" to Triple(1488.4f, 893f, StageShape.COMPACT), "Retroid Mini" to Triple(1107.6f, 830.7f, StageShape.COMPACT),
        "Pocket Micro" to Triple(1082.5f, 721.6f, StageShape.COMPACT),
    )

    private fun stages() = shapes.flatMap { (name, s) ->
        scales.map { scale -> "$name at $scale" to StageMetrics(dpPerPx = .43f, textScale = scale, stageWidth = s.first, stageHeight = s.second, shape = s.third) }
    }

    private fun case(look: FocusLook, size: Float) = BreathingTest.Case("$look $size", look, Motion.FOCUS_RING_IN, Motion.FOCUS_RING_OUT, listOf(size))

    private fun assertAir(id: String, air: Float) = assertTrue("$id: air $air", air >= FocusSpacing.AIR - EPSILON)

    /** Settings and the PlayStation settings: the title and Search at the top, the tab row a breathing gap under them. */
    @Test fun theSettingsHeaderKeepsTheFocusAirFromTheTabs() {
        val pair = SettingsLayout.HEADER_TABS
        for ((id, stage) in stages().filter { it.second.shape != StageShape.COMPACT }) {
            val top = SettingsLayout.top(stage)
            val tabs = SettingsLayout.tabsY(stage)
            // At rest the tabs stand the focus air under the Search pill (both at the top), and at least that under the title's line
            assertEquals(id, pair.rest, tabs - top - PILL_HEIGHT, EPSILON)
            assertAir("$id title", tabs - top - 46f * stage.textScale * unboundedInk)
        }
        // The Search pill focused, a TV's tab focused, the focus moving between them: in every frame
        assertAir("search and tabs", BreathingTest.leastAir(pair, case(FocusSpacing.PILL, PILL_HEIGHT), case(TabFocus.LOOK, SettingsLayout.TABS_HEIGHT)))
        // The PlayStation settings: the title alone over the row (it opens for a focused tab only)
        assertAir("title and tabs", BreathingTest.leastAir(pair.copy(before = null), null, case(TabFocus.LOOK, SettingsLayout.TABS_HEIGHT)))
    }

    /** The per-game header: the title block and Reset all over the tab row. */
    @Test fun thePerGameHeaderKeepsTheFocusAirFromTheTabs() {
        val pair = GameSettingsLayout.HEAD_TABS
        for ((id, stage) in stages().filter { it.second.shape != StageShape.COMPACT }) {
            val headBottom = GameSettingsLayout.headTop(stage) + GameSettingsLayout.headHeight(stage)
            val gap = GameSettingsLayout.tabsTop(stage) - headBottom
            assertEquals(id, pair.rest, gap, EPSILON)
            // Reset all, centred on the header, never opens the gap: its focus edge at the spring's top keeps the air from the tabs at rest
            val resetGap = gap + (GameSettingsLayout.headHeight(stage) - PILL_HEIGHT_COMPACT) / 2f
            assertAir("$id reset all", resetGap - FocusSpacing.PILL.peakReach(PILL_HEIGHT_COMPACT))
        }
        assertAir("tabs", BreathingTest.leastAir(pair, null, case(TabFocus.LOOK, SettingsLayout.TABS_HEIGHT)))
        // The custom-settings chip gives way beside Reset all, whatever the length of its label (compact pill, 180 to 560 px)
        var width = 180f
        while (width <= 560f) {
            val beside = BreathingPair(null, 0f, FocusSpacing.PILL, width, GameSettingsLayout.CHIP_TO_RESET)
            assertAir("chip beside a $width px Reset all", BreathingTest.leastAir(beside, null, case(FocusSpacing.PILL, width)))
            width += 20f
        }
    }

    /**
     * Compact Settings and per-game settings: the tab row beside the Search or Reset all circle rests the focus air before it (a centred row
     * may overhang its room by half [TabRowLayout.OVERHANG]) and gives way toward the start while the circle has the focus.
     */
    @Test fun aTabRowBesideACompactCircleKeepsTheFocusAir() {
        for ((id, stage) in stages().filter { it.second.shape == StageShape.COMPACT }) {
            val margin = SettingsLayout.margin(stage)
            val size = SettingsLayout.searchSize(stage)
            val right = stage.stageWidth - margin - size - SettingsLayout.SEARCH_GAP
            var row = 400f
            while (row <= stage.stageWidth) {
                val p = TabRowLayout.place(stage.stageWidth, row, SHOULDER_OUTSET, margin, right)
                val gap = stage.stageWidth - margin - size - (p.x + p.width - SHOULDER_OUTSET)
                assertTrue("$id $row px row rests $gap from the circle", gap >= FocusSpacing.AIR - EPSILON)
                val pair = BreathingPair(null, 0f, FocusSpacing.PILL, size, gap)
                assertEquals("$id $row px", pair.opening(0f, 1f), SettingsLayout.circleGive(size, gap, 1f), EPSILON)
                assertAir("$id $row px row", BreathingTest.leastAir(pair, null, case(FocusSpacing.PILL, size)))
                row += 25f
            }
        }
    }

    /** Artwork: the tabs give way upward to the toolbar's focused pills (and a TV's focused tab), staying inside the content area. */
    @Test fun theArtworkTabsKeepTheFocusAirFromTheToolbar() {
        for ((id, stage) in stages()) {
            val area = SettingsLayout.area(stage).top
            val top = ArtworkLayout.top(stage)
            if (stage.shape == StageShape.COMPACT) {
                val pair = ArtworkLayout.COMPACT_ROWS
                assertEquals(id, pair.rest, ArtworkLayout.toolbarY(stage) - top - ArtworkLayout.TABS_HEIGHT, EPSILON)
                assertTrue("$id: the first row stays in the content area", top - pair.opening(0f, 1f) >= area - EPSILON)
            } else {
                val pair = ArtworkLayout.WIDE_TABS
                val tabs = top + ArtworkLayout.WIDE_TABS_BELOW_HEAD
                assertEquals(id, pair.rest, ArtworkLayout.toolbarY(stage) - tabs - ArtworkLayout.TABS_HEIGHT, EPSILON)
                assertTrue("$id: the tabs stay in the content area", tabs - pair.opening(0f, 1f) >= area - EPSILON)
                assertTrue("$id: a focused tab's ring stays in the content area",
                    tabs - pair.opening(1f, 0f) - TabFocus.LOOK.peakReach(ArtworkLayout.TABS_HEIGHT) >= area - EPSILON)
            }
        }
        val pill = case(FocusSpacing.PILL, ArtworkLayout.TOOLBAR_HEIGHT)
        assertAir("compact", BreathingTest.leastAir(ArtworkLayout.COMPACT_ROWS, null, pill))
        assertAir("wide", BreathingTest.leastAir(ArtworkLayout.WIDE_TABS, case(TabFocus.LOOK, ArtworkLayout.TABS_HEIGHT), pill))
    }

    /**
     * 16:9 at 120 % (the Odin) keeps its rows: the list starts 18 px lower, and four 92 px rows (About) and a plain row with two impact rows
     * (Stream) still show whole above the hint bar's room.
     */
    @Test fun theSixteenByNineListKeepsItsRowsAt120() {
        val stage = StageMetrics(dpPerPx = .43f, textScale = 1.2f, stageWidth = 1920f, stageHeight = 1080f, shape = StageShape.STANDARD)
        val rowsTop = SettingsLayout.listTop(stage) + 14f + SettingsLayout.SECTION_HEADING
        val end = stage.stageHeight - SettingsLayout.bottom(stage)
        val gap = SETTING_ROWS_GAP
        assertTrue(rowsTop + 4 * 92f + 3 * gap <= end)
        assertTrue(rowsTop + 92f + 2 * SettingsLayout.tallRow(stage) + 2 * gap <= end)
    }

    private companion object {
        const val EPSILON = 1e-3f
        val SETTING_ROWS_GAP = com.limelight.shell.ui.SETTING_ROWS.gap
    }
}
