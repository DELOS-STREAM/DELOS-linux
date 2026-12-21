package com.limelight.shell

import com.limelight.shell.platform.ShellKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamMenuTourTest {
    /** The PC dock as StreamMenuRoot builds it: Resume, Keyboard, Overlay, Bitrate, Upscaler, Frame generation, More, Disconnect, Quit. */
    private val pcDock = listOf(
        BarItem.RESUME to false, BarItem.KEYBOARD to false, BarItem.OVERLAY to true, BarItem.BRIGHTNESS to true, BarItem.BITRATE to true,
        BarItem.UPSCALER to true, BarItem.MORE to true, BarItem.DISCONNECT to false, BarItem.QUIT to false,
    )

    @Test fun theTourWalksTheDockFromLeftToRightTryingWhatOpensAPage() {
        val steps = StreamMenuTour.steps(pcDock)
        assertEquals(pcDock.map { it.first }, steps.map { it.item })
        assertEquals(
            listOf(BarItem.OVERLAY, BarItem.BRIGHTNESS, BarItem.BITRATE, BarItem.UPSCALER, BarItem.MORE),
            steps.filter { it.kind == StreamMenuTour.Kind.TRY }.map { it.item },
        )
    }

    @Test fun aTriedTileWaitsUntilItsPageClosesThenTheNextStepComes() {
        val run = TourRun(StreamMenuTour.steps(pcDock), start = 2)
        assertEquals(BarItem.OVERLAY, run.step.item)
        assertEquals(TourKey.TRY, StreamMenuTour.key(ShellKeys.KEYCODE_BUTTON_A, run.step))
        run.tried()
        assertTrue(run.trying)
        assertEquals(BarItem.OVERLAY, run.step.item)
        run.pageClosed()
        assertFalse(run.trying)
        assertEquals(BarItem.BRIGHTNESS, run.step.item)
        // A page that closes while no step is tried (the player opened one himself) moves nothing
        run.pageClosed()
        assertEquals(BarItem.BRIGHTNESS, run.step.item)
    }

    @Test fun rightAndLeftMoveBAndBackEndAnInfoTilesActionCountsAsRead() {
        val steps = StreamMenuTour.steps(pcDock)
        val resume = steps.first()
        assertEquals(TourKey.NEXT, StreamMenuTour.key(ShellKeys.KEYCODE_DPAD_RIGHT, resume))
        assertEquals(TourKey.BACK, StreamMenuTour.key(ShellKeys.KEYCODE_DPAD_LEFT, resume))
        assertEquals(TourKey.END, StreamMenuTour.key(ShellKeys.KEYCODE_BUTTON_B, resume))
        assertEquals(TourKey.END, StreamMenuTour.key(ShellKeys.KEYCODE_BACK, resume))
        assertEquals(TourKey.ACT, StreamMenuTour.key(ShellKeys.KEYCODE_BUTTON_A, resume))
        assertEquals(TourKey.PASS, StreamMenuTour.key(ShellKeys.KEYCODE_DPAD_DOWN, resume))
        val run = TourRun(steps, start = 0)
        run.back()
        assertEquals(0, run.index)
        repeat(steps.size - 1) { run.next() }
        assertEquals(BarItem.QUIT, run.step.item)
        assertFalse(run.ended)
        run.next()
        assertTrue(run.ended)
    }

    @Test fun aPausedTourGoesOnWhereItStoppedOnAShorterDock() {
        // A console's dock has no Keyboard: a step stored on a PC's longer dock stays inside the shorter one
        val console = pcDock.filter { it.first != BarItem.KEYBOARD }
        val run = TourRun(StreamMenuTour.steps(console), start = 20)
        assertEquals(BarItem.QUIT, run.step.item)
        assertTrue(TourRun(emptyList(), start = 0).ended)
    }
}
