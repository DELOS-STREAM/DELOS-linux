package com.limelight.shell.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegibilityTest {
    private val dim = Color(0xFF8B93A5)
    private val strong = Color(0xFFF2F4F8)

    @Test fun aDimLabelOverADarkBackgroundStaysAsItIs() {
        assertEquals(dim, Legibility.toward(dim, strong, background = 0.01f))
    }

    @Test fun overABrightBackgroundItMovesJustFarEnoughToRead() {
        // A blurred blue game background under the ratings (relative luminance about 0.12): the grey reads at 4.5:1 afterwards, and
        // it is not lifted all the way when less does
        val background = 0.12f
        assertTrue(Legibility.contrast(dim.luminance(), background) < Legibility.MIN_CONTRAST)
        val legible = Legibility.toward(dim, strong, background)
        assertTrue(Legibility.contrast(legible.luminance(), background) >= Legibility.MIN_CONTRAST - .01f)
        assertTrue(legible != strong)
    }

    @Test fun whenEvenTheStrongColorCannotReachItTheStrongOneIsUsed() {
        assertEquals(strong, Legibility.toward(dim, strong, background = 0.6f))
    }

    @Test fun theGridAveragesTheDrawnBackgroundOverTheThemeColorUnderIt() {
        // Left half white and opaque, right half transparent: the right half is the theme color under it, at full opacity
        val w = 48
        val h = 24
        val pixels = IntArray(w * h) { i -> if (i % w < w / 2) 0xFFFFFFFF.toInt() else 0x00000000 }
        val luma = HeroLuma.of(pixels, w, h)
        assertEquals(1f, luma.over(0f, 0f, .5f, 1f, under = 0f, opacity = 1f), .01f)
        assertEquals(.02f, luma.over(.5f, 0f, 1f, 1f, under = .02f, opacity = 1f), .01f)
        // At 80 % opacity a fifth of the theme color shows through the white
        assertEquals(.8f + .2f * .02f, luma.over(0f, 0f, .5f, 1f, under = .02f, opacity = .8f), .01f)
    }
}
