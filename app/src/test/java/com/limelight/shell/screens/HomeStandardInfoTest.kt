package com.limelight.shell.screens

import com.limelight.shell.ui.Compact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 16:9 home: the logo is centred between the status bar and the info row, and the row keeps its distance from the focused cover's ring. */
class HomeStandardInfoTest {
    private val scales = listOf(1f, 1.05f, 1.1f, 1.15f, 1.2f, 1.3f)

    @Test
    fun theRowKeepsThePrototypesNumbers() {
        assertEquals(430f, HomeStandard.rowTop(1f), 0f)
        assertEquals(430f - .15f * 92f, HomeStandard.rowTop(1.15f), .001f)
    }

    @Test
    fun theRowKeepsItsDistanceFromTheBottomOnATallerStage() {
        // A 4:3 stage is 1920 x 1440: the row moves down by the extra 360 px, so the covers end as far above the bottom as at 1080
        assertEquals(430f + 360f, HomeStandard.rowTop(1f, 1440f), 0f)
        assertEquals(1440f - HomeStandard.rowTop(1f, 1440f), 1080f - HomeStandard.rowTop(1f), 0f)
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
            assertTrue("scale $scale gap ${l.titleGap}", l.titleGap >= HomeCompact.GAP_STATUS - .01f)
            assertTrue("scale $scale box ${l.titleBox}", l.titleBox > 0f)
        }
    }

    @Test
    fun theLogoIsCentredWithTheLeastAirAboveAndUnder() {
        for (scale in scales) {
            val l = HomeStandard.layout(scale)
            val statusBottom = Compact.STATUS_BAR * scale
            // Centred: the same gap from the status bar to the box and from the box to the row
            assertEquals("scale $scale", l.titleTop - statusBottom, l.titleGap, .01f)
            assertEquals("scale $scale row", HomeStandard.infoTop(scale), l.titleTop + l.titleBox + l.titleGap, .01f)
            // The logo (180 high, 10 px of air in its box) keeps at least 16 from the bar and from the row
            assertTrue("scale $scale logo to the bar ${l.titleGap + HomeStandard.LOGO_PAD}", l.titleGap + HomeStandard.LOGO_PAD >= HomeCompact.GAP_STATUS)
            assertTrue("scale $scale gap ${l.titleGap}", l.titleGap >= HomeCompact.GAP_TITLE - .01f)
        }
    }

    @Test
    fun theLogoKeepsItsFullSizeAtEveryInterfaceScale() {
        for (scale in scales) assertEquals("scale $scale", 200f, HomeStandard.layout(scale).titleBox, 0f)
        assertEquals(180f, HomeStandard.LOGO_HEIGHT, 0f)
    }

    @Test
    fun theInfoRowClearsTheFocusedRing() {
        for (scale in scales) {
            val l = HomeStandard.layout(scale)
            val clearance = HomeStandard.ringTop(scale) - (HomeStandard.infoTop(scale) + l.infoHeight)
            assertTrue("scale $scale clearance $clearance", clearance >= HomeCompact.GAP_CHIPS)
            assertEquals(44f * scale, l.infoHeight, .01f)
        }
    }

    @Test
    fun aCutoutShrinksTheBoxOnlyWhenTheRoomIsUsedUp() {
        val l = HomeStandard.layout(1.3f, safeTop = 40f)
        assertTrue("box ${l.titleBox}", l.titleBox < 200f && l.titleBox > 0f)
        assertEquals(HomeCompact.GAP_STATUS, l.titleGap, .01f)
    }
}
