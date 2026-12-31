// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

/**
 * The HDR stream's watchdog (DELOS-STREAM/DELOS-linux#7), on its own thread so a stuck UI thread cannot silence it: it drives
 * [HdrEntrance]'s limits and checks that the HDR window keeps taking and showing the stream's frames. Each [check] looks at the
 * numbers now and returns what to do; the caller runs it every [PERIOD_MS] and acts (on the UI thread, which it also watches).
 */
internal class HdrWatchdog(private val noFrameMs: Long) {
    sealed interface Verdict {
        data object Fine : Verdict
        /** The HDR window did not show its content in time: the stream goes on in it all the same. */
        data object TakeAsShown : Verdict
        /** The stream cannot go on: [reason] for the log and the result. */
        data class Fail(val reason: String, val noVideo: Boolean) : Verdict
    }

    /** What the watchdog sees at one moment: the clock, the entrance and the HDR window's counters. */
    class Numbers(
        val nowMs: Long,
        val overdue: HdrEntrance.Overdue,
        val phase: HdrEntrance.Phase,
        /** When the connection started (the clock), 0 before. */
        val connectedAtMs: Long,
        val received: Long,
        val presented: Long,
        val refused: Long,
        val revealed: Boolean,
    )

    private var lastReceived = -1L
    private var lastPresented = -1L
    private var lastRefused = -1L
    // When the window last took a frame, since when it has taken frames without showing one, and since when it has refused them
    private var receivedAt = 0L
    private var unshownSinceAt = 0L
    private var refusedSinceAt = 0L

    fun check(numbers: Numbers): Verdict {
        val now = numbers.nowMs
        when (numbers.overdue) {
            HdrEntrance.Overdue.TAKE_AS_SHOWN -> return Verdict.TakeAsShown
            HdrEntrance.Overdue.FAIL -> return Verdict.Fail("the stream's start did not finish in time (${numbers.phase})", false)
            HdrEntrance.Overdue.NONE -> Unit
        }
        if (numbers.connectedAtMs <= 0L || numbers.phase == HdrEntrance.Phase.FAILED) return Verdict.Fine
        if (numbers.received != lastReceived) {
            lastReceived = numbers.received
            receivedAt = now
            refusedSinceAt = 0L
            // Counted from the first frame that waits, not from the last one shown: between them the stream may have stood still
            if (unshownSinceAt == 0L) unshownSinceAt = now
        }
        if (numbers.presented != lastPresented || !numbers.revealed) {
            lastPresented = numbers.presented
            unshownSinceAt = 0L
        }
        if (numbers.refused != lastRefused) {
            if (lastRefused >= 0 && refusedSinceAt == 0L && now - receivedAt >= STALL_MS / 2) refusedSinceAt = now
            lastRefused = numbers.refused
        }
        if (numbers.received == 0L && now - numbers.connectedAtMs > noFrameMs) {
            return Verdict.Fail("no video frame reached the HDR window ${noFrameMs / 1000} s after the connection started", true)
        }
        if (refusedSinceAt > 0L && now - refusedSinceAt > STALL_MS) {
            return Verdict.Fail("the HDR window takes none of the stream's frames", true)
        }
        // Frames come but none is shown any more: the window's presenter stopped
        if (unshownSinceAt > 0L && numbers.received > 0 && receivedAt - unshownSinceAt > STALL_MS) {
            return Verdict.Fail("the HDR window stopped showing the stream's frames", true)
        }
        return Verdict.Fine
    }

    companion object {
        const val PERIOD_MS = 250L

        /** How long frames may come without the window showing or taking any. */
        const val STALL_MS = 2_000L

        /** How long the UI thread may not run a posted turn before the watchdog logs where it stands. */
        const val UI_STALL_MS = 5_000L
    }
}
