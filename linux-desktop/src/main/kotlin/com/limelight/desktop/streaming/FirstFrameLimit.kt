// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

/**
 * When a stream without a shown picture is given up, [limitMs] each: no picture was decoded since [startMs], or decoded ones were not drawn
 * although the window could. A window behind Steam's menu or on another workspace draws nothing, and that is no fault of the stream.
 */
internal class FirstFrameLimit(private val limitMs: Long, private val startMs: Long) {
    private var last = startMs
    private var undrawnMs = 0L

    /** Asked every few moments; [drawing]: the window is in front and draws. */
    fun over(nowMs: Long, decoded: Boolean, drawing: Boolean): Boolean {
        // A long gap between two looks was no time to draw in either
        val step = (nowMs - last).coerceIn(0L, LONGEST_STEP_MS)
        last = nowMs
        if (!decoded) return nowMs - startMs >= limitMs
        if (drawing) undrawnMs += step
        return undrawnMs >= limitMs
    }

    companion object {
        const val PERIOD_MS = 250L
        private const val LONGEST_STEP_MS = 2 * PERIOD_MS
    }
}
