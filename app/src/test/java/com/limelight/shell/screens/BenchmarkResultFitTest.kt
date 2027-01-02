package com.limelight.shell.screens

import com.limelight.shell.screens.BenchmarkResultFit.Cells
import com.limelight.shell.screens.BenchmarkResultFit.Fit
import com.limelight.shell.screens.BenchmarkResultFit.Layout
import com.limelight.shell.screens.BenchmarkResultFit.Need
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.TestPanels
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The layout of the benchmark result for the stage shapes and interface sizes the app runs at (4 sizes, SDR and HDR, English). The slide
 * is modelled as it lays out in stage px; the interface size changes the stage. The text sizes were measured on the AYN Odin with text at
 * 120 % (2026-12-14): the heading 216 px, the one-line cell "On the edge 16.3 ms" 240, its SDR / HDR line 302, the size column 170, taken
 * back to stage px here; the pager's numbers are the prototype's (`build/bench-fit2-proto`). The areas are the 64 / 56 content area less
 * the 78 px of page dots.
 */
class BenchmarkResultFitTest {
    /** The slide in stage px. */
    private class Slide {
        private val k = 1f / 1.2f
        val cells = Cells(sizeColumn = 170f * k, oneCell = 240f * k, bothCell = 302f * k, fixedColumn = maxOf(202f, 245f * k), sizeLine = 387f * k)
        private val title = 83.3f * k
        private val small = title * 44f / 56f
        private val note = 34.6f * k
        private val heat = 31.7f * k
        private val tabs = SettingsLayout.TABS_HEIGHT
        private val pill = PILL_HEIGHT
        // The tab row was measured with 22 px labels and 22 px padding; both are 25 now (SettingsLayout.TAB_LABEL)
        private val tabsWidth = 755f * k * SettingsLayout.TAB_LABEL / 22f
        private val titleWidth = 695f * k
        private val noteWidth = 790f * k
        private val budgetWidth = 492f * k
        private val heatWidth = 240f * k
        private val pillWidth = 255f
        private val switchWidth = 272f
        private val floors = BenchmarkResultFit.FLOOR_HEAD + BenchmarkResultFit.FLOOR_FOOT
        private val head = title + BenchmarkResultFit.TITLE_NOTE + note + BenchmarkResultFit.NOTE_TABS + tabs
        private val bothTable = 2 * 16f + 58f + 4 * (1f + 104f)
        private val oneTable = 2 * 16f + 58f + 4 * (1f + 80f)
        private val pagerCard = 2 * 12f + 56f + (19.2f + 6f + 8f) + 3 * (1f + 2 * 10f + 28f)
        private val stacked = maxOf(note + BenchmarkResultFit.FOOT_STACK + heat, pill)
        val groups = listOf(124.4f, 125.4f, 125.4f, 125.4f).map { it * k }

        fun measured(fit: Fit): Need {
            val t = fit.tableWidth
            return when (fit.layout) {
                Layout.E1 -> Need(fit, maxOf(tabsWidth, t), head + bothTable + BenchmarkResultFit.HEAT_GAP + heat + pill + floors)
                Layout.W -> Need(fit, maxOf(tabsWidth, noteWidth, titleWidth) + BenchmarkResultFit.SPLIT_GAP + t,
                    maxOf(head + BenchmarkResultFit.SPLIT_STACK + pill, bothTable + BenchmarkResultFit.HEAT_GAP + heat))
                Layout.P1C -> Need(fit, maxOf(titleWidth + BenchmarkResultFit.HEADLINE_GAP + tabsWidth, t, noteWidth + BenchmarkResultFit.FOOT_GAP + pillWidth),
                    maxOf(title, tabs) + bothTable + stacked + floors)
                Layout.A1, Layout.A2 -> Need(fit, maxOf(tabsWidth + 53f + switchWidth, t), head + oneTable + pill + floors)
                Layout.A3 -> Need(fit, maxOf(tabsWidth, t, switchWidth + BenchmarkResultFit.FOOT_GAP + pillWidth),
                    head + oneTable + BenchmarkResultFit.HEAT_GAP + heat + pill + floors)
                Layout.P2A -> Need(fit, maxOf(tabsWidth, t, heatWidth + BenchmarkResultFit.FOOT_GAP + pillWidth),
                    small + BenchmarkResultFit.TITLE_NOTE + note + BenchmarkResultFit.NOTE_TABS + tabs + pagerCard + pill + floors)
                Layout.P2A2 -> Need(fit, maxOf(tabsWidth, t, budgetWidth + BenchmarkResultFit.FOOT_GAP + pillWidth),
                    small + BenchmarkResultFit.NOTE_TABS + tabs + pagerCard + stacked + floors)
                Layout.W2A -> Need(fit, maxOf(tabsWidth, titleWidth) + BenchmarkResultFit.SPLIT_GAP + t,
                    maxOf(small + BenchmarkResultFit.NOTE_TABS + tabs + BenchmarkResultFit.SPLIT_STACK + pill,
                        pagerCard + BenchmarkResultFit.HEAT_GAP + note + BenchmarkResultFit.FOOT_STACK + heat))
                Layout.C2 -> {
                    val body = BenchmarkResultFit.minBody(groups)
                    Need(fit, maxOf(tabsWidth, t), head + 16f + 58f + 1f + body + 16f + BenchmarkResultFit.HEAT_GAP + heat + pill + floors,
                        give = body - groups[0])
                }
            }
        }
    }

