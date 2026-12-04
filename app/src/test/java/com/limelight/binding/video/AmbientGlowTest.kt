package com.limelight.binding.video

import com.limelight.ui.VideoFit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min

/**
 * Ambient mode's Glow per slice (the approved prototype's `renderGlow` with the tuned values of DELOS for Apple a51d92bf/e40720ac): smoothing
 * over time, black gaps, merging lights. The numbers are DELOS for Apple's AmbientGlowTests.
 */
class AmbientGlowTest {
    private val dark = floatArrayOf(0.03f, 0.03f, 0.04f)
    private val white = floatArrayOf(1f, 1f, 1f)

    /** An edge of [count] dark slices with [bright] ones in [colour]. */
    private fun edge(count: Int, bright: Set<Int>, colour: FloatArray = white) =
        FloatArray(count * 3) { (if (it / 3 in bright) colour else dark)[it % 3] }

    private fun run(glow: AmbientGlow, profiles: List<FloatArray>, seconds: Float, step: Float = 0.05f) =
        repeat(Math.round(seconds / step)) { glow.step(profiles, step) }

    @Test fun darkSlicesGiveNoLightSoTheBarsStayBlackBetweenLights() {
        val glow = AmbientGlow(64)
        val profile = edge(64, setOf(10, 40))
        run(glow, listOf(profile, profile), 2f)
        val envelope = glow.edges[0].envelope
        assertTrue(envelope[10] > 0.25f && envelope[40] > 0.25f)
        // The neighbour kernel reaches one slice; two away and beyond it is exactly dark
        for (i in listOf(0, 8, 12, 25, 38, 42, 63)) assertEquals("slice $i", 0f, envelope[i])
    }

    @Test fun aDimEdgeGivesNoLightAndABrightSliceStandsOut() {
        val grey = FloatArray(36 * 3) { 0.15f }
        assertTrue(AmbientGlow.weights(grey).all { it == 0f })
        assertTrue(AmbientGlow.weights(edge(36, setOf(5))).max() > 0.2f)
    }

    @Test fun brightNeighboursMergeIntoOneLightAndDistantOnesLeaveAGap() {
        val glow = AmbientGlow(64)
        val profile = edge(64, setOf(20, 21, 50))
        run(glow, listOf(profile, profile), 2f)
        val edge = glow.edges[0]
        val slice = 30f
        // The light along the edge line: every lobe's falloff at that distance, added
        fun light(x: Float): Float = (0 until 64).fold(0f) { sum, i ->
            if (edge.envelope[i] < AmbientGlow.VISIBLE) return@fold sum
            val lobe = AmbientGlow.lobe(i, edge.envelope[i], edge.flare[i], 0f, AmbientGlow.SEED_FIRST, slice, 200f)
            sum + lobe.intensity * AmbientGlow.falloff(abs(x - (i + 0.5f) * slice) / lobe.halfWidth)
        }
        // Between the two neighbours the light is as strong as on them: one light, not two
        assertTrue(light(21 * slice) >= 0.9f * light(20.5f * slice))
        // Halfway to the distant light it is dark
        assertEquals(0f, light(35.5f * slice))
        assertTrue(light(50.5f * slice) > 0.3f)
    }

    @Test fun theStrengthRisesFastAndFadesSlowly() {
        val glow = AmbientGlow(36)
        val lit = edge(36, setOf(18))
        val dark = edge(36, emptySet())
        glow.step(listOf(lit, lit), 0f)
        val target = AmbientGlow.weights(lit)[18]
        // Attack: 150 ms is one time constant of the envelope (the samples are already lit)
        run(glow, listOf(lit, lit), 0.15f)
        assertEquals(target * (1 - exp(-1f)), glow.edges[0].envelope[18], 0.02f)
        run(glow, listOf(lit, lit), 3f)
        val full = glow.edges[0].envelope[18]
        // Decay: after 150 ms of a dark edge most of the light is still there (700 ms decay, 300 ms sample smoothing)
        run(glow, listOf(dark, dark), 0.15f)
        assertTrue(glow.edges[0].envelope[18] > 0.85f * full)
        run(glow, listOf(dark, dark), 6f)
        assertTrue(glow.edges[0].envelope[18] < 0.01f)
    }

