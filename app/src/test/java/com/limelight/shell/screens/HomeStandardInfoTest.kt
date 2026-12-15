package com.limelight.shell.screens

import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.ScreenInsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 16:9 home: the logo is centred between the status bar and the info row, and the row keeps its distance from the focused cover's ring;
 * where that box is lower than the title, the title and the info row share one band (variant B).
 */
class HomeStandardInfoTest {
    private val scales = listOf(1f, 1.05f, 1.1f, 1.15f, 1.2f, 1.3f)

    @Test
    fun theFocusedRingEndsAtTheContentAreasBottom() {
        // The covers (90 px under the row's top, 450 high) and their focused ring end 56 px above the hint glyphs (docs/DESIGN_SYSTEM.md L1),
        // which grows with the interface scale and stands on the cutout
        val ring = HomeCompact.ringReach(HomeCompact.COVER_HEIGHT)
        assertEquals(1080f - (Compact.HINT_BAR - ScreenInsets.HINT_BAR_INSET) - ScreenInsets.GAP_BOTTOM, HomeStandard.rowTop(1f) + HomeStandard.ROW_PAD + HomeCompact.COVER_HEIGHT + ring, .001f)
        assertEquals(1080f - (Compact.HINT_BAR - ScreenInsets.HINT_BAR_INSET) * 1.15f - ScreenInsets.GAP_BOTTOM, HomeStandard.rowTop(1.15f) + HomeStandard.ROW_PAD + HomeCompact.COVER_HEIGHT + ring, .001f)
        assertEquals(HomeStandard.rowTop(1f) - 30f, HomeStandard.rowTop(1f, safeBottom = 30f), .001f)
    }

    @Test
    fun theRowKeepsItsDistanceFromTheBottomOnATallerStage() {
        // A 4:3 stage is 1920 x 1440: the row moves down by the extra 360 px, so the covers end as far above the bottom as at 1080
        assertEquals(HomeStandard.rowTop(1f) + 360f, HomeStandard.rowTop(1f, 1440f), .001f)
        assertEquals(1440f - HomeStandard.rowTop(1f, 1440f), 1080f - HomeStandard.rowTop(1f), .001f)
        // The title box keeps its size and the info row stays the same distance above the covers
        val tall = HomeStandard.layout(1f, stageHeight = 1440f)
        val wide = HomeStandard.layout(1f)
        assertEquals(200f, tall.titleBox, 0f)
        assertEquals(HomeStandard.infoTop(1f) + 360f, HomeStandard.infoTop(1f, 1440f), .001f)
        assertEquals(wide.infoHeight, tall.infoHeight, 0f)
    }

    @Test
    fun aLowerWideStageMovesTheRowUpAndKeepsTheTitleClearOfTheBar() {
        // A 2608 x 1200 phone is a 2205 x 1015 stage: the full-size covers end as far above the bottom as at 1080, and the title
        // box shrinks before it would touch the status bar or the row
        for (scale in scales) {
            assertEquals("scale $scale", 1015f - HomeStandard.rowTop(scale, 1015f), 1080f - HomeStandard.rowTop(scale), .001f)
            val l = HomeStandard.layout(scale, stageHeight = 1015f)
            assertTrue("scale $scale gap ${l.titleGap}", l.titleGap >= ScreenInsets.GAP_TOP - .01f)
            assertTrue("scale $scale box ${l.titleBox}", l.titleBox > 0f)
        }
    }

    @Test
    fun theLogoIsCentredWithTheLeastAirAboveAndUnder() {
        for (scale in scales) {
            val l = HomeStandard.layout(scale)
            if (l.beside) continue
            val statusBottom = (Compact.STATUS_BAR - ScreenInsets.STATUS_BAR_INSET) * scale
            // Centred: the same gap from the status bar to the box and from the box to the row
            assertEquals("scale $scale", l.titleTop - statusBottom, l.titleGap, .01f)
            assertEquals("scale $scale row", HomeStandard.infoTop(scale), l.titleTop + l.titleBox + l.titleGap, .01f)
            // The logo's box keeps the content area's gap from the bar (L1) and, centred, from the row
            assertTrue("scale $scale box to the bar ${l.titleGap}", l.titleGap >= ScreenInsets.GAP_TOP - .01f)
            assertTrue("scale $scale gap ${l.titleGap}", l.titleGap >= HomeCompact.GAP_TITLE - .01f)
        }
    }

