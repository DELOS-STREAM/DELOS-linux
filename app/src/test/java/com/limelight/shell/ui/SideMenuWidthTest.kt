package com.limelight.shell.ui

import com.limelight.shell.screens.sideLeadColumn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The side menu widens for its header's texts instead of shrinking them, up to its share of the stage (docs/DESIGN_SYSTEM.md L5). */
class SideMenuWidthTest {
    @Test
    fun shortTextsKeepTheUsualWidth() {
        assertEquals(680f, sideMenuWidth(need = 400f, stageWidth = 1920f), 0f)
    }

    @Test
    fun longTextsWidenTheMenuToFitThem() {
        // 700 for the card plus 40 padding on each side
        assertEquals(780f, sideMenuWidth(need = 700f, stageWidth = 1920f), 0f)
    }

    @Test
    fun theMenuNeverTakesMoreThanItsShareOfTheStage() {
        assertEquals(1920f * .6f, sideMenuWidth(need = 2000f, stageWidth = 1920f), .01f)
    }

    @Test
    fun aNarrowStageStillGetsTheUsualWidth() {
        assertEquals(680f, sideMenuWidth(need = 900f, stageWidth = 1000f), 0f)
    }

    /** Two equal columns, the first as wide as its text needs; one under the other where both do not fit. */
    @Test
    fun theReadingsShareTheCard() {
        assertEquals(256f, sideLeadColumn(room = 540f, lead = 200f, aside = 180f)!!, 0f)
        assertEquals("a long time", 320f, sideLeadColumn(room = 540f, lead = 320f, aside = 180f)!!, 0f)
        assertEquals("a long second one", 212f, sideLeadColumn(room = 540f, lead = 200f, aside = 300f)!!, 0f)
        assertNull(sideLeadColumn(room = 400f, lead = 200f, aside = 180f))
    }
}
