package com.limelight.shell.xbox

import com.limelight.shell.ui.StageInsets
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StageShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cloud's page on every shape of the prototype: the covers fit, a part of them shows under the box, and the page rests at whole places. */
class XboxCloudLayoutTest {
    private fun stage(width: Float, height: Float, shape: StageShape, safe: StageInsets = StageInsets.None) =
        StageMetrics(dpPerPx = 1f, stageWidth = width, stageHeight = height, shape = shape, safe = safe)

    private val shapes = mapOf(
        "16:9" to stage(1920f, 1080f, StageShape.STANDARD),
        "square" to stage(1080f, 941f, StageShape.COMPACT),
        "4:3" to stage(1454f, 1091f, StageShape.COMPACT),
        "short" to stage(1080f, 720f, StageShape.COMPACT),
        "phone" to stage(1841f, 829f, StageShape.COMPACT),
        "tablet" to stage(2011f, 1257f, StageShape.TALL),
    )

    @Test fun everyShapeStartsWithItsOwnCoversARow() {
        assertEquals(mapOf("16:9" to 6, "square" to 4, "4:3" to 5, "short" to 4, "phone" to 6, "tablet" to 6), shapes.mapValues { XboxCloudLayout(it.value, true).columns })
    }

    @Test fun theChosenNumberKeepsWithinWhatTheStageCanShow() {
        for ((name, stage) in shapes) for (wish in 1..9) {
            val layout = XboxCloudLayout(stage, true, wish)
            assertTrue("$name: $wish gives ${layout.columns}", layout.columns in layout.choices && layout.columns in XboxCloudLayout.COLUMNS)
            assertEquals("$name fills its width", layout.width, layout.columns * layout.coverWidth + (layout.columns - 1) * layout.gapX, .01f)
            assertTrue("$name: two focused neighbours do not touch", layout.gapX >= 2 * XboxCloudLayout.reach(layout.coverWidth))
            assertTrue("$name: a whole cover fits under the tabs", layout.pinnedY + layout.coverHeight <= layout.bottom)
        }
    }

    @Test fun aPartOfTheFirstCoversShowsUnderTheBox() {
        for ((name, stage) in shapes) {
            val layout = XboxCloudLayout(stage, true)
            assertTrue("$name shows ${layout.bottom - layout.gridY}", layout.bottom - layout.gridY >= 59f || name == "short")
            assertTrue("$name: the tabs end above the hints", layout.tabsY + XboxCloudLayout.TABS_HEIGHT <= layout.bottom)
        }
    }

    @Test fun withoutGamesPlayedLastTheTabsFollowTheStrip() {
        val layout = XboxCloudLayout(shapes.getValue("16:9"), false)
        assertEquals(layout.top + layout.stripHeight + layout.gap, layout.tabsY, .01f)
    }

    @Test fun thePageRestsWithTheFocusedRowClearOfTheFades() {
        for ((name, stage) in shapes) for (columns in 3..6) {
            val layout = XboxCloudLayout(stage, true, columns)
            val count = 97
            var y = 0f
            val rows = layout.rows(count)
            for (row in (0 until rows) + (rows - 1 downTo 0)) {
                y = layout.rest(row, y, count)
                val at = layout.gridY + row * layout.pitch - y
                assertTrue("$name $columns, row $row folded: $y", y == 0f || y >= layout.fold)
                assertTrue("$name $columns, row $row starts at $at", at >= layout.pinnedY - 1f)
                assertTrue("$name $columns, row $row ends at ${at + layout.coverHeight}", at + layout.coverHeight <= layout.bottom + 1f)
            }
        }
    }

    @Test fun aRowThatIsAlreadyClearDoesNotMoveThePage() {
        val layout = XboxCloudLayout(stage(1920f, 2400f, StageShape.TALL), true, 6)
        val y = layout.rest(4, 0f, 200)
        assertEquals("one row back stays", y, layout.rest(3, y, 200), 0f)
    }

    @Test fun aCutoutNarrowsThePage() {
        val plain = XboxCloudLayout(shapes.getValue("phone"), true)
        val cut = XboxCloudLayout(stage(1841f, 829f, StageShape.COMPACT, StageInsets(left = 90f)), true)
        assertEquals(plain.left + 90f, cut.left, .01f)
        assertEquals(plain.width - 90f, cut.width, .01f)
    }

    @Test fun aPhoneAndASquareKeepTheirOwnNumberOfCovers() {
        val kinds = shapes.mapValues { XboxCloudLayout.kind(it.value) }
        assertEquals(mapOf("16:9" to "wide", "square" to "narrow", "4:3" to "compact", "short" to "narrow", "phone" to "flat", "tablet" to "wide"), kinds)
    }

    @Test fun theInfoPagesNameHasRoomBesideTheCover() {
        for ((name, stage) in shapes) {
            val fit = cloudInfoFit(stage, XboxCloudLayout(stage, false))
            val gap = stage.stageWidth - 2 * fit.side - fit.cover - fit.column
            assertTrue("$name: $gap between cover and text", gap in 30f..90f)
            assertTrue("$name: ${fit.column} for the text", fit.column >= 560f)
        }
    }
}
