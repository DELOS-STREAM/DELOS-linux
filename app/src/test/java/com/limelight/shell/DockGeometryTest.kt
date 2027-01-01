package com.limelight.shell

import com.limelight.shell.ui.StagePlanner
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.StageSizing
import com.limelight.shell.ui.compactScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The stream menu's dock on a compact stage (issue #9): the prototype's numbers everywhere, and on small panels the same tiles in a row
 * that scrolls instead of nine shrunken ones.
 */
class DockGeometryTest {
    private val c = StreamMenuLayout

    private fun stage(widthPx: Float, heightPx: Float, dpi: Float, size: Float = 1f): StageMetrics {
        val density = dpi / 160f
        val plan = StagePlanner.plan(widthPx / density, heightPx / density, StageSizing(size = size))
        return StageMetrics(plan.dpPerPx, plan.stageWidth, plan.stageHeight, plan.shape)
    }

    private val sizes = listOf(.8f, 1f, 1.2f)

    /** The compact panels of docs/HANDHELD_DEVICES.md (stages 1099x957, 1191x893, 1051x1051, 1108x831, 1082x722, 1488x893 at the Automatic interface size). */
    private fun panels(size: Float = 1f) = listOf(
        "thor bottom" to stage(1240f, 1080f, 420f, size), "dds bottom" to stage(960f, 720f, 300f, size), "cube" to stage(720f, 720f, 255f, size),
        "retroid mini" to stage(1280f, 960f, 430f, size), "micro" to stage(960f, 640f, 330f, size), "dds top" to stage(1200f, 720f, 300f, size),
    )

    /** The block above the tiles as the stage sets it for a one-line name: the name, the gap and the hints (side by side or stacked). */
    private fun headHeight(g: DockGeometry) =
        c.TITLE_SIZE * c.TITLE_LINE_HEIGHT + c.HEAD_GAP + c.HINT_GLYPH_SIZE + if (g.hintsInRow) 0f else c.HINTS_GAP + c.HINT_GLYPH_SIZE

    @Test
    fun theOdinKeepsThePrototypesDock() {
        val g = DockGeometry.forStage(stage(1920f, 1080f, 369f))
        assertTrue(g === DockGeometry.Standard)
        assertEquals(1920f, g.width, 0f)
        assertEquals(150f, g.tile, 0f)
        assertEquals(109f, g.tilesLeft, 0f)
        assertEquals(452f, g.dockHeight, 0f)
        assertEquals(160f, g.dockShift, 0f)
        assertEquals(322f, g.popoverBottom, 0f)
        assertEquals(-18f, g.ringTop, 0f)
        assertFalse(g.scrolls)
        assertEquals(0f, g.scrollMax, 0f)
        assertEquals(1920f, g.rowWidth, 0f)
        for (item in DockGeometry.PC_ITEMS) assertEquals(0f, dockScrollFor(item, 0f, g), 0f)
        assertEquals(1f, stage(1920f, 1080f, 369f).compactScale, 0f)
        // 21:9 keeps it too (a 1440 x 1080 panel at this density is a compact stage: 1440 stage pixels across)
        assertTrue(DockGeometry.forStage(stage(2520f, 1080f, 369f)) === DockGeometry.Standard)
        assertEquals(163.4f, headHeight(g), .01f)
    }

    /** The labels stand on as dark a part of the menu's gradient on every shape as on the Odin, where the gradient keeps its place. */
    @Test
    fun theGradientRisesWithTheLabelsOnALowerStage() {
        assertEquals(0f, c.gradientRise(1080f, c.DOCK_TOP), 0f)
        val middle = c.TILE + c.LABEL_GAP + c.LABEL_SIZE * .6f
        for ((name, s) in panels() + ("phone" to stage(2400f, 1080f, 400f))) {
            val top = s.stageHeight - DockGeometry.forStage(s).dockHeight
            assertTrue(name, (top + middle) / s.stageHeight + c.gradientRise(s.stageHeight, top) >= (c.DOCK_TOP + middle) / 1080f - .001f)
        }
    }

