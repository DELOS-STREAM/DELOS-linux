// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import kotlin.math.abs

/**
 * Port of Android's RefreshRelease.java: which refresh each decoded picture is shown on. The caller owns the pictures associated with
 * these refresh targets.
 *
 * [newest] is Android's Policy.NEWEST (Balanced, RefreshRelease.java:18-30): the pictures keep the stream's cadence with one frame of
 * slack (DELOS-android #324). Each picture is aimed at the refresh nearest to one stream frame ([frameIntervalNs]) after the one
 * before (60 FPS on 120 Hz: every second refresh; on 144 Hz: two and three refreshes in turn), never before the first refresh it can
 * make. A picture that comes a little early waits in the queue, so arrival jitter of up to a frame neither drops a picture nor shows
 * one twice; a late one is shown at the first refresh it can make and the cadence goes on from there. Only a picture more than one
 * stream frame ahead of the first refresh it could make (a burst, or the host's clock ran ahead) takes the refresh of the one still
 * waiting, so the delay never grows past one frame.
 *
 * Else Policy.IN_ORDER (Smoothest video, Balanced with FPS limit): every picture in order, a backlog of half a second cut by one.
 */
internal class RefreshFramePacing(private val newest: Boolean, private val frameIntervalNs: Long) {
    private var gridPresentNs = 0L
    private var gridDeadlineNs = 0L
    private var periodNs = 0L
    private var lastTargetNs = 0L
    private var backlogSinceNs = 0L
    /** [newest]'s cadence: the exact time one stream frame after the last picture's (not on the grid), 0 after a reset. */
    private var cadenceNs = 0L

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
            // RefreshRelease.java:99-120
            val cadence = cadenceNs + frameIntervalNs
            val target = if (lastTargetNs == 0L || frameIntervalNs <= 0) {
                if (lastStillWaiting) lastTargetNs else next
            } else {
                // The refresh nearest one stream frame after the last picture
                val slot = gridPresentNs + Math.floorDiv(cadence - gridPresentNs + period / 2, period) * period
                when {
                    // Late: the first refresh it can make
                    slot < next -> next
                    // More than a frame ahead of the first refresh it could make: it takes the waiting picture's refresh
                    slot - next > frameIntervalNs + period / 2 -> if (lastStillWaiting) lastTargetNs else next
                    else -> slot
                }
            }
            // The cadence goes on from the refresh the picture got, or from its exact time when it got the refresh nearest it
            cadenceNs = if (lastTargetNs != 0L && frameIntervalNs > 0 && abs(target - cadence) <= period / 2) cadence else target
            lastTargetNs = target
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

    /** The queue had no room for the last picture: the timeline goes on from the newest one still queued. */
    fun reject(targetStillQueued: Long) {
        lastTargetNs = targetStillQueued
        cadenceNs = targetStillQueued
    }

    fun reset() {
        lastTargetNs = 0L
        backlogSinceNs = 0L
        cadenceNs = 0L
    }

    private companion object {
        const val BACKLOG_TRIM_NS = 500_000_000L
        fun ceilDiv(value: Long, divisor: Long): Long = -Math.floorDiv(-value, divisor)
    }
}
