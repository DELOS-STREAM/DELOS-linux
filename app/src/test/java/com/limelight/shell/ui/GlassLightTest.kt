package com.limelight.shell.ui

import androidx.compose.ui.geometry.Offset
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

    @Test fun lyingFlatTheLightRestsStraightUp() {
        assertEquals(Offset(0f, -1f), glassTiltDirection(0f, 0f, 0))
    }

    @Test fun aSmallTiltClearlyTurnsTheLightTowardTheRaisedSide() {
        // 3 m/s² (some 18°) to the right: all the way to the right edge; half of it: half the way
        val right = glassTiltDirection(3f, 0f, 0)
        assertEquals(1f, right.x, .02f)
        assertEquals(0f, right.y, .02f)
        val half = glassTiltDirection(1.5f, 0f, 0)
        assertEquals(kotlin.math.sin(Math.PI / 4).toFloat(), half.x, .03f)
        // Top raised toward the player: the light stays up; top lowered: it goes down
        assertEquals(-1f, glassTiltDirection(0f, 3f, 0).y, .02f)
        assertEquals(1f, glassTiltDirection(0.01f, -3f, 0).y, .02f)
        assertEquals(Offset(0f, -1f), glassTiltDirection(Float.NaN, 0f, 0))
    }

    @Test fun theTurnFollowsTheDisplaysRotation() {
        // The screen's right is the device's −y at 90°, −x at 180°, +y at 270°
        assertEquals(1f, glassTiltDirection(0f, -3f, 1).x, .02f)
        assertEquals(1f, glassTiltDirection(-3f, 0f, 2).x, .02f)
        assertEquals(1f, glassTiltDirection(0f, 3f, 3).x, .02f)
    }

    @Test fun theLightTurnsRoundTheMiddleAtItsDistance() {
        val right = glassLightAt(90f)
        assertEquals(GLASS_LIGHT_DISTANCE, right.x, 1e-4f)
        assertEquals(0f, right.y, 1e-4f)
        assertEquals(-GLASS_LIGHT_DISTANCE, glassLightAt(0f).y, 1e-4f)
    }

    @Test fun readingsAreSmoothedAndAStillDeviceRedrawsNothing() {
        val filter = GlassTiltFilter()
        // The first reading of a tilt to the right moves the light only part of the way
        val first = filter.feed(3f, 0f, 0)!!
        assertTrue(first.x < glassLightAt(90f).x)
        assertTrue(first.x > 0f)
        // Held there, it settles at the right
        repeat(100) { filter.feed(3f, 0f, 0) }
        assertNull("a light already there is not redrawn", filter.feed(3f, 0f, 0))
        // Back to rest after the sensor stops
        filter.reset()
        assertNull(filter.feed(0f, 0f, 0))
    }
}
