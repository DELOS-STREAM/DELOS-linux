// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.input.PadEvent
import com.limelight.desktop.input.TrackpadPointer
import com.limelight.desktop.input.TrackpadPointer.Button
import com.limelight.desktop.input.TrackpadPointer.Kind
import com.limelight.desktop.input.TrackpadPointer.SceneEvent
import com.limelight.shell.ui.WheelFinger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackpadPointerTest {
    private val left = PadEvent.MouseButton.LEFT
    private val right = PadEvent.MouseButton.RIGHT

    @Test fun thePointerStartsInTheMiddleAndOnePollsMovesAreOneMove() {
        val pointer = TrackpadPointer()
        assertEquals(listOf(SceneEvent(Kind.MOVE, 650f, 403f, primary = false, secondary = false)),
            pointer.events(listOf(PadEvent.Pointer(1, 7, 5), PadEvent.Pointer(1, 3, -2)), 1280f, 800f))
    }

    @Test fun thePointerStaysInsideTheScene() {
        val pointer = TrackpadPointer()
        assertEquals(SceneEvent(Kind.MOVE, 1279f, 0f, primary = false, secondary = false),
            pointer.events(listOf(PadEvent.Pointer(1, 5000, -5000)), 1280f, 800f).single())
    }

    @Test fun aQuickPressIsAClickWhereThePointerIsAfterTheMoveBeforeIt() {
        val pointer = TrackpadPointer()
        assertEquals(listOf(
            SceneEvent(Kind.MOVE, 650f, 400f, primary = false, secondary = false),
            SceneEvent(Kind.PRESS, 650f, 400f, primary = true, secondary = false, button = Button.PRIMARY),
            SceneEvent(Kind.RELEASE, 650f, 400f, primary = false, secondary = false, button = Button.PRIMARY),
        ), pointer.events(listOf(PadEvent.Pointer(1, 10, 0), PadEvent.MouseButton(1, left, true), PadEvent.MouseButton(1, left, false)), 1280f, 800f))
    }

    @Test fun theLeftTrackpadsClickIsTheSecondaryButtonAndAMoveWhileHeldCarriesIt() {
        val pointer = TrackpadPointer()
        val events = pointer.events(listOf(PadEvent.MouseButton(1, right, true), PadEvent.Pointer(1, 0, 4)), 1280f, 800f)
        assertEquals(listOf(
            SceneEvent(Kind.PRESS, 640f, 400f, primary = false, secondary = true, button = Button.SECONDARY),
            SceneEvent(Kind.MOVE, 640f, 404f, primary = false, secondary = true),
        ), events)
        // A second release of a button that is already up sends nothing
        assertEquals(1, pointer.events(listOf(PadEvent.MouseButton(1, right, false), PadEvent.MouseButton(1, right, false)), 1280f, 800f).size)
    }

    @Test fun theWheelTurnsInNotchesWithComposesDirections() {
        val pointer = TrackpadPointer()
        // 120ths of a notch up and right: Compose's wheel counts down and right as positive
        assertEquals(SceneEvent(Kind.SCROLL, 640f, 400f, primary = false, secondary = false, scrollX = 0.5f, scrollY = -1.5f),
            pointer.events(listOf(PadEvent.Wheel(1, up = 180, right = 60)), 1280f, 800f).single())
    }

    @Test fun theWheelsFingerComesInOrderWithItsScrollsAndTellsTheShell() {
        val pointer = TrackpadPointer()
        val events = pointer.events(listOf(
            PadEvent.WheelFinger(1, PadEvent.WheelFinger.DOWN), PadEvent.Wheel(1, up = 0, right = 60),
            PadEvent.WheelFinger(1, PadEvent.WheelFinger.UP_SPINNING), PadEvent.Wheel(1, up = 0, right = 30),
        ), 1280f, 800f)
        assertEquals(listOf(Kind.FINGER, Kind.SCROLL, Kind.FINGER, Kind.SCROLL), events.map { it.kind })
        assertEquals(listOf(PadEvent.WheelFinger.DOWN, PadEvent.WheelFinger.UP_SPINNING), events.filter { it.kind == Kind.FINGER }.map { it.finger })
        try {
            TrackpadPointer.tellWheelFinger(PadEvent.WheelFinger.DOWN)
            assertTrue(WheelFinger.held)
            TrackpadPointer.tellWheelFinger(PadEvent.WheelFinger.UP_SPINNING)
            assertFalse(WheelFinger.held)
            assertTrue(WheelFinger.coasting)
            TrackpadPointer.tellWheelFinger(PadEvent.WheelFinger.STOPPED)
            assertFalse(WheelFinger.coasting)
        } finally {
            TrackpadPointer.tellWheelFinger(PadEvent.WheelFinger.UP)
        }
    }
}
