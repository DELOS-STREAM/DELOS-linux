package com.limelight.shell.screens

import com.limelight.shell.ui.BarZoom
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.RoomShare
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.ScreenInsets
import com.limelight.shell.ui.StagePlanner
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.TestPanel
import com.limelight.shell.ui.TestPanels
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 16:9 home: the logo is centred between the status bar and the info row, and the row keeps its distance from the focused cover's ring;
 * where that box is lower than the title, the gap under the title gives way (U2), and only where its floor is not enough the title and the
 * info row share one band (B+).
 */
class HomeStandardInfoTest {
    /**
     * Stage heights of the shapes the home runs on at full size, at every interface size (the width does not change the home's heights),
     * without a tablet's room (the Odin at 80 % is 2400 × 1350: [aTabletGrowsTheRowAndFillsTheBandAboveIt]).
     */
    private val heights = (TestPanels.STANDARD + TestPanel("20:9 low", 2400f, 1080f, 400f) + TestPanel("2608 x 1200 phone", 2608f, 1200f, 440f))
        .flatMap { panel -> TestPanels.SIZES.map { panel.plan(it) } }.filter { it.shape != StageShape.COMPACT }.map { it.stageHeight }.distinct()
        .filter { HomeStandard.tablet(StagePlanner.STAGE_WIDTH, it) == null }

    /** The status bar's visible content, zoomed by [BarZoom]. */
    private val statusBottom = (Compact.STATUS_BAR - ScreenInsets.STATUS_BAR_INSET) * BarZoom.DEFAULT

    @Test
    fun aTabletGrowsTheRowAndFillsTheBandAboveIt() {
        // The 11 in iPad Pro at 120 % and at 145 % of the Odin's size (build/tablet-proto, Home A)
        for ((width, height) in TestPanels.TABLETS) {
            val name = "$width × $height"
            val t = HomeStandard.tablet(width, height)
            assertNotNull(name, t)
            t!!
            assertTrue(name, HomeStandard.layout(stageHeight = height, stageWidth = width).tablet != null)
            // The covers × the room share, never over the cap (L7 / L15)
            val area = contentArea(height, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).height
            assertEquals(name, RoomShare.of(width, area, RoomShare.COVER_CAP), t.coverScale, 1e-5f)
            assertTrue(name, t.coverScale > 1f && t.coverScale <= RoomShare.COVER_CAP)
            // The band runs from the content area's top to the info row's gap above the grown cover's ring, and holds the left column
            assertEquals(name, ScreenInsets.headerContent(ScreenHeader.STATUS_BAR, 0f) + ScreenInsets.GAP_TOP, t.bandTop, .01f)
            assertEquals(name, HomeStandard.ringTop(height, 0f, t.coverScale) - HomeStandard.INFO_RING_GAP, t.bandTop + t.band, .01f)
            assertEquals(name, HomeStandard.TITLE_BOX, t.titleBox, 0f)
            assertEquals(name, HomeStandard.ABOUT_LINES, t.lines)
            assertTrue(name, t.titleBox + 2f * HomeStandard.TABLET_GAP + HomeCompact.blockHeight + t.lines * HomeStandard.ABOUT_LINE <= t.band + .01f)
            // On the prototype's stages the right column is the room beside the left one (788.1 on the 2405 wide stage, DETAILS_WIDTH)
            assertEquals(name, width - 2f * HomeStandard.SIDE, t.column + HomeStandard.COLUMNS_GAP + t.details, .2f)
            assertTrue(name, t.details > 0f)
        }
        // The prototype's 2405 wide stage is the one the right column's width comes from
        assertEquals(HomeStandard.DETAILS_WIDTH, HomeStandard.tablet(2405f, 1680f)!!.details, .5f)
        // Never on the Odin, a phone or Thor (TestPanels.notTablet; a compact stage has the compact home)
        for ((panel, sizes) in TestPanels.notTablet) for (size in sizes) {
            val plan = panel.plan(size)
            if (plan.shape != StageShape.COMPACT) assertNull("$panel at $size", HomeStandard.tablet(plan.stageWidth, plan.stageHeight))
        }
    }

