// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import kotlin.math.abs

/**
 * The captured mouse's relative motion out of the window's pointer positions: each move counts from the position before it, and the
 * pointer goes back to the middle ([warp]) when it is far from it, so it never reaches the window's edge.
 *
 * A warp takes effect behind the moves already on their way to the window, so a position that arrives after one may still belong to the
 * motion before it. Counting every position from the middle sent such a motion twice, and a mouse that moves without a pause (Steam
 * Input's "joystick mouse") jittered on the PC (DELOS-STREAM/DELOS-linux#56). A position belongs to whichever is nearer: the last one,
 * or the middle the pointer was sent to; they are at least [moved]'s reach apart, far more than one move.
 */
internal class CapturedPointer(private val warp: (x: Int, y: Int) -> Unit) {
    private var tracking = false
    private var lastX = 0
    private var lastY = 0
    /** A warp to ([warpX], [warpY]) at [warpedAt] (ms) that no position has shown yet. */
    private var warping = false
    private var warpX = 0
    private var warpY = 0
    private var warpedAt = 0L

    /** The motion of the last [moved]. */
    var dx = 0
        private set
    var dy = 0
        private set

    /** The pointer comes from elsewhere (the capture starts, it enters the picture): the next position is no motion. */
    fun restart() {
        tracking = false
        warping = false
    }

    /**
     * The pointer is at ([x], [y]) at [now] (ms): [dx] and [dy] are its motion since the last position. More than [reach] away from the
     * middle ([middleX], [middleY]), and at the start, it is sent there.
     */
    fun moved(x: Int, y: Int, middleX: Int, middleY: Int, reach: Int, now: Long) {
        val first = !tracking
        if (first) {
            tracking = true
            lastX = x
            lastY = y
        } else if (warping && distance(x, y, warpX, warpY) <= distance(x, y, lastX, lastY)) {
            warping = false
            lastX = warpX
            lastY = warpY
        }
        dx = x - lastX
        dy = y - lastY
        lastX = x
        lastY = y
        // One warp at a time: a second one on its way would make the first one's middle look like a motion back
        if (warping && now - warpedAt < WARP_RETRY_MS) return
        if (!first && abs(x - middleX) <= reach && abs(y - middleY) <= reach) return
        warping = true
        warpX = middleX
        warpY = middleY
        warpedAt = now
        warp(middleX, middleY)
    }

    private fun distance(x: Int, y: Int, toX: Int, toY: Int): Long {
        val byX = (x - toX).toLong()
        val byY = (y - toY).toLong()
        return byX * byX + byY * byY
    }

    private companion object {
        /** A warp nothing showed for this long did not happen (the window had no focus): it is asked for again. */
        const val WARP_RETRY_MS = 250L
    }
}
