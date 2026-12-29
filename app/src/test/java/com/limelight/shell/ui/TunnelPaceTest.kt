package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** A launch tunnel draws every frame, but for a start that waits for minutes. */
class TunnelPaceTest {
    /** How many frames of a [hz] display are drawn in the second that begins at [second]. */
    private fun drawn(hz: Int, second: Int, opening: Float = 0f): Int {
        val pace = TunnelPace()
        pace.due(0, 0f)
        return (0 until hz).count { pace.due(second * 1_000_000_000L + it * 1_000_000_000L / hz, opening) }
    }

    @Test fun everyFrameInTheFirstMinuteAndAboutThirtyAfterIt() {
        assertEquals(60, drawn(60, 30))
        assertEquals(120, drawn(120, 59))
        assertEquals(30, drawn(60, 61))
        assertEquals(30, drawn(120, 600))
    }

    @Test fun theOpeningIntoTheStreamIsNeverThinnedOut() = assertEquals(120, drawn(120, 600, opening = .1f))
}
