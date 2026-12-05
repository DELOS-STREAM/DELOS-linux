// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * An HDR stream enters the screen once (DELOS-linux#7): the DELOS window never shows the stream while the HDR window may still open
 * or is not on screen yet (no SDR picture of the game), and the loader opens onto the stream exactly once, only where it is shown.
 */
class HdrEntranceTest {
    @Test fun anHdrStreamNeverShowsInTheDelosWindowAndOpensOnceTheHdrWindowIsOnScreen() {
        // The connection runs before the HDR window shows its content (the window manager still opens it)
        val entrance = HdrEntrance()
        val opened = mutableListOf<String>()
        entrance.start(hdr = true)
        assertTrue(entrance.holdsShell)
        assertFalse(entrance.inDelosWindow)
        entrance.decided(opened = true)
        assertFalse(entrance.inDelosWindow)
        if (entrance.connectionStarted()) opened += "connection"
        assertFalse(entrance.inDelosWindow)
        assertTrue(entrance.holdsShell)
        if (entrance.shown()) opened += "on screen"
        if (entrance.shown()) opened += "on screen again"
        assertEquals(listOf("on screen"), opened)
        assertFalse(entrance.holdsShell)
        assertFalse(entrance.inDelosWindow)
    }

    @Test fun anHdrWindowAlreadyOnScreenOpensTheLoaderWithTheConnection() {
        val entrance = HdrEntrance()
        entrance.start(hdr = true)
        entrance.decided(opened = true)
        assertFalse(entrance.shown())
        assertFalse(entrance.inDelosWindow)
        assertTrue(entrance.connectionStarted())
    }

    @Test fun anSdrStreamShowsInTheDelosWindowOnceDecided() {
        val entrance = HdrEntrance()
        entrance.start(hdr = true)
        assertFalse(entrance.inDelosWindow)
        entrance.decided(opened = false)
        assertTrue(entrance.inDelosWindow)
        assertFalse(entrance.holdsShell)
        assertTrue(entrance.connectionStarted())
        // Without HDR there is nothing to decide
        val sdr = HdrEntrance()
        sdr.start(hdr = false)
        assertTrue(sdr.inDelosWindow)
    }

    @Test fun aFailedStartShowsItsResultWhereTheStreamIs() {
        val entrance = HdrEntrance()
        entrance.start(hdr = true)
        entrance.failed()
        assertFalse(entrance.holdsShell)
        assertTrue(entrance.inDelosWindow)
    }

    @Test fun everyWaitingPhaseEndsLiveOrFailedWhatEverStalls() {
        var now = 0L
        // The window never shows its content: it is taken as shown, and the stream goes on to its arrival and live
        val hidden = HdrEntrance { now }
        hidden.start(hdr = true)
        hidden.decided(opened = true)
        assertEquals(HdrEntrance.Phase.OPENING, hidden.phase)
        assertEquals(HdrEntrance.Overdue.NONE, hidden.overdue())
        now += HdrEntrance.ON_SCREEN_WAIT_MS + 1
        assertEquals(HdrEntrance.Overdue.TAKE_AS_SHOWN, hidden.overdue())
        hidden.shown()
        assertTrue(hidden.connectionStarted())
        assertEquals(HdrEntrance.Phase.ARRIVING, hidden.phase)
        hidden.arrived()
        assertEquals(HdrEntrance.Phase.LIVE, hidden.phase)
        now += 3_600_000L
        assertEquals(HdrEntrance.Overdue.NONE, hidden.overdue())
        // No picture ever arrives: the arrival's limit ends the stream
        val dark = HdrEntrance { now }
        dark.start(hdr = true)
        dark.decided(opened = true)
        dark.shown()
        dark.connectionStarted()
        now += HdrEntrance.ARRIVAL_LIMIT_MS + 1
        assertEquals(HdrEntrance.Overdue.FAIL, dark.overdue())
        dark.failed()
        assertEquals(HdrEntrance.Phase.FAILED, dark.phase)
        assertEquals(HdrEntrance.Overdue.NONE, dark.overdue())
        // The window's opening never decides: the decision's limit ends the stream
        val stuck = HdrEntrance { now }
        stuck.start(hdr = true)
        now += HdrEntrance.DECIDE_LIMIT_MS + 1
        assertEquals(HdrEntrance.Overdue.FAIL, stuck.overdue())
    }
}