    /** The slide's area on a stage [width] × [height]: the content area less the page dots. */
    private fun area(width: Float, height: Float): Pair<Float, Float> {
        val area = contentArea(height, 0f, 0f, ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR, FocusSpacing.PILL.reach(PILL_HEIGHT))
        return (width - 2f * Compact.SIDE) to (area.height - BenchmarkResultFit.SLIDE_TOP)
    }

    @Test fun aPhonePutsThePagerBesideTheHeading() {
        // Too low for 1C and the stacked pager, wide enough for the heading beside the pager (an iPhone scrolled, 2027-01-02)
        fun need(layout: Layout, width: Float, height: Float) = Need(BenchmarkResultFit.Fit(layout, 0f, 0f, 0f), width, height)
        val needs = listOf(need(Layout.P1C, 1340f, 455f), need(Layout.P2A, 650f, 538f), need(Layout.P2A2, 641f, 498f), need(Layout.W2A, 1243f, 331f),
            need(Layout.C2, 1016f, 600f))
        assertEquals(Layout.W2A, BenchmarkResultFit.choose(needs.asSequence(), 1400f, 449f).fit.layout)
        assertEquals(Layout.P1C, BenchmarkResultFit.choose(needs.asSequence(), 1445f, 468f).fit.layout)
        // Where nothing fits it is never the one that scrolls
        assertFalse(BenchmarkResultFit.choose(needs.asSequence(), 1150f, 300f).fit.layout.sideBySide)
    }

    private fun choose(width: Float, height: Float, taller: Float = 0f): Need {
        val slide = Slide()
        val (w, h) = area(width, height)
        val needs = Layout.entries.asSequence().mapNotNull { BenchmarkResultFit.build(it, slide.cells, w) }
            .map { slide.measured(it).let { n -> n.copy(height = n.height + taller) } }
        return BenchmarkResultFit.choose(needs, w, h)
    }

    @Test
    fun sixteenByNineShowsEverySizeWithTheHeadingOnOneLine() {
        // 1C: E1 is too tall
        val need = choose(1920f, 1080f)
        assertEquals(Layout.P1C, need.fit.layout)
        val (w, h) = area(1920f, 1080f)
        assertTrue(need.width <= w && need.height <= h)
        // 4:3 is tall enough for E1, which still comes first
        assertEquals(Layout.E1, choose(1860f, 1395f).fit.layout)
    }

