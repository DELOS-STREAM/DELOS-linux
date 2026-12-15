package com.limelight.shell.screens

import com.limelight.shell.screens.DeviceDetailsFit.Layout
import com.limelight.shell.screens.DeviceDetailsFit.Need
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

/**
 * The device page's layout on the stage shapes and interface sizes the app runs at (English, the AYN Odin 2 Portal Max's seven facts). The
 * page is modelled as it lays out: texts grow with the interface size [s] (the title's line is 1.24 × 56, the note's 1.2 × 24, the note
 * 868 px across on one line at 100 %, the title 475), the table's rows stay 74 px high, OK 76 × 150 (prototype
 * `build/layout-protos2/a/p2-device.html`, whose Chromium numbers these follow within a few px).
 */
class DeviceDetailsFitTest {
    private val reach = FocusSpacing.PILL.reach(PILL_HEIGHT)

    private class Shape(val width: Float, val height: Float)

    private val wide = Shape(1920f, 1080f)
    private val low = Shape(2233f, 1005f) // 20:9
    private val square = Shape(1116f, 1116f) // 1:1, compact
    private val thor = Shape(1099f, 957f) // the AYN Thor's lower screen, compact
    private val tall = Shape(1920f, 1200f) // 16:10
    private val tablet = Shape(1860f, 1395f) // 4:3

    private fun areaWidth(shape: Shape) = shape.width - 2f * Compact.SIDE

    private fun areaHeight(shape: Shape, s: Float) =
        contentArea(shape.height, s, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR, reach).height

    /** Each layout as measured on [shape] at [s], in the order the page tries them. */
    private fun needs(shape: Shape, s: Float): Sequence<Need> {
        val area = areaWidth(shape)
        val title = 56f * 1.24f * s
        val titleWidth = 475f * s
        val noteLine = 24f * 1.2f * s
        val noteWidth = 868f * s
        fun note(width: Float) = ceil(noteWidth / width) * noteLine
        val value = minOf(620f, shape.width - 2f * Compact.SIDE - 80f - 320f)
        val card = 80f + 320f + value
        val table = 2 * 8f + 7 * 74f + 6 * 1f
        val pager = 2 * 8f + DeviceDetailsFit.STRIP + 1f + 4 * 74f + 3 * 1f
        val ok = PILL_HEIGHT
        val okWidth = 150f
        val head = maxOf(DeviceDetailsFit.HEAD_MIN, titleWidth)
        return Layout.entries.asSequence().map { layout ->
            when (layout) {
                Layout.TODAY -> Need(layout, maxOf(card, noteWidth, titleWidth),
                    title + DeviceDetailsFit.TITLE_NOTE + noteLine + DeviceDetailsFit.HEAD + table + DeviceDetailsFit.FOOT + ok)
                Layout.SIDE -> Need(layout, head + DeviceDetailsFit.SIDE_GAP + card,
                    maxOf(table, title + DeviceDetailsFit.TITLE_NOTE + note(head) + DeviceDetailsFit.FOOT + ok))
                Layout.PAGES -> Need(layout, maxOf(card, minOf(noteWidth, area)),
                    title + DeviceDetailsFit.TITLE_NOTE + note(area) + DeviceDetailsFit.FLOOR_HEAD + pager + DeviceDetailsFit.FLOOR_FOOT + ok)
                Layout.PAGES_FOOT -> {
                    val foot = DeviceDetailsFit.footWidth(area, card, reach)
                    Need(layout, maxOf(card, foot),
                        title + DeviceDetailsFit.FLOOR_HEAD + pager + DeviceDetailsFit.FLOOR_FOOT + maxOf(ok, note(foot - okWidth - DeviceDetailsFit.FOOT_GAP)))
                }
            }
        }
    }

    private fun chosen(shape: Shape, s: Float): Need = DeviceDetailsFit.choose(needs(shape, s), areaWidth(shape), areaHeight(shape, s))

    @Test
    fun todaysPageStaysWhereItFits() {
        // 16:10 and 4:3 keep F2 at every size; 1:1 at 100 % too (its one-line note still inside the sides)
        for (s in listOf(1f, 1.2f, 1.3f)) {
            assertEquals("16:10 at $s", Layout.TODAY, chosen(tall, s).layout)
            assertEquals("4:3 at $s", Layout.TODAY, chosen(tablet, s).layout)
        }
        assertEquals(Layout.TODAY, chosen(square, 1f).layout)
    }

    @Test
    fun wideStagesPutTheHeadingBesideTheTable() {
        // 16:9 fails today at every size (16:9 at 120 % needed 810 of 735 px); the heading beside the unchanged table fits with room
        for (s in listOf(1f, 1.2f, 1.3f)) {
            assertTrue("16:9 at $s", needs(wide, s).first().height > areaHeight(wide, s))
            for (shape in listOf(wide, low)) {
                val need = chosen(shape, s)
                assertEquals("${shape.width} at $s", Layout.SIDE, need.layout)
                assertTrue("${shape.width} at $s spare", areaHeight(shape, s) - need.height > 100f)
            }
        }
    }

    @Test
    fun compactStagesPageTheTable() {
        // 1:1 at 120 / 130 % (its one-line note runs past the sides) and Thor at 100 %: pages under the note; Thor at 120 / 130 %: the
        // note beside OK
        assertEquals(Layout.PAGES, chosen(square, 1.2f).layout)
        assertEquals(Layout.PAGES, chosen(square, 1.3f).layout)
        assertEquals(Layout.PAGES, chosen(thor, 1f).layout)
        assertEquals(Layout.PAGES_FOOT, chosen(thor, 1.2f).layout)
        assertEquals(Layout.PAGES_FOOT, chosen(thor, 1.3f).layout)
        for ((shape, s) in listOf(square to 1.2f, square to 1.3f, thor to 1f, thor to 1.2f, thor to 1.3f)) {
            val need = chosen(shape, s)
            assertTrue("${shape.width} at $s fits", need.height <= areaHeight(shape, s) && need.width <= areaWidth(shape))
        }
    }

    @Test
    fun nothingFittingShowsTheLastLayout() {
        assertEquals(Layout.PAGES_FOOT, DeviceDetailsFit.choose(needs(thor, 1.3f), areaWidth(thor), 300f).layout)
    }

    @Test
    fun theRoomLeftGrowsTheGapsBackToTheDesign() {
        val floors = DeviceDetailsFit.FLOOR_HEAD to DeviceDetailsFit.FLOOR_FOOT
        assertEquals(floors, DeviceDetailsFit.gaps(600f, 600f))
        // Half the room to the heading's gap first, the rest to OK's, neither past F2's 30 / 36
        val (head, foot) = DeviceDetailsFit.gaps(600f, 604f)
        assertEquals(DeviceDetailsFit.FLOOR_HEAD + 2f, head, .001f)
        assertEquals(DeviceDetailsFit.FLOOR_FOOT + 2f, foot, .001f)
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
