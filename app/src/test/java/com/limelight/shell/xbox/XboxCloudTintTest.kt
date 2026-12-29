package com.limelight.shell.xbox

import com.limelight.shell.ui.HeroArea
import com.limelight.shell.ui.HeroGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The game's picture over the wave of the Game Pass library: one green, the picture's own light, and nothing where it fades. */
class XboxCloudTintTest {
    private val area = HeroArea.Standard
    private val whole = HeroGeometry.Layout(false, 0f, 0f, area.width, area.height, 0f)

    /** What a flat picture of [colour] becomes, at a share of the width and the height of the stage. */
    private fun at(colour: Int, dark: Boolean, x: Float, y: Float, layout: HeroGeometry.Layout = whole): Triple<Int, Int, Int> {
        val pixels = IntArray(210 * 126) { colour }
        XboxCloudTint.tint(pixels, 210, 126, area, 1920f, 1080f, layout, dark)
        val c = pixels[((90f + y * 1080f) / 10f).toInt() * 210 + ((90f + x * 1920f) / 10f).toInt()]
        return Triple(c shr 16 and 255, c shr 8 and 255, c and 255)
    }

    private fun light(c: Triple<Int, Int, Int>) = (c.first * .3f + c.second * .59f + c.third * .11f) / 255f

    @Test fun everyColourTurnsGreenAndKeepsItsLight() {
        for (dark in listOf(true, false)) for (colour in listOf(0xFFB04020, 0xFF2040C0, 0xFF808080, 0xFFE0D040)) {
            val green = at(colour.toInt(), dark, .9f, .1f)
            assertTrue("$green", green.second > green.first && green.first > green.third)
            val own = Triple((colour shr 16 and 255).toInt(), (colour shr 8 and 255).toInt(), (colour and 255).toInt())
            assertEquals("dark $dark, $own to $green", light(own), light(green), .02f)
        }
    }

    @Test fun whereThePictureIsGoneItAddsNothing() {
        assertEquals("black adds nothing by Screen", Triple(0, 0, 0), at(0x00FFFFFF, true, .5f, .5f))
        assertEquals("white takes nothing by Multiply", Triple(255, 255, 255), at(0x00000000, false, .5f, .5f))
    }

    @Test fun itGivesWayAtTheBottomAndOnTheLeft() {
        fun strength(dark: Boolean, x: Float, y: Float) = light(at(if (dark) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(), dark, x, y)).let { if (dark) it else 1f - it }
        for (dark in listOf(true, false)) {
            assertEquals(1f, strength(dark, .9f, .1f), .01f)
            assertEquals("60 % less at the left edge", .4f, strength(dark, 0f, .1f), .02f)
            assertEquals("and at the bottom", .4f, strength(dark, .9f, .995f), .03f)
        }
    }

    @Test fun theDarkEdgeUnderAWidePictureIsLightInTheLightTheme() {
        val band = HeroGeometry.Layout(true, 0f, 0f, area.width, 600f, HeroGeometry.FADE)
        val tint = HeroGeometry.EXTENSION_TINT_COLOR
        val under = light(at(tint, false, .9f, .7f, band))
        assertTrue("$under", under > light(at(tint, false, .9f, .1f, band)) + .4f)
        assertTrue(abs(light(at(tint, true, .9f, .1f, band)) - .07f) < .03f)
    }
}
