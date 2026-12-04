package com.limelight.binding.video

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** A rectangle on the screen, pixels, from its top left corner. */
data class AmbientRect(val x: Float, val y: Float, val width: Float, val height: Float)

/**
 * The bars around a fitted picture on its screen, pixels (DELOS for Apple `AmbientBars`, MetalAmbient.swift); [of] is null
 * when the picture covers the screen.
 */
data class AmbientBars(
    /** The bars are above and below the picture (else left and right). */
    val topAndBottom: Boolean,
    /** The top or left bar's thickness, and the bottom or right one's (one may be 0 with a top-aligned picture). */
    val first: Float,
    val second: Float,
) {
    /** The bars' rectangles on a [width] × [height] screen (only those at least a pixel thick). */
    fun rectangles(width: Float, height: Float): List<AmbientRect> = buildList {
        if (topAndBottom) {
            if (first >= 1) add(AmbientRect(0f, 0f, width, first))
            if (second >= 1) add(AmbientRect(0f, height - second, width, second))
        } else {
            if (first >= 1) add(AmbientRect(0f, 0f, first, height))
            if (second >= 1) add(AmbientRect(width - second, 0f, second, height))
        }
    }

    companion object {
        /** The bars around [picture] on a [width] × [height] screen; null when there are none. */
        @JvmStatic fun of(picture: AmbientRect, width: Float, height: Float): AmbientBars? {
            val top = picture.y
            val bottom = height - picture.y - picture.height
            val left = picture.x
            val right = width - picture.x - picture.width
            return when {
                top + bottom >= 1 -> AmbientBars(true, max(0f, top), max(0f, bottom))
                left + right >= 1 -> AmbientBars(false, max(0f, left), max(0f, right))
                else -> null
            }
        }
    }
}

/** The pure parts of Ambient mode's drawing ([AmbientRenderer]): what is copied, where, and the Glow's edge samples. */
object AmbientGeometry {
    /** Blur's copy is this many times smaller than the screen, Glow's light field this many (MetalAmbient.swift). */
    const val BLUR_DIVISOR = 12
    const val GLOW_DIVISOR = 4

    /** The longest blur kernel, texels on each side. */
    const val MAXIMUM_RADIUS = 64

    /** Glow's copy of the picture: this many pixels per slice along the edges. */
    const val PIXELS_PER_SLICE = 4

    /** The prototype's stage: its sizes are pixels of a screen this wide, so they scale with the screen's longer side. */
    @JvmStatic fun scale(width: Float, height: Float): Float = max(width, height) / 1920f

    /**
     * The part of the picture Blur's fill shows: the picture covers the screen and the prototype's margin around it (twice the
     * blur plus 40 px), centred. `x, y, width, height` in the picture's own coordinates, 0–1.
     */
    @JvmStatic fun blurCrop(pictureWidth: Float, pictureHeight: Float, width: Float, height: Float, margin: Float): AmbientRect {
        val cover = max((width + 2 * margin) / pictureWidth, (height + 2 * margin) / pictureHeight)
        val shownX = min(1f, width / (cover * pictureWidth))
        val shownY = min(1f, height / (cover * pictureHeight))
        return AmbientRect((1 - shownX) / 2, (1 - shownY) / 2, shownX, shownY)
    }

    /**
     * The size of Blur's copy of the whole picture: its [blurCrop] part has the screen's size divided by [BLUR_DIVISOR], as
     * DELOS for Apple's copy of the crop alone.
     */
    @JvmStatic fun blurCopySize(crop: AmbientRect, width: Float, height: Float): IntArray = intArrayOf(
        max(1, ceil(width / BLUR_DIVISOR / crop.width).toInt()),
        max(1, ceil(height / BLUR_DIVISOR / crop.height).toInt()))

    /** The size of Glow's copy of the whole picture: [PIXELS_PER_SLICE] pixels per slice along the edges that face bars. */
    @JvmStatic fun glowCopySize(slices: Int, topAndBottom: Boolean, pictureWidth: Float, pictureHeight: Float): IntArray {
        val along = slices * PIXELS_PER_SLICE
        val aspect = pictureWidth / pictureHeight
        return if (topAndBottom) intArrayOf(along, max(1, Math.round(along / aspect)))
        else intArrayOf(max(1, Math.round(along * aspect)), along)
    }

    /** A Gaussian blur of standard deviation [sigma] texels: its sigma and its radius (at most [MAXIMUM_RADIUS]). */
    @JvmStatic fun blurKernel(sigma: Float): FloatArray {
        val s = max(0.5f, sigma)
        return floatArrayOf(s, min(MAXIMUM_RADIUS.toFloat(), ceil(3 * s)))
    }