    /** The pages that change the picture show it in its own brightness: no scrim, and the shade only behind the tiles and their labels. */
    @Test
    fun aPageThatChangesThePictureLeavesItBright() {
        assertEquals(0f, StreamShade.scrim(1f, shade = 0f), 0f)
        assertEquals(0f, StreamShade.gradient(1f, shade = 0f), 0f)
        assertEquals(1f, StreamShade.sharpGradient(1f, shade = 0f), 0f)
        // Any other page: the whole shade and nothing of the other
        assertEquals(1f, StreamShade.scrim(1f, shade = 1f), 0f)
        assertEquals(1f, StreamShade.gradient(1f, shade = 1f), 0f)
        assertEquals(0f, StreamShade.sharpGradient(1f, shade = 1f), 0f)
        // Between the two the shades cross over, and a closed menu shades nothing
        for (shade in listOf(0f, .25f, .5f, 1f)) {
            assertEquals(1f, StreamShade.gradient(1f, shade) + StreamShade.sharpGradient(1f, shade), .001f)
            assertEquals(0f, StreamShade.gradient(0f, shade) + StreamShade.sharpGradient(0f, shade) + StreamShade.scrim(0f, shade), 0f)
        }

        /** The alpha of [stops] at the share [at] of the height. */
        fun alpha(stops: List<Pair<Float, Float>>, at: Float): Float {
            val next = stops.indexOfFirst { it.first >= at }
            if (next <= 0) return stops.first().second
            val (from, low) = stops[next - 1]
            val (to, high) = stops[next]
            return low + (high - low) * (at - from) / (to - from)
        }
        // Where the sunken dock of an open page stands
        val tiles = c.DOCK_TOP + c.DOCK_SHIFT
        val labels = (tiles + c.TILE + c.LABEL_GAP + c.LABEL_SIZE * .6f) / 1080f
        // The picture above the focused tile's ring is free of it, where the other pages have more than half
        val ring = (tiles - (c.RING - c.TILE) / 2f) / 1080f
        assertTrue(alpha(c.GRADIENT_SHARP, ring) < .05f)
        assertTrue(alpha(c.GRADIENT, ring) > .5f)
        assertTrue("the labels keep a ground", alpha(c.GRADIENT_SHARP, labels) >= .5f)
        for (at in 0..100) assertTrue(alpha(c.GRADIENT_SHARP, at / 100f) <= alpha(c.GRADIENT, at / 100f))
    }

    /**
     * Standard and tall stages narrower than the prototype's 1920 (docs/HANDHELD_DEVICES.md, ShapeCatalog): the floor of 0.43 dp per
     * stage pixel makes the Retroid Pocket 5 1786 across, the Odin 2 Mini 1624 and the Retroid Pocket 4 Pro 1504.
     */
    private fun narrowStandard(size: Float = 1f) = listOf(
        // The Odin 2 Mini (1624 × 913) and the Retroid Pocket 4 Pro (1504 × 846) are lower than 960 and so compact (owner, 2026-12-18)
        "rp5" to stage(1920f, 1080f, 400f, size),
    )

