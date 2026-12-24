package com.limelight.shell.ui

import androidx.compose.ui.graphics.Color
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.Palette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** [inPalette]: the prototypes' fixed navy surfaces follow the chosen palette. */
class PaletteNavyTest {
    private val navy = Color(22, 32, 60)

    private fun colors(palette: Palette, dark: Boolean = true) = delosColors(Appearance(palette = palette, dark = dark), null)

    @Test
    fun theDelosPaletteKeepsTheNavy() {
        assertEquals(navy, colors(Palette.DELOS).inPalette(navy))
        assertEquals(navy, colors(Palette.DELOS, dark = false).inPalette(navy))
    }

    @Test
    fun anotherPaletteTurnsItAndKeepsItsLightness() {
        fun light(c: Color) = (maxOf(c.red, c.green, c.blue) + minOf(c.red, c.green, c.blue)) / 2f
        for (palette in Palette.entries - Palette.DELOS) {
            val c = colors(palette).inPalette(navy)
            assertEquals(palette.name, light(navy), light(c), .01f)
        }
        // Seafoam's background is a dark teal: green nearly as strong as blue
        val mint = colors(Palette.MINT).inPalette(navy)
        assertTrue("$mint", mint.green > mint.red && mint.blue - mint.green < .03f)
        // Iris's is a warm brown, Graphite's nearly grey
        val iris = colors(Palette.IRIS).inPalette(navy)
        assertTrue("$iris", iris.red > iris.blue)
        val grey = colors(Palette.GRAPHITE).inPalette(navy)
        assertTrue("$grey", grey.blue - grey.red < .04f)
    }

    @Test
    fun theOpacityStays() {
        assertEquals(.72f, colors(Palette.EMBER).inPalette(navy.copy(alpha = .72f)).alpha, .01f)
    }
}
