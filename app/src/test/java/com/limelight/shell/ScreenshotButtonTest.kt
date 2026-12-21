package com.limelight.shell

import com.limelight.shell.ui.StageInsets
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StagePlanner
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.StageSizing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The stream menu's Screenshot button (owner, 2026-12-05): just above the tile row with its right edge on the last tile's, and hidden
 * whenever it would touch anything else, on every stage shape and interface size.
 */
class ScreenshotButtonTest {
    private val c = StreamMenuLayout

    private fun stage(widthPx: Float, heightPx: Float, dpi: Float, size: Float): StageMetrics {
        val density = dpi / 160f
        val plan = StagePlanner.plan(widthPx / density, heightPx / density, StageSizing(size = size))
        return StageMetrics(plan.dpPerPx, plan.stageWidth, plan.stageHeight, plan.shape)
    }

    private val sizes = listOf(.8f, 1f, 1.2f)

    private fun dockShapes(size: Float) = listOf(
        "odin" to stage(1920f, 1080f, 369f, size), "21:9" to stage(2520f, 1080f, 369f, size),
        "16:10" to stage(1920f, 1200f, 320f, size), "3:2" to stage(2160f, 1440f, 360f, size),
        "4:3" to stage(2048f, 1536f, 320f, size),
    )

    private fun compactShapes(size: Float) = listOf(
        "thor bottom" to stage(1240f, 1080f, 420f, size), "dds bottom" to stage(960f, 720f, 300f, size),
        "cube" to stage(720f, 720f, 255f, size), "retroid mini" to stage(1280f, 960f, 430f, size),
        "micro" to stage(960f, 640f, 330f, size), "dds top" to stage(1200f, 720f, 300f, size),
    )

    /** Every panel at [size]: a larger interface makes the stage smaller, so a dock shape can get the compact dock there. */
    private fun allShapes(size: Float) = dockShapes(size) + compactShapes(size)

    /** The pill's width with the longest word of the ten languages ("Captura de pantalla"), Figtree's average character width. */
    private val width = c.CAMERA_CHROME_WIDTH + 19 * c.AVERAGE_CHAR_WIDTH * 28f

    /** The stats that stay over the menu on [s]: Full top-left rolled up and the Compact pill at the top, without a cutout. */
    private fun stats(s: StageMetrics, g: DockGeometry): List<StageBox> {
        val left = (s.stageWidth - g.width) / 2f
        return listOf(false, true).map { statsMenuBox(it, StageInsets(), s.stageWidth, 1f).shifted(-left, 0f) }
    }

    @Test
    fun itSitsJustAboveTheTileRowWithItsRightEdgeOnTheLastTiles() {
        for (size in sizes) for ((name, s) in allShapes(size)) for (ps in listOf(false, true)) {
            val g = DockGeometry.forStage(s, playStation = ps)
            val b = screenshotButtonBox(g, s.stageHeight, width)
            val last = g.items.last()
            // A scrolling row is at its end when its last tile is in view; the round end reaches 6 px past the tile's straight edge
            assertEquals("$name $ps right", tileLeft(last, g) + g.tile - g.scrollMax + 6f, b.right, .01f)
            assertEquals("$name $ps gap above the tiles", s.stageHeight - g.dockHeight - 52f, b.bottom, .01f)
            assertEquals("$name $ps height", c.CAMERA_HEIGHT, b.bottom - b.top, 0f)
            assertTrue("$name $ps on the stage", b.left >= 0f && b.top >= 0f && b.right <= g.width)
            // It sinks with the dock
            assertEquals("$name $ps sunk", b.top + g.dockShift, screenshotButtonBox(g, s.stageHeight, width, g.dockShift).top, .01f)
        }
    }

    @Test
    fun onTheDockItTouchesNothingOnEveryDockShape() {
        for ((name, s) in dockShapes(1f)) assertTrue("$name shape", s.shape != StageShape.COMPACT)
        for (size in sizes) for ((name, s) in allShapes(size)) {
            val g = DockGeometry.forStage(s)
            if (g.compact) continue
            val b = screenshotButtonBox(g, s.stageHeight, width)
            // The longest name (900 px) with its hints, every focused tile's ring, Full or Compact over the menu
            val head = dockHeadBox(g, s.stageHeight, c.TITLE_MAX_WIDTH)
            for (item in g.items) {
                val others = listOf(head, tileRingBox(item, g, s.stageHeight, 0f, 0f)) + stats(s, g)
                assertTrue("$name at $size with $item focused", screenshotButtonShows(b, others))
            }
        }
    }

    @Test
    fun anOpenCardHidesItWhereverItWouldTouchIt() {
        for (size in sizes) for ((name, s) in allShapes(size)) {
            val g = DockGeometry.forStage(s)
            val b = screenshotButtonBox(g, s.stageHeight, width, g.dockShift)
            for (page in MenuPage.entries.filter { it != MenuPage.MAIN }) {
                val item = page.barItem()!!
                val scroll = dockScrollFor(item, 0f, g)
                val card = popoverBox(popoverPlacement(page, g, scroll)!!, popoverMaxHeight(s.stageHeight, g), s.stageHeight, g)
                val ring = tileRingBox(item, g, s.stageHeight, scroll, g.dockShift)
                val shows = screenshotButtonShows(b, listOf(card, ring))
                // Hidden exactly when it would come within its focus ring's 10 px of the card, its caret or the sunk tile's ring
                assertEquals("$name at $size $page", !(b.near(card, c.CAMERA_AIR) || b.near(ring, c.CAMERA_AIR)), shows)
            }
        }
        // 16:9: More, on the rightmost tiles, covers it; Brightness, on the left, does not
        val g = DockGeometry.Standard
        val b = screenshotButtonBox(g, 1080f, width, g.dockShift)
        fun card(page: MenuPage) = popoverBox(popoverPlacement(page, g)!!, popoverMaxHeight(1080f, g), 1080f, g)
        assertFalse(screenshotButtonShows(b, listOf(card(MenuPage.MORE))))
        assertTrue(screenshotButtonShows(b, listOf(card(MenuPage.BRIGHTNESS))))
    }

    @Test
    fun onACompactStageALongNameHidesIt() {
        for (size in sizes) for ((name, s) in allShapes(size)) {
            val g = DockGeometry.forStage(s)
            if (!g.compact) continue
            val b = screenshotButtonBox(g, s.stageHeight, width)
            // The name runs to the right side: the button would touch it
            val longName = dockHeadBox(g, s.stageHeight, g.width - 2f * g.tilesLeft)
            assertFalse("$name at $size", screenshotButtonShows(b, listOf(longName)))
            // A short name leaves it alone where the stage is wide enough for both
            val shortName = dockHeadBox(g, s.stageHeight, 200f)
            assertEquals("$name at $size short", !b.near(shortName, c.CAMERA_AIR), screenshotButtonShows(b, listOf(shortName)))
        }
    }

    @Test
    fun theStatisticsOverTheMenuHideItWhereTheyReachIt() {
        val g = DockGeometry.Standard
        val b = screenshotButtonBox(g, 1080f, width)
        // A box reaching the button's place hides it; one 10 px away does too (its ring), one 11 px away does not
        assertFalse(screenshotButtonShows(b, listOf(StageBox(b.left, b.top - 10f, b.right, b.top - 5f))))
        assertFalse(screenshotButtonShows(b, listOf(StageBox(b.left, b.top - 20f, b.right, b.top - 10f + .01f))))
        assertTrue(screenshotButtonShows(b, listOf(StageBox(b.left, b.top - 20f, b.right, b.top - 11f))))
    }
}