    @Test
    fun aStandardStageNarrowerThan1920ScrollsItsRowInsteadOfCuttingIt() {
        val rp5 = narrowStandard().single().second
        assertTrue("rp5 shape ${rp5.shape}", rp5.shape != StageShape.COMPACT)
        assertTrue("rp5 width ${rp5.stageWidth}", rp5.stageWidth < c.STAGE_WIDTH)
        // Every panel at every interface size whose stage is standard or tall but narrower than the dock (a smaller interface turns the
        // DDS top screen into one)
        for (size in sizes) for ((name, s) in narrowStandard(size) + panels(size)) {
            if (s.shape == StageShape.COMPACT || s.stageWidth >= c.STAGE_WIDTH) continue
            for (items in listOf(DockGeometry.items(false), DockGeometry.items(true), DockGeometry.items(false, upscaler = false, frameGen = false))) {
                val g = DockGeometry.forStage(s, items = items)
                // The dock is the stage's width, so its box is not clamped off-centre
                assertEquals("$name dock width", s.stageWidth, g.width, 0f)
                for (item in items) {
                    // Every tile with its ring lies on the stage where the focus brings it, from either end of the row
                    for (from in listOf(0f, g.scrollMax)) {
                        val scroll = dockScrollFor(item, from, g)
                        val left = tileLeft(item, g) - scroll
                        assertTrue("$name $item ring left ${left - 18f}", left - 18f >= 0f)
                        assertTrue("$name $item ring right ${left + g.tile + 18f} of ${s.stageWidth}", left + g.tile + 18f <= s.stageWidth)
                    }
                }
                // Every page's card lies on the stage, its margin from both sides
                for (page in MenuPage.entries.filter { it.barItem() in items }) {
                    val p = popoverPlacement(page, g, dockScrollFor(page.barItem()!!, 0f, g))!!
                    assertTrue("$name $page left ${p.left}", p.left >= g.margin - .01f)
                    assertTrue("$name $page right ${p.left + p.width}", p.left + p.width <= s.stageWidth - g.margin + .01f)
                }
            }
            // The nine tiles (1702) and the two side margins need 1862: the row scrolls on every one of them
            assertTrue("$name scrolls", DockGeometry.forStage(s).scrolls)
        }
    }

    @Test
    fun aCompactDockKeepsThePrototypesTilesAndScrolls() {
        for ((name, s) in panels()) {
            assertEquals("$name shape", StageShape.COMPACT, s.shape)
            val g = DockGeometry.forStage(s)
            // Nothing shrinks: tiles, gaps, ring, corners and icon are the 16:9 ones
            assertEquals("$name tile", c.TILE, g.tile, 0f)
            assertEquals("$name gap", c.TILE_GAP, g.gap, 0f)
            assertEquals("$name ring", c.RING, g.ring, 0f)
            assertEquals("$name icon", c.TILE_ICON, g.icon, 0f)
            assertEquals("$name corner", c.TILE_RADIUS, g.tileRadius, 0f)
            assertEquals("$name tiles", 1702f, g.tilesWidth, 0f)
            // The row is wider than the stage and starts 80 px from the edge: the first tile's ring (18) and its glow (62) are on the screen
            assertTrue("$name scrolls", g.scrolls)
            assertEquals("$name first tile", DockGeometry.COMPACT_SIDE, g.tilesLeft, 0f)
            assertEquals("$name row", 1702f + 160f, g.rowWidth, 0f)
            assertEquals("$name scroll range", g.rowWidth - g.width, g.scrollMax, .01f)
            assertTrue("$name side margin", DockGeometry.COMPACT_SIDE >= 48f && DockGeometry.COMPACT_SIDE >= -g.ringTop + 62f)
        }
    }

    @Test
    fun aCompactPlayStationRowScrollsOverItsEightTiles() {
        for ((name, s) in panels()) {
            val g = DockGeometry.forStage(s, console = true)
            assertEquals("$name tiles", 1508f, g.tilesWidth, 0f)
            assertEquals("$name row", 1508f + 160f, g.rowWidth, 0f)
            assertEquals("$name scroll range", g.rowWidth - g.width, g.scrollMax, .01f)
            assertEquals("$name first tile", DockGeometry.COMPACT_SIDE, tileLeft(BarItem.RESUME, g), 0f)
            // Overlay follows Resume directly; the last tile ends the side margin from the edge with the row at its end
            assertEquals("$name second tile", tileLeft(BarItem.RESUME, g) + 194f, tileLeft(BarItem.OVERLAY, g), 0f)
            val end = dockScrollFor(BarItem.QUIT, 0f, g)
            assertEquals("$name end", g.scrollMax, end, .01f)
            assertEquals("$name last tile", g.width - DockGeometry.COMPACT_SIDE, tileLeft(BarItem.QUIT, g) + g.tile - end, .01f)
        }
        assertTrue(DockGeometry.forStage(stage(1920f, 1080f, 369f), console = true) === DockGeometry.PlayStation)
    }

