package com.limelight.shell.screens

import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.contentArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The benchmark's running page on short stages (audit P1 #19, prototype `build/audit-protos/benchmark` variant A): the orbit scales
 * 0.5–1 so the kicker, the step row, the bar and the percentage keep their size inside the content area. Texts are Figtree lines
 * (1.2 em) at the interface size.
 */
class BenchmarkRunningFitTest {
    private val scales = listOf(1f, 1.2f, 1.3f)

    private fun area(height: Float, s: Float) =
        contentArea(height, s, 0f, 0f, ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR, FocusSpacing.PILL.reach(PILL_HEIGHT)).height

    private fun rest(s: Float) = BenchmarkRunning.rest(kicker = 26f * 1.2f * s, stepRow = 32f * 1.2f * s, percent = 22f * 1.2f * s)

    private fun scale(height: Float, s: Float) = runningOrbitScale(area(height, s), rest(s))

    @Test
    fun theOrbitScalesOnShortStages() {
        val expected = mapOf(721.6f to listOf(.61f, .54f, .50f), 830.7f to listOf(.82f, .76f, .72f))
        for ((height, want) in expected) for ((i, s) in scales.withIndex()) {
            assertEquals("$height at $s", want[i], scale(height, s), .015f)
        }
        assertEquals(.97f, scale(956.8f, 1.3f), .01f)
    }

    @Test
    fun standardShapesKeepTodaysOrbit() {
        for (s in scales) {
            assertEquals(1f, scale(1080f, s))
            assertEquals(1f, scale(1200f, s))
            assertEquals(1f, scale(1050.7f, s))
            assertEquals(1f, scale(1089f, s))
        }
        assertEquals(1f, scale(956.8f, 1f))
        assertEquals(1f, scale(956.8f, 1.2f))
    }

    @Test
    fun theColumnStaysInsideTheArea() {
        for (height in listOf(1080f, 1050.7f, 956.8f, 830.7f, 721.6f, 1089f)) for (s in scales) {
            val column = BenchmarkRunning.ORBIT * scale(height, s) + rest(s)
            assertTrue("$height at $s: $column", column <= area(height, s) + .01f)
        }
    }
}