    /** The slice data the glow shader reads: per slice of both edges colour and strength, then the flares, four to an entry. */
    @JvmStatic fun sliceData(glow: AmbientGlow, into: FloatArray = FloatArray(sliceDataLength(glow.slices))): FloatArray {
        val slices = glow.slices
        into.fill(0f)
        for (e in 0..1) {
            val edge = glow.edges[e]
            for (i in 0 until slices) {
                val o = 4 * (e * slices + i)
                into[o] = edge.colour[3 * i]
                into[o + 1] = edge.colour[3 * i + 1]
                into[o + 2] = edge.colour[3 * i + 2]
                into[o + 3] = edge.envelope[i]
            }
        }
        val flares = 4 * 2 * slices
        for (e in 0..1) for (i in 0 until slices) into[flares + e * slices + i] = glow.edges[e].flare[i]
        return into
    }

    /** The floats of [sliceData] for [slices] slices per edge. */
    @JvmStatic fun sliceDataLength(slices: Int): Int = 4 * (2 * slices + (2 * slices + 3) / 4)

    /**
     * Glow, step 1 (the band pass `ambientBandFragment` of DELOS for Apple): the average colour of each slice of the two edge
     * bands of a picture in [pixels] (`0xAARRGGBB`, rows from the top, [width] × [height]). 4 × 3 samples per slice, as the
     * prototype's bins of 4 × 3 pixels, each filtered linearly between the pixels and clamped at the picture's edges. Edge 0 is the
     * top or left, edge 1 the bottom or right; `r, g, b` per slice, 0–1.
     */
    @JvmStatic fun bandProfiles(pixels: IntArray, width: Int, height: Int, slices: Int, topAndBottom: Boolean): List<FloatArray> =
        List(2) { edge ->
            val profile = FloatArray(slices * 3)
            val sample = FloatArray(3)
            for (slice in 0 until slices) {
                var r = 0f
                var g = 0f
                var b = 0f
                for (a in 0 until 4) for (d in 0 until 3) {
                    val along = (slice + (a + 0.5f) / 4) / slices
                    var depth = (d + 0.5f) / 3 * AmbientGlow.BAND
                    if (edge == 1) depth = 1 - depth
                    if (topAndBottom) bilinear(pixels, width, height, along, depth, sample)
                    else bilinear(pixels, width, height, depth, along, sample)
                    r += sample[0]
                    g += sample[1]
                    b += sample[2]
                }
                profile[3 * slice] = r / 12
                profile[3 * slice + 1] = g / 12
                profile[3 * slice + 2] = b / 12
            }
            profile
        }

    /** The colour at ([u], [v]) of a picture, 0–1 across it: linear between the pixel centres, clamped at the edges. */
    private fun bilinear(pixels: IntArray, width: Int, height: Int, u: Float, v: Float, out: FloatArray) {
        val x = u * width - 0.5f
        val y = v * height - 0.5f
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val fx = x - x0
        val fy = y - y0
        out.fill(0f)
        for ((dx, wx) in arrayOf(0 to 1 - fx, 1 to fx)) for ((dy, wy) in arrayOf(0 to 1 - fy, 1 to fy)) {
            val w = wx * wy
            if (w == 0f) continue
            val p = pixels[(y0 + dy).coerceIn(0, height - 1) * width + (x0 + dx).coerceIn(0, width - 1)]
            out[0] += w * ((p shr 16) and 0xFF) / 255f
            out[1] += w * ((p shr 8) and 0xFF) / 255f
            out[2] += w * (p and 0xFF) / 255f
        }
    }

    /**
     * The settings preview's edge samples (DELOS for Apple `AmbientPreviewGlow.Source.profiles`): each slice's plain average of
     * the [AmbientGlow.BAND] deep band, over the pixels it covers.
     */
    @JvmStatic fun boxProfiles(pixels: IntArray, width: Int, height: Int, slices: Int, topAndBottom: Boolean): List<FloatArray> {
        val along = if (topAndBottom) width else height
        val across = if (topAndBottom) height else width
        val depth = max(1, ceil(across * AmbientGlow.BAND).toInt())
        return List(2) { edge ->
            FloatArray(slices * 3).also { profile ->
                for (slice in 0 until slices) {
                    val start = slice * along / slices
                    val end = max(start + 1, (slice + 1) * along / slices)
                    var r = 0f
                    var g = 0f
                    var b = 0f
                    var count = 0
                    for (a in start until end) for (d in 0 until depth) {
                        val inward = if (edge == 0) d else across - 1 - d
                        val p = if (topAndBottom) pixels[inward * width + a] else pixels[a * width + inward]
                        r += ((p shr 16) and 0xFF) / 255f
                        g += ((p shr 8) and 0xFF) / 255f
                        b += (p and 0xFF) / 255f
                        count++
                    }
                    val n = max(count, 1)
                    profile[3 * slice] = r / n
                    profile[3 * slice + 1] = g / n
                    profile[3 * slice + 2] = b / n
                }
            }
        }
    }
}
