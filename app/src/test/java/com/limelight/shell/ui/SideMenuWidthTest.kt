package com.limelight.shell.ui

import com.limelight.shell.screens.sideMenuEyebrow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The side menu widens for its header's texts instead of shrinking them, up to its share of the stage (docs/DESIGN_SYSTEM.md L5). */
class SideMenuWidthTest {
    @Test
    fun shortTextsKeepTheUsualWidth() {
        assertEquals(680f, sideMenuWidth(need = 400f, stageWidth = 1920f, safeLeft = 0f), 0f)
    }

    @Test
    fun longTextsWidenTheMenuToFitThem() {
        // 700 for the card plus 40 padding on each side
        assertEquals(780f, sideMenuWidth(need = 700f, stageWidth = 1920f, safeLeft = 0f), 0f)
    }

    @Test
    fun theMenuNeverTakesMoreThanItsShareOfTheStage() {
        assertEquals(1920f * .6f, sideMenuWidth(need = 2000f, stageWidth = 1920f, safeLeft = 0f), .01f)
    }

    @Test
    fun aNarrowStageStillGetsTheUsualWidth() {
        assertEquals(680f, sideMenuWidth(need = 900f, stageWidth = 1000f, safeLeft = 0f), 0f)
    }

    @Test
    fun theCutoutIsAddedOnTop() {
        assertEquals(780f + 60f, sideMenuWidth(need = 700f, stageWidth = 1920f, safeLeft = 60f), 0f)
    }

    /** The panel stops growing on a small stage: only the capitals over the two values give way, never under their design size. */
    @Test
    fun theCardsCapitalsGiveWayWhereThePanelCannotGrow() {
        assertNull(sideMenuEyebrow(size = 25f, width = 500f, over = -20f))
        assertEquals(20f, sideMenuEyebrow(size = 25f, width = 500f, over = 100f)!!, .001f)
        assertEquals(14f, sideMenuEyebrow(size = 25f, width = 500f, over = 400f)!!, 0f)
    }
}
