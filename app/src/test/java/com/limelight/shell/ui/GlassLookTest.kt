package com.limelight.shell.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** Glass by size (G1): what a glass surface draws where, and its fills. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlassLookTest {
    @Test fun aTvNeverDrawsLiveGlassEvenWithASource() {
        assertEquals(GlassLook.PLATE, glassLook(tv = true, hasSource = true, live = true))
        assertEquals(GlassLook.PLATE, glassLook(tv = true, hasSource = false, live = false))
    }

    @Test fun withoutASourceTheTintStaysAsItIsNeverGlassInGlass() {
        assertEquals(GlassLook.TINT, glassLook(tv = false, hasSource = false, live = true))
        assertEquals(GlassLook.TINT, glassLook(tv = false, hasSource = false, live = false))
    }

    @Test fun aSourceWithoutLiveEffectsGetsTheDenserTintElseGlass() {
        assertEquals(GlassLook.DENSE, glassLook(tv = false, hasSource = true, live = false))
        assertEquals(GlassLook.GLASS, glassLook(tv = false, hasSource = true, live = true))
    }

    @Test fun theDenserTintIs35PointsDenserButNeverOpaque() {
        assertEquals(.6f, denseTint(Color.Black.copy(alpha = .25f)).alpha, .005f)
        assertEquals(.92f, denseTint(Color.Black.copy(alpha = .8f)).alpha, .005f)
        assertEquals(.92f, denseTint(Color.Black).alpha, .005f)
    }

    @Test fun everyGlassGetsTheSameLightTint() {
        val tint = Color(10, 20, 40).copy(alpha = .8f)
        // One share for every role, never a covering tint (owner, 2026-12-19)
        GlassRole.entries.forEach { assertEquals(.8f * GLASS_TINT_SHARE, it.overTint(tint).alpha, .005f) }
        assertEquals(.5f, GLASS_TINT_SHARE, 0f)
        // Only the alpha changes: the glass keeps the surface's colour
        assertEquals(tint.copy(alpha = 1f), GlassRole.PANEL.overTint(tint).copy(alpha = 1f))
    }

    @Test fun aGlassEdgeLineKeepsItsShareOfTheGlassOnEveryDensity() {
        // The Odin (369 dpi, one stage px a pixel): 2.3 stage px is its approved 1 dp
        val odin = Density(369f / 160f)
        assertEquals(odin.density, odin.glassLinePx(2.3f, 1f / odin.density), .01f)
        // The Steam Deck (density 1, 1280 px wide): the same 2.3 stage px, a pixel and a half, not the one pixel 1 dp gave
        val deck = Density(1f)
        val deckDpPerPx = 1280f / 1920f
        assertEquals(2.3f * deckDpPerPx, deck.glassLinePx(2.3f, deckDpPerPx), .001f)
        // A small window: never thinner than a pixel and a half
        assertEquals(1.5f, deck.glassLinePx(2.3f, .4f), 0f)
    }

    /** The iPad's rule (owner, 2026-12-30): a small regular glass is nearly sharp, a window and the side menu blur what they stand over. */
    @Test fun regularGlassBlursBySizeAloneAndNeverLessForALargerOne() {
        assertEquals("the sides rise", PANEL_BLUR.map { it.first }, PANEL_BLUR.map { it.first }.distinct().sorted())
        assertEquals("so does the blur", PANEL_BLUR.map { it.second }, PANEL_BLUR.map { it.second }.distinct().sorted())
        // A pill's height is as clear as the smallest point says
        assertTrue(PANEL_BLUR.first().first >= PILL_HEIGHT && PANEL_BLUR.first().second < 1f)
        // Every window, the side menu and the help panel are past the last point on their shorter side: one blur, that does not change as they grow
        for (side in listOf(SIDE_MENU_WIDTH, 760f, 520f)) assertTrue("$side", side >= PANEL_BLUR.last().first)
    }

    /** The luma and colour of regular glass with its [tint] over a flat grey [ground], as the shader and the refitted Haze lay it. */
    private fun panel(ground: Float, dark: Boolean, tint: Color, text2: Color): Color {
        val over = GlassRole.PANEL.overTint(tint)
        val tone = LensGlass.tone(large = true, dark, m = 300f, ground, if (dark) 0f else LensGlass.floor(over, text2))
        return over.compositeOver(Color(tone, tone, tone))
    }

    private fun everyPalette(dark: Boolean, check: (String, DelosColors) -> Unit) {
        for (side in com.limelight.shell.side.PlatformSide.entries) for (palette in com.limelight.shell.settings.Palette.entries)
            check("$side $palette", side.colors(com.limelight.shell.settings.Appearance(dark = dark, palette = palette), null))
    }

    @Test fun textsReadOnADarkPanelOverAnyGround() = everyPalette(dark = true) { name, c ->
        for (tint in listOf(c.surface, c.surface2, c.surface3)) for (ground in 0..10) {
            val contrast = Legibility.contrast(c.text.luminance(), panel(ground / 10f, true, tint, c.text2).luminance())
            assertTrue("$name over $ground: $contrast", contrast >= Legibility.MIN_CONTRAST)
        }
    }

    /** The measured glass alone left the second text at 3.2 over a dark picture ([LensGlass.floor]). */
    @Test fun bothTextsReadOnALightPanelOverADarkPicture() = everyPalette(dark = false) { name, c ->
        for (tint in listOf(c.surface, c.surface2, c.surface3)) for (ground in 0..10) for (text in listOf(c.text, c.text2)) {
            val contrast = Legibility.contrast(text.luminance(), panel(ground / 10f, false, tint, c.text2).luminance())
            assertTrue("$name over $ground: $contrast", contrast >= Legibility.MIN_CONTRAST)
        }
    }
}
