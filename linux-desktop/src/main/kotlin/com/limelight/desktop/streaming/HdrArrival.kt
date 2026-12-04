// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.binding.video.LaunchArrival

/**
 * The end of the launch tunnel in the HDR stream window: the loader drives it exactly as the DELOS window's
 * ([com.limelight.desktop.nativeapi.LaunchArrivalPass]): [setProgress] from LaunchArrival.ACTIVATE_AT to 1. The presenter draws the
 * pose ([pose], LaunchArrival's maths) over the HDR picture. It is ready once a frame was presented through it and complete once a
 * frame was presented after its end, as Android's `SgsrRenderer.arrivalFramePresented`. [presented] counts the presented frames.
 */
internal class HdrArrival(private val presented: () -> Long, private val log: (String) -> Unit) {
    @Volatile var progress = -1f
        private set
    @Volatile var error: String? = null
        private set
    @Volatile private var startedAt = -1L
    @Volatile private var endedAt = -1L
    private val values = FloatArray(LaunchArrival.POSE_FLOATS)

    val ready: Boolean get() = error == null && startedAt >= 0 && presented() > startedAt
    val complete: Boolean get() = error == null && endedAt >= 0 && presented() > endedAt

    /** From the loader: 0 to 1, negative to stop. Ignored once the arrival completed or failed (LaunchArrivalPass.setProgress). */
    fun setProgress(value: Float) {
        if ((complete || error != null) && value >= 0f) return
        val next = if (value.isNaN() || value < 0f) -1f else minOf(value, 1f)
        if (next < 0f && !complete) {
            startedAt = -1L
            endedAt = -1L
        } else {
            if (next >= 0f && startedAt < 0) startedAt = presented()
            if (next >= 1f && endedAt < 0) endedAt = presented()
        }
        progress = next
    }

    /** The loader gave up on the effect: the stream goes on without it. */
    fun reportError(message: String) {
        log("Launch image effect unavailable: $message")
        error = message
        progress = -1f
    }

    /** The pose now (LaunchArrival's POSE_FLOATS order), or null when the arrival does not run. UI thread. */
    fun pose(): FloatArray? {
        val now = progress
        if (now < 0f || now >= 1f || error != null) return null
        LaunchArrival.writePose(now, values)
        return values
    }
}
