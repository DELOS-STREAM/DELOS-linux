// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.preferences.PreferenceConfiguration.ScaleMode
import kotlin.math.roundToInt

/** Where the stream's picture sits in its view (the video scale modes of Android's stream) and a pointer there in video pixels. */
object VideoPointerMapper {
    data class Point(val x: Int, val y: Int)

    /** The picture's rectangle in view pixels; it may reach past the view (FILL crops). */
    data class Area(val left: Float, val top: Float, val width: Float, val height: Float)

    /**
     * Where a [videoWidth] × [videoHeight] picture is drawn in a [viewWidth] × [viewHeight] view: [ScaleMode.FIT] keeps its shape
     * inside the view (black bars), [ScaleMode.FILL] keeps its shape and covers the view (cropped), [ScaleMode.STRETCH] fills it.
     */
    fun area(viewWidth: Float, viewHeight: Float, videoWidth: Int, videoHeight: Int, mode: ScaleMode = ScaleMode.FIT, alignTop: Boolean = false): Area? {
        if (viewWidth <= 0f || viewHeight <= 0f || videoWidth <= 0 || videoHeight <= 0) return null
        if (mode == ScaleMode.STRETCH) return Area(0f, 0f, viewWidth, viewHeight)
        val sx = viewWidth / videoWidth
        val sy = viewHeight / videoHeight
        val scale = if (mode == ScaleMode.FILL) maxOf(sx, sy) else minOf(sx, sy)
        val width = videoWidth * scale
        val height = videoHeight * scale
        return Area((viewWidth - width) / 2f, if (alignTop) 0f else (viewHeight - height) / 2f, width, height)
    }

    /** The video pixel under ([x], [y]) of the view, clamped to the picture. */
    fun map(x: Float, y: Float, viewWidth: Float, viewHeight: Float, videoWidth: Int, videoHeight: Int, mode: ScaleMode = ScaleMode.FIT, alignTop: Boolean = false): Point? {
        val area = area(viewWidth, viewHeight, videoWidth, videoHeight, mode, alignTop) ?: return null
        val px = ((x - area.left) * videoWidth / area.width).toInt().coerceIn(0, videoWidth - 1)
        val py = ((y - area.top) * videoHeight / area.height).toInt().coerceIn(0, videoHeight - 1)
        return Point(px, py)
    }

    /** AWT wheel rotation is positive down; Moonlight's high-resolution wheel is positive up, in 120ths. */
    fun wheelRotationToMoonlight(rotation: Double): Int {
        if (!rotation.isFinite()) return 0
        return (-rotation * 120.0).coerceIn(Short.MIN_VALUE.toDouble(), Short.MAX_VALUE.toDouble()).roundToInt()
    }
}
