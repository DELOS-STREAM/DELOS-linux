package com.limelight.shell.screens

import com.limelight.shell.screens.DeviceDetailsFit.Layout
import com.limelight.shell.screens.DeviceDetailsFit.Need
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.contentArea
import com.limelight.shell.ui.headingSize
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

    private class Shape(val width: Float, val height: Float, val compact: Boolean = false)

    private val wide = Shape(1920f, 1080f)
    private val low = Shape(2233f, 1005f) // 20:9
    private val square = Shape(1116f, 1116f, compact = true) // 1:1
    private val thor = Shape(1099f, 957f, compact = true) // the AYN Thor's lower screen
    private val tall = Shape(1920f, 1200f) // 16:10
    private val tablet = Shape(1860f, 1395f) // 4:3

    private fun areaWidth(shape: Shape) = shape.width - 2f * Compact.SIDE

    private fun areaHeight(shape: Shape, s: Float) =
        contentArea(shape.height, s, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR, reach).height

    /** The title (56 px, letter spacing −0.01 em) and the note (24 px) on one line at 100 %, per language (Chromium, the app's fonts). */
    private class Words(val title: Float, val note: Float)

    private val words = mapOf("en" to Words(475f, 868f), "cs" to Words(760f, 855f), "de" to Words(470f, 1053f))

    /** Each layout as measured on [shape] at [s] in [lang], in the order the page tries them. */
    private fun needs(shape: Shape, s: Float, lang: String = "en"): Sequence<Need> {
        val area = areaWidth(shape)
        val w = words.getValue(lang)
        val titleLine = 56f * 1.24f * s
        val titleWidth = w.title * s
        // The paged layouts keep the title inside the area: a wider one wraps
        val title = kotlin.math.ceil(titleWidth / area) * titleLine
        val small = headingSize(small = true, compact = shape.compact)
        val smallTitle = kotlin.math.ceil(titleWidth * small / 56f / area) * small * 1.24f * s
        val noteLine = 24f * 1.2f * s
        val noteWidth = w.note * s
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
            }
        }
    }

    private fun chosen(shape: Shape, s: Float, lang: String = "en"): Need = DeviceDetailsFit.choose(needs(shape, s, lang), areaWidth(shape), areaHeight(shape, s))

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
        // 1:1 at 120 / 130 % (its one-line note runs past the sides) and Thor at 100 %: pages under the note; Thor at 120 %: the note
        // beside OK; at 130 % with the small title (owner, 2026-12-15: OK's focus air left 0.7 px too few for the big one)
        assertEquals(Layout.PAGES, chosen(square, 1.2f).layout)
        assertEquals(Layout.PAGES, chosen(square, 1.3f).layout)
        assertEquals(Layout.PAGES, chosen(thor, 1f).layout)
        assertEquals(Layout.PAGES_FOOT, chosen(thor, 1.2f).layout)
        assertEquals(Layout.PAGES_SMALL, chosen(thor, 1.3f).layout)
        for ((shape, s) in listOf(square to 1.2f, square to 1.3f, thor to 1f, thor to 1.2f, thor to 1.3f)) {
            val need = chosen(shape, s)
            assertTrue("${shape.width} at $s fits", need.height <= areaHeight(shape, s) && need.width <= areaWidth(shape))
        }
    }

    @Test
    fun okKeepsTheFocusAirOnEveryShapeSizeAndLanguage() {
        // Owner, 2026-12-15 (prototype `build/focus-air-protos/details`, B): the table → OK floor is OK's reach and the focus air (35.68,
        // not 2 × reach + 8 = 31.36); Thor's lower screen at 130 % then takes the small title, and so does a title too wide for the area
        // (Czech: "Podrobnosti o zařízení" is 988 px at 130 %, wider than Thor's 955 px area)
        assertEquals(FocusSpacing.AIR, FocusSpacing.PILL.air(PILL_HEIGHT, DeviceDetailsFit.FLOOR_FOOT), .001f)
        val shapes = listOf(Shape(1098.6f, 956.8f, compact = true), Shape(1050.7f, 1050.7f, compact = true), wide, Shape(1452f, 1089f, compact = true))
        for (lang in words.keys) for (shape in shapes) for (s in listOf(1f, 1.2f, 1.3f)) {
            val case = "$lang ${shape.width} at $s"
            val need = chosen(shape, s, lang)
            assertTrue("$case ${need.layout} fits", need.height <= areaHeight(shape, s) + .01f && need.width <= areaWidth(shape) + .01f)
            if (shape.width == 1098.6f && s == 1.3f) assertEquals(case, Layout.PAGES_SMALL, need.layout)
            else assertTrue("$case ${need.layout}", need.layout != Layout.PAGES_SMALL)
        }
        // With the air the big title's pages are 0.7 px too tall for Thor at 130 %
        assertTrue(needs(Shape(1098.6f, 956.8f, compact = true), 1.3f).first { it.layout == Layout.PAGES_FOOT }.height > areaHeight(Shape(1098.6f, 956.8f), 1.3f))
    }

    @Test
    fun nothingFittingShowsTheLastLayout() {
        assertEquals(Layout.PAGES_SMALL, DeviceDetailsFit.choose(needs(thor, 1.3f), areaWidth(thor), 300f).layout)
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
