// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LinuxPhaseLockTest {
    private var now = 105 * MS
    private val lock = LinuxPhaseLock { now }

    @Test fun predictedPictureCanJoinItsRefreshButJitterDoesNotSubmitTwice() {
        for (frame in 6..10) lock.onDecoded(frame * 10 * MS)
        lock.onDrawn(MS)
        assertFalse(lock.select(116 * MS, 113 * MS, 10 * MS, false))
        assertEquals(111 * MS + MS / 2, lock.waitUntilNs)
        now = 110 * MS
        lock.onDecoded(now)
        assertTrue(lock.select(116 * MS + 50_000, 113 * MS + 50_000, 10 * MS, true))
        assertEquals(113 * MS, lock.nextRefreshNs)
        assertFalse(lock.select(116 * MS + 100_000, 113 * MS + 100_000, 10 * MS, true))
    }

    @Test fun missedWindowKeepsNewestPictureForTheNextRefreshAndCannotStarve() {
        lock.onDrawn(2 * MS)
        now = 112 * MS
        assertFalse(lock.select(116 * MS, 113 * MS, 10 * MS, true))
        assertEquals(0L, lock.waitUntilNs)
        now = 122 * MS
        assertTrue(lock.select(126 * MS, 123 * MS, 10 * MS, true))
        assertTrue(lock.forced)
        lock.reset()
        assertFalse(lock.select(136 * MS, 133 * MS, 10 * MS, false))
        assertEquals(0L, lock.waitUntilNs)
    }

    private companion object { const val MS = 1_000_000L }
}
