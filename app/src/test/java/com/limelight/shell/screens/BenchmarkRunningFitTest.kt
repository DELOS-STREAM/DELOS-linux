package com.limelight.shell.screens

import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.TestPanels
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The benchmark's running page on short stages (audit P1 #19, prototype `build/audit-protos/benchmark` variant A): the orbit scales
 * 0.5–1 so the kicker, the step row, the bar and the percentage keep their size inside the content area. Texts are Figtree lines
 * (1.2 em) in stage px.
 */
class BenchmarkRunningFitTest {
    private fun area(height: Float) =
        contentArea(height, 0f, 0f, ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR, FocusSpacing.PILL.reach(PILL_HEIGHT)).height

    private val rest = BenchmarkRunning.rest(kicker = 26f * 1.2f, stepRow = 32f * 1.2f, percent = 22f * 1.2f)

    private fun scale(height: Float) = runningOrbitScale(area(height), rest)

    @Test
    fun theOrbitScalesOnShortStages() {
        // The zoomed bars leave the Pocket Micro's orbit at .58
        assertEquals(.58f, scale(TestPanels.MICRO.plan().stageHeight), .015f)
        assertEquals(.79f, scale(TestPanels.RETROID_MINI.plan().stageHeight), .015f)
    }

    @Test
    fun standardShapesKeepTodaysOrbit() {
        for (panel in TestPanels.STANDARD + TestPanels.SQUARE + TestPanels.THOR) assertEquals("$panel", 1f, scale(panel.plan().stageHeight))
    }

    @Test
    fun theColumnStaysInsideTheAreaOnEveryShapeAtEveryInterfaceSize() {
        for (panel in TestPanels.ALL) for (size in TestPanels.SIZES) {
            val height = panel.plan(size).stageHeight
            val scale = scale(height)
            assertTrue("$panel at $size: scale $scale", scale >= .5f)
            val column = BenchmarkRunning.ORBIT * scale + rest
            assertTrue("$panel at $size ($height high): $column", column <= area(height) + .01f)
        }
    }
}