    @Test
    fun everyShapeAtEveryInterfaceSizeGetsALayoutThatFitsItsAreaOrScrollsTheLast() {
        // Lead's call 2026-12-18 (L12): where no layout fits (the Retroid Mini and the Pocket Micro at 100 / 120 %), the chosen one scrolls
        // in the slide, never wider than it; only then
        for (panel in TestPanels.ALL + TestPanels.THREE_TWO) for (size in TestPanels.SIZES) {
            val plan = panel.plan(size)
            val need = choose(plan.stageWidth, plan.stageHeight)
            val (w, h) = area(plan.stageWidth, plan.stageHeight)
            val case = "$panel at $size (${plan.stageWidth} x ${plan.stageHeight}): ${need.fit.layout} ${need.width} x ${need.height} in $w x $h"
            assertTrue(case, need.width <= w)
            if (BenchmarkResultFit.scrolls(need, h)) {
                val slide = Slide()
                val fits = Layout.entries.mapNotNull { BenchmarkResultFit.build(it, slide.cells, w) }.map { slide.measured(it) }
                    .any { it.width <= w && it.height <= h }
                assertTrue("$case: scrolls although a layout fits", !fits)
            }
        }
        for (panel in TestPanels.NEVER_SCROLL) {
            val plan = panel.plan()
            val need = choose(plan.stageWidth, plan.stageHeight)
            assertTrue("$panel never scrolls", !BenchmarkResultFit.scrolls(need, area(plan.stageWidth, plan.stageHeight).second))
        }
        // The lowest stages do
        val micro = TestPanels.MICRO.plan()
        assertTrue(BenchmarkResultFit.scrolls(choose(micro.stageWidth, micro.stageHeight), area(micro.stageWidth, micro.stageHeight).second))
    }

    @Test
    fun thorsLowerScreenPagesTheSizes() {
        // The Odin's Thor preview, 1240 × 1080 at 420 dpi: a 1099 × 957 stage. Nothing with a table of every size fits its 955 px
        val thor = TestPanels.THOR.plan()
        assertEquals(Layout.P2A, choose(thor.stageWidth, thor.stageHeight).fit.layout)
    }

    @Test
    fun aSixteenByNineTooShortFor1CPagesTheSizes() {
        assertEquals(Layout.P2A, choose(1920f, 1080f, taller = 60f).fit.layout)
    }

    @Test
    fun whenNothingFitsTheFallbacksStayInOrder() {
        val fit = { layout: Layout -> Fit(layout, 0f, 0f, 0f) }
        // A3 when its height fits (into the side margins), else C2 when its body can give up the peek, else the least overflowing
        val a3 = Need(fit(Layout.A3), 1000f, 390f)
        val c2 = Need(fit(Layout.C2), 900f, 420f, give = 30f)
        val p2a = Need(fit(Layout.P2A), 920f, 405f)
        assertEquals(Layout.A3, BenchmarkResultFit.choose(sequenceOf(p2a, a3, c2), 900f, 400f).fit.layout)
        assertEquals(Layout.C2, BenchmarkResultFit.choose(sequenceOf(a3.copy(height = 410f), p2a, c2), 900f, 400f).fit.layout)
        assertEquals(Layout.P2A, BenchmarkResultFit.choose(sequenceOf(a3.copy(height = 460f), p2a, c2.copy(give = 0f)), 900f, 400f).fit.layout)
    }

    /** Wide cells (the Odin's measured with text at 120 %), which the column rules are checked with. */
    private val wideCells = Cells(sizeColumn = 170f, oneCell = 240f, bothCell = 302f, fixedColumn = 245f, sizeLine = 387f)

    @Test
    fun columnsShareTheAreaAndNeverGoUnderTheWidestCell() {
        val cells = wideCells
        assertNull(BenchmarkResultFit.build(Layout.E1, cells, 1716f))
        assertNull(BenchmarkResultFit.build(Layout.W, cells, 2256f))
        assertEquals(280f, BenchmarkResultFit.build(Layout.A2, cells, 1096f)!!.column, 0f)
        assertEquals(cells.oneCell + BenchmarkResultFit.COLUMN_AIR, BenchmarkResultFit.build(Layout.A3, cells, 700f)!!.column, 0f)
        // 1C keeps E1's table, its columns as wide as the SDR / HDR line where that is wider than E1's
        val c1 = BenchmarkResultFit.build(Layout.P1C, cells, 955f)!!
        assertEquals(cells.bothCell!! + BenchmarkResultFit.COLUMN_AIR, c1.column, 0f)
        assertEquals(BenchmarkResultFit.WIDE_COLUMN, BenchmarkResultFit.build(Layout.P1C, Slide().cells.copy(bothCell = 200f), 1776f)!!.column, 0f)
        // C2 has no size column and E1's two-line cells
        val c2 = BenchmarkResultFit.build(Layout.C2, cells, 955f)!!
        assertEquals(0f, c2.first, 0f)
        assertEquals(cells.bothCell!! + BenchmarkResultFit.COLUMN_AIR, c2.column, 0f)
        // Without HDR, C2's cells are one line
        assertEquals(299f, BenchmarkResultFit.build(Layout.C2, cells.copy(bothCell = null), 955f)!!.column, 0f)
    }

