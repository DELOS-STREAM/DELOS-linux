// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue

/**
 * The stream picture's pan and zoom mode (Android: PanZoomHandler and StreamPointerHandler's isPanZoomMode): while it is on, the
 * fingers zoom the picture between 1x and [MAX_SCALE] around their middle and pan it, kept within the window as Android keeps the
 * stream view within its parent (centred while smaller, top-aligned with "align top centre"). The window draws the picture scaled by
 * [scale] from its top left and moved by [x], [y] (Android's view scale with the pivot at 0,0 and its position), so the touches and
 * the mouse still land on the right place of the picture. Sizes and positions are window pixels.
 */
internal class PanZoom(private val topMode: Boolean) {
    var scale by mutableFloatStateOf(1f)
        private set
    var x by mutableFloatStateOf(0f)
        private set
    var y by mutableFloatStateOf(0f)
        private set
    private var width = 0f
    private var height = 0f

    /** The window's size (Android's parent and, unscaled, the stream view); a new size keeps the picture within it (handleSurfaceChange). */
    fun resize(width: Float, height: Float) {
        if (width == this.width && height == this.height) return
        this.width = width
        this.height = height
        constrain()
    }

    /** ScaleListener.onScale: [factor] around the fingers' middle [focusX], [focusY]. */
    fun zoom(factor: Float, focusX: Float, focusY: Float) {
        val newScale = (scale * factor).coerceIn(1f, MAX_SCALE)
        x = focusX + (x - focusX) / scale * newScale
        y = focusY + (y - focusY) / scale * newScale
        scale = newScale
        constrain()
    }

    /** GestureListener.onScroll: the fingers moved by [dx], [dy]. */
    fun pan(dx: Float, dy: Float) {
        x += dx
        y += dy
        constrain()
    }

    /** setInitialZoomAndPan: the zoom and pan the last stream left (the "Remember zoom and pan" setting). */
    fun restore(scale: Float, x: Float, y: Float) {
        this.scale = scale.coerceIn(1f, MAX_SCALE)
        this.x = x
        this.y = y
        constrain()
    }

    /** constrainToBounds: centred (or at the top) while the picture fits, never past an edge once it is larger. */
    private fun constrain() {
        if (width <= 0f || height <= 0f) return
        val childWidth = width * scale
        val childHeight = height * scale
        x = if (width >= childWidth) (width - childWidth) / 2 else x.coerceIn(width - childWidth, 0f)
        y = if (height >= childHeight) (if (topMode) 0f else (height - childHeight) / 2) else y.coerceIn(height - childHeight, 0f)
    }

    /**
     * The fingers of one touch event, in window pixels, [previous] where the same fingers were before: what Android's scale and scroll
     * detectors take from it (the change of their spread around their middle, then the middle's motion).
     */
    fun fingers(previous: List<Pair<Float, Float>>, current: List<Pair<Float, Float>>) {
        if (previous.size != current.size || current.isEmpty()) return
        val (px, py) = middle(previous)
        val (cx, cy) = middle(current)
        if (current.size >= 2) {
            val before = spread(previous, px, py)
            val now = spread(current, cx, cy)
            if (before > 0f && now > 0f) zoom(now / before, cx, cy)
        }
        pan(cx - px, cy - py)
    }

    private fun middle(points: List<Pair<Float, Float>>) = points.sumOf { it.first.toDouble() }.toFloat() / points.size to
        points.sumOf { it.second.toDouble() }.toFloat() / points.size

    /** ScaleGestureDetector's span: the fingers' average distance from their middle. */
    private fun spread(points: List<Pair<Float, Float>>, mx: Float, my: Float) =
        points.sumOf { Math.hypot((it.first - mx).toDouble(), (it.second - my).toDouble()) }.toFloat() / points.size

    companion object {
        const val MAX_SCALE = 10f
    }
}