    @Test
    fun aRowWithoutUpscalerAndFrameGenerationClosesTheGapAndStaysCentred() {
        val items = DockGeometry.items(console = false, upscaler = false, frameGen = false)
        assertEquals(DockGeometry.PC_ITEMS - BarItem.BITRATE - BarItem.UPSCALER, items)
        val g = DockGeometry.forStage(stage(1920f, 1080f, 369f), items = items)
        // Bitrate (the Brightness slot) is followed directly by More; the seven tiles are centred on the stage
        assertEquals(tileLeft(BarItem.BRIGHTNESS, g) + g.tile + g.gap, tileLeft(BarItem.MORE, g), 0f)
        assertEquals(g.width - (tileLeft(BarItem.QUIT, g) + g.tile), tileLeft(BarItem.RESUME, g), .01f)
        assertEquals(DockGeometry.PLAYSTATION_ITEMS - BarItem.BITRATE - BarItem.UPSCALER, DockGeometry.items(true, upscaler = false, frameGen = false))
    }

    @Test
    fun anInputOnlyStreamHasNoPictureTilesAndCannotQuitTheAppOnThePc() {
        assertEquals(listOf(BarItem.RESUME, BarItem.KEYBOARD, BarItem.TOUCH, BarItem.MORE, BarItem.DISCONNECT),
            DockGeometry.items(console = false, touch = true, inputOnly = true))
    }

    @Test
    fun theFocusedTileIsWholeWithTheNextOnePeeking() {
        for ((name, s) in panels()) {
            val g = DockGeometry.forStage(s)
            // Walk right from Resume to Quit game, then back
            var scroll = 0f
            val walk = DockGeometry.PC_ITEMS + DockGeometry.PC_ITEMS.reversed()
            for (item in walk) {
                scroll = dockScrollFor(item, scroll, g)
                assertTrue("$name $item scroll $scroll", scroll >= 0f && scroll <= g.scrollMax + .01f)
                val left = tileLeft(item, g) - scroll
                val right = left + g.tile
                // The tile with its ring (18 px outside it) is on the stage, clear of the fade of a cut edge
                val fadeLeft = if (scroll > 0f) DockGeometry.FADE else 0f
                val fadeRight = if (scroll < g.scrollMax) DockGeometry.FADE else 0f
                assertTrue("$name $item ring left ${left - 18f}", left - 18f >= fadeLeft)
                assertTrue("$name $item ring right ${right + 18f}", right + 18f <= g.width - fadeRight)
                // The neighbours peek in: at least 60 px of the next tile and of the one before are on the stage
                if (item != BarItem.QUIT) assertTrue("$name next after $item", g.width - (right + g.gap) >= 60f)
                if (item != BarItem.RESUME) assertTrue("$name before $item", left - g.gap >= 60f)
            }
        }
    }

    @Test
    fun theRowMovesOnlyAsFarAsItMustAndStopsAtItsEnds() {
        val g = DockGeometry.forStage(stage(1240f, 1080f, 420f))
        // Resume and Keyboard are in view from the start
        assertEquals(0f, dockScrollFor(BarItem.RESUME, 0f, g), 0f)
        assertEquals(0f, dockScrollFor(BarItem.KEYBOARD, 0f, g), 0f)
        // Quit game from the start (Left on Resume wraps round): all the way to the end, the last tile 80 px from the right edge
        val end = dockScrollFor(BarItem.QUIT, 0f, g)
        assertEquals(g.scrollMax, end, .01f)
        assertEquals(g.width - DockGeometry.COMPACT_SIDE, tileLeft(BarItem.QUIT, g) + g.tile - end, .01f)
        // and Resume from the end (Right on Quit game): back to the start
        assertEquals(0f, dockScrollFor(BarItem.RESUME, end, g), 0f)
        // A tile that is already inside the margins does not move the row
        val mid = dockScrollFor(BarItem.BITRATE, 0f, g)
        assertEquals(mid, dockScrollFor(BarItem.BITRATE, mid, g), 0f)
        assertEquals(mid, dockScrollFor(BarItem.BRIGHTNESS, mid, g), 0f)
        // The tile that had to be brought in sits 150 px from the edge it came from
        assertEquals(g.width - DockGeometry.FOCUS_MARGIN, tileLeft(BarItem.BITRATE, g) + g.tile - mid, .01f)
    }

