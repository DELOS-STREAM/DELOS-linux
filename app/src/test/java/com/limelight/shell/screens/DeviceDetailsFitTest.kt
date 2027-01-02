package com.limelight.shell.screens

import com.limelight.shell.screens.DeviceDetailsFit.Layout
import com.limelight.shell.screens.DeviceDetailsFit.Need
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanel
import com.limelight.shell.ui.TestPanels
import com.limelight.shell.ui.contentArea
import com.limelight.shell.ui.headingSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

/**
 * The device page's layout on the stage shapes and interface sizes the app runs at (English, the AYN Odin 2 Portal Max's seven facts). The
 * page is modelled as it lays out in stage px (the title's line is 1.24 × 56, the note's 1.2 × 24, the note 868 px across on one line, the
 * title 475), the table's rows 74 px high, OK 76 × 150 (prototype `build/layout-protos2/a/p2-device.html`, whose Chromium numbers these
 * follow within a few px). The interface size changes the stage.
 */
class DeviceDetailsFitTest {
    private val reach = FocusSpacing.PILL.reach(PILL_HEIGHT)

    private class Shape(val name: String, val width: Float, val height: Float, val compact: Boolean = false)

    private fun shape(panel: TestPanel, size: Float = 1f): Shape {
        val plan = panel.plan(size)
        return Shape("$panel", plan.stageWidth, plan.stageHeight, plan.shape == StageShape.COMPACT)
    }

    private val wide = shape(TestPanels.ODIN)
    private val low = shape(TestPanel("20:9 low", 2400f, 1080f, 400f)) // 2233 x 1005
    private val square = shape(TestPanels.SQUARE)
    private val thor = shape(TestPanels.THOR) // the AYN Thor's lower screen
    private val tall = shape(TestPanels.SIXTEEN_TEN)
    private val tablet = shape(TestPanel("4:3 large", 1600f, 1200f, 320f)) // 1860 x 1395

    private val LOW_TABLE = 2 * 8f + 7 * DeviceDetailsFit.LOW_ROW + 6f

    private fun lowCard(value: Float) = 2f * DeviceDetailsFit.LOW_PAD + DeviceDetailsFit.LOW_LABEL + value

    @Test fun aPhonePutsTheWholeTableBesideItsHeading() {
        // Areas under the benchmark's page dots as phones have them: wide and low. They scrolled, with the title cut off (an iPhone, 2027-01-02)
        for ((width, height) in listOf(1445f to 468f, 1400f to 449f, 1290f to 430f)) {
            val value = DeviceDetailsFit.lowValue(width, DeviceDetailsFit.HEAD_MIN, 620f)
            val low = Need(Layout.SIDE_LOW, DeviceDetailsFit.HEAD_MIN + DeviceDetailsFit.SIDE_GAP + lowCard(value), LOW_TABLE)
            assertTrue("$width", value >= DeviceDetailsFit.LOW_VALUE_MIN && low.width <= width)
            assertEquals("$width x $height", Layout.SIDE_LOW,
                DeviceDetailsFit.choose(sequenceOf(Need(Layout.PAGES_SMALL, 1020f, 557f), low), width, height).layout)
        }
    }

    private fun areaWidth(shape: Shape) = shape.width - 2f * Compact.SIDE

    private fun areaHeight(shape: Shape) =
        contentArea(shape.height, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR, reach).height

    /** The title (56 px, letter spacing −0.01 em) and the note (24 px) on one line, per language (Chromium, the app's fonts). */
    private class Words(val title: Float, val note: Float)

    private val words = mapOf("en" to Words(475f, 868f), "cs" to Words(760f, 855f), "de" to Words(470f, 1053f))

