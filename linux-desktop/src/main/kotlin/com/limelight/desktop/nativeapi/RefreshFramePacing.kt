// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

/** Port of Android's RefreshRelease.java. The caller owns the pictures associated with these refresh targets. */
internal class RefreshFramePacing(private val newest: Boolean, private val minIntervalNs: Long) {
    private var gridPresentNs = 0L
    private var gridDeadlineNs = 0L
    private var periodNs = 0L
    private var lastTargetNs = 0L
    private var backlogSinceNs = 0L
    private var lastHeld = false

    fun publish(presentNs: Long, deadlineNs: Long, refreshPeriodNs: Long) {
        if (refreshPeriodNs <= 0) return
        gridPresentNs = presentNs
        gridDeadlineNs = minOf(deadlineNs, presentNs)
        periodNs = refreshPeriodNs
    }

    /** The display refresh a new picture should target. A matching queued target is replaced, not appended. */
    fun target(nowNs: Long): Long {
        val period = periodNs
        if (period <= 0) return 0
        val next = gridPresentNs + ceilDiv(nowNs - gridDeadlineNs, period) * period
        val lastStillWaiting = lastTargetNs != 0L && lastTargetNs > next - period / 2
        if (newest) {
            if (lastStillWaiting) return lastTargetNs
            val earliest = lastTargetNs + minIntervalNs - GRID_JITTER_NS
            lastHeld = !lastHeld && lastTargetNs != 0L && minIntervalNs > 0 && next < earliest
            lastTargetNs = if (lastHeld) next + ceilDiv(earliest - next, period) * period else next
        } else {
            if (!lastStillWaiting) {
                backlogSinceNs = 0L
                lastTargetNs = next
            } else if (backlogSinceNs != 0L && nowNs - backlogSinceNs >= BACKLOG_TRIM_NS) {
                backlogSinceNs = 0L // Reuse the tail target, dropping the frame just before this one.
            } else {
                if (backlogSinceNs == 0L) backlogSinceNs = nowNs
                lastTargetNs += period
            }
        }
        return lastTargetNs
    }

    fun reject(targetStillQueued: Long) { lastTargetNs = targetStillQueued }

    fun reset() {
        lastTargetNs = 0L
        backlogSinceNs = 0L
        lastHeld = false
    }

    private companion object {
        const val GRID_JITTER_NS = 250_000L
        const val BACKLOG_TRIM_NS = 500_000_000L
        fun ceilDiv(value: Long, divisor: Long): Long = -Math.floorDiv(-value, divisor)
    }
}
