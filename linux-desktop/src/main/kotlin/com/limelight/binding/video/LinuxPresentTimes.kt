// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import java.util.function.LongUnaryOperator

/**
 * The DELOS window's present times for the statistics overlay (#162): Android's real present times where the device reports them
 * (DisplayTimestampTracker on the SGSR output's EGL timestamps), otherwise the compositor's estimate (AbFrames with PresentTimeline).
 * A Linux window gets no present feedback per frame, so the present of each drawn video frame is the compositor's estimate: the first
 * display refresh after the window's swap returned ([estimate], which the window's pacer gives from the kernel's DRM vblanks or its
 * refresh timer, WindowFramePacer). The estimates go through Android's DisplayTimestampTracker, so the trace, the 1% low and
 * Render + sync are counted exactly as Android counts them. UI thread.
 */
class LinuxPresentTimes {
    private val tracker = DisplayTimestampTracker()
    private val stages = LatencyStages()
    private val present = LongArray(1)
    private var lastCompleteFrame = Long.MIN_VALUE
    private var completeTotalNs = 0L
    private var completeCount = 0
    private val source = DisplayTimestampTracker.Source { _, out ->
        out[0] = -1
        out[1] = -1
        out[2] = present[0]
        0
    }

    /** The expected present of a window frame whose swap returned at the given time (System.nanoTime); null: no estimate. */
    @Volatile var estimate: LongUnaryOperator? = null

    /** The display's refresh rate as the pacer measures it, -1 while unknown. */
    @Volatile var refreshHz = -1f

    /** The window drew the video frame [frameId] (available at [availableNs]) from [drawStartNs] and swapped it at [swappedNs]. */
    fun swapped(frameId: Long, availableNs: Long, drawStartNs: Long, swappedNs: Long, completeNs: Long = 0L) {
        val expected = estimate?.applyAsLong(swappedNs) ?: return
        presented(frameId, availableNs, drawStartNs, expected, completeNs)
    }

    /**
     * The video frame [frameId] (available at [availableNs], drawn from [drawStartNs]) is expected on screen at [presentNs]: the HDR
     * stream window's frames come here with its own pacer's estimate.
     */
    @Synchronized
    fun presented(frameId: Long, availableNs: Long, drawStartNs: Long, presentNs: Long, completeNs: Long = 0L) {
        if (presentNs <= 0L) return
        // Count each new picture once: menu redraws must not inflate its complete-to-present delay.
        if (frameId != lastCompleteFrame) {
            lastCompleteFrame = frameId
            if (completeNs > 0L && completeNs <= drawStartNs && drawStartNs <= presentNs) {
                completeTotalNs += presentNs - completeNs
                completeCount++
            }
        }
        present[0] = presentNs
        tracker.add(frameId, availableNs, drawStartNs)
        tracker.poll(source, stages)
    }

    /**
     * The last 42 present intervals in ms (oldest first), the 1% low of the presented frame rate (-1 while too few) and the average
     * draw start to present in ms of the frames since the last call (-1: none); null before any present was estimated.
     */
    @Synchronized
    fun take(): Window? {
        val window = tracker.takePresentWindow()
        if (window.intervalsMs().isEmpty() && window.renderMs() < 0f) return null
        val completeMs = if (completeCount > 0) completeTotalNs / (completeCount * 1_000_000f) else -1f
        completeTotalNs = 0L
        completeCount = 0
        return Window(window.intervalsMs(), window.lowFps(), window.renderMs(), completeMs)
    }

    class Window(val intervalsMs: FloatArray, val lowFps: Float, val renderMs: Float, val completeToPresentMs: Float = -1f)

    companion object {
        /**
         * Missed frame opportunities per second in validated present [intervals] at [fps] (MediaCodecDecoderRenderer.java:2822
         * statsJudder); null with fewer than two intervals or no target.
         */
        fun judderPerSecond(intervals: FloatArray?, fps: Int): Float? {
            if (intervals == null || intervals.size < 2 || fps <= 0) return null
            var duration = 0f
            var missed = 0
            for (interval in intervals) {
                duration += interval
                missed += maxOf(0, Math.round(interval * fps / 1000f) - 1)
            }
            return missed * 1000f / duration
        }
    }
}
