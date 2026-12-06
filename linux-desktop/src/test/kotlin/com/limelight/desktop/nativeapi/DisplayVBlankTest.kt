// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import org.junit.Assert.assertEquals
import org.junit.Test

/** The predicted refresh of a frame from the display's vblanks, for the statistics' present trace. */
class DisplayVBlankTest {
    @Test fun aFrameAfterTheLastVBlankIsShownAtTheNextOne() {
        assertEquals(110L, DisplayVBlank.firstAfter(last = 100, period = 10, now = 100))
        assertEquals(130L, DisplayVBlank.firstAfter(last = 100, period = 10, now = 125))
    }

    @Test fun aFrameTimedAfterNewerVBlanksKeepsItsOwnRefresh() {
        // The HDR window's frames are read up to a second after they were submitted: each keeps the refresh after its own submit,
        // not the newest vblank, or the trace becomes one spike per read and Render + sync about half a second
        assertEquals(100L, DisplayVBlank.firstAfter(last = 100, period = 10, now = 95))
        assertEquals(90L, DisplayVBlank.firstAfter(last = 100, period = 10, now = 85))
        assertEquals(90L, DisplayVBlank.firstAfter(last = 100, period = 10, now = 80))
        assertEquals(-890L, DisplayVBlank.firstAfter(last = 100, period = 10, now = -891))
    }
}
