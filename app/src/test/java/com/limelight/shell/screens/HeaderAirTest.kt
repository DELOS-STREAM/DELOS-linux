package com.limelight.shell.screens

import com.limelight.shell.ui.BreathingPair
import com.limelight.shell.ui.BreathingTest
import com.limelight.shell.ui.FocusLook
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanel
import com.limelight.shell.ui.TestPanels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The headers of the settings family (Settings, PlayStation settings, per-game settings, Artwork): a focused header circle (Search, Reset
 * all) or pill (the Artwork toolbar's) and a focused tab (a TV's) keep the focus air (docs/DESIGN_SYSTEM.md, L11) from the row beside them in
 * every frame, on every shape at every interface size.
 */
class HeaderAirTest {
    /** Line height of the bundled Unbounded (hhea ascender + descender): 1.24 em. */
    private val unboundedInk = 1.24f

    private val panels = TestPanels.ALL + TestPanel("21:9", 2520f, 1080f, 369f) + TestPanel("DDS top", 1200f, 720f, 300f)

    private fun stages() = panels.flatMap { panel ->
        TestPanels.SIZES.map { size -> panel.metrics(size).let { "$panel at $size (${it.stageWidth}x${it.stageHeight} ${it.shape})" to it } }
    }

    private fun case(look: FocusLook, size: Float) = BreathingTest.Case("$look $size", look, Motion.FOCUS_RING_IN, Motion.FOCUS_RING_OUT, listOf(size))

    private fun assertAir(id: String, air: Float) = assertTrue("$id: air $air", air >= FocusSpacing.AIR - EPSILON)

    /**
     * The header row (SettingsHeader: Settings, the PlayStation settings, per game): the title's line, the per-game title block and the
     * circle stand inside the row's height, and a focused circle's reach stays inside the content area, on every shape at every size.
     */
    @Test fun theHeaderRowHoldsItsTitleAndCircle() {
        assertTrue(SettingsHeaderLayout.TITLE_SIZE * unboundedInk <= SettingsLayout.TABS_HEIGHT)
        for ((id, stage) in stages()) {
            assertTrue(id, GameSettingsLayout.titleHeight(stage) <= GameSettingsLayout.headHeight(stage))
            val size = SettingsLayout.searchSize(stage)
            assertTrue(id, size <= SettingsLayout.TABS_HEIGHT)
            val circleTop = SettingsLayout.top(stage) + (SettingsLayout.TABS_HEIGHT - size) / 2f
            assertTrue("$id: the focused circle's ring", circleTop - FocusSpacing.PILL.reach(size) >= SettingsLayout.area(stage).top - EPSILON)
            assertTrue(id, SettingsLayout.listTop(stage) > SettingsLayout.top(stage) + SettingsLayout.TABS_HEIGHT)
            assertTrue(id, GameSettingsLayout.listTop(stage) >= GameSettingsLayout.headTop(stage) + GameSettingsLayout.headHeight(stage))
        }
    }

    /**
     * The header row's tabs beside the Search or Reset all circle (every shape) rest the focus air before it (a centred row may overhang its
     * room by half [TabRowLayout.OVERHANG]) and give way toward the start while the circle has the focus.
     */
    @Test fun aTabRowBesideTheHeaderCircleKeepsTheFocusAir() {
        for ((id, stage) in stages()) {
            val margin = SettingsLayout.margin(stage)
            val size = SettingsLayout.searchSize(stage)
            val right = stage.stageWidth - margin - size - SettingsLayout.SEARCH_GAP
            // A short title (about "Settings") on the left
            val left = margin + 180f + SettingsHeaderLayout.TITLE_GAP
            var row = 400f
            while (row <= stage.stageWidth) {
                val p = TabRowLayout.place(stage.stageWidth, row, SHOULDER_OUTSET, left, right)
                val gap = stage.stageWidth - margin - size - (p.x + p.width - SHOULDER_OUTSET)
                assertTrue("$id $row px row rests $gap from the circle", gap >= FocusSpacing.AIR - EPSILON)
                val pair = BreathingPair(null, 0f, FocusSpacing.PILL, size, gap)
                assertEquals("$id $row px", pair.opening(0f, 1f), SettingsLayout.circleGive(size, gap, 1f), EPSILON)
                assertAir("$id $row px row", BreathingTest.leastAir(pair, null, case(FocusSpacing.PILL, size)))
                // Nor does the row reach past the title's gap (a row that does not scroll may overhang its room by OVERHANG)
                assertTrue("$id $row px row starts ${p.x + SHOULDER_OUTSET}", p.x + SHOULDER_OUTSET >= left - TabRowLayout.OVERHANG - TabRowLayout.ROUNDING - EPSILON)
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
     * A standard stage keeps its rows: four 92 px rows (About) and a plain row with two impact rows (Stream) show whole above the hint bar's
     * room, on the Odin at every interface size that keeps it standard.
     */
    @Test fun theSixteenByNineListKeepsItsRows() {
        for (size in TestPanels.SIZES) {
            val stage = TestPanels.ODIN.metrics(size)
            if (stage.shape == StageShape.COMPACT) continue
            val rowsTop = SettingsLayout.listTop(stage) + 14f + SettingsLayout.SECTION_HEADING
            val end = stage.stageHeight - SettingsLayout.bottom(stage)
            val gap = SETTING_ROWS_GAP
            assertTrue("$size", rowsTop + 4 * 92f + 3 * gap <= end)
            assertTrue("$size", rowsTop + 92f + 2 * SettingsLayout.tallRow(stage) + 2 * gap <= end)
        }
    }

    private companion object {
        const val EPSILON = 1e-3f
        val SETTING_ROWS_GAP = com.limelight.shell.ui.SETTING_ROWS.gap
    }
}