    /** Each layout as measured on [shape] in [lang], in the order the page tries them. */
    private fun needs(shape: Shape, lang: String = "en"): Sequence<Need> {
        val area = areaWidth(shape)
        val w = words.getValue(lang)
        val titleLine = 56f * 1.24f
        val titleWidth = w.title
        // The paged layouts keep the title inside the area: a wider one wraps
        val title = kotlin.math.ceil(titleWidth / area) * titleLine
        val small = headingSize(small = true, compact = shape.compact)
        val smallTitle = kotlin.math.ceil(titleWidth * small / 56f / area) * small * 1.24f
        val noteLine = 24f * 1.2f
        val noteWidth = w.note
        fun note(width: Float) = ceil(noteWidth / width) * noteLine
        val value = minOf(620f, shape.width - 2f * Compact.SIDE - 80f - 320f)
        val card = 80f + 320f + value
        val table = 2 * 8f + 7 * 74f + 6 * 1f
        val pager = 2 * 8f + DeviceDetailsFit.STRIP + 1f + 4 * 74f + 3 * 1f
        val ok = PILL_HEIGHT
        val okWidth = 150f
        val head = maxOf(DeviceDetailsFit.HEAD_MIN, titleWidth)
        val foot = DeviceDetailsFit.footWidth(area, card, reach)
        val footLine = maxOf(ok, note(foot - okWidth - DeviceDetailsFit.FOOT_GAP))
        return Layout.entries.asSequence().map { layout ->
            when (layout) {
                Layout.TODAY -> Need(layout, maxOf(card, noteWidth, titleWidth),
                    titleLine + DeviceDetailsFit.TITLE_NOTE + noteLine + DeviceDetailsFit.HEAD + table + DeviceDetailsFit.FOOT + ok)
                Layout.SIDE -> Need(layout, head + DeviceDetailsFit.SIDE_GAP + card,
                    maxOf(table, titleLine + DeviceDetailsFit.TITLE_NOTE + note(head) + DeviceDetailsFit.FOOT + ok))
                Layout.PAGES -> Need(layout, maxOf(card, minOf(noteWidth, area)),
                    title + DeviceDetailsFit.TITLE_NOTE + note(area) + DeviceDetailsFit.FLOOR_HEAD + pager + DeviceDetailsFit.FLOOR_FOOT + ok)
                Layout.PAGES_FOOT -> Need(layout, maxOf(card, foot), title + DeviceDetailsFit.FLOOR_HEAD + pager + DeviceDetailsFit.FLOOR_FOOT + footLine)
                Layout.PAGES_SMALL -> Need(layout, maxOf(card, foot), smallTitle + DeviceDetailsFit.FLOOR_HEAD + pager + DeviceDetailsFit.FLOOR_FOOT + footLine)
                Layout.SIDE_LOW -> Need(layout, head + DeviceDetailsFit.SIDE_GAP + lowCard(DeviceDetailsFit.lowValue(area, head, value)),
                    maxOf(LOW_TABLE, titleLine + DeviceDetailsFit.TITLE_NOTE + note(head) + DeviceDetailsFit.FOOT + ok))
            }
        }
    }

    private fun chosen(shape: Shape, lang: String = "en"): Need = DeviceDetailsFit.choose(needs(shape, lang), areaWidth(shape), areaHeight(shape))

    @Test
    fun todaysPageStaysWhereItFits() {
        // 16:10 and 4:3 keep F2; 1:1 too (its one-line note still inside the sides)
        assertEquals("16:10", Layout.TODAY, chosen(tall).layout)
        assertEquals("4:3", Layout.TODAY, chosen(tablet).layout)
        // 1:1 pages under the note: the zoomed bars took its room for F2
        assertEquals(Layout.PAGES, chosen(square).layout)
    }

    @Test
    fun wideStagesPutTheHeadingBesideTheTable() {
        // 16:9 fails today; the heading beside the unchanged table fits with room
        assertTrue("16:9", needs(wide).first().height > areaHeight(wide))
        for (shape in listOf(wide, low)) {
            val need = chosen(shape)
            assertEquals(shape.name, Layout.SIDE, need.layout)
            assertTrue("${shape.name} spare", areaHeight(shape) - need.height > 100f)
        }
    }

