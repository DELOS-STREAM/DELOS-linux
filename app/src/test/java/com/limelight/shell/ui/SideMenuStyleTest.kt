package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the side menu's one box stands. Window sizes are dp; the stage comes from [StagePlanner] as the shell plans it. */
class SideMenuStyleTest {
    private fun stage(widthDp: Float, heightDp: Float, safe: StageInsets = StageInsets.None): StageMetrics =
        StagePlanner.plan(widthDp, heightDp).let { StageMetrics(it.dpPerPx, it.stageWidth, it.stageHeight, it.shape, safe) }

    @Test fun theBoxFloatsWithTheSameGapOnThreeSidesOfEveryWindow() {
        val safes = listOf(StageInsets.None, StageInsets(top = 24f, bottom = 20f), StageInsets(bottom = 28f), StageInsets(left = 20f, top = 24f, right = 20f, bottom = 20f))
        for ((w, h) in listOf(2752f to 2064f, 2064f to 2752f, 1920f to 1080f, 932f to 430f, 678f to 466f, 320f to 700f, 600f to 1000f)) for (safe in safes) {
            val s = stage(w, h, safe)
            val frame = SideMenuStyle.frame(s, need = 0f)
            assertEquals("$w x $h", 680f, frame.width, 0f)
            val bottom = s.stageHeight - frame.bottom
            assertEquals(frame.left, frame.top, 1e-3f)
            assertEquals(frame.top, bottom, 1e-3f)
            val least = SideMenuStyle.INSET - 1e-3f
            assertTrue(frame.left - safe.left >= least && frame.top - safe.top >= least && bottom - safe.bottom >= least)
            assertTrue(frame.right <= s.stageWidth - least - safe.right)
        }
    }

    @Test fun aCutoutOnTheLeftMovesTheBoxAsideButCostsNoHeight() {
        val s = stage(932f, 430f, StageInsets(left = 140f, bottom = 21f))
        val frame = SideMenuStyle.frame(s, need = 0f)
        assertEquals(188f, frame.left, 0f)
        assertEquals(69f, frame.top, 0f)
        assertEquals(s.stageHeight - 2 * 69f, frame.height, 1e-3f)
    }

    @Test fun aTvStageKeepsTheBoxInsideItsOverscanMargin() {
        val safe = StageInsets(96f, 54f, 96f, 54f)
        val s = stage(960f, 540f, safe)
        val frame = SideMenuStyle.frame(s, need = 0f)
        assertTrue(frame.left > safe.left && frame.top > safe.top && frame.bottom < s.stageHeight - safe.bottom)
    }

    @Test fun theBoxWidensForItsHeaderAsFarAsTheStageLeavesRoom() {
        assertEquals(780f, SideMenuStyle.frame(stage(1920f, 1080f, StageInsets(left = 60f)), need = 700f).width, 0f)
        val narrow = StageMetrics(1f, 760f, 1400f, stage(320f, 700f).shape, StageInsets.None)
        assertEquals(760f - 2 * 48f, SideMenuStyle.frame(narrow, need = 700f).width, 0f)
    }

    @Test fun aCompactStagesBoxEndsAboveItsHintBar() {
        val s = stage(1920f, 1080f)
        val frame = SideMenuStyle.frame(s, need = 0f, bottomReserve = 120f)
        assertEquals(s.stageHeight - 120f - SideMenuStyle.INSET, frame.bottom, 1e-3f)
        assertEquals(SideMenuStyle.INSET, frame.top, 0f)
    }

    /** A half transparent layer cuts off what lies outside it: the box stood 48 px too narrow until its fade ended, then its edge jumped. */
    @Test fun theLayerTheBoxFadesInHoldsTheWholeBoxAndItsBlur() {
        for (s in listOf(stage(1920f, 1080f), stage(932f, 430f, StageInsets(left = 140f, bottom = 21f)), stage(960f, 540f, StageInsets(96f, 54f, 96f, 54f)))) {
            val frame = SideMenuStyle.frame(s, need = 700f)
            val layer = SideMenuStyle.layer(frame)
            assertTrue(layer.left <= frame.left - SideMenuStyle.BLUR && layer.top <= frame.top - SideMenuStyle.BLUR)
            assertTrue(layer.right >= frame.right + SideMenuStyle.BLUR && layer.bottom >= frame.bottom + SideMenuStyle.BLUR)
        }
    }
}