    /**
     * The logo's box gives up what the content area's gaps take: at 1080 it is 144 at interface scale 1 and shrinks with every step of it
     * (a layout variant is needed there, docs/DESIGN_SYSTEM.md L6); the 4:3 stage keeps the full 200 at every scale.
     */
    @Test
    fun theLogoKeepsItsFullSizeWhereTheRoomHoldsItAndTheGaps() {
        assertEquals(144.15f, HomeStandard.layout(1f).titleBox, .01f)
        for (scale in scales) {
            val l = HomeStandard.layout(scale)
            if (!l.beside) assertEquals("scale $scale", minOf(200f, HomeStandard.infoTop(scale) - (Compact.STATUS_BAR - ScreenInsets.STATUS_BAR_INSET) * scale - 2f * ScreenInsets.GAP_TOP), l.titleBox, .01f)
            assertEquals("scale $scale 4:3", 200f, HomeStandard.layout(scale, stageHeight = 1440f).titleBox, 0f)
        }
        assertEquals(180f, HomeStandard.LOGO_HEIGHT, 0f)
    }

    @Test
    fun theInfoRowClearsTheFocusedRing() {
        for (scale in scales) {
            val l = HomeStandard.layout(scale)
            if (l.beside) continue
            val clearance = HomeStandard.ringTop(scale) - (HomeStandard.infoTop(scale) + l.infoHeight)
            assertTrue("scale $scale clearance $clearance", clearance >= HomeCompact.GAP_CHIPS)
            assertEquals(44f * scale, l.infoHeight, .01f)
        }
    }

    @Test
    fun aCutoutShrinksTheBoxOnlyWhenTheRoomIsUsedUp() {
        val l = HomeStandard.layout(1.3f, safeTop = 40f)
        assertTrue("box ${l.titleBox}", l.titleBox < 200f && l.titleBox > 0f)
        assertEquals(ScreenInsets.GAP_TOP, l.titleGap, .01f)
    }

    /** Stage heights of the shapes the home runs on at full size (the width does not change the home's heights). */
    private val wide = 1080f
    private val low = 1005f // 20:9, 2233 × 1005
    private val tall = listOf(1200f, 1440f) // 16:10, 4:3

    @Test
    fun todaysLayoutStaysWhereItsBoxHoldsTheTitle() {
        // 16:9 at 100 % (box 144, the title needs 100) is today's home, unchanged; 16:10 and 4:3 keep it at every size
        assertFalse(HomeStandard.layout(1f).beside)
        for (scale in listOf(1f, 1.2f, 1.3f)) for (height in tall) {
            val l = HomeStandard.layout(scale, stageHeight = height)
            assertFalse("$height at $scale", l.beside)
            assertTrue("$height at $scale box ${l.titleBox}", l.titleBox >= HomeStandard.titleNeed(scale))
        }
    }

    @Test
    fun theTitleGoesBesideTheInfoRowWhereItsBoxCutsIt() {
        // 16:9 at 120 % (box 102, the title needs 116: the "g" was cut) and 130 %; 20:9 at every size (box 69 / 27 / 6)
        val todayBox = minOf(200f, HomeStandard.infoTop(1.2f) - (Compact.STATUS_BAR - ScreenInsets.STATUS_BAR_INSET) * 1.2f - 2f * ScreenInsets.GAP_TOP)
        assertEquals(101.8f, todayBox, .1f)
        assertTrue(todayBox < HomeStandard.titleNeed(1.2f))
        for ((height, scale) in listOf(wide to 1.2f, wide to 1.3f, low to 1f, low to 1.2f, low to 1.3f)) {
            assertTrue("$height at $scale", HomeStandard.layout(scale, stageHeight = height).beside)
        }
    }

    @Test
    fun besideTheTitleAndTheInfoRowFitTheBand() {
        // The band runs from the content area's top to the info gap above the focused ring; the box (≤ 200) holds the title's ink and a
        // logo's air, the two-line info row is centred on it, and neither leaves the band (20:9 at 130 % has about 3 px to spare)
        for ((height, scale) in listOf(wide to 1.2f, wide to 1.3f, low to 1f, low to 1.2f, low to 1.3f)) {
            val l = HomeStandard.layout(scale, stageHeight = height)
            val top = (Compact.STATUS_BAR - ScreenInsets.STATUS_BAR_INSET) * scale + ScreenInsets.GAP_TOP
            val bottom = HomeStandard.ringTop(scale, height) - HomeStandard.INFO_RING_GAP
            val block = maxOf(l.titleBox, l.infoHeight)
            assertTrue("$height at $scale box ${l.titleBox}", l.titleBox >= HomeStandard.titleNeed(scale) && l.titleBox <= HomeStandard.TITLE_BOX)
            assertEquals("$height at $scale info", HomeCompact.infoHeight(scale, above = true), l.infoHeight, .001f)
            assertTrue("$height at $scale top ${l.titleTop} under $top", l.titleTop >= top - .01f)
            assertTrue("$height at $scale bottom ${l.titleTop + block} over $bottom", l.titleTop + block <= bottom + .01f)
            // Centred in the band
            assertEquals("$height at $scale centred", l.titleTop - top, bottom - (l.titleTop + block), .01f)
        }
    }
}
