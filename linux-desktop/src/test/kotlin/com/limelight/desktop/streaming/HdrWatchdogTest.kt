// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * The HDR stream's watchdog (DELOS-linux#7): a stream whose HDR window gets no frame, takes none or stops showing them ends with a
 * result instead of a tunnel or a frozen picture; a stream that runs, pauses or still opens is left alone.
 */
class HdrWatchdogTest {
    private fun numbers(now: Long, received: Long, presented: Long, refused: Long = 0, revealed: Boolean = true,
                        overdue: HdrEntrance.Overdue = HdrEntrance.Overdue.NONE) =
        HdrWatchdog.Numbers(now, overdue, HdrEntrance.Phase.LIVE, connectedAtMs = 1_000, received = received, presented = presented,
            refused = refused, revealed = revealed)

    @Test fun aRunningOrPausedStreamIsFine() {
        val watchdog = HdrWatchdog(noFrameMs = 10_000)
        var now = 1_000L
        var frames = 0L
        repeat(40) {
            now += 250
            frames += 22
            assertEquals(HdrWatchdog.Verdict.Fine, watchdog.check(numbers(now, frames, frames)))
        }
        // The game shows a still picture: no frame comes and none is shown, for a long time
        repeat(80) {
            now += 250
            assertEquals(HdrWatchdog.Verdict.Fine, watchdog.check(numbers(now, frames, frames)))
        }
    }

    @Test fun noFrameAfterTheConnectionEndsTheStream() {
        val watchdog = HdrWatchdog(noFrameMs = 10_000)
        assertEquals(HdrWatchdog.Verdict.Fine, watchdog.check(numbers(9_000, 0, 0)))
        val verdict = assertIs<HdrWatchdog.Verdict.Fail>(watchdog.check(numbers(11_500, 0, 0)))
        assertEquals(true, verdict.noVideo)
    }

    @Test fun framesThatComeButAreNotShownEndTheStream() {
        val watchdog = HdrWatchdog(noFrameMs = 10_000)
        var now = 1_000L
        var received = 0L
        assertEquals(HdrWatchdog.Verdict.Fine, watchdog.check(numbers(now, received, 0)))
        var verdict: HdrWatchdog.Verdict = HdrWatchdog.Verdict.Fine
        while (verdict == HdrWatchdog.Verdict.Fine && now < 10_000) {
            now += 250
            received += 22
            verdict = watchdog.check(numbers(now, received, 0))
        }
        assertIs<HdrWatchdog.Verdict.Fail>(verdict)
        assertEquals(true, now - 1_000 <= HdrWatchdog.STALL_MS + 500)
    }

    /** The network stood still for some seconds, or the PC sent none: the first frame is drawn a moment after it came. */
    @Test fun theFirstFrameAfterAPauseHasItsTimeToBeShown() {
        val watchdog = HdrWatchdog(noFrameMs = 10_000)
        assertEquals(HdrWatchdog.Verdict.Fine, watchdog.check(numbers(1_250, 20, 20)))
        assertEquals(HdrWatchdog.Verdict.Fine, watchdog.check(numbers(5_000, 20, 20)))
        assertEquals(HdrWatchdog.Verdict.Fine, watchdog.check(numbers(5_250, 21, 20)))
        assertEquals(HdrWatchdog.Verdict.Fine, watchdog.check(numbers(5_500, 43, 43)))
    }

    /** A slow PC's first frame, which the window shows once its shaders are ready (hdr_presenter.cpp's Warmer, up to a second). */
    @Test fun aLateFirstFrameHasItsTimeToBeShown() {
        val watchdog = HdrWatchdog(noFrameMs = 10_000)
        for (now in 1_000L..4_000L step 250) assertEquals(HdrWatchdog.Verdict.Fine, watchdog.check(numbers(now, 0, 0)))
        assertEquals(HdrWatchdog.Verdict.Fine, watchdog.check(numbers(4_250, 5, 0)))
        assertEquals(HdrWatchdog.Verdict.Fine, watchdog.check(numbers(4_500, 27, 0)))
        assertEquals(HdrWatchdog.Verdict.Fine, watchdog.check(numbers(4_750, 49, 12)))
    }

    @Test fun framesTheWindowRefusesEndTheStream() {
        val watchdog = HdrWatchdog(noFrameMs = 60_000)
        var now = 1_000L
        // A few frames reach the window, then every frame is refused
        assertEquals(HdrWatchdog.Verdict.Fine, watchdog.check(numbers(now, 5, 5, refused = 0)))
        var refused = 0L
        var verdict: HdrWatchdog.Verdict = HdrWatchdog.Verdict.Fine
        while (verdict == HdrWatchdog.Verdict.Fine && now < 10_000) {
            now += 250
            refused += 22
            verdict = watchdog.check(numbers(now, 5, 5, refused = refused))
        }
        assertIs<HdrWatchdog.Verdict.Fail>(verdict)
    }

    @Test fun theEntrancesLimitsComeFirst() {
        val watchdog = HdrWatchdog(noFrameMs = 10_000)
        assertEquals(HdrWatchdog.Verdict.TakeAsShown, watchdog.check(numbers(2_000, 0, 0, overdue = HdrEntrance.Overdue.TAKE_AS_SHOWN)))
        assertIs<HdrWatchdog.Verdict.Fail>(watchdog.check(numbers(2_000, 0, 0, overdue = HdrEntrance.Overdue.FAIL)))
    }
}