    @Test
    fun aPagersPageHoldsItsHeadingAndItsRangesWithoutOverlap() {
        val cells = wideCells
        // SDR | HDR side by side, each the widest one-line cell wide; the page starts after its gutter
        val both = BenchmarkResultFit.build(Layout.P2A, cells, 955f)!!
        assertEquals(2, both.columns)
        assertEquals(cells.oneCell + BenchmarkResultFit.COLUMN_AIR, both.column, 0f)
        assertEquals(cells.fixedColumn + BenchmarkResultFit.COLUMN_AIR, both.first, 0f)
        assertEquals(2f * both.padding + both.first + BenchmarkResultFit.PAGER_GUTTER + 2f * both.column, both.tableWidth, .01f)
        // A page heading wider than its columns widens them (the size and its tag never run into the next page)
        val longTag = BenchmarkResultFit.build(Layout.P2A2, cells.copy(sizeLine = 700f), 955f)!!
        assertEquals(700f + BenchmarkResultFit.COLUMN_AIR, 2f * longTag.column, .01f)
        // Without HDR one column per page
        val sdr = BenchmarkResultFit.build(Layout.P2A, cells.copy(bothCell = null, sizeLine = 100f), 955f)!!
        assertEquals(1, sdr.columns)
        assertEquals(cells.oneCell + BenchmarkResultFit.COLUMN_AIR, sdr.column, 0f)
    }

    @Test
    fun thePagerOpensOnTheOwnSizeAndStopsAtItsEnds() {
        assertEquals(1, BenchmarkResultFit.firstPage(1, 4))
        // No own size among them (or an index past the list): the first
        assertEquals(0, BenchmarkResultFit.firstPage(-1, 4))
        assertEquals(0, BenchmarkResultFit.firstPage(4, 4))
        assertEquals(2, BenchmarkResultFit.turn(1, 1, 4))
        assertEquals(0, BenchmarkResultFit.turn(1, -1, 4))
        // Past either end there is no page: the D-pad press passes on to the focus
        assertNull(BenchmarkResultFit.turn(0, -1, 4))
        assertNull(BenchmarkResultFit.turn(3, 1, 4))
        assertNull(BenchmarkResultFit.turn(0, 1, 1))
        assertNull(BenchmarkResultFit.turn(2, 0, 4))
    }

    @Test
    fun c2sBodyShowsWholeGroupsAndAPeekOfTheNext() {
        val groups = listOf(124.4f, 125.4f, 125.4f, 125.4f)
        // All of them when they fit
        assertEquals(groups.sum(), BenchmarkResultFit.body(groups, 600f), .01f)
        // Two whole groups and 60 % of the third at most
        assertEquals(249.8f + .6f * 125.4f, BenchmarkResultFit.body(groups, 340f), .01f)
        // A peek under 40 px gives way to one more whole group less and a larger peek of the next
        assertEquals(124.4f + .6f * 125.4f, BenchmarkResultFit.body(groups, 269.8f), .01f)
        // Never less than the first group
        assertEquals(124.4f, BenchmarkResultFit.body(groups, 90f), .01f)
    }

    @Test
    fun theFreeHeightIsSharedEquallyAboveTheFloors() {
        val floors = BenchmarkResultFit.FLOOR_HEAD + BenchmarkResultFit.FLOOR_FOOT
        val (above, below) = BenchmarkResultFit.gaps(740f, 800f)
        assertEquals(above, below, .001f)
        assertEquals(floors + 60f, above + below, .001f)
        val tight = BenchmarkResultFit.gaps(798f, 800f)
        assertEquals(BenchmarkResultFit.FLOOR_FOOT, tight.second, 0f)
        assertEquals(BenchmarkResultFit.FLOOR_HEAD + 2f, tight.first, .001f)
    }
}