    @Test
    fun compactStagesPageTheTable() {
        // Thor: pages under the note
        val need = chosen(thor)
        assertEquals(Layout.PAGES, need.layout)
        assertTrue("Thor fits", need.height <= areaHeight(thor) && need.width <= areaWidth(thor))
    }

    @Test
    fun okKeepsTheFocusAirOnEveryShapeSizeAndLanguage() {
        // Owner, 2026-12-15 (prototype `build/focus-air-protos/details`, B): the table → OK floor is OK's reach and the focus air (35.68,
        // not 2 × reach + 8 = 31.36); a stage too low for the big title's pages takes the small title, and so does a title too wide for
        // the area
        assertEquals(FocusSpacing.AIR, FocusSpacing.PILL.air(PILL_HEIGHT, DeviceDetailsFit.FLOOR_FOOT), .001f)
        // Lead's call 2026-12-18 (L12): where no layout fits (the Retroid Mini and the Pocket Micro at 100 / 120 %), the last one scrolls;
        // only then
        for (lang in words.keys) for (panel in TestPanels.ALL + TestPanels.THREE_TWO) for (size in TestPanels.SIZES) {
            val shape = shape(panel, size)
            val case = "$lang $panel at $size (${shape.width} x ${shape.height})"
            val need = chosen(shape, lang)
            assertTrue("$case ${need.layout} fits across: ${need.width} in ${areaWidth(shape)}", need.width <= areaWidth(shape) + .01f)
            if (DeviceDetailsFit.scrolls(need, areaHeight(shape))) {
                assertEquals(case, Layout.PAGES_SMALL, need.layout)
                assertTrue("$case scrolls although a layout fits",
                    needs(shape, lang).none { it.width <= areaWidth(shape) + .01f && it.height <= areaHeight(shape) + .01f })
            } else if (size == 1f) assertTrue("$case ${need.layout}", need.layout != Layout.PAGES_SMALL)
        }
        for (lang in words.keys) for (panel in TestPanels.NEVER_SCROLL) {
            val shape = shape(panel)
            assertTrue("$lang $panel never scrolls", !DeviceDetailsFit.scrolls(chosen(shape, lang), areaHeight(shape)))
        }
        assertTrue(DeviceDetailsFit.scrolls(chosen(shape(TestPanels.MICRO)), areaHeight(shape(TestPanels.MICRO))))
    }

    @Test
    fun nothingFittingShowsTheLastLayout() {
        assertEquals(Layout.PAGES_SMALL, DeviceDetailsFit.choose(needs(thor), areaWidth(thor), 300f).layout)
    }

    @Test
    fun theRoomLeftGrowsTheGapsBackToTheDesign() {
        val floors = DeviceDetailsFit.FLOOR_HEAD to DeviceDetailsFit.FLOOR_FOOT
        assertEquals(floors, DeviceDetailsFit.gaps(600f, 600f))
        // Half the room to the heading's gap first, the rest to OK's, neither past F2's 30 / 36 (OK's floor, its focus air, is all but 36)
        val (head, foot) = DeviceDetailsFit.gaps(600f, 604f)
        assertEquals(DeviceDetailsFit.FLOOR_HEAD + 2f, head, .001f)
        assertEquals(DeviceDetailsFit.FOOT, foot, .001f)
        assertEquals(DeviceDetailsFit.HEAD to DeviceDetailsFit.FOOT, DeviceDetailsFit.gaps(600f, 700f))
    }

    @Test
    fun theTableSplitsIntoFourAndThreeRows() {
        assertEquals(2, DeviceDetailsFit.pageCount(7))
        assertEquals(1, DeviceDetailsFit.pageCount(4))
        // The note beside OK stays inside the area with OK's reach at both ends
        assertEquals(1099f - 2f * Compact.SIDE - 2f * reach, DeviceDetailsFit.footWidth(1099f - 2f * Compact.SIDE, 955f, reach), .001f)
        assertEquals(DeviceDetailsFit.FOOT_MIN, DeviceDetailsFit.footWidth(1776f, 600f, reach), .001f)
    }
}
