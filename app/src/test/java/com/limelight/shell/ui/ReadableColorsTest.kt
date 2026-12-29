package com.limelight.shell.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.limelight.shell.companion.CompanionPalette
import com.limelight.shell.keyboard.keyboardPalette
import com.limelight.shell.ps.playStationColors
import com.limelight.shell.ps.playStationStatsColors
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.Palette
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.xbox.xboxColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The contrast of every text token in every palette, both themes, Material You's hues and the consoles' themes (WCAG 2: 4.5:1 for
 * text): on the theme's surfaces, on the accent fills, on the scrim and over the stream's video. A new palette or formula that breaks one of them fails here.
 */
class ReadableColorsTest {
    /** Every set of colours the app can draw in, by name. */
    private val themes: Map<String, DelosColors> = buildMap {
        for (dark in listOf(true, false)) {
            for (p in Palette.entries) put("$p dark=$dark", delosColors(Appearance(dark = dark, palette = p), null))
            for (hue in 0 until 360 step 5) for (tertiary in listOf(60, 150, 250)) put(
                "Material You $hue/$tertiary dark=$dark",
                delosColors(Appearance(dark = dark, materialYou = true), SystemHues(hue.toFloat(), ((hue + tertiary) % 360).toFloat())),
            )
        }
        for (dark in listOf(true, false)) {
            put("PlayStation dark=$dark", playStationColors(dark))
            put("XBOX dark=$dark", xboxColors(dark))
        }
    }

    private fun ratio(text: Color, under: Color) = Legibility.contrast(text.luminance(), under.luminance())

    private fun assertReads(name: String, text: Color, under: Color) {
        val ratio = ratio(text, under)
        assertTrue("$name: $ratio", ratio >= Legibility.MIN_CONTRAST - .001f)
    }

    private fun DelosColors.texts() = mapOf("text" to text, "text2" to text2, "text3" to text3, "accentText" to accentText, "accent2Text" to accent2Text, "accent3Text" to accent3Text)

    @Test fun everyTextReadsOnEverySurface() {
        for ((name, c) in themes) {
            val surfaces = mapOf("bg" to c.bg, "bg2" to c.bg2, "surface" to c.surface.compositeOver(c.bg), "surface2" to c.surface2.compositeOver(c.bg), "surface3" to c.surface3.compositeOver(c.bg))
            for ((what, text) in c.texts()) for ((where, surface) in surfaces) assertReads("$name $what on $where", text, surface)
        }
    }

    @Test fun whatSitsOnAnAccentFillReads() {
        for ((name, c) in themes) {
            assertReads("$name onAccent", c.onAccent, c.accent)
            assertReads("$name onFill", c.onFill, c.fill)
            assertReads("$name onAccent3", c.onAccent3, c.accent3)
            // The mark of a tick box and the knob of a switch lie on the gradient from the fill to the second accent: 3:1 for a shape
            for (fill in listOf(c.fill, c.gradientEnd)) assertTrue("$name onAccent2: ${ratio(c.onAccent2, fill)}", ratio(c.onAccent2, fill) >= Legibility.MIN_MARK)
        }
    }

    /** The settings rows' icons at rest are the gold at .62 of itself. */
    @Test fun theLightPlayStationSidesRestingIconsRead() {
        val c = playStationColors(dark = false)
        for (under in listOf(c.bg, c.bg2, c.surface.compositeOver(c.bg), c.surface2.compositeOver(c.bg), c.surface3.compositeOver(c.bg))) {
            val icon = ratio(c.accent2Text.copy(alpha = .62f).compositeOver(under), under)
            assertTrue("icon $icon", icon >= Legibility.MIN_MARK)
        }
    }

    /** The light PlayStation side's states: text reads, the online dot and the edge of a control that is off hold what a mark needs. */
    @Test fun theLightPlayStationSidesStatesRead() {
        val c = playStationColors(dark = false)
        for (under in listOf(c.bg, c.bg2, c.surface.compositeOver(c.bg), c.surface3.compositeOver(c.bg))) {
            for (text in listOf(c.status.warn, c.status.bad, c.status.high, c.status.over, c.text3)) assertReads("state", text, under)
            for (mark in listOf(c.status.online, c.offEdge, c.accent)) assertTrue("mark ${ratio(mark, under)}", ratio(mark, under) >= Legibility.MIN_MARK)
        }
    }

    /** A gradient from the main colour ends in the second one, as before the token; only the PlayStation side's would mix blue and gold, and ends in a blue. */
    @Test fun onlyPlayStationsGradientsEndElsewhereThanInTheSecondColour() {
        for ((name, c) in themes) if (name.startsWith("PlayStation")) {
            assertTrue(name, c.gradientEnd != c.accent2 && c.gradientEnd.blue > c.gradientEnd.red)
            assertEquals(name, c.gradientEnd, c.progress)
        } else {
            assertEquals(name, c.accent2, c.gradientEnd)
            if (!name.startsWith("XBOX")) assertEquals(name, c.accent2, c.progress)
        }
    }

    @Test fun textOnTheScrimReads() {
        for ((name, c) in themes) for ((what, text) in c.onScrim().texts()) for (bg in listOf(c.bg, c.bg2)) assertReads("$name $what", text, c.scrim.compositeOver(bg))
    }

