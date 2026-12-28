package com.limelight.shell.side

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.limelight.BuildConfig
import com.limelight.shell.ps.playStationColors
import com.limelight.shell.ps.playStationStatsColors
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.Palette
import com.limelight.shell.side.PlatformSide.PC
import com.limelight.shell.side.PlatformSide.PLAYSTATION
import com.limelight.shell.side.PlatformSide.XBOX
import com.limelight.shell.ui.delosColors
import com.limelight.shell.ui.hsl
import com.limelight.shell.ui.overVideo
import com.limelight.shell.xbox.XBOX_CLOUD_SUPPORTED
import com.limelight.shell.xbox.XBOX_SUPPORTED
import com.limelight.shell.xbox.XboxDebug
import com.limelight.shell.xbox.xboxColors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PlatformSideTest {
    @After fun off() { XboxDebug.on = false }

    @Test fun theSwitchesDecideWhichSidesThereAre() {
        assertEquals(listOf(PC), PlatformSide.shown(playStation = false, xbox = false))
        assertEquals(listOf(PC, PLAYSTATION), PlatformSide.shown(playStation = true, xbox = false))
        assertEquals(listOf(PC, XBOX), PlatformSide.shown(playStation = false, xbox = true))
        assertEquals(listOf(PC, PLAYSTATION, XBOX), PlatformSide.shown(playStation = true, xbox = true))
    }

    /** A release that ships XBOX changes this on purpose. */
    @Test fun xboxIsOffUntilATesterTurnsItOn() {
        assertFalse(XBOX_SUPPORTED)
        assertEquals("the Game Pass card is for debug builds alone", BuildConfig.DEBUG, XBOX_CLOUD_SUPPORTED)
        val without = PlatformSide.shown
        assertFalse(XBOX in without)
        XboxDebug.on = true
        // Only a debug build listens to the tester's switch
        assertEquals(if (BuildConfig.DEBUG) without + XBOX else without, PlatformSide.shown)
    }

    /** What each side looked like before the sides had one description. */
    @Test fun thePcAndPlayStationKeepTheirColours() {
        for (look in listOf(Appearance(), Appearance(dark = false, palette = Palette.IRIS), Appearance(materialYou = true))) {
            assertEquals(delosColors(look, null), PC.colors(look, null))
            assertEquals(delosColors(look.copy(dark = true), null).overVideo(), PC.videoColors(look, null))
            assertEquals(PC.videoColors(look, null), PC.statsColors(look, null))
            assertEquals(playStationColors(look.dark), PLAYSTATION.colors(look, null))
            assertEquals(playStationColors(dark = true).overVideo(), PLAYSTATION.videoColors(look, null))
            assertEquals(playStationStatsColors(), PLAYSTATION.statsColors(look, null))
            for (c in listOf(PC.colors(look, null), PLAYSTATION.colors(look, null))) {
                assertEquals(c.accent, c.fill)
                assertEquals(c.onAccent, c.onFill)
                assertEquals(c.accent2, c.progress)
            }
        }
    }

    @Test fun playStationFollowsTheThemeButItsWayIntoAStreamIsDark() {
        val light = Appearance(dark = false)
        assertFalse(PLAYSTATION.colors(light, null).dark)
        assertEquals(playStationColors(dark = true), PLAYSTATION.passageColors(light, null))
        // The other sides' loader and exit wear the theme
        for (side in listOf(PC, XBOX)) for (look in listOf(light, Appearance())) assertEquals(side.colors(look, null), side.passageColors(look, null))
    }

    /** The approved table (prototype ps-light-proto, NOTES.md): making the theme readable must not have moved a value of it. */
    @Test fun theLightPlayStationPaletteIsTheApprovedOne() {
        val c = playStationColors(dark = false)
        assertEquals(
            listOf("#EDF4FD", "#D8E6F8", "#FAFCFE", "#FDFEFF", "#FBFCFE", "#0C1A32", "#2F4565", "#4E637E", "#005FCC", "#006BAD", "#076A83", "#005AC2", "#00558A", "#FFFFFF", "#FFFFFF", "#10844A", "#8A5200", "#9C1811"),
            listOf(c.bg, c.bg2, c.surface, c.surface2, c.surface3, c.text, c.text2, c.text3, c.accent, c.accent2, c.accent3, c.accentText, c.accent2Text, c.onAccent, c.onAccent2,
                c.status.online, c.status.warn, c.status.bad).map { "#%06X".format(it.copy(alpha = 1f).toArgb() and 0xFFFFFF) },
        )
    }

    @Test fun xboxFollowsTheThemeButIsDarkOverTheVideo() {
        val light = Appearance(dark = false)
        assertEquals(xboxColors(dark = false), XBOX.colors(light, null))
        assertEquals(xboxColors(dark = true), XBOX.colors(Appearance(), null))
        assertEquals(xboxColors(dark = true).overVideo(), XBOX.videoColors(light, null))
        assertEquals(XBOX.videoColors(light, null), XBOX.statsColors(light, null))
    }

    /** The approved table (prototype xbox-proto, NOTES.md): making the theme readable must not have moved a value of it. */
    @Test fun theXboxPaletteIsTheApprovedOne() {
        fun hex(value: Long) = Color(value)
        // The surfaces' colours; they are as clear as the other sides', for the glass
        fun solid(color: Color) = color.copy(alpha = 1f)
        val dark = xboxColors(dark = true)
        assertEquals(
            listOf(0xFF107C10, 0xFFFFFFFF, 0xFF9BF00B, 0xFF9BF00B, 0xFF5DC21E, 0xFF050805, 0xFF0B0F0B, 0xFF1D221C, 0xFF262B25, 0xFFF5F8F4, 0xFFC6CDC4, 0xFF9AA398).map(::hex),
            listOf(dark.fill, dark.onFill, dark.accent, dark.progress, dark.accent2, dark.bg, dark.bg2, solid(dark.surface), solid(dark.surface2), dark.text, dark.text2, dark.text3),
        )
        val light = xboxColors(dark = false)
        assertEquals(
            listOf(0xFF107C10, 0xFFFFFFFF, 0xFF107C10, 0xFF107C10, 0xFF0E700E, 0xFFF3F6F1, 0xFFE7ECE4, 0xFFFAFCF9, 0xFFFDFEFC, 0xFF0D140C, 0xFF374135, 0xFF525C50).map(::hex),
            listOf(light.fill, light.onFill, light.accent, light.progress, light.accent2, light.bg, light.bg2, solid(light.surface), solid(light.surface2), light.text, light.text2, light.text3),
        )
        assertEquals(listOf(.72f, .84f, .74f, .9f), listOf(dark.surface, dark.surface2, light.surface, light.surface2).map { Math.round(it.alpha * 100f) / 100f })
        assertEquals(hsl(110f, 14f, 18f, .4f), light.scrim)
    }
}
