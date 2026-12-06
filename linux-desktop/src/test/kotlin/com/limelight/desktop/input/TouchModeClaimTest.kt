// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.desktop.input.TouchModeClaim.Companion.ABSENT
import com.limelight.desktop.input.TouchModeClaim.Companion.KEEP
import com.limelight.desktop.input.TouchModeClaim.Companion.PASSTHROUGH
import org.junit.Assert.assertArrayEquals
import org.junit.Test

/** gamescope's touch mode while DELOS has the focus: Passthrough, and Steam's mode back afterwards. */
class TouchModeClaimTest {
    private val leftClick = 1

    @Test fun theFocusedDelosGetsPassthroughAndGivesTheModeBack() {
        // Steam's root holds Left click, DELOS's own root has no mode (it reads as Hover there, so it is never written)
        val claim = TouchModeClaim(2)
        assertArrayEquals(intArrayOf(PASSTHROUGH, KEEP), claim.step(true, intArrayOf(leftClick, ABSENT)))
        assertArrayEquals(intArrayOf(KEEP, KEEP), claim.step(true, intArrayOf(PASSTHROUGH, ABSENT)))
        assertArrayEquals(intArrayOf(leftClick, KEEP), claim.step(false, intArrayOf(PASSTHROUGH, ABSENT)))
        assertArrayEquals(intArrayOf(KEEP, KEEP), claim.step(false, intArrayOf(leftClick, ABSENT)))
    }

    @Test fun steamsWriteWhileFocusedIsOverriddenAgain() {
        // Steam writes its mode at every focus change (its menu over DELOS): DELOS takes Passthrough back while it keeps the focus
        val claim = TouchModeClaim(1)
        claim.step(true, intArrayOf(leftClick))
        assertArrayEquals(intArrayOf(PASSTHROUGH), claim.step(true, intArrayOf(2)))
        assertArrayEquals(intArrayOf(2), claim.step(false, intArrayOf(PASSTHROUGH)))
    }

    @Test fun aModeSteamWroteAfterTheFocusLeftStays() {
        val claim = TouchModeClaim(1)
        claim.step(true, intArrayOf(leftClick))
        assertArrayEquals(intArrayOf(KEEP), claim.step(false, intArrayOf(3)))
    }

    @Test fun passthroughSetBySteamIsNeverTakenAway() {
        val claim = TouchModeClaim(1)
        assertArrayEquals(intArrayOf(KEEP), claim.step(true, intArrayOf(PASSTHROUGH)))
        assertArrayEquals(intArrayOf(KEEP), claim.step(false, intArrayOf(PASSTHROUGH)))
    }
}
