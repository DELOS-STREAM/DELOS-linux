package com.limelight.shell

import com.limelight.shell.ps.PsMode
import com.limelight.shell.screens.StartWorldSwipe
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StartWorldSwipeTest {
    @After fun resetMode() { PsMode.endSwipe(); PsMode.set(false) }

    @Test fun slowDragTurnsFromAFifthOfAPageEitherWay() {
        assertFalse(StartWorldSwipe.target(false, .19f, 0f, 1000f))
        assertTrue(StartWorldSwipe.target(false, .2f, 0f, 1000f))
        assertTrue(StartWorldSwipe.target(true, .81f, 0f, 1000f))
        assertFalse(StartWorldSwipe.target(true, .8f, 0f, 1000f))
    }

    @Test fun flickTurnsInItsDirectionRegardlessOfPosition() {
        assertTrue(StartWorldSwipe.target(false, .02f, -301f, 1000f))
        assertFalse(StartWorldSwipe.target(true, .98f, 301f, 1000f))
        assertFalse(StartWorldSwipe.target(false, .1f, -299f, 1000f))
    }

    @Test fun travelIsOneToOneWithinPagesAndQuarterSpeedBeyondBothEnds() {
        for (position in listOf(0f, .2f, .5f, .9f, 1f)) {
            assertEquals(position, StartWorldSwipe.rubberBand(position), 0f)
        }
        assertEquals(-.1f, StartWorldSwipe.rubberBand(-.4f), .00001f)
        assertEquals(1.1f, StartWorldSwipe.rubberBand(1.4f), .00001f)
    }

    @Test fun paletteCrossesHalfwayImmediatelyInBothDirections() {
        assertFalse(StartWorldSwipe.playStation(.4999f))
        assertTrue(StartWorldSwipe.playStation(.5f))
        PsMode.set(false)
        PsMode.beginSwipe(0f)
        PsMode.followSwipe(.6f)
        assertTrue(PsMode.preview)
        assertFalse(PsMode.active.value)
        PsMode.followSwipe(.4f)
        assertFalse(PsMode.preview)
        assertFalse(PsMode.active.value)
    }

    @Test fun commitKeepsPreviewAndNormalSwitchRestoresNonSwipeBackground() {
        PsMode.beginSwipe(1f)
        PsMode.set(true)
        PsMode.endSwipe()
        assertTrue(PsMode.active.value)
        assertTrue(PsMode.preview)
        assertTrue(PsMode.swipeTransition)
        PsMode.set(false)
        assertFalse(PsMode.preview)
        assertFalse(PsMode.swipeTransition)
    }
}
