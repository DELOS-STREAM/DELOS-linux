package com.limelight.shell.ui

import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HyperspaceTimelineTest {
    @Test
    fun smootherstepClampsAndUsesTheQuinticCurve() {
        assertEquals(0f, HyperspaceTimeline.smootherstep(-1f), 0f)
        assertEquals(0f, HyperspaceTimeline.smootherstep(0f), 0f)
        assertEquals(.103515625f, HyperspaceTimeline.smootherstep(.25f), 1e-6f)
        assertEquals(.5f, HyperspaceTimeline.smootherstep(.5f), 1e-6f)
        assertEquals(.896484375f, HyperspaceTimeline.smootherstep(.75f), 1e-6f)
        assertEquals(1f, HyperspaceTimeline.smootherstep(1f), 0f)
        assertEquals(1f, HyperspaceTimeline.smootherstep(2f), 0f)
    }

    @Test
    fun theZoomOnlyEverGrowsAndSoDoesItsPace() {
        assertEquals(1f, HyperspaceTimeline.zoom(-1f), 0f)
        assertEquals(1f, HyperspaceTimeline.zoom(0f), 0f)
        val zooms = (0..1000).map { HyperspaceTimeline.zoom(it / 1000f) }
        val steps = zooms.zipWithNext { a, b -> b - a }
        assertTrue(steps.all { it >= 0f })
        assertTrue("it never slows down", steps.chunked(50) { it.sum() }.zipWithNext().all { (a, b) -> b > a })
        assertEquals(zooms.last(), HyperspaceTimeline.zoom(2f), 0f)
    }

    @Test
    fun informationFadesAwayBeforeTheApertureStarts() {
        assertEquals(1f, HyperspaceTimeline.infoAlpha(-1f), 0f)
        assertEquals(1f, HyperspaceTimeline.infoAlpha(0f), 0f)
        assertEquals(0f, HyperspaceTimeline.infoAlpha(HyperspaceConfig.INFO_FADE_END), 0f)
        assertEquals(0f, HyperspaceTimeline.infoAlpha(HyperspaceConfig.OPENS_AT), 0f)
        assertEquals(0f, HyperspaceTimeline.infoAlpha(1f), 0f)
        val alphas = (0..1000).map { HyperspaceTimeline.infoAlpha(it / 1000f) }
        assertTrue(alphas.all { it.isFinite() && it in 0f..1f })
        assertTrue(alphas.zipWithNext().all { (before, after) -> after <= before })
    }

    private val radii = (0..20).map { it * .05f }

    @Test
    fun nothingOfTheStreamShowsBeforeTheOpeningBegins() {
        for (opening in listOf(0f, HyperspaceConfig.INFO_FADE_END, HyperspaceConfig.OPENS_AT)) for (r in radii) assertEquals(1f, HyperspaceTimeline.cover(opening, r, WIDE), 0f)
        assertTrue("and then at once in the middle", HyperspaceTimeline.cover(HyperspaceConfig.OPENS_AT + .15f, 0f, WIDE) < 1f)
    }

    @Test
    fun thePictureOpensFromTheMiddleAndNeverCloses() {
        for (r in radii) {
            val covers = (0..1000).map { HyperspaceTimeline.cover(it / 1000f, r, WIDE) }
            assertTrue(covers.zipWithNext().all { (a, b) -> b <= a + 1e-6f })
        }
        for (step in 0..100) assertTrue(radii.map { HyperspaceTimeline.cover(step / 100f, it, WIDE) }.zipWithNext().all { (a, b) -> b >= a })
    }

    /** The last step to nothing must not be seen: the corner is clear by itself. */
    @Test
    fun theCornersAreClearWhenTheTunnelGoes() {
        for (aspect in listOf(WIDE, 9f / 16f, 1f, 32f / 9f)) assertTrue("$aspect", HyperspaceTimeline.cover(.999f, sqrt(aspect * aspect + 1f) / 2f, aspect) < .01f)
        assertEquals(0f, HyperspaceTimeline.cover(1f, 1f, WIDE), 0f)
    }

    @Test
    fun anOpeningThatIsNoNumberCoversEverything() {
        assertEquals(0f, HyperspaceTimeline.smootherstep(Float.NaN), 0f)
        assertEquals(1f, HyperspaceTimeline.zoom(Float.NaN), 0f)
        assertEquals(1f, HyperspaceTimeline.infoAlpha(Float.NaN), 0f)
        assertEquals(1f, HyperspaceTimeline.cover(Float.NaN, 0f, WIDE), 0f)
    }

    private companion object {
        const val WIDE = 16f / 9f
    }
}
