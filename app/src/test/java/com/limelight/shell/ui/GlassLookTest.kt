package com.limelight.shell.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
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

    @Test fun aDarkPaletteTintIsLiftedInItsOwnHueALightOneStaysAsItIs() {
        // The iPad calibration: a dark navy surface over Haze glass is laid lighter and quieter, same hue and share
        val dark = hsl(222f, 20f, 14f, .72f)
        val over = GlassRole.CONTROL.paletteOverTint(dark)
        assertEquals(.72f * GLASS_TINT_SHARE, over.alpha, .005f)
        val up = lifted(dark, GLASS_LIFT_SMALL).copy(alpha = 1f)
        val expected = hsl(222f, 20f * GLASS_LIFT_SATURATION, GLASS_LIFT_SMALL * 100f)
        assertEquals(expected.red, up.red, .01f)
        assertEquals(expected.blue, up.blue, .01f)
        assertEquals(up, over.copy(alpha = 1f))
        // A light theme's surface is lighter than any lift and keeps its colour
        val light = hsl(222f, 60f, 99f, .74f)
        assertEquals(light.copy(alpha = 1f), GlassRole.PANEL.paletteOverTint(light).copy(alpha = 1f))
        // A grey keeps no hue
        val grey = lifted(Color(30, 30, 30), .5f)
        assertEquals(grey.red, grey.blue, .005f)
    }
}
