package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentAreaTest {
    @Test
    fun theGapsAreMeasuredFromTheBarsVisibleContent() {
        val area = contentArea(1080f, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
        // The mode pill's lowest pixel is 94 bar px from the top, the hint glyphs' tops 74 above the bottom (docs/DESIGN_SYSTEM.md L1,
        // owner 2026-12-14); the bars are zoomed by BarZoom
        assertEquals(Compact.STATUS_BAR - ScreenInsets.STATUS_BAR_INSET, 94f, 0f)
        assertEquals(Compact.HINT_BAR - ScreenInsets.HINT_BAR_INSET, 74f, 0f)
        assertEquals(94f * BarZoom.DEFAULT + ScreenInsets.GAP_TOP, area.top, .001f)
        assertEquals(74f * BarZoom.DEFAULT + ScreenInsets.GAP_BOTTOM, area.bottom, .001f)
    }

    @Test
    fun theCutoutComesOnTopOfTheVisibleInsets() {
        val area = contentArea(1080f, 30f, 20f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
        assertEquals(30f + (Compact.STATUS_BAR - ScreenInsets.STATUS_BAR_INSET) * BarZoom.DEFAULT + ScreenInsets.GAP_TOP, area.top, .001f)
        assertEquals(20f + (Compact.HINT_BAR - ScreenInsets.HINT_BAR_INSET) * BarZoom.DEFAULT + ScreenInsets.GAP_BOTTOM, area.bottom, .001f)
    }

    @Test
    fun aPagesOwnHintBarCountsItsLiftAndTheFocusReachComesOnTop() {
        // The tutorial and the benchmark: no status bar, their hint bar 24 above the edge; the benchmark's pill rings reach 7 px
        val area = contentArea(1080f, 0f, 0f, ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR, reach = 7f)
        assertEquals(ScreenInsets.GAP_TOP + 7f, area.top, 0f)
        assertEquals((24f + Compact.HINT_BAR - ScreenInsets.HINT_BAR_INSET) * BarZoom.DEFAULT + ScreenInsets.GAP_BOTTOM + 7f, area.bottom, .001f)
    }

    @Test
    fun aBarWithoutPillsLetsTheContentUpByWhatItCannotShow() {
        // The back button (68 centred in 104) stops 18 under the pills' line, the brand (40, its moon 1 past it) 31 (owner, 2026-12-19)
        val stage = StageMetrics(1f, stageHeight = 1080f)
        val pills = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).top
        assertEquals(pills - 8f * BarZoom.DEFAULT, stage.copy(barReach = BarReach.BACK).contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).top, .001f)
        assertEquals(pills - 21f * BarZoom.DEFAULT, stage.copy(barReach = BarReach.BRAND).contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).top, .001f)
        // Nothing below the bar moves, nor a page without the bar
        assertEquals(stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).bottom,
            stage.copy(barReach = BarReach.BRAND).contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).bottom, 0f)
        assertEquals(ScreenInsets.GAP_TOP, stage.copy(barReach = BarReach.BRAND).contentArea(ScreenHeader.EDGE, ScreenFooter.EDGE).top, 0f)
    }

    @Test
    fun aBlockFitsOnlyWithItsFullGaps() {
        val area = contentArea(722f, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
        assertTrue(area.fits(area.height))
        assertFalse(area.fits(area.height + 1f))
    }
}
