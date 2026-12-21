package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The side menu's one style decision: the edge panel or the floating box (a port of DELOS for Apple's `SideMenuStyleTests`,
 * `VisualHomeTests.swift`). Window sizes are dp, as Apple's are points; the stage comes from [StagePlanner] as the shell plans it.
 */
class SideMenuStyleTest {
    private fun stage(widthDp: Float, heightDp: Float, safe: StageInsets = StageInsets.None): StageMetrics =
        StagePlanner.plan(widthDp, heightDp).let { StageMetrics(it.dpPerPx, it.stageWidth, it.stageHeight, it.shape, safe) }

    @Test
    fun theEdgePanelIsDockedLeftAndFullHeightAt680StagePixels() {
        // Windows too small for the box: phones, a foldable folded, a narrow split screen
        for ((w, h) in listOf(932f to 430f, 678f to 466f, 956f to 440f, 320f to 700f)) {
            val s = stage(w, h)
            val style = SideMenuStyle.of(tv = false, stage = s)
            assertEquals("$w x $h", SideMenuStyle.EDGE, style)
            val frame = style.frame(s, need = 0f)
            assertEquals(0f, frame.left, 0f)
            assertEquals(0f, frame.top, 0f)
            assertEquals(680f, frame.width, 0f)
            assertEquals(s.stageHeight, frame.height, 0f)
            assertEquals(0f, style.cornerRadius, 0f)
        }
    }

    @Test
    fun theEdgePanelReachesUnderTheCutoutAndEndsOnACompactStagesHintBar() {
        val s = stage(932f, 430f, StageInsets(left = 59f, bottom = 21f))
        val frame = SideMenuStyle.EDGE.frame(s, need = 0f, bottomReserve = 120f)
        assertEquals(0f, frame.left, 0f)
        assertEquals(680f + 59f, frame.width, 0f)
        assertEquals(s.stageHeight - 120f, frame.height, 0f)
    }

    @Test
    fun theBoxFloatsWithTheSameGapOnThreeSidesMeasuredOnTheScreen() {
        // A cutout on one edge must not make that gap larger than the others
        val safes = listOf(StageInsets(top = 24f, bottom = 20f), StageInsets(bottom = 28f), StageInsets(left = 20f, top = 24f, right = 20f, bottom = 20f))
        for ((w, h) in listOf(2752f to 2064f, 2064f to 2752f, 1920f to 1080f)) {
            for (safe in safes) {
                val s = stage(w, h, safe)
                val style = SideMenuStyle.of(tv = false, stage = s)
                assertEquals("$w x $h", SideMenuStyle.BOX, style)
                val frame = style.frame(s, need = 0f)
                assertEquals(680f, frame.width, 0f)
                val bottom = s.stageHeight - frame.bottom
                assertEquals(frame.left, frame.top, 1e-3f)
                assertEquals(frame.top, bottom, 1e-3f)
                // Clear of every cutout, by the inset at least
                val least = SideMenuStyle.BOX_INSET - 1e-3f
                assertTrue(frame.left - safe.left >= least && frame.top - safe.top >= least && bottom - safe.bottom >= least)
                assertEquals(40f, style.cornerRadius, 0f)
            }
        }
    }

    @Test
    fun theBoxIsForALargeWindowAndTheTvOnly() {
        val wide = stage(1920f, 1080f)
        val phone = stage(932f, 430f)
        val narrow = stage(320f, 700f)
        assertEquals(SideMenuStyle.BOX, SideMenuStyle.of(tv = true, stage = wide))
        assertEquals(SideMenuStyle.BOX, SideMenuStyle.of(tv = true, stage = phone))
        assertEquals(SideMenuStyle.BOX, SideMenuStyle.of(tv = false, stage = wide))
        assertEquals(SideMenuStyle.EDGE, SideMenuStyle.of(tv = false, stage = narrow))
        assertEquals(SideMenuStyle.EDGE, SideMenuStyle.of(tv = false, stage = phone))
    }

    /** The window decides, not the device: a foldable's outer display is a phone's window, its inner display a tablet's. */
    @Test
    fun aFoldableGetsTheEdgePanelFoldedAndTheBoxUnfolded() {
        assertEquals(SideMenuStyle.EDGE, SideMenuStyle.of(tv = false, stage = stage(678f, 466f)))
        assertEquals(SideMenuStyle.BOX, SideMenuStyle.of(tv = false, stage = stage(951f, 669f)))
        assertEquals(SideMenuStyle.BOX, SideMenuStyle.of(tv = false, stage = stage(683f, 1032f)))
        assertEquals(SideMenuStyle.BOX, SideMenuStyle.of(tv = false, stage = stage(1133f, 744f)))
        assertEquals(SideMenuStyle.EDGE, SideMenuStyle.of(tv = false, stage = stage(956f, 440f)))
    }

    @Test
    fun aLargeWindowWithANarrowStageKeepsTheEdgePanel() {
        // 600 dp on its shorter side (a tablet's portrait split screen), but a stage under the compact width: no room to float
        val s = stage(600f, 1000f)
        assertTrue(SideMenuStyle.largeWindow(s))
        assertTrue(s.stageWidth < StagePlanner.COMPACT_STAGE_WIDTH)
        assertEquals(SideMenuStyle.EDGE, SideMenuStyle.of(tv = false, stage = s))
    }

    @Test
    fun aTvStageKeepsTheBoxInsideItsOverscanMargin() {
        val safe = StageInsets(96f, 54f, 96f, 54f)
        val s = stage(960f, 540f, safe)
        val frame = SideMenuStyle.of(tv = true, stage = s).frame(s, need = 0f)
        assertTrue(frame.left > safe.left && frame.top > safe.top && frame.bottom < s.stageHeight - safe.bottom)
    }

    @Test
    fun theBoxWidensForItsHeaderAsTheEdgePanelDoesButWithoutTheCutout() {
        val s = stage(1920f, 1080f, StageInsets(left = 60f))
        assertEquals(780f, SideMenuStyle.BOX.frame(s, need = 700f).width, 0f)
        assertEquals(780f + 60f, SideMenuStyle.EDGE.frame(s, need = 700f).width, 0f)
    }

    @Test
    fun aCompactStagesBoxEndsAboveItsHintBar() {
        val s = stage(1920f, 1080f)
        val frame = SideMenuStyle.BOX.frame(s, need = 0f, bottomReserve = 120f)
        assertEquals(s.stageHeight - 120f - SideMenuStyle.BOX_INSET, frame.bottom, 1e-3f)
        assertEquals(SideMenuStyle.gap(s.safe), frame.top, 0f)
    }
}