    @Test
    fun theRightColumnKeepsItsWidthAndEndsAtTheContentEnd() {
        // Android tablets (16:10 2560 × 1600 at 320 and 274 dpi, 4:3 2732 × 2048 at 264 dpi) at every interface size: the ratings and the
        // facts card stand in one right column DETAILS_WIDTH wide, narrower only where the room beside the left column is less, never
        // closer than COLUMNS_GAP to the left column (the column ends at the content's end, SIDE from the edge)
        val shapes = listOf(TestPanel("16:10 tablet", 2560f, 1600f, 320f), TestPanel("16:10 tablet", 2560f, 1600f, 274f),
            TestPanel("4:3 tablet", 2732f, 2048f, 264f))
            .flatMap { panel -> TestPanels.SIZES.map { "$panel at $it" to panel.plan(it) } }
            .filter { it.second.shape != StageShape.COMPACT }
        var tablets = 0
        for ((name, plan) in shapes) {
            val t = HomeStandard.tablet(plan.stageWidth, plan.stageHeight) ?: continue
            tablets++
            val room = plan.stageWidth - 2f * HomeStandard.SIDE - t.column - HomeStandard.COLUMNS_GAP
            assertEquals(name, minOf(HomeStandard.DETAILS_WIDTH, room), t.details, .01f)
            assertTrue(name, t.details > 0f)
        }
        assertTrue("tablets $tablets", tablets >= 2)
        // A wider stage (the iPad Pro 13's 2672 × 2004, a 16:9 TV) has more room than that: the right column keeps its width at the
        // content's end and the left column takes the rest, COLUMNS_GAP from it, so its badges and description get the room (owner,
        // 2026-12-21)
        val wide = HomeStandard.tablet(2672f, 2004f)!!
        assertEquals(HomeStandard.DETAILS_WIDTH, wide.details, 0f)
        assertEquals(2672f - 2f * HomeStandard.SIDE - HomeStandard.COLUMNS_GAP - wide.details, wide.column, .01f)
        assertTrue(wide.column > HomeStandard.COLUMN_MAX)
    }

    @Test
    fun aTvShowsTheWholeRightColumn() {
        // Inside its frame and with its smallest text the covers give up their growth for the ratings and all of the facts
        val s = TestPanels.tv()
        val t = HomeStandard.tablet(s.stageWidth - s.frame.left - s.frame.right, s.stageHeight, s.safe.top, s.safe.bottom, s.textPx(0f))!!
        assertEquals(546.5f, HomeStandard.detailsNeed(24f), .01f)
        assertEquals(HomeStandard.DETAILS_NEED, HomeStandard.detailsNeed(0f), 0f)
        assertTrue("band ${t.band}", t.band >= HomeStandard.detailsNeed(s.textPx(0f)))
        assertTrue("covers ${t.coverScale}", t.coverScale >= 1f && t.coverScale < RoomShare.COVER_CAP)
        assertEquals(HomeStandard.ABOUT_LINES, t.lines)
    }

    @Test
    fun aLowTabletBandGivesUpTheLogosRoomBeforeTheDescription() {
        // A 16:10 11 in tablet at 145 % (2052 × 1283): the title box gives way to what the title needs, the description keeps its lines
        val t = HomeStandard.tablet(2052f, 1283f)!!
        assertTrue("box ${t.titleBox}", t.titleBox < HomeStandard.TITLE_BOX && t.titleBox >= HomeStandard.TITLE_NEED - .01f)
        assertEquals(HomeStandard.ABOUT_LINES, t.lines)
        assertEquals(t.band, t.titleBox + 2f * HomeStandard.TABLET_GAP + HomeCompact.blockHeight + t.lines * HomeStandard.ABOUT_LINE, .01f)
    }

    @Test
    fun theFocusedRingEndsAtTheContentAreasBottom() {
        // The covers (90 px under the row's top, 450 high) and their focused ring end 56 px above the hint glyphs (docs/DESIGN_SYSTEM.md L1),
        // which stands on the cutout
        val ring = HomeCompact.ringReach(HomeCompact.COVER_HEIGHT)
        assertEquals(1080f - (Compact.HINT_BAR - ScreenInsets.HINT_BAR_INSET) * BarZoom.DEFAULT - ScreenInsets.GAP_BOTTOM,
            HomeStandard.rowTop() + HomeStandard.ROW_PAD + HomeCompact.COVER_HEIGHT + ring, .001f)
        assertEquals(HomeStandard.rowTop() - 30f, HomeStandard.rowTop(safeBottom = 30f), .001f)
    }

    @Test
    fun theRowKeepsItsDistanceFromTheBottomOnATallerStage() {
        // A 4:3 stage is 1920 x 1440: the row moves down by the extra 360 px, so the covers end as far above the bottom as at 1080
        assertEquals(HomeStandard.rowTop() + 360f, HomeStandard.rowTop(1440f), .001f)
        assertEquals(1440f - HomeStandard.rowTop(1440f), 1080f - HomeStandard.rowTop(), .001f)
        // The title box keeps its size and the info row stays the same distance above the covers
        val tall = HomeStandard.layout(stageHeight = 1440f)
        val wide = HomeStandard.layout()
        assertEquals(200f, tall.titleBox, 0f)
        assertEquals(HomeStandard.infoTop() + 360f, HomeStandard.infoTop(1440f), .001f)
        assertEquals(wide.infoHeight, tall.infoHeight, 0f)
    }

