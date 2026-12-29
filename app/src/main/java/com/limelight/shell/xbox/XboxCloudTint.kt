package com.limelight.shell.xbox

import androidx.compose.ui.graphics.ImageBitmap
import com.limelight.shell.ui.HeroArea
import com.limelight.shell.ui.HeroBitmaps
import com.limelight.shell.ui.HeroDraw
import com.limelight.shell.ui.HeroGeometry
import com.limelight.shell.ui.StageMetrics
import kotlin.math.roundToInt

/** A game's picture as it lies over the wave, made for the [dark] or the light theme and for [area]. */
internal class CloudTinted(val image: ImageBitmap, val dark: Boolean, val area: HeroArea)

/**
 * The focused game in the background of the Game Pass library and its Game info (owner, 2026-12-29): its wide picture, softly blurred, in the wave's
 * green alone, faint over the wave. Everything is worked out once into a small bitmap; a frame only draws it.
 */
internal object XboxCloudTint {
    /** How strong the picture is over the wave. */
    const val STRENGTH = .15f

    /** Its blur, stage px, as the app background's own setting counts it ([HeroBitmaps]). */
    const val BLUR = 5

    private const val DARK = 0xFF6FC21C.toInt()
    private const val LIGHT = 0xFF4F9A12.toInt()

    /** How far the picture gives way to the ground at the bottom and on the left, behind the texts. */
    private const val FADES = .6f

    /** [source] prepared under [key]; call off the main thread. */
    fun prepare(key: String, source: ImageBitmap, stage: StageMetrics, dark: Boolean): CloudTinted {
        val area = HeroArea.of(stage)
        val width = HeroBitmaps.WIDTH
        val height = HeroBitmaps.height(area)
        val pixels = HeroDraw.scaledPixels(HeroBitmaps.render(key, source, BLUR, area), width, height)
        tint(pixels, width, height, area, stage.stageWidth, stage.stageHeight, HeroGeometry.layout(area, source.width, source.height), dark)
        return CloudTinted(waveBitmap(pixels, width, height), dark, area)
    }

    /**
     * Turns [pixels], a picture over the whole [area] whose opacity is its diagonal fade, into the green one on a ground that adds nothing to the wave:
     * black, which `Screen` leaves alone, or white, which `Multiply` does. Each pixel keeps its light. [layout]: under a wide picture's band lies its dark
     * extension, which the light theme takes for a light one.
     */
    fun tint(pixels: IntArray, width: Int, height: Int, area: HeroArea, stageWidth: Float, stageHeight: Float, layout: HeroGeometry.Layout, dark: Boolean) {
        val greens = IntArray(256) { shade(if (dark) DARK else LIGHT, it / 255f) }
        val ground = if (dark) 0f else 1f
        for (y in 0 until height) {
            val at = (y + .5f) / height * area.height
            val down = (((at - (area.height - stageHeight) / 2f) / stageHeight - .42f) / .58f).coerceIn(0f, 1f)
            val lift = if (dark || !layout.extended) 0f else HeroGeometry.EXTENSION_TINT * .93f * XboxWave.step01(layout.bottom - layout.fade, layout.bottom, at)
            for (x in 0 until width) {
                val across = ((x + .5f) / width * area.width - (area.width - stageWidth) / 2f) / stageWidth
                val keep = (1f - FADES * down) * (1f - FADES * (1f - across / .38f).coerceIn(0f, 1f))
                val c = pixels[y * width + x]
                val light = (((c shr 16 and 255) * .3f + (c shr 8 and 255) * .59f + (c and 255) * .11f) / 255f + lift).coerceAtMost(1f)
                val green = greens[(XboxWave.mix(ground, light, (c ushr 24) / 255f) * 255f).roundToInt().coerceIn(0, 255)]
                fun part(shift: Int) = XboxWave.mix(ground * 255f, (green shr shift and 255).toFloat(), keep).roundToInt() shl shift
                pixels[y * width + x] = (255 shl 24) or part(16) or part(8) or part(0)
            }
        }
    }

    /** [colour] as bright as [light], as the `color` blend mode makes it: moved by the same amount in every part, then drawn back into the range towards that light. */
    private fun shade(colour: Int, light: Float): Int {
        val r = (colour shr 16 and 255) / 255f
        val g = (colour shr 8 and 255) / 255f
        val b = (colour and 255) / 255f
        val move = light - (r * .3f + g * .59f + b * .11f)
        val low = minOf(r, g, b) + move
        val high = maxOf(r, g, b) + move
        fun part(v: Float): Int {
            var to = v + move
            if (low < 0f) to = light + (to - light) * light / (light - low)
            if (high > 1f) to = light + (to - light) * (1f - light) / (high - light)
            return (to.coerceIn(0f, 1f) * 255f).roundToInt()
        }
        return (255 shl 24) or (part(r) shl 16) or (part(g) shl 8) or part(b)
    }
}
