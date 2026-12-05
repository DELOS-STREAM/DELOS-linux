// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import kotlin.math.abs

/** Android NanoPacer's stability and PTS clock, without waiting on the decoder thread. */
internal class NanoFramePacing(streamFps: Int, refreshHz: Int) {
    private val hz = minOf(streamFps, refreshHz)
    private val period = 1_000_000_000L / hz
    private val stableThreshold = if (hz >= 90) 8 else 6
    private val unstableThreshold = if (hz >= 90) 12 else 8
    private val tolerance = if (hz >= 90) 0.10f else 0.15f
    private var stable = 0
    private var unstable = 0
    private var lastArrival = 0L
    private var ema = period
    private var active = false
    private var nextDeadline = 0L
    private var ptsBase = Long.MIN_VALUE
    private var lastPts = Long.MIN_VALUE
    private var monoBase = 0L
    private var slip = 0L

    /** Zero means immediately eligible. While waiting, new decodes replace the pending frame. */
    fun target(now: Long, ptsUs: Long): Long {
        observe(now)
        if (!active) return 0
        if (ptsBase == Long.MIN_VALUE || ptsUs < lastPts || ptsUs - lastPts > 500_000L) {
            ptsBase = ptsUs
            lastPts = ptsUs
            monoBase = now
            slip = 0L
            if (nextDeadline == 0L) nextDeadline = now + period
            return nextDeadline
        }
        lastPts = ptsUs
        val ideal = monoBase + (ptsUs - ptsBase) * 1_000L
        slip = (slip + (0.05f * (ideal - now - slip)).toLong()).coerceIn(-period, period)
        val target = maxOf(ideal - slip, nextDeadline)
        return if (target - now <= -period) now else target
    }

    /** Advance only when the pending frame is selected; replacing a pending frame must not advance the phase. */
    fun presented(target: Long) {
        if (active && target != 0L) nextDeadline = target + period
    }

    private fun observe(now: Long) {
        if (lastArrival == 0L) {
            lastArrival = now
            return
        }
        val sample = now - lastArrival
        if (sample < period / 2) return
        lastArrival = now
        if (sample > 2 * period) return
        ema += (0.2f * (sample - ema)).toLong()
        if (abs(ema - period) <= (period * tolerance).toLong()) {
            stable = minOf(stable + 1, stableThreshold)
            unstable = 0
        } else {
            unstable = minOf(unstable + 1, unstableThreshold)
            stable = 0
        }
        if (!active && stable >= stableThreshold) {
            active = true
            stable = 0
            nextDeadline = now + period
            ptsBase = Long.MIN_VALUE
        } else if (active && unstable >= unstableThreshold) {
            active = false
            unstable = 0
            nextDeadline = 0L
        }
    }
}
