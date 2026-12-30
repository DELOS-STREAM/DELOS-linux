package com.limelight.shell.ui

import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The glass's formulas against what was measured on the owner's iPad (docs/DESIGN_SYSTEM.md G1), points and levels of 255. */
class LensGlassTest {
    private fun bend(large: Boolean, side: Float, from: Float): Float {
        val x = (1f - from / LensGlass.depth(large, side)).coerceIn(0f, 1f)
        return LensGlass.pull(large, side) * (1f - sqrt(1f - x * x))
    }

    @Test fun theLensLooksWhereTheIPadsDoes() {
        // side, distance from the edge, how far inward the iPad's glass looks
        for ((side, from, look) in listOf(Triple(184f, .75f, 43.7f), Triple(184f, 5.25f, 19.5f), Triple(60f, 2.25f, 21f), Triple(44f, 4.25f, 9.1f), Triple(36f, 1.25f, 13.4f)))
            assertEquals("clear, $side at $from", look, bend(false, side, from), .15f)
        for ((side, from, look) in listOf(Triple(290f, 3.25f, 27.2f), Triple(100f, 1.25f, 32.5f), Triple(60f, 4.25f, 9.2f)))
            assertEquals("regular, $side at $from", look, bend(true, side, from), .3f)
        assertEquals("the middle is flat", 0f, bend(false, 184f, 20f), 0f)
    }

    @Test fun theToneIsTheIPads() {
        fun tone(large: Boolean, dark: Boolean, side: Float, ground: Int) = LensGlass.tone(large, dark, side, ground / 255f, 0f) * 255f
        for ((ground, shown) in listOf(0 to 32, 30 to 61, 128 to 154, 220 to 242)) for (dark in listOf(true, false)) assertEquals(shown.toFloat(), tone(false, dark, 60f, ground), 1.5f)
        for ((ground, shown) in listOf(30 to 55, 128 to 122, 255 to 146)) assertEquals(shown.toFloat(), tone(true, true, 290f, ground), 2.5f)
        for ((ground, shown) in listOf(30 to 60, 128 to 134, 255 to 185)) assertEquals(shown.toFloat(), tone(true, true, 60f, ground), 1.5f)
        for ((ground, shown) in listOf(30 to 124, 128 to 188, 242 to 249)) assertEquals(shown.toFloat(), tone(true, false, 290f, ground), 1.5f)
    }

    @Test fun aLightPanelsFloorLeavesABrightPictureAlone() {
        val tint = Color.White.copy(alpha = .37f)
        val floor = LensGlass.floor(tint, Color(.27f, .3f, .39f))
        assertTrue("$floor", floor > .45f)
        for (ground in listOf(.7f, .85f, 1f)) assertTrue(abs(LensGlass.tone(true, false, 290f, ground, floor) - LensGlass.tone(true, false, 290f, ground, 0f)) < .012f)
        assertEquals("a black text needs none", 0f, LensGlass.floor(tint, Color.Black), 0f)
    }

    @Test fun onlySmallRegularGlassTakesMoreThanOnePass() {
        assertEquals(1, LensGlass.passes(large = false, dark = true, m = 40f).size)
        assertEquals("clear glass is never blurred", 0f, LensGlass.passes(large = false, dark = true, m = 300f).single().sigma, 0f)
        assertEquals(8.7f, LensGlass.passes(large = true, dark = true, m = 300f).single().sigma, 0f)
        assertEquals(BlendMode.Darken, LensGlass.passes(large = true, dark = true, m = 64f).last().blend)
        assertEquals(BlendMode.Lighten, LensGlass.passes(large = true, dark = false, m = 64f).last().blend)
    }

    /** Haze's blur ([PANEL_BLUR], Android 12) and the shader's are one rule. */
    @Test fun bothGlassesBlurAlike() {
        for ((side, radius) in PANEL_BLUR.drop(3)) assertEquals("$side", LensGlass.sigma(side / GLASS_POINT) * GLASS_POINT, .57735f * radius + .5f, 1f)
    }
}
