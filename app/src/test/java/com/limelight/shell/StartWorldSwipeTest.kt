package com.limelight.shell

import com.limelight.shell.screens.StartWorldSwipe
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.PlatformSide.PC
import com.limelight.shell.side.PlatformSide.PLAYSTATION
import com.limelight.shell.side.PlatformSide.XBOX
import com.limelight.shell.side.ShellSide
import com.limelight.shell.xbox.XboxDebug
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartWorldSwipeTest {
    @After fun reset() { ShellSide.endSwipe(); ShellSide.set(PC); XboxDebug.on = false }

    private fun target(from: Int, position: Float, velocity: Float, last: Int = 1) = StartWorldSwipe.target(from, position, velocity, 1000f, last)

    @Test fun slowDragTurnsFromAFifthOfAPageEitherWay() {
        assertEquals(0, target(0, .19f, 0f))
        assertEquals(1, target(0, .2f, 0f))
        assertEquals(1, target(1, .81f, 0f))
        assertEquals(0, target(1, .8f, 0f))
        // From the middle of three
        assertEquals(0, target(1, .8f, 0f, last = 2))
        assertEquals(1, target(1, 1.19f, 0f, last = 2))
        assertEquals(2, target(1, 1.2f, 0f, last = 2))
    }

    @Test fun flickTurnsInItsDirectionRegardlessOfPosition() {
        assertEquals(1, target(0, .02f, -301f))
        assertEquals(0, target(1, .98f, 301f))
        assertEquals(0, target(0, .1f, -299f))
        // Back over the page it began on, and past the ends
        assertEquals(1, target(1, .9f, -301f, last = 2))
        assertEquals(1, target(1, 1.1f, 301f, last = 2))
        assertEquals(1, target(0, -.1f, -301f))
        assertEquals(0, target(1, 1.1f, 301f))
        assertEquals(2, target(2, 2.05f, -301f, last = 2))
    }

    @Test fun oneSwipeTurnsOnePageAtMost() {
        assertEquals(1, target(0, 1.6f, 0f, last = 2))
        assertEquals(1, target(0, 1.6f, -500f, last = 2))
        assertEquals(1, target(2, .3f, 500f, last = 2))
    }

    @Test fun theSidesGoRound() {
        assertEquals(3, StartWorldSwipe.turn(2, 2.3f, 0f, 1000f))
        assertEquals(-1, StartWorldSwipe.turn(0, -.02f, 301f, 1000f))
        assertEquals(listOf(2, 0, 0, 1), listOf(-.6f, -.4f, 2.6f, 4f).map { StartWorldSwipe.page(it, 3) })
        // The first page comes in from the right past the last one, the last from the left before the first; with two sides too
        assertEquals(.7f, StartWorldSwipe.offset(0, 2.3f, 3), .0001f)
        assertEquals(-.7f, StartWorldSwipe.offset(2, -.3f, 3), .0001f)
        assertEquals(.7f, StartWorldSwipe.offset(0, 1.3f, 2), .0001f)
        assertEquals(-.7f, StartWorldSwipe.offset(1, -.3f, 2), .0001f)
        assertEquals(.7f, StartWorldSwipe.offset(1, .3f, 2), .0001f)
    }

    @Test fun travelIsOneToOneWithinPagesAndQuarterSpeedBeyondBothEnds() {
        for (position in listOf(0f, .2f, .5f, .9f, 1f)) assertEquals(position, StartWorldSwipe.rubberBand(position, 1), 0f)
        assertEquals(-.1f, StartWorldSwipe.rubberBand(-.4f, 1), .00001f)
        assertEquals(1.1f, StartWorldSwipe.rubberBand(1.4f, 1), .00001f)
        assertEquals(1.4f, StartWorldSwipe.rubberBand(1.4f, 2), 0f)
        assertEquals(2.1f, StartWorldSwipe.rubberBand(2.4f, 2), .00001f)
    }

    @Test fun paletteCrossesHalfwayImmediatelyInBothDirections() {
        ShellSide.set(PC)
        ShellSide.beginSwipe(0f)
        for ((position, side) in listOf(.4999f to PC, .5f to PLAYSTATION, .6f to PLAYSTATION, .4f to PC, -.1f to PC)) {
            ShellSide.followSwipe(position)
            assertEquals("$position", side, ShellSide.preview)
            assertEquals(PC, ShellSide.active.value)
        }
        // Without XBOX the PC comes after PlayStation again
        ShellSide.followSwipe(1.6f)
        assertEquals(PC, ShellSide.preview)
        XboxDebug.on = true
        assertEquals(XBOX, ShellSide.preview)
    }

    @Test fun commitKeepsPreviewAndNormalSwitchRestoresNonSwipeBackground() {
        ShellSide.beginSwipe(1f)
        ShellSide.set(PLAYSTATION)
        ShellSide.endSwipe()
        assertEquals(PLAYSTATION, ShellSide.active.value)
        assertEquals(PLAYSTATION, ShellSide.preview)
        assertTrue(ShellSide.swipeTransition)
        ShellSide.set(PC)
        assertEquals(PC, ShellSide.preview)
        assertFalse(ShellSide.swipeTransition)
    }
}
