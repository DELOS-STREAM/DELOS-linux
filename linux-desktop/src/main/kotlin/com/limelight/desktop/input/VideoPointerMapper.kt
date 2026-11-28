// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import kotlin.math.roundToInt

/** Maps a pointer in a letterboxed ContentScale.Fit surface to source-video coordinates. */
object VideoPointerMapper {
    data class Point(val x: Int, val y: Int)

    fun map(x: Float, y: Float, viewWidth: Float, viewHeight: Float, videoWidth: Int, videoHeight: Int): Point? {
        if (viewWidth <= 0f || viewHeight <= 0f || videoWidth <= 0 || videoHeight <= 0) return null
        val scale = minOf(viewWidth / videoWidth, viewHeight / videoHeight)
        val renderedWidth = videoWidth * scale
        val renderedHeight = videoHeight * scale
        val left = (viewWidth - renderedWidth) / 2f
        val top = (viewHeight - renderedHeight) / 2f
        val px = ((x - left) / scale).toInt().coerceIn(0, videoWidth - 1)
        val py = ((y - top) / scale).toInt().coerceIn(0, videoHeight - 1)
        return Point(px, py)
    }

    /** AWT wheel rotation is positive down; Moonlight's high-resolution wheel is positive up, in 120ths. */
    fun wheelRotationToMoonlight(rotation: Double): Int {
        if (!rotation.isFinite()) return 0
        return (-rotation * 120.0).coerceIn(Short.MIN_VALUE.toDouble(), Short.MAX_VALUE.toDouble()).roundToInt()
    }
}