    @Test
    fun aLowerWideStageMovesTheRowUpAndKeepsTheTitleClearOfTheBar() {
        // A 2608 x 1200 phone is a 2205 x 1015 stage: the full-size covers end as far above the bottom as at 1080, and the title
        // box shrinks before it would touch the status bar or the row; so on every standard stage at every interface size
        for (height in heights) {
            assertEquals("$height", height - HomeStandard.rowTop(height), 1080f - HomeStandard.rowTop(), .001f)
            val l = HomeStandard.layout(stageHeight = height)
            assertTrue("$height bar ${l.titleTop - statusBottom}", l.titleTop - statusBottom >= ScreenInsets.GAP_TOP - .01f)
            assertTrue("$height gap ${l.titleGap}", l.titleGap >= HomeCompact.GAP_TITLE - .01f)
            assertTrue("$height box ${l.titleBox}", l.titleBox > 0f)
        }
    }

    @Test
    fun theLogoIsCentredWithTheLeastAirAboveAndUnder() {
        for (height in heights) {
            val l = HomeStandard.layout(stageHeight = height)
            if (l.inkCentred || l.beside) continue
            // Centred: the same gap from the status bar to the box and from the box to the row
            assertEquals("$height", l.titleTop - statusBottom, l.titleGap, .01f)
            assertEquals("$height row", HomeStandard.infoTop(height), l.titleTop + l.titleBox + l.titleGap, .01f)
            // The logo's box keeps the content area's gap from the bar (L1) and, centred, from the row
            assertTrue("$height box to the bar ${l.titleGap}", l.titleGap >= ScreenInsets.GAP_TOP - .01f)
            assertTrue("$height gap ${l.titleGap}", l.titleGap >= HomeCompact.GAP_TITLE - .01f)
        }
    }

    /**
     * The logo's box gives up what the content area's gaps take: at 1080 it is 117 with the zoomed bars (a layout variant is needed
     * below, docs/DESIGN_SYSTEM.md L6); the 4:3 stage keeps the full 200.
     */
    @Test
    fun theLogoKeepsItsFullSizeWhereTheRoomHoldsItAndTheGaps() {
        assertEquals(HomeStandard.infoTop() - statusBottom - 2f * ScreenInsets.GAP_TOP, HomeStandard.layout().titleBox, .01f)
        assertEquals(116.95f, HomeStandard.layout().titleBox, .01f)
        for (height in heights) {
            val l = HomeStandard.layout(stageHeight = height)
            if (!l.inkCentred && !l.beside) assertEquals("$height", minOf(200f, HomeStandard.infoTop(height) - statusBottom - 2f * ScreenInsets.GAP_TOP), l.titleBox, .01f)
        }
        assertEquals("4:3", 200f, HomeStandard.layout(stageHeight = 1440f).titleBox, 0f)
        assertEquals(180f, HomeStandard.LOGO_HEIGHT, 0f)
    }

    @Test
    fun theInfoRowClearsTheFocusedRing() {
        for (height in heights) {
            val l = HomeStandard.layout(stageHeight = height)
            if (l.beside) continue
            val clearance = HomeStandard.ringTop(height) - (HomeStandard.infoTop(height) + l.infoHeight)
            assertTrue("$height clearance $clearance", clearance >= HomeCompact.GAP_CHIPS)
            assertEquals(HomeCompact.blockHeight, l.infoHeight, .01f)
        }
    }

    @Test
    fun aCutoutShrinksTheBoxOnlyWhenTheRoomIsUsedUp() {
        val l = HomeStandard.layout(safeTop = 10f)
        assertTrue("box ${l.titleBox}", l.titleBox < 200f && l.titleBox > 0f)
        assertEquals(ScreenInsets.GAP_TOP, l.titleGap, .01f)
    }

    /** Stages 1030 and 1040 high: U2. */
    private val u2 = listOf(1030f, 1040f)

    /**
     * The lowest standard stages (960 is where a stage stops being compact): B+, with the zoomed bars also 20:9 at 2233 × 1005, 16:10 at
     * the largest interface size (1600 × 1000) and a 2608 × 1200 phone (2205 × 1015).
     */
    private val band = listOf(960f, 975f, 1005f, TestPanels.SIXTEEN_TEN.plan(1.2f).stageHeight,
        TestPanel("2608 x 1200 phone", 2608f, 1200f, 440f).plan().stageHeight)

