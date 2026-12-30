package com.limelight.shell.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which ink the status bar takes over a game background. */
class HeroInkTest {
    private val sky = Color(0xFFBDC0B4)

    @Test fun whiteGivesWayOnlyWhereItMelts() {
        assertTrue(Legibility.givesWay(Color.White, sky.luminance(), other = false))
        assertFalse(Legibility.givesWay(Color.White, Color(0xFF2A4458).luminance(), other = false))
        // Between the two limits it stays what it is
        val between = 1.05f / 3.2f - .05f
        assertFalse(Legibility.givesWay(Color.White, between, other = false))
        assertTrue(Legibility.givesWay(Color.White, between, other = true))
        assertTrue("a light theme's dark ink over a dark picture", Legibility.givesWay(Color(0xFF101828), .02f, other = false))
    }

    @Test fun theOtherInkReadsAndKeepsAHintOfThePicture() {
        for (picture in listOf(sky, Color(0xFFFFC040), Color(0xFF80D0FF), Color(0xFFFFFFFF), Color(0xFF9AA08F))) {
            val behind = picture.luminance()
            if (!Legibility.givesWay(Color.White, behind, other = false)) continue
            val ink = Legibility.otherInk(picture, behind, darkTheme = true)
            assertTrue("$picture", Legibility.contrast(ink.luminance(), behind) >= Legibility.MIN_CONTRAST)
            assertTrue("never colorful", ink.hsl().second <= 35f)
            assertTrue("never black", ink != Color.Black)
        }
        assertEquals("the picture's hue", Color(0xFF80D0FF).hsl().first, Legibility.otherInk(Color(0xFF80D0FF), .56f, darkTheme = true).hsl().first, 4f)
    }

    @Test fun thePictureIsMeasuredWhereTheSignsStand() {
        // Dark on the left, a bright sky on the right, nothing at the bottom
        val w = 48; val h = 24
        val luma = HeroLuma.of(IntArray(w * h) { i -> if (i / w >= 12) 0 else if (i % w < 24) 0xFF101820.toInt() else 0xFFBDC0B4.toInt() }, w, h)
        val right = luma.color(.5f, 0f, 1f, .5f)!!
        assertEquals(sky.red, right.red, .01f); assertEquals(sky.green, right.green, .01f); assertEquals(sky.blue, right.blue, .01f)
        assertEquals(sky.luminance(), luma.over(.5f, 0f, 1f, .5f, under = 0f, opacity = 1f), .01f)
        assertNull(luma.color(0f, .5f, 1f, 1f))
    }

    /** Every tint a tag may have, over every grey and a few colors: its words read, in both themes. */
    @Test fun aTagsWordsReadOverEveryPicture() {
        for (dark in listOf(true, false)) for (hue in 0 until 360 step 45) for (level in 0..10) {
            val behind = (level / 10f).let { Color(it, it, it) }.luminance()
            val words = if (dark) hsl(hue.toFloat(), 56f, 80f, .9f) else hsl(hue.toFloat(), 56f, 26f, .92f)
            for (other in listOf(false, true)) {
                val ink = Legibility.readable(words, behind, dark, other)
                if (ink != words) assertTrue("$dark $hue $level", Legibility.contrast(ink.luminance(), behind) >= Legibility.MIN_CONTRAST)
            }
        }
        val words = hsl(20f, 56f, 80f)
        assertEquals("over a dark picture nothing changes", words, Legibility.readable(words, .02f, darkTheme = true, other = false))
    }

    @Test fun aTagCountsTheFadesItStandsOn() {
        assertEquals("the free middle of the picture", 0f, HeroShade.stage(.6f, .2f), 1e-6f)
        assertEquals("the left edge", .9f, HeroShade.stage(0f, .2f), 1e-6f)
        assertEquals("the bottom", .9f, HeroShade.stage(.6f, 1f), 1e-6f)
        // Game info lays its own shades over those, the left one only under the top bar
        assertEquals(HeroShade.stage(.1f, .05f), HeroShade.overview(.1f, .05f, 1080f), 1e-6f)
        assertTrue(HeroShade.overview(.1f, .3f, 1080f) > HeroShade.stage(.1f, .3f))
        assertEquals("nothing to the right above the bottom one", 0f, HeroShade.overview(.6f, .3f, 1080f), 1e-6f)
        assertTrue("never more than whole", HeroShade.overview(0f, 1f, 1080f) <= 1f)
    }
}
