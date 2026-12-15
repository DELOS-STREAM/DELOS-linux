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
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The layout of the benchmark result for the stage shapes and interface sizes the app runs at (4 sizes, SDR and HDR, English). The slide
 * is modelled as it lays out: texts grow with the interface size [s], boxes, paddings, the 66 px tab row, the 76 px pill and the table's
 * 104 px rows stay in stage px. The text sizes are the AYN Odin's at 120 % (the owner's size, 2026-12-14): the heading 216 px, the
 * one-line cell "On the edge 16.3 ms" 240, its SDR / HDR line 302, the size column 170; the pager's numbers are the prototype's
 * (`build/bench-fit2-proto`, Chromium at 120 % gives the same heading and cell). The areas are the 64 / 56 content area less the 78 px of
 * page dots.
 */
class BenchmarkResultFitTest {
    /** The slide at interface size [s]. */
    private class Slide(val s: Float) {
        private val k = s / 1.2f
        val cells = Cells(sizeColumn = 170f * k, oneCell = 240f * k, bothCell = 302f * k, fixedColumn = maxOf(202f, 245f * k), sizeLine = 387f * k)
        private val title = 83.3f * k
        private val small = title * 44f / 56f
        private val note = 34.6f * k
        private val heat = 31.7f * k
        private val tabs = 66f
        private val pill = PILL_HEIGHT
        private val tabsWidth = 755f * k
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
        private val pagerCard = 2 * 12f + 56f + (19.2f * s + 6f + 8f) + 3 * (1f + 2 * 10f + 28f * s)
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
                Layout.C2 -> {
                    val body = BenchmarkResultFit.minBody(groups)
                    Need(fit, maxOf(tabsWidth, t), head + 16f + 58f + 1f + body + 16f + BenchmarkResultFit.HEAT_GAP + heat + pill + floors,
                        give = body - groups[0])
                }
            }
        }
    }

    /** The slide's area on a stage [width] × [height] at interface size [s]: the content area less the page dots. */
    private fun area(width: Float, height: Float, s: Float): Pair<Float, Float> {
        val area = contentArea(height, s, 0f, 0f, ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR, FocusSpacing.PILL.reach(PILL_HEIGHT))
        return (width - 2f * Compact.SIDE) to (area.height - BenchmarkResultFit.SLIDE_TOP)
    }

    private fun choose(width: Float, height: Float, s: Float, taller: Float = 0f): Need {
        val slide = Slide(s)
        val (w, h) = area(width, height, s)
        val needs = Layout.entries.asSequence().mapNotNull { BenchmarkResultFit.build(it, slide.cells, w) }
            .map { slide.measured(it).let { n -> n.copy(height = n.height + taller) } }
        return BenchmarkResultFit.choose(needs, w, h)
    }

    @Test
    fun sixteenByNineShowsEverySizeWithTheHeadingOnOneLine() {
        // 1C at 100 and 120 %: E1 is too tall (and at 120 % its 320 px columns are narrower than the SDR / HDR line)
        for (s in listOf(1f, 1.2f)) {
            val need = choose(1920f, 1080f, s)
            assertEquals(Layout.P1C, need.fit.layout)
            val (w, h) = area(1920f, 1080f, s)
            assertTrue(need.width <= w && need.height <= h)
        }
        assertEquals(Layout.P1C, choose(1920f, 1200f, 1.2f).fit.layout)
        assertEquals(Layout.P1C, choose(1860f, 1395f, 1.2f).fit.layout)
        // 4:3 at 100 % is tall enough for E1, which still comes first
        assertEquals(Layout.E1, choose(1860f, 1395f, 1f).fit.layout)
    }

    @Test
    fun thorsLowerScreenPagesTheSizesAndDropsTheNoteAt130() {
        // The Odin's Thor preview, 1240 × 1080 at 420 dpi: a 1099 × 957 stage. Nothing with a table of every size fits its 955 px
        assertEquals(Layout.P2A, choose(1099f, 957f, 1f).fit.layout)
        assertEquals(Layout.P2A, choose(1099f, 957f, 1.2f).fit.layout)
        val large = choose(1099f, 957f, 1.3f)
        assertEquals(Layout.P2A2, large.fit.layout)
        val (w, h) = area(1099f, 957f, 1.3f)
        assertTrue(large.width <= w && large.height <= h)
    }

    @Test
    fun theSquareAndTwentyByNinePageTheSizesInsteadOfReachingPastTheArea() {
        // 1116 × 1116 at 120 %: A3 needed the side margins; 2A fits whole
        val square = choose(1116f, 1116f, 1.2f)
        assertEquals(Layout.P2A, square.fit.layout)
        assertTrue(square.width <= 972f)
        // The Odin's 20:9 preview (2233 × 1005): too short for 1C and the A layouts, it pages rather than scrolls
        assertEquals(Layout.P2A, choose(2233f, 1005f, 1.2f).fit.layout)
    }

    @Test
    fun aSixteenByNineTooShortFor1CPagesTheSizes() {
        assertEquals(Layout.P2A, choose(1920f, 1080f, 1.2f, taller = 30f).fit.layout)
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

    @Test
    fun columnsShareTheAreaAndNeverGoUnderTheWidestCell() {
        val cells = Slide(1.2f).cells
        assertNull(BenchmarkResultFit.build(Layout.E1, cells, 1716f))
        assertNull(BenchmarkResultFit.build(Layout.W, cells, 2256f))
        assertEquals(280f, BenchmarkResultFit.build(Layout.A2, cells, 1096f)!!.column, 0f)
        assertEquals(cells.oneCell + BenchmarkResultFit.COLUMN_AIR, BenchmarkResultFit.build(Layout.A3, cells, 700f)!!.column, 0f)
        // 1C keeps E1's table, its columns as wide as the SDR / HDR line where that is wider than E1's
        val c1 = BenchmarkResultFit.build(Layout.P1C, cells, 955f)!!
        assertEquals(cells.bothCell!! + BenchmarkResultFit.COLUMN_AIR, c1.column, 0f)
        assertEquals(BenchmarkResultFit.WIDE_COLUMN, BenchmarkResultFit.build(Layout.P1C, Slide(1f).cells.copy(bothCell = 200f), 1776f)!!.column, 0f)
        // C2 has no size column and E1's two-line cells
        val c2 = BenchmarkResultFit.build(Layout.C2, cells, 955f)!!
        assertEquals(0f, c2.first, 0f)
        assertEquals(cells.bothCell!! + BenchmarkResultFit.COLUMN_AIR, c2.column, 0f)
        // Without HDR, C2's cells are one line
        assertEquals(299f, BenchmarkResultFit.build(Layout.C2, cells.copy(bothCell = null), 955f)!!.column, 0f)
    }

    @Test
    fun aPagersPageHoldsItsHeadingAndItsRangesWithoutOverlap() {
        val cells = Slide(1.2f).cells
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