    @Test
    fun todaysLayoutStaysWhereItsBoxHoldsTheTitle() {
        // 16:9 (box 117, the title needs 100) is today's home, unchanged; so is every taller stage
        assertFalse(HomeStandard.layout().beside)
        assertFalse(HomeStandard.layout().inkCentred)
        for (height in heights.filter { it >= 1080f } + 1440f) {
            val l = HomeStandard.layout(stageHeight = height)
            assertFalse("$height", l.beside || l.inkCentred)
            assertTrue("$height box ${l.titleBox}", l.titleBox >= HomeStandard.TITLE_NEED)
        }
    }

    @Test
    fun eachShapeHasItsLayout() {
        // Under about 1063 U2, the title at its full size; under about 1015 even the floor of the gap under the title is not enough, B+
        assertTrue(minOf(200f, HomeStandard.infoTop() - statusBottom - 2f * ScreenInsets.GAP_TOP) >= HomeStandard.TITLE_NEED)
        for (height in u2) {
            val l = HomeStandard.layout(stageHeight = height)
            assertTrue("$height under", !l.beside && l.inkCentred)
            assertEquals("$height box", HomeStandard.TITLE_NEED, l.titleBox, .01f)
        }
        for (height in band) assertTrue("$height", HomeStandard.layout(stageHeight = height).beside)
    }

    @Test
    fun u2GivesWayOnlyTheGapUnderTheTitle() {
        // The content area's gap above the box stays, the gap under it keeps its floor, and the info row stands where today's would
        for (height in u2) {
            val l = HomeStandard.layout(stageHeight = height)
            assertEquals("$height bar", ScreenInsets.GAP_TOP, l.titleTop - statusBottom, .01f)
            assertTrue("$height gap ${l.titleGap}", l.titleGap >= HomeCompact.GAP_TITLE - .01f && l.titleGap < ScreenInsets.GAP_TOP)
            assertEquals("$height row", HomeStandard.infoTop(height), l.titleTop + l.titleBox + l.titleGap, .01f)
            assertEquals("$height info", HomeCompact.blockHeight, l.infoHeight, .001f)
        }
        // Where B+ takes over, U2's gap would be under its floor
        for (height in band) {
            val room = HomeStandard.infoTop(height) - statusBottom
            assertTrue("$height", room - ScreenInsets.GAP_TOP - HomeStandard.TITLE_NEED < HomeCompact.GAP_TITLE)
        }
    }

    /**
     * Long names in em at their home size: the advances of unbounded.ttf at weight 700 and the title's -0.01 em letter spacing (fontTools,
     * no kerning).
     */
    private val longTitles = mapOf("Star Wars Jedi: Fallen Order" to 17.424f, "The Witcher 3: Wild Hunt" to 15.287f, "Red Dead Redemption 2" to 14.765f, "Cyberpunk 2077" to 10.31f)

    @Test
    fun aLongTitleIsNotCutUnderTheTitle() {
        // U2 gives the title the stage's width less the 150 px sides: every long name fits whole wherever U2 is used; beside the info row
        // (B+) it would have only 900 and be shortened
        for ((width, height) in listOf(2205f to 1030f, 1920f to 1040f)) {
            assertFalse(HomeStandard.layout(stageHeight = height).beside)
            val room = width - 2f * HomeStandard.SIDE
            for ((name, em) in longTitles) {
                val drawn = em * HomeStandard.titleSize(name, compact = false)
                assertTrue("$name on $width x $height: $drawn px in $room", drawn <= room)
            }
        }
        assertTrue(17.424f * HomeStandard.titleSize("Star Wars Jedi: Fallen Order", compact = false) > HomeStandard.TITLE_MAX_BESIDE)
    }

    @Test
    fun besideTheTitleAndTheInfoRowFitTheBand() {
        // The band runs from the content area's top to the info gap above the focused ring; the box (≤ 200) holds the title's ink and a
        // logo's air, the two-line info row is centred on it, and neither leaves the band
        for (height in band) {
            val l = HomeStandard.layout(stageHeight = height)
            val top = statusBottom + ScreenInsets.GAP_TOP
            val bottom = HomeStandard.ringTop(height) - HomeStandard.INFO_RING_GAP
            val block = maxOf(l.titleBox, l.infoHeight)
            assertTrue("$height box ${l.titleBox}", l.titleBox >= HomeStandard.TITLE_NEED && l.titleBox <= HomeStandard.TITLE_BOX)
            assertEquals("$height info", HomeCompact.infoHeight(above = true), l.infoHeight, .001f)
            assertTrue("$height top ${l.titleTop} under $top", l.titleTop >= top - .01f)
            assertTrue("$height bottom ${l.titleTop + block} over $bottom", l.titleTop + block <= bottom + .01f)
            // The title box is centred in the band (the two-line info row, where taller, centred on the box)
            val boxTop = l.titleTop + (block - l.titleBox) / 2f
            assertEquals("$height centred", boxTop - top, bottom - (boxTop + l.titleBox), .01f)
        }
    }
}
