package com.limelight.shell

import androidx.compose.ui.focus.FocusRequester
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The focus after a launch or a stream: back to the game that was started, else to the screen's element. */
class FocusTrackerReturnTest {
    /**
     * A cancelled launch (or a stream) ends while the started game's cover is no longer on any element (the row moved on): the
     * screen's element takes the focus, so the controller is not left without one.
     */
    @Test fun theScreensElementTakesTheFocusWhenTheStartedGameIsGone() {
        val tracker = FocusTracker()
        tracker.focused(FocusRequester(), null, null, adjustable = false)
        var asked = 0
        assertTrue(tracker.returnFocus { asked++; true })
        assertEquals(1, asked)
    }

    /** A launch nothing was focused for (a shortcut's): the screen's element takes the focus. */
    @Test fun theScreensElementTakesTheFocusWhenNothingWasTracked() {
        var asked = 0
        assertTrue(FocusTracker().returnFocus { asked++; true })
        assertEquals(1, asked)
    }
}
