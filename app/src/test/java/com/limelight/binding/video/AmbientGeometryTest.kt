package com.limelight.binding.video

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Ambient mode copies of the picture and what its glow shader reads (AmbientRenderer). */
class AmbientGeometryTest {
    private val black = 0xFF101010.toInt()
    private val white = 0xFFFFFFFF.toInt()

    @Test fun theGlowReadsOnlyTheTwoEdgeBandsSliceBySlice() {
        // White along the middle of the top edge (x 96–159, the first 12 rows of a 144-row picture), black everywhere else
        val pixels = IntArray(256 * 144) { if (it % 256 in 96 until 160 && it / 256 < 12) white else black }
        val profiles = AmbientGeometry.bandProfiles(pixels, 256, 144, 64, topAndBottom = true)
        val top = profiles[0]
        for (slice in 0 until 64) {
            val expected = if (slice in 24 until 40) 1f else 0x10 / 255f
            assertEquals("top slice $slice", expected, top[3 * slice], 1e-3f)
        }
        // The bottom band sees only black
        assertTrue(profiles[1].all { it < 0.07f })
        // Bars left and right: the bands are the left and right columns, sliced down the picture's height
        val sides = IntArray(256 * 144) { if (it % 256 >= 250) white else black }
        val columns = AmbientGeometry.bandProfiles(sides, 256, 144, 36, topAndBottom = false)
        assertTrue(columns[0].all { it < 0.07f })
        assertTrue(columns[1].all { it > 0.99f })
    }

    @Test fun theSliceDataKeepsColourStrengthAndFlareOfEachSliceApart() {
        val glow = AmbientGlow(64)
        glow.edges[1].colour[3 * 5] = 0.25f
        glow.edges[1].envelope[5] = 0.5f
        glow.edges[1].flare[5] = 0.75f
        glow.edges[0].flare[63] = 0.125f
        val data = AmbientGeometry.sliceData(glow)
        assertEquals(4 * (128 + 32), data.size)
        // Colour and strength: one entry per slice of edge 0, then edge 1
        assertEquals(0.25f, data[4 * (64 + 5)])
        assertEquals(0.5f, data[4 * (64 + 5) + 3])
        // The flares follow all 128 entries, four to an entry, in the same slice order
        assertEquals(0.125f, data[4 * 128 + 63])
        assertEquals(0.75f, data[4 * 128 + 64 + 5])
        assertEquals(4 * (72 + 18), AmbientGeometry.sliceDataLength(36))
    }

    @Test fun blurCoversTheScreenAndItsMarginWithTheCentreOfThePicture() {
        // A 16:9 picture on a 4:3 screen: its height covers the screen and the margin, its sides are cut evenly
        val margin = AmbientGlow.margin(40, AmbientGeometry.scale(2048f, 1536f))
        val crop = AmbientGeometry.blurCrop(1920f, 1080f, 2048f, 1536f, margin)
        val cover = (1536f + 2 * margin) / 1080f
        assertEquals(1536f / (cover * 1080f), crop.height, 1e-5f)
        assertEquals(2048f / (cover * 1920f), crop.width, 1e-5f)
        assertEquals(1f, 2 * crop.x + crop.width, 1e-5f)
        assertEquals(1f, 2 * crop.y + crop.height, 1e-5f)
        // Its copy holds the screen's part at 1/12 of the screen's size
        val size = AmbientGeometry.blurCopySize(crop, 2048f, 1536f)
        assertEquals(2048f / 12, size[0] * crop.width, 1f)
        assertEquals(1536f / 12, size[1] * crop.height, 1f)
    }

    @Test fun theGlowCopyHasFourPixelsPerSliceAlongTheLitEdges() {
        assertArrayEquals(intArrayOf(256, 144), AmbientGeometry.glowCopySize(64, true, 1920f, 1080f))
        assertArrayEquals(intArrayOf(256, 144), AmbientGeometry.glowCopySize(36, false, 1920f, 1080f))
    }

    @Test fun theBlurKernelStaysWithinItsLongestRadius() {
        assertArrayEquals(floatArrayOf(0.5f, 2f), AmbientGeometry.blurKernel(0.1f), 0f)
        assertArrayEquals(floatArrayOf(4f, 12f), AmbientGeometry.blurKernel(4f), 0f)
        assertEquals(64f, AmbientGeometry.blurKernel(40f)[1])
    }
}
