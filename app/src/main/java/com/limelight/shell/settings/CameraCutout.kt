package com.limelight.shell.settings

import kotlin.math.max
import kotlin.math.min

/**
 * The Camera cutout setting (#166): what the stream does with a punch hole, notch or Dynamic Island in the screen. [WHOLE],
 * the default, draws the picture over the whole panel and the cutout hides a little of it; [BESIDE] keeps the picture out of
 * the cutout's band, which stays black, and the screen's native resolution becomes the panel without that band ([freeSize]),
 * so the host renders exactly what is seen. The row exists only on a screen that reports a cutout. DELOS for Apple has the
 * same setting (`CameraCutout` in DelosData).
 */
object CameraCutout {
    const val KEY = "list_display_cutout"
    const val WHOLE = "whole"
    const val BESIDE = "beside"

    /** The step the cutout-free size is rounded down to: a multiple every hardware encoder takes. */
    const val ALIGN = 8

    /** Whether [values] keep the picture beside the cutout. */
    fun beside(values: Map<String, *>): Boolean = values[KEY] == BESIDE

    /**
     * The landscape size of a [width] x [height] screen (as it is turned now) without the cutout's safe insets [left], [top],
     * [right] and [bottom] (pixels, in the same orientation), each side rounded down to [ALIGN]; null when the insets are all zero.
     */
    fun freeSize(width: Int, height: Int, left: Int, top: Int, right: Int, bottom: Int): Pair<Int, Int>? {
        if (left <= 0 && top <= 0 && right <= 0 && bottom <= 0) return null
        val w = width - left - right
        val h = height - top - bottom
        if (w <= 0 || h <= 0) return null
        return align(max(w, h)) to align(min(w, h))
    }

    private fun align(value: Int): Int = value / ALIGN * ALIGN
}