    @Test
    fun thePopoverFollowsItsTileAndKeepsItsMargins() {
        for (size in sizes) for ((name, s) in panels(size)) for (lines in 1..2) {
            val g = DockGeometry.forStage(s, items = DockGeometry.items(console = false, touch = true), labelLines = lines)
            for (page in MenuPage.entries.filter { it.barItem() in g.items }) {
                // The page opens from its focused tile: the row is where the focus put it, coming from either end
                for (from in listOf(0f, g.scrollMax)) {
                    val scroll = dockScrollFor(page.barItem()!!, from, g)
                    val p = popoverPlacement(page, g, scroll)!!
                    assertTrue("$name $page left ${p.left}", p.left >= g.margin - .01f)
                    assertTrue("$name $page right", p.left + p.width <= g.width - g.margin + .01f)
                    // The caret points at the tile where it is on the stage
                    assertEquals("$name $page caret", tileCenterX(page.barItem()!!, g) - scroll, p.left + p.caretX, .01f)
                }
            }
            assertTrue("$name at $size popover has room to be a card: ${popoverMaxHeight(s.stageHeight, g)}", popoverMaxHeight(s.stageHeight, g) >= 280f)
            // The sunk dock keeps its tiles and their label above the bottom margin, and the caption its three lines above it
            // (a stage under 800 high sinks the tiles without their labels, which fade out, for a card of three rows instead of two)
            assertEquals("$name sunk labels", s.stageHeight >= 800f, g.sunkLabels)
            val sunkLabel = if (g.sunkLabels) 24f + lines * s.textPx(24f) * 1.2f else 0f
            assertEquals("$name sunk dock", g.tile + sunkLabel + g.margin, g.dockHeight - g.dockShift, .01f)
            // The card's rows: at least two and a half are in view
            val chrome = c.POPOVER_PADDING_Y + c.POPOVER_HEAD_HEIGHT + c.POPOVER_GAP_AFTER_HEAD + c.POPOVER_HELP_GAP + popoverHelpHeight(g) + c.POPOVER_PADDING_BOTTOM
            assertTrue("$name at $size rows ${popoverMaxHeight(s.stageHeight, g) - chrome}", popoverMaxHeight(s.stageHeight, g) - chrome >= 2.5f * 72f + 16f)
            assertEquals("$name caption ends 48 above the bottom", g.dockHeight - g.margin, captionTop(g) + captionHeight(), .01f)
            // (a stage under 800 high sets the two hints side by side)
            assertEquals("$name hints", s.stageHeight < 800f, g.hintsInRow)
        }
    }

    @Test
    fun theOpenCardHidesTheNameAndHintsItWouldCover() {
        // A card from 48 to 1003 on a 1051 stage lies over the block at 80..330
        assertTrue(dockHeadCovered(48f, 1003f, 80f, 330f))
        // A card that starts 24 px or more right of the block leaves it alone
        assertFalse(dockHeadCovered(354f, 1100f, 80f, 330f))
        assertTrue(dockHeadCovered(353f, 1100f, 80f, 330f))
        // On the widest compact stage the Upscaler card (centred on its tile, the fifth) starts right of a short name
        val g = DockGeometry.forStage(stage(1200f, 720f, 300f))
        val p = popoverPlacement(MenuPage.UPSCALER, g, dockScrollFor(BarItem.BITRATE, 0f, g))!!
        assertFalse(dockHeadCovered(p.left, p.left + p.width, g.tilesLeft, g.tilesLeft + 250f))
        assertTrue(dockHeadCovered(p.left, p.left + p.width, g.tilesLeft, g.tilesLeft + 900f))
    }

    @Test
    fun compactScaleFollowsTheStageHeightWithinItsLimits() {
        val micro = stage(960f, 640f, 330f).compactScale
        val thor = stage(1240f, 1080f, 420f).compactScale
        assertTrue("micro $micro below thor $thor", micro < thor)
        assertTrue(micro >= .62f && thor <= 1f)
    }
}