    @Test fun aSuddenRiseFlaresAndTheFlareFades() {
        val glow = AmbientGlow(36)
        val lit = edge(36, setOf(9))
        val dark = edge(36, emptySet())
        glow.step(listOf(dark, dark), 0.05f)
        run(glow, listOf(lit, lit), 0.2f)
        assertTrue(glow.edges[0].flare[9] > 0.1f)
        run(glow, listOf(lit, lit), 5f)
        assertTrue(glow.edges[0].flare[9] < 0.01f)
    }

    @Test fun theStepsDoNotDependOnTheFrameRate() {
        val sixty = AmbientGlow(36)
        val thirty = AmbientGlow(36)
        val start = edge(36, setOf(3))
        val next = edge(36, setOf(3, 20), floatArrayOf(0.9f, 0.2f, 0.1f))
        sixty.step(listOf(start, start), 0f)
        thirty.step(listOf(start, start), 0f)
        run(sixty, listOf(next, next), 0.4f, 1f / 60)
        run(thirty, listOf(next, next), 0.4f, 1f / 30)
        // The edge's colour samples are a pure average over time: the same after the same time
        val a = sixty.edges[0].samples!!
        val b = thirty.edges[0].samples!!
        assertEquals(a[60], b[60], 1e-3f)
        assertEquals(a[61], b[61], 1e-3f)
        assertEquals(sixty.edges[0].envelope[20], thirty.edges[0].envelope[20], 0.03f)
    }

    @Test fun theLightKeepsTheHueWithBoostedSaturationAtFullValue() {
        val glow = AmbientGlow(36)
        val dull = edge(36, setOf(7), floatArrayOf(0.6f, 0.45f, 0.3f))
        run(glow, listOf(dull, dull), 4f)
        val c = glow.edges[0].colour
        val hsv = AmbientGlow.hsv(c[21], c[22], c[23])
        val source = AmbientGlow.hsv(0.6f, 0.45f, 0.3f)
        assertEquals(source[0], hsv[0], 0.01f)
        assertEquals(min(1f, source[1] * AmbientGlow.SATURATION_GAIN + AmbientGlow.SATURATION_LIFT), hsv[1], 0.01f)
        assertEquals(1f, hsv[2], 0.01f)
    }

    @Test fun theTwoEdgesAreNeverMirrored() {
        val first = AmbientGlow.lobe(12, 0.8f, 0f, 3f, AmbientGlow.SEED_FIRST, 30f, 200f)
        val second = AmbientGlow.lobe(12, 0.8f, 0f, 3f, AmbientGlow.SEED_SECOND, 30f, 200f)
        assertNotEquals(first.reach, second.reach)
        assertNotEquals(first.tilt, second.tilt)
    }

    @Test fun overlappingLightRollsOffAndKeepsItsHue() {
        // Orange added up past full: the brightest channel ends below 1 and the others keep their share (clipping would turn it yellow)
        val light = AmbientGlow.expose(2f, 1f, 0f)
        assertEquals(1 - exp(-1.6f * 2f), light[0], 1e-5f)
        assertEquals(0.5f, light[1] / light[0], 1e-5f)
        assertEquals(0f, light[2])
        // Faint light is lifted
        assertTrue(AmbientGlow.expose(0.1f, 0.1f, 0.1f)[0] > 0.1f)
        assertEquals(0f, AmbientGlow.expose(0f, 0f, 0f)[0])
    }

    @Test fun theBarsAreFoundAroundAFittedPicture() {
        fun fitted(width: Int, height: Int, topCenter: Boolean = false): AmbientRect {
            val r = VideoFit.visibleRect(width, height, 1920.0 / 1080.0, false, topCenter)
            return AmbientRect(r[0].toFloat(), r[1].toFloat(), (r[2] - r[0]).toFloat(), (r[3] - r[1]).toFloat())
        }
        val bars = AmbientBars.of(fitted(2048, 1536), 2048f, 1536f)
        assertEquals(AmbientBars(true, 192f, 192f), bars)
        // A top-aligned picture: one bar, at the bottom
        val top = fitted(2048, 1536, topCenter = true)
        assertEquals(listOf(1536f - 384f), AmbientBars.of(top, 2048f, 1536f)!!.rectangles(2048f, 1536f).map { it.y })
        assertFalse(AmbientBars.of(fitted(2400, 1080), 2400f, 1080f)!!.topAndBottom)
        assertNull(AmbientBars.of(fitted(3840, 2160), 3840f, 2160f))
    }
}
