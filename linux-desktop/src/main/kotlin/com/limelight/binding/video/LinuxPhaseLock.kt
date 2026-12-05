// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

/** The Linux window contributes a single predicted display timeline and owns the decoded frame slots. */
internal class LinuxPhaseLock(private val clock: () -> Long = System::nanoTime) {
    private val driver = PhaseLockDriver { clock() }
    private val decision = PhaseLockDriver.Snapshot()
    private var lastRefresh = Long.MIN_VALUE
    private var deadline = 0L

    val waitUntilNs: Long
        get() = if (decision.action == PhaseLockDriver.Action.WAIT_FRAME) decision.latestNs else 0L
    // At the current latch cutoff the window can begin targeting the following refresh.
    val nextRefreshNs: Long get() = deadline
    val forced: Boolean get() = decision.forced

    fun onDecoded(nowNs: Long) = driver.onFrameDequeued(nowNs)
    fun onDrawn(workNs: Long) = driver.onReleased(workNs)

    fun select(presentNs: Long, deadlineNs: Long, periodNs: Long, frameReady: Boolean): Boolean {
        if (lastRefresh == Long.MIN_VALUE || presentNs - lastRefresh > periodNs / 2) {
            lastRefresh = presentNs
            deadline = deadlineNs
            driver.publishRefresh(presentNs, deadlineNs, periodNs)
        }
        driver.decide(frameReady, 0, decision)
        return decision.action == PhaseLockDriver.Action.DRAW
    }

    fun reset() {
        driver.reset()
        lastRefresh = Long.MIN_VALUE
        deadline = 0L
        decision.action = PhaseLockDriver.Action.WAIT_REFRESH
    }
}
