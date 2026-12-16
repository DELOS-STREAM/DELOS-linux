// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import org.junit.Assert.assertEquals
import org.junit.Test

class DesktopTrackpadMouseTest {
    @Test fun slowMovesOnAScaledScreenAddUpInsteadOfGettingLost() {
        val steps = DesktopTrackpadMouse.Steps()
        // One screen pixel a poll on a 2x screen is half a pointer pixel: every second poll moves the pointer, both ways
        assertEquals(listOf(0 to 0, 1 to -1, 0 to 0, 1 to -1), List(4) { steps.move(1, -1, 2.0) })
    }

    @Test fun theWheelTurnsWholeNotchesAndKeepsTheRestForTheNextTurn() {
        val steps = DesktopTrackpadMouse.Steps()
        assertEquals(0, steps.notches(60))
        assertEquals(1, steps.notches(60))
        assertEquals(2, steps.notches(250))
        // The 10 left over count against a turn the other way
        assertEquals(0, steps.notches(-100))
        assertEquals(-1, steps.notches(-30))
    }
}
