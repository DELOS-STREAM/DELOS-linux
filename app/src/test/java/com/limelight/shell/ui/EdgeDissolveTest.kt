package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The edge dissolve's strips (`dissolveStrip`, `dissolveZones`): blurred where the fade is and only there, sharp where it starts. */
class EdgeDissolveTest {
    /** The home row's end fade at the Odin's scale: opaque until 260 px from the edge, clear from 20, a 1920 px row, σ 6 (reach 18). */
    @Test
    fun theEndStripCoversTheFadeZoneAndGrowsFromItsOpaqueEnd() {
        val s = dissolveStrip(start = false, rampFrom = 260f, rampTo = 20f, clear = 20f, length = 1920f, reach = 18f)!!
        // Drawn over the fade zone only: the sharp row ends exactly where the blurred strip begins
        assertEquals(1660f, s.drawFrom, 0f)
        assertEquals(1900f, s.drawTo, 0f)
        // The layer holds the kernel's reach of sharp content before the zone, so the first blurred pixels are not darkened
        assertEquals(1660 - 18, s.layerFrom)
        assertEquals(1920, s.layerTo)
        // In the layer: σ is 0 where the zone starts and whole where it is clear
        assertEquals(18f, s.inner, 0f)
        assertEquals(258f, s.outer, 0f)
    }

    @Test
    fun theStartStripIsTheMirror() {
        val s = dissolveStrip(start = true, rampFrom = 120f, rampTo = 0f, clear = 0f, length = 1920f, reach = 18f)!!
        assertEquals(0f, s.drawFrom, 0f)
        assertEquals(120f, s.drawTo, 0f)
        assertEquals(0, s.layerFrom)
        assertEquals(138, s.layerTo)
        assertEquals(120f, s.inner, 0f)
        assertEquals(0f, s.outer, 0f)
    }

    /** A 14 px list fade on a short element: the reach runs past the element, the layer stops at its end. */
    @Test
    fun theLayerNeverReachesOutsideTheElement() {
        val s = dissolveStrip(start = false, rampFrom = 14f, rampTo = 0f, clear = 0f, length = 20f, reach = 18f)!!
        assertEquals(0, s.layerFrom)
        assertEquals(20, s.layerTo)
        assertEquals(6f, s.inner, 0f)
        assertEquals(20f, s.outer, 0f)
    }

    @Test
    fun lessThanAPixelOfFadeHasNoStrip() {
        assertNull(dissolveStrip(start = true, rampFrom = .5f, rampTo = 0f, clear = 0f, length = 400f, reach = 18f))
        // A fade that has not grown yet (nothing behind the edge) either
        assertNull(dissolveStrip(start = false, rampFrom = 20f, rampTo = 20f, clear = 20f, length = 400f, reach = 18f))
    }

    /** A help box shorter than its two fades: each edge dissolves at most half of it, so the two strips never draw over each other. */
    @Test
    fun twoFadesLongerThanTheElementShareIt() {
        val z = dissolveZones(FadeZones(0f, 90f, 90f, 0f), length = 120f)
        assertEquals(60f, z.startSolid, 0f)
        assertEquals(60f, z.endSolid, 0f)
        val start = dissolveStrip(true, z.startSolid, z.startClear, z.startClear, 120f, 18f)!!
        val end = dissolveStrip(false, z.endSolid, z.endClear, z.endClear, 120f, 18f)!!
        assertTrue(start.drawTo <= end.drawFrom)
    }

    /** A row with a bleed (ScrollRow): clear 30 px, opaque from 54; the clear part stays out of the blurred strip's output. */
    @Test
    fun theClearPartIsNotBlurred() {
        val z = dissolveZones(FadeZones(30f, 54f, 54f, 30f), length = 800f)
        val s = dissolveStrip(true, z.startSolid, z.startClear, z.startClear, 800f, 18f)!!
        assertEquals(30f, s.drawFrom, 0f)
        assertEquals(54f, s.drawTo, 0f)
        assertEquals(30f, s.outer, 0f)
    }

    /** The mask changes only the two fades: a list's middle is left alone, every pixel a fade touches is in one of the ends. */
    @Test
    fun theMaskIsDrawnOverTheFadesAlone() {
        assertEquals(MaskParts(27f, 819f), maskParts(FadeZones(0f, 26.4f, 80.3f, 0f), length = 900f))
        // Nothing behind the start edge: only the end is drawn
        assertEquals(MaskParts(0f, 820f), maskParts(FadeZones(0f, 0f, 80f, 0f), length = 900f))
    }

    /** Fades that share a pixel are one mask over everything: two would fade the shared pixels twice. */
    @Test
    fun fadesThatMeetAreOneMask() {
        assertNull(maskParts(FadeZones(0f, 90f, 90f, 0f), length = 120f))
        assertNull(maskParts(FadeZones(0f, 60.5f, 59.5f, 0f), length = 120f))
        assertEquals(MaskParts(60f, 60f), maskParts(FadeZones(0f, 60f, 60f, 0f), length = 120f))
    }
}
