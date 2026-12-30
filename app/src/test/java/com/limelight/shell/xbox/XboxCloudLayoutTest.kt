package com.limelight.shell.xbox

import com.limelight.shell.ui.FIELD_HEIGHT
import com.limelight.shell.ui.FIELD_LOOK
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.ScreenInsets
import com.limelight.shell.ui.StageInsets
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StagePlanner
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.contentArea
import java.awt.Font
import java.awt.font.FontRenderContext
import java.io.File
import kotlin.math.max
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
            assertTrue("$name: two focused neighbours do not touch", layout.gapX >= XboxCloudLayout.COVER.minGap(layout.coverWidth) - .5f)
            assertTrue("$name: a whole cover fits under the tabs", layout.pinnedY + layout.coverHeight <= layout.bottom)
        }
    }

    @Test fun aPartOfTheFirstCoversShowsUnderTheBox() {
        for ((name, stage) in shapes) {
            val layout = XboxCloudLayout(stage, true)
            val seen = layout.bottom - layout.gridY + layout.opening
            assertTrue("$name shows $seen", seen >= 59f)
            assertTrue("$name: the tabs end above the hints", layout.tabsY + XboxCloudLayout.TABS_HEIGHT <= layout.bottom)
        }
    }

    @Test fun theMessageOfAnEmptyListHasRoomOnEveryShape() {
        for ((name, base) in shapes) for (scale in listOf(1f, 1.2f, 1.3f)) {
            val stage = base.copy(stageWidth = max(base.stageWidth / scale, 1080f), stageHeight = max(base.stageHeight / scale, 720f))
            for (recent in listOf(true, false)) XboxCloudLayout.of(stage, recent, empty = true, columns = null).run {
                // A line of the title (46), the note (31), the button (76) and the gaps between them (32); its focus reaches into the air to the hints
                assertTrue("$name at $scale: ${bottom - gridY}", bottom - gridY >= 185f)
            }
            assertTrue("with games the row stays", XboxCloudLayout.of(stage, true, empty = false, columns = null).hasRecent)
        }
    }

    @Test fun thePlayersLinesAreWholeWhereTheSmallestTextIsLarge() {
        for ((name, base) in shapes) for (least in listOf(0f, 24f, 30f, 36f)) {
            val stage = base.copy(minTextDp = least)
            val layout = XboxCloudLayout(stage, true)
            val lines = (stage.textPx(layout.stripTitle) + stage.textPx(layout.stripNote)) * 1.2f + XboxCloudLayout.STRIP_GAP
            assertTrue("$name, $least: $lines in ${layout.stripHeight}", layout.stripHeight >= lines)
        }
    }

    @Test fun withoutGamesPlayedLastTheTabsFollowThePlayer() {
        val layout = XboxCloudLayout(shapes.getValue("16:9"), false)
        assertEquals(layout.top + layout.stripHeight + layout.blockGap - XboxCloudLayout.TAB_INSET, layout.tabsY, .01f)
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
                val ring = XboxCloudLayout.COVER.reach(layout.coverHeight)
                val tabs = max(layout.top, layout.tabsY - y) + XboxCloudLayout.TABS_HEIGHT
                assertTrue("$name $columns, row $row: its focus at ${at - ring} under tabs that end at $tabs", at - ring >= tabs + FocusSpacing.AIR - .5f)
                val from = layout.pinnedY - ring
                if (y > layout.fold && y < layout.end(count)) assertTrue("$name $columns, row $row: no fade dims its focus", at - ring >= from + layout.fadeTop - 1.5f && at + layout.coverHeight + ring <= layout.bottom - layout.fadeEnd + 1.5f)
                assertTrue("$name $columns, row $row: its focus ends at ${at + layout.coverHeight + ring}", at + layout.coverHeight + ring <= layout.bottom + .5f)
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

    @Test fun theTabsGiveWayStepByStepAndNeverOverlapTheTools() {
        fun fit(room: Float, badges: Float? = 100f, every: Boolean = true) = CloudTabsFit.of(room, listOf(150f, 100f, 200f), listOf(50f, 20f, 20f), chosen = 0, badges, every, words = 300f, tools = 150f)
        // Tabs 450, counts 90 (the chosen one 50), least gap 16, tools 150
        assertEquals(CloudTabsFit(badges = true, counts = true, words = true), fit(1106f))
        assertEquals(CloudTabsFit(badges = false, counts = true, words = true), fit(1105f))
        assertEquals(CloudTabsFit(badges = false, counts = false, words = true), fit(1005f))
        assertEquals(CloudTabsFit(badges = false, counts = false, words = false), fit(965f))
        assertEquals("a compact stage counts only the chosen one", CloudTabsFit(badges = false, counts = false, words = true), fit(2000f, badges = null, every = false))
    }

    /** L1, L2, L11 and L13 with the focus' extent, on every shape and at every interface size (a larger one is a smaller stage, never under 1080 × 720). */
    @Test fun everyGapKeepsItsRulesMinimum() {
        for ((name, base) in shapes) for (scale in listOf(1f, 1.2f, 1.3f)) for (recent in listOf(true, false)) {
            val stage = base.copy(stageWidth = max(base.stageWidth / scale, 1080f), stageHeight = max(base.stageHeight / scale, 720f))
            val at = "$name at $scale"
            val area = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
            val layout = XboxCloudLayout(stage, recent)
            assertEquals("$at: the covers are gone 56 above the hints", stage.stageHeight - ScreenInsets.footerContent(ScreenFooter.HINT_BAR, 0f) - 56f, layout.bottom, .01f)
            assertTrue("$at: some covers show at the start", layout.bottom - layout.gridY + layout.opening >= 59f)
            assertEquals("$at: 64 under the status bar", area.top, layout.top, 0f)
            val cover = XboxCloudLayout.COVER.reach(layout.coverHeight)
            assertTrue("$at: tabs to the focused row", layout.gridY - cover >= layout.tabsY + XboxCloudLayout.TABS_HEIGHT + FocusSpacing.AIR - .01f)
            val tool = XboxCloudLayout.TOOL.reach(XboxCloudLayout.TABS_HEIGHT)
            // Between the blocks' visible edges, with the focus of a card or a tool in between
            val block = if (stage.shape == StageShape.COMPACT || layout.flat) 44f else 52f
            val pill = layout.tabsY + XboxCloudLayout.TAB_INSET - layout.top
            assertEquals("$at: the player to what follows", block, (if (recent) layout.rowY + layout.titleInset else pill) - layout.stripHeight, .01f)
            if (recent) assertEquals("$at: the cards to the tabs", block, pill - layout.rowY - layout.rowHeight, .01f)
            if (recent) assertTrue("$at: a focused tool to the cards and a focused card to the tabs", block - maxOf(tool, XboxCloudLayout.CARD.reach(layout.cardHeight)) >= FocusSpacing.AIR)
            assertTrue("$at: a focused tool to the covers", layout.gridY - layout.tabsY - XboxCloudLayout.TABS_HEIGHT - tool >= FocusSpacing.AIR - .01f)
            if (recent) {
                val high = XboxCloudLayout.CARD.reach(layout.cardHeight)
                assertTrue("$at: the title to the focused card", layout.cardY - high >= layout.titleHeight + FocusSpacing.AIR - .01f)
                assertTrue("$at: a focused card to its neighbour", layout.cardGap >= XboxCloudLayout.CARD.minGap(layout.cardWidth) - .5f)
            }
            val found = XboxCloudLayout(stage, false, searching = true)
            val field = FIELD_LOOK.reach(FIELD_HEIGHT)
            assertTrue("$at: the field's focus under the status bar", found.fieldY - field >= area.top - .01f)
            assertTrue("$at: the field to the results", found.gridY - maxOf(field, XboxCloudLayout.COVER.reach(found.coverHeight)) >= found.fieldY + FIELD_HEIGHT + FocusSpacing.AIR - .01f)
        }
    }

    /**
     * With few playable games the head folds only as far as they need (final review, V6): every cover whole with its focus, the player either
     * there or gone, at least half of the cards played last in sight, or else the tabs at the top as over a long list.
     */
    @Test fun aShortListFoldsTheHeadOnlyAsFarAsItNeeds() {
        for ((name, base) in shapes) for (scale in listOf(1f, 1.2f, 1.3f)) for (recent in listOf(true, false)) for (count in 1..12) {
            val stage = base.copy(stageWidth = max(base.stageWidth / scale, 1080f), stageHeight = max(base.stageHeight / scale, 720f))
            val layout = XboxCloudLayout(stage, recent)
            val at = "$name at $scale, $count games, recent $recent"
            val ring = XboxCloudLayout.COVER.reach(layout.coverHeight)
            val whole = layout.gridY + layout.rows(count) * layout.pitch - layout.gapY + ring - layout.bottom
            val y = layout.rest(0, 0f, count)
            if (whole <= layout.opening) assertEquals("$at: everything fits, the head stays", layout.opening, y, 0f)
            if (y >= layout.fold) continue
            assertTrue("$at rests at $y and needs $whole", y >= whole || y == layout.opening)
            for (row in 0 until layout.rows(count)) if (y > layout.opening) assertEquals("$at: the page stands still under the focus", y, layout.rest(row, y, count), 0f)
            if (y > layout.opening) {
                assertTrue("$at: the player is gone", y >= layout.rowY)
                assertTrue("$at: the cards are in sight", y - layout.rowY - layout.cardY <= layout.cardHeight / 2)
                assertEquals("$at: a finger scrolls no further", y, layout.end(count), 0f)
            }
            assertTrue("$at: and can scroll there", layout.end(count) >= y || y == layout.opening)
        }
        val few = shapes.mapValues { (_, stage) -> XboxCloudLayout(stage, true).run { rest(0, 0f, 3) < fold } }
        assertEquals("three games leave the cards in sight", mapOf("16:9" to true, "square" to true, "4:3" to true, "short" to false, "phone" to false, "tablet" to true), few)
    }

    @Test fun aShortListKeepsThePlaceOfALongerOneUntilItGlidesBack() {
        val layout = XboxCloudLayout(shapes.getValue("16:9"), true)
        val need = layout.end(3)
        assertTrue(need < layout.fold)
        assertEquals("room to stand where the long list stood", layout.fold - need, layout.tail(3, layout.fold) - layout.tail(3), .01f)
        assertEquals("it goes back by itself, whoever has the focus", need, layout.back(layout.fold, 3)!!, 0f)
        assertNull("there it stays", layout.back(need, 3))
        assertNull("a long list stays folded", layout.back(layout.fold, 48))
        assertEquals("and none once it is back", layout.tail(3), layout.tail(3, need), .01f)
    }

    /** The focused card says its game: with the app's own font, in the size the text has on the stage. */
    @Test fun aCardShowsItsNameOrTwelveLettersOfIt() {
        val file = listOf("src/main/res/font/figtree.ttf", "app/src/main/res/font/figtree.ttf", "../app/src/main/res/font/figtree.ttf").map(::File).first { it.exists() }
        val font = Font.createFont(Font.TRUETYPE_FONT, file)
        val context = FontRenderContext(null, true, true)
        val names = listOf("Lucerna pod ledem", "Harbour of Paper Kings", "Hollow Crown Tactics", "Nightglass", "Blue Meridian", "WARHAMMER 40,000", "Поклик лісової", "Wuchang Memory")
        for ((name, base) in shapes) for (scale in listOf(1f, 1.2f, 1.3f)) for (least in listOf(0f, StagePlanner.MAX_MIN_TEXT)) {
            val stage = base.copy(stageWidth = max(base.stageWidth / scale, 1080f), stageHeight = max(base.stageHeight / scale, 720f), minTextDp = least)
            val layout = XboxCloudLayout(stage, true)
            // The variable font's file is its light cut: the semibold one runs up to a twelfth wider
            val letters = font.deriveFont(stage.textPx(XboxCloudLayout.CARD_NAME) * 1.08f)
            fun wide(text: String) = letters.getStringBounds(text, context).width
            for (game in names) assertTrue("$name at $scale, text $least: $game on ${layout.cardWidth}",
                minOf(wide(game), wide(game.take(12) + "…")) <= layout.cardWidth - 2 * FocusSpacing.AIR)
            assertTrue("$name at $scale: at least 16:9", layout.cardWidth >= layout.cardHeight * 16f / 9f - 1f)
        }
    }

    @Test fun everyOfferedNumberFillsItsRowWithCoversNotWithGaps() {
        val offered = LinkedHashMap<String, IntRange>()
        for ((name, base) in shapes) for (scale in listOf(1f, 1.2f, 1.3f)) {
            val stage = base.copy(stageWidth = max(base.stageWidth / scale, 1080f), stageHeight = max(base.stageHeight / scale, 720f))
            val usual = XboxCloudLayout(stage, true)
            for (n in usual.choices) {
                val layout = XboxCloudLayout(stage, true, n)
                assertEquals(n, layout.columns)
                assertTrue("$name at $scale, $n a row: ${layout.gapX} against ${usual.gapX}", layout.gapX <= XboxCloudLayout.WIDEST_GAP * usual.gapX + .01f)
            }
            for (kept in XboxCloudLayout.COLUMNS) assertEquals("$name at $scale: a kept $kept that is no longer offered", kept.coerceIn(usual.choices), XboxCloudLayout(stage, true, kept).columns)
            if (scale == 1f) offered[name] = usual.choices
        }
        assertEquals("16:9 has no three", 4..6, offered["16:9"])
    }
}
