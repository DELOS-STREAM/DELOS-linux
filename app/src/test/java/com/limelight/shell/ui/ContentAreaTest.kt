package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentAreaTest {
    @Test
    fun theGapsAreMeasuredFromTheBarsVisibleContent() {
        val area = contentArea(1080f, 1f, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
        // The mode pill's lowest pixel is 94 from the top, the hint glyphs' tops at 1006 (docs/DESIGN_SYSTEM.md L1, owner 2026-12-14)
        assertEquals(Compact.STATUS_BAR - ScreenInsets.STATUS_BAR_INSET, 94f, 0f)
        assertEquals(1080f - (Compact.HINT_BAR - ScreenInsets.HINT_BAR_INSET), 1006f, 0f)
        assertEquals(94f + ScreenInsets.GAP_TOP, area.top, 0f)
        assertEquals((1080f - 1006f) + ScreenInsets.GAP_BOTTOM, area.bottom, 0f)
    }

    @Test
    fun theVisibleInsetsZoomWithTheInterfaceScaleAndTheCutoutComesOnTop() {
        for (scale in listOf(1.15f, 1.3f)) {
            val area = contentArea(1080f, scale, 30f, 20f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
            assertEquals(30f + (Compact.STATUS_BAR - ScreenInsets.STATUS_BAR_INSET) * scale + ScreenInsets.GAP_TOP, area.top, .001f)
            assertEquals(20f + (Compact.HINT_BAR - ScreenInsets.HINT_BAR_INSET) * scale + ScreenInsets.GAP_BOTTOM, area.bottom, .001f)
        }
    }

    @Test
    fun aPagesOwnHintBarCountsItsLiftAndTheFocusReachComesOnTop() {
        // The tutorial and the benchmark: no status bar, their hint bar 24 above the edge; the benchmark's pill rings reach 7 px
        val area = contentArea(1080f, 1f, 0f, 0f, ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR, reach = 7f)
        assertEquals(ScreenInsets.GAP_TOP + 7f, area.top, 0f)
        assertEquals(24f + (Compact.HINT_BAR - ScreenInsets.HINT_BAR_INSET) + ScreenInsets.GAP_BOTTOM + 7f, area.bottom, 0f)
    }

    @Test
    fun aBlockFitsOnlyWithItsFullGaps() {
        val area = contentArea(722f, 1f, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
        assertTrue(area.fits(area.height))
        assertFalse(area.fits(area.height + 1f))
    }
}