    /** The DELOS palette's buttons, and every colour that read before, are the design's own. */
    @Test fun aColourThatReadsIsNotChanged() {
        for (dark in listOf(true, false)) {
            val c = delosColors(Appearance(dark = dark), null)
            assertEquals("dark=$dark", hsl(40f, if (dark) 55f else 60f, 12f), c.onAccent)
            assertEquals("dark=$dark", if (dark) hsl(222f, 16f, 76f) else hsl(222f, 18f, 32f), c.text2)
        }
        val dark = delosColors(Appearance(), null)
        assertEquals(dark.accent, dark.accentText)
        assertEquals(dark.accent2, dark.accent2Text)
        // The purple button of the light theme that was near black on purple (a player, 2026-12-24)
        assertEquals(Color.White, delosColors(Appearance(dark = false, palette = Palette.DUSK), null).onAccent)
    }

    @Test fun overTheVideoTheThemeIsAlwaysDark() {
        val hues = SystemHues(268f, 30f)
        for (p in Palette.entries) for (my in listOf(false, true)) {
            val dark = overVideoColors(Appearance(dark = true, palette = p, materialYou = my), hues, PlatformSide.PC)
            assertEquals("$p", dark, overVideoColors(Appearance(dark = false, palette = p, materialYou = my), hues, PlatformSide.PC))
            assertTrue("$p", dark.dark && dark.accent == delosColors(Appearance(dark = true, palette = p, materialYou = my), hues).accent)
        }
        assertEquals(overVideoColors(Appearance(), null, PlatformSide.PLAYSTATION), overVideoColors(Appearance(dark = false, palette = Palette.IRIS), hues, PlatformSide.PLAYSTATION))
    }

    /** The brightest and the darkest picture under the statistics' plate and the stream menu's gradient. */
    @Test fun textOverTheVideoReadsOnAnyPicture() {
        val overVideo = Palette.entries.associate { it.name to overVideoColors(Appearance(dark = false, palette = it), null, PlatformSide.PC) } +
            (0 until 360 step 5).associate { "Material You $it" to overVideoColors(Appearance(dark = false, materialYou = true), SystemHues(it.toFloat(), 30f), PlatformSide.PC) } +
            mapOf("PlayStation" to overVideoColors(Appearance(), null, PlatformSide.PLAYSTATION), "PlayStation statistics" to playStationStatsColors(), "XBOX" to PlatformSide.XBOX.statsColors(Appearance(dark = false), null))
        for ((name, c) in overVideo) for (picture in listOf(Color.White, Color.Black)) {
            val under = c.bg.copy(alpha = OVER_VIDEO_PLATE).compositeOver(picture)
            for ((what, text) in c.texts()) assertReads("$name $what", text, under)
        }
    }

    /** The Companion Screen, dark in every theme: its boxes, the tiles in them, a tile that is on, and its accent buttons. */
    @Test fun textOnTheCompanionScreenReads() {
        for ((name, c) in themes) if (c.dark) for (side in com.limelight.shell.side.PlatformSide.entries) {
            val colors = CompanionPalette.colors(c, side)
            val fills = CompanionPalette.fills(colors, side)
            for ((what, text) in colors.texts()) for (under in listOf(colors.bg, fills.box, fills.tile)) assertReads("$name $side $what", text, under)
            assertReads("$name $side on", colors.accentText, fills.on)
            assertReads("$name $side quiet on", fills.onText, fills.on)
            assertReads("$name $side button", colors.onAccent, colors.accent)
        }
    }

    /** The keys of both keyboards: the stream's (dark) and the app's own text fields' (the theme's). */
    @Test fun theKeysOfTheKeyboardsRead() {
        for ((name, c) in themes) {
            val p = keyboardPalette(c)
            for (key in listOf(p.key, p.quiet)) for ((what, text) in mapOf("text" to p.text, "text2" to p.text2)) assertReads("$name $what", text, key)
            assertReads("$name focus", p.onFocus, p.focus)
            assertReads("$name latched", p.onLatched, p.latched)
            assertReads("$name pressed", p.onPressed, p.pressed)
            assertReads("$name popup", p.onPopup, p.popup)
        }
    }

    /** Home's info row and Game info's header in the light theme, over a game background from a mid tone to white. */
    @Test fun theLightHeadersTextFollowsTheGameBackground() {
        for (p in Palette.entries) {
            val light = delosColors(Appearance(dark = false, palette = p), null)
            for (luminance in listOf(.3f, .4f, .7f, 1f)) {
                val over = light.overBackground(luminance)
                for (text in listOf(over.text2, over.text3, over.accentText)) assertTrue("$p over $luminance", Legibility.contrast(text.luminance(), luminance) >= Legibility.MIN_CONTRAST - .01f)
            }
            // A background as light as the theme's own leaves the tokens as they are
            assertEquals("$p", light, light.overBackground(1f))
        }
    }

    /** PlayStation has blue, gold and white, no violet (owner, 2026-12-29): the hide key and the Companion Screen are in its blues. */
    @Test fun thePlayStationSideIsBlueWhereItIsNotGold() {
        for (dark in listOf(true, false)) {
            val key = keyboardPalette(playStationColors(dark)).hide.hsl().first
            assertTrue("hide key, dark $dark: hue $key", key in 200f..225f)
        }
        for (c in listOf(playStationColors(dark = true), delosColors(Appearance(), null))) {
            val companion = CompanionPalette.colors(c, PlatformSide.PLAYSTATION)
            assertEquals(hsl(212f, 100f, 62f), companion.accent)
            for (blue in listOf(companion.accent2, companion.accent2Text, companion.gradientEnd, companion.progress)) assertEquals(playStationColors(dark = true).gradientEnd, blue)
            assertTrue("the ink on it belongs to it", companion.accent2Hue in 200f..225f)
        }
    }
}
