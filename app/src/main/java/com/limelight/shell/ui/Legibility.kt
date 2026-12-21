package com.limelight.shell.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Text that stays legible over what lies under it (owner, 2026-12-21: the grey labels under the ratings and in the facts card read
 * poorly over a bright game background): a dim text color moves towards the strong one just as far as a contrast of [MIN_CONTRAST]
 * against the measured background needs ([HeroLuma]); over a dark background it stays as it is.
 */
object Legibility {
    /** WCAG 2's contrast for normal text (AA). */
    const val MIN_CONTRAST = 4.5f

    /** WCAG 2's contrast ratio of two relative luminances. */
    fun contrast(a: Float, b: Float): Float = (max(a, b) + .05f) / (min(a, b) + .05f)

    /** The relative luminance of an sRGB color given as 0..255 channels. */
    fun luminance(red: Int, green: Int, blue: Int): Float =
        .2126f * linear(red) + .7152f * linear(green) + .0722f * linear(blue)

    private fun linear(channel: Int): Float {
        val c = channel / 255f
        return if (c <= .04045f) c / 12.92f else ((c + .055f) / 1.055f).pow(2.4f)
    }

    /**
     * [dim] moved towards [strong] by the least share that reads at [MIN_CONTRAST] over a background of luminance [background]; all
     * the way to [strong] when even that does not reach it (then [strong] is the most legible it can be).
     */
    fun toward(dim: Color, strong: Color, background: Float): Color {
        if (contrast(dim.luminance(), background) >= MIN_CONTRAST) return dim
        if (contrast(strong.luminance(), background) < MIN_CONTRAST) return strong
        var low = 0f
        var high = 1f
        repeat(14) {
            val mid = (low + high) / 2f
            if (contrast(lerp(dim, strong, mid).luminance(), background) >= MIN_CONTRAST) high = mid else low = mid
        }
        return lerp(dim, strong, high)
    }
}
