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

    /** WCAG 2's contrast for a shape that carries meaning (an icon, a mark). */
    const val MIN_MARK = 3f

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

    /**
     * [text] made [lighter] (or darker) in its own hue and saturation until it reads over a background of luminance [background]; itself
     * where it already does.
     */
    fun lifted(text: Color, background: Float, lighter: Boolean): Color {
        if (contrast(text.luminance(), background) >= MIN_CONTRAST) return text
        val (hue, sat, light) = text.hsl()
        var l = light
        while (l > 0f && l < 100f) {
            l = (l + if (lighter) STEP else -STEP).coerceIn(0f, 100f)
            val lifted = hsl(hue, sat, l)
            if (contrast(lifted.luminance(), background) >= MIN_CONTRAST) return lifted
        }
        return if (lighter) Color.White else Color.Black
    }

    /**
     * What is written on a [fill]: the design's [ink] where it reads; else white or the dark ink of [hue], whichever stands out more, the
     * dark one darkened as far as it needs. One of the two always reads: no fill is too close to both black and white.
     */
    fun inkOn(fill: Color, ink: Color, hue: Float): Color {
        val under = fill.luminance()
        if (contrast(ink.luminance(), under) >= MIN_CONTRAST) return ink
        val dark = hsl(hue, 60f, 12f)
        if (contrast(1f, under) >= maxOf(MIN_CONTRAST, contrast(dark.luminance(), under))) return Color.White
        return lifted(dark, under, lighter = false)
    }

    /** A mark (a tick, a knob) that lies on all of [fills], a gradient's ends: the design's [ink] where it holds [MIN_MARK] on each, else white, the dark ink of [hue] or black, whichever does best. */
    fun markOn(fills: List<Color>, ink: Color, hue: Float): Color {
        fun worst(c: Color) = fills.minOf { contrast(c.luminance(), it.luminance()) }
        return if (worst(ink) >= MIN_MARK) ink else listOf(Color.White, hsl(hue, 60f, 12f), Color.Black).maxBy(::worst)
    }

    /**
     * Whether the theme's ink [text] gives way to the other one ([otherInk]) over a picture of luminance [background]: when it holds less than
     * [GIVES_WAY], and back only from [COMES_BACK] on ([other]: it has given way), so a picture near the limit does not make it flicker.
     */
    fun givesWay(text: Color, background: Float, other: Boolean): Boolean = contrast(text.luminance(), background) < if (other) COMES_BACK else GIVES_WAY

    /**
     * The ink opposite to the theme's over a picture whose mean color there is [picture], its luminance [background]: very dark (in a light theme
     * very light) with a breath of the picture's own hue, never black, never colorful, and as far as it needs to read.
     */
    fun otherInk(picture: Color, background: Float, darkTheme: Boolean): Color {
        val (hue, sat) = picture.hsl()
        return lifted(hsl(hue, sat.coerceAtMost(INK_SATURATION), if (darkTheme) 14f else 94f), background, lighter = !darkTheme)
    }

    /**
     * [content], a tag's words, readable over [background]: itself where it reads, else lighter (in a light theme darker) in its own hue; where
     * not even that reads, the opposite ink of its hue. [other]: it is that already, and stays so until the theme's side reads clearly.
     */
    fun readable(content: Color, background: Float, darkTheme: Boolean, other: Boolean): Color {
        // What white (in a light theme black) would hold: whether this side can read at all, with room to spare on the way back
        val own = contrast(if (darkTheme) 1f else 0f, background)
        val opposite = contrast(if (darkTheme) 0f else 1f, background)
        if (own >= MIN_CONTRAST && (!other || own >= MIN_CONTRAST * 1.2f || opposite < MIN_CONTRAST)) {
            val lift = lifted(content.copy(alpha = 1f), background, lighter = darkTheme)
            return if (lift == content.copy(alpha = 1f)) content else lift
        }
        val (hue, sat) = content.hsl()
        return lifted(hsl(hue, sat.coerceAtMost(60f), if (darkTheme) 16f else 92f), background, lighter = !darkTheme)
    }

    /** Large bold signs over a picture: under this the ink changes, above that it changes back. */
    const val GIVES_WAY = 2.8f
    const val COMES_BACK = 3.6f
    private const val INK_SATURATION = 34f

    /** The lightness step of [lifted], percent: under what the eye tells apart. */
    private const val STEP = .5f
}
