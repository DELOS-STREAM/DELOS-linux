package com.limelight.shell.ui

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The glass light (G1): where it rests, how a tilt turns it on every display rotation, and how readings are smoothed. */
class GlassLightTest {
    @Test fun atRestTheLightSitsAboveTheMiddleSoTheTopAndBottomOfTheRimLight() {
        val light = GlassLight()
        // A 200 x 100 surface: the middle, moved up by the distance's share of the half height
        assertEquals(IntOffset(100, (50 - 50 * GLASS_LIGHT_DISTANCE).toInt()), light.align(IntSize.Zero, IntSize(200, 100), LayoutDirection.Ltr))
        // Light is physical: a right-to-left layout does not mirror it
        assertEquals(light.align(IntSize.Zero, IntSize(200, 100), LayoutDirection.Ltr), light.align(IntSize.Zero, IntSize(200, 100), LayoutDirection.Rtl))
    }

    @Test fun lyingFlatOrTiltedForwardKeepsTheLightAboveTheMiddle() {
        assertEquals(0f, glassTiltDegrees(0f, 0f, 0), 0f)
        // Held upright toward the player: no sideways tilt, no turn
        assertEquals(0f, glassTiltDegrees(0f, 9.81f, 0), 0f)
    }

    @Test fun aSidewaysTiltTurnsTheLightTowardTheSkyAtMostTheMaximum() {
        // Natural orientation: the sky to the device's right (+x) turns the light clockwise, toward the right
        assertEquals(GLASS_TILT_MAX_DEGREES, glassTiltDegrees(9.81f, 0f, 0), .01f)
        assertEquals(-GLASS_TILT_MAX_DEGREES, glassTiltDegrees(-9.81f, 0f, 0), .01f)
        assertEquals(GLASS_TILT_MAX_DEGREES / 2f, glassTiltDegrees(9.81f / 2f, 0f, 0), .01f)
        // A shake beyond gravity still turns it no further
        assertEquals(GLASS_TILT_MAX_DEGREES, glassTiltDegrees(30f, 0f, 0), .01f)
        assertEquals(0f, glassTiltDegrees(Float.NaN, 0f, 0), 0f)
    }

    @Test fun theTurnFollowsTheDisplaysRotation() {
        // The screen's right is the device's −y at 90°, −x at 180°, +y at 270°
        assertEquals(GLASS_TILT_MAX_DEGREES, glassTiltDegrees(0f, -9.81f, 1), .01f)
        assertEquals(GLASS_TILT_MAX_DEGREES, glassTiltDegrees(-9.81f, 0f, 2), .01f)
        assertEquals(GLASS_TILT_MAX_DEGREES, glassTiltDegrees(0f, 9.81f, 3), .01f)
    }

    @Test fun theLightTurnsRoundTheMiddleAtItsDistance() {
        val right = glassLightAt(90f)
        assertEquals(GLASS_LIGHT_DISTANCE, right.x, 1e-4f)
        assertEquals(0f, right.y, 1e-4f)
        assertEquals(-GLASS_LIGHT_DISTANCE, glassLightAt(0f).y, 1e-4f)
    }

    @Test fun readingsAreSmoothedAndAStillDeviceRedrawsNothing() {
        val filter = GlassTiltFilter()
        // The first reading of a full tilt moves the light only part of the way
        val first = filter.feed(9.81f, 0f, 0)!!
        assertTrue(first.x < glassLightAt(GLASS_TILT_MAX_DEGREES).x)
        assertTrue(first.x > 0f)
        // Held there, it settles at the full turn
        repeat(100) { filter.feed(9.81f, 0f, 0) }
        assertNull("a light already there is not redrawn", filter.feed(9.81f, 0f, 0))
        // Back to rest after the sensor stops
        filter.reset()
        assertNull(filter.feed(0f, 0f, 0))
    }
}
