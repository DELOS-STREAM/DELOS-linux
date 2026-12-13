// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.binding.video.AmbientBars
import com.limelight.binding.video.AmbientGeometry
import com.limelight.binding.video.AmbientGlow
import com.limelight.binding.video.AmbientRect
import com.limelight.binding.video.AmbientSettings
import com.limelight.binding.video.LetterboxDetector
import com.limelight.binding.video.LetterboxInset
import com.limelight.binding.video.LetterboxTrim
import com.limelight.desktop.nativeapi.AmbientGlowFrames
import com.limelight.desktop.nativeapi.NativeHdrPresentation
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Ambient mode in the HDR stream window (DELOS-STREAM/DELOS-android#174; Android's AmbientRenderer, the DELOS window's AmbientPass).
 * The presenter draws the fill as a libplacebo pass from the HDR picture, mapped to SDR (reference white at SDR white) and shown in
 * the interface's colour (hdr_presenter.cpp, DelosHdrAmbient); everything it draws is worked out here with the shared maths at each
 * turn of the interface's clock ([update], from [HdrOverlayScene]) and handed over only when it changed. Glow's copies of the picture
 * come back from the presenter ([pull]) and step [AmbientGlowFrames] here, as the DELOS window's do.
 *
 * Remove letterboxing (DELOS-android #289; the DELOS window's AmbientPass, DELOS for Apple's MetalAmbient): the presenter reads the
 * whole picture back at most [PROFILE_WIDTH] × [PROFILE_HEIGHT] at Ambient mode's pace ([letterbox]); every
 * [LetterboxDetector.SAMPLE_INTERVAL_MS] a new one gives [LetterboxDetector] each row's and column's brightest luma, and
 * [LetterboxTrim] eases the cut, which the fill, its bars and its copies follow. UI thread.
 */
internal class HdrAmbient(
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val pull: (Long, IntArray, IntArray) -> Long = NativeHdrPresentation::ambientCopy,
    private val send: (FloatArray) -> Unit = NativeHdrPresentation::setAmbient,
    private val letterbox: (Long, IntArray, IntArray) -> Long = NativeHdrPresentation::letterboxCopy,
) {
    private val values = FloatArray(NativeHdrPresentation.AMBIENT_FLOATS)
    private val sent = FloatArray(NativeHdrPresentation.AMBIENT_FLOATS) { Float.NaN }
    private val glowFrames = AmbientGlowFrames()
    private var style: AmbientSettings.Style? = null
    private var copy = 0L
    private val pixels = IntArray(COPY_CAPACITY)
    private val size = IntArray(2)
    private val slices = FloatArray(AmbientGeometry.sliceDataLength(AmbientGlow.SLICES_ALONG_WIDTH))
    // Remove letterboxing: the detector, the cut as shown, the presenter's last copy, the profiles
    private var detector = LetterboxDetector()
    private val trim = LetterboxTrim()
    private var profileCopy = 0L
    private var lastSample = Long.MIN_VALUE / 2
    private val profilePixels = IntArray(PROFILE_WIDTH * PROFILE_HEIGHT)
    private val profileSize = IntArray(2)
    private var rows = FloatArray(0)
    private var columns = FloatArray(0)

    /**
     * Ambient mode as [settings] ask, in a [width] × [height] window whose picture is at [picture] (window pixels; null: none yet).
     * [reducedMotion]: the letterbox trim jumps instead of easing. While the trim eases, this runs at each turn of the clock.
     */
    fun update(settings: AmbientSettings, width: Float, height: Float, picture: AmbientRect?, reducedMotion: Boolean = false) {
        values.fill(0f)
        val bars = if (settings.enabled && picture != null) {
            val (content, shown) = AmbientGeometry.trimmed(picture, letterboxInset(settings, picture, reducedMotion))
            AmbientBars.of(content, width, height)?.also { fill(settings, width, height, content, shown, it) }
        } else {
            detector = LetterboxDetector()
            trim.move(LetterboxInset.NONE, clock(), true)
            null
        }
        if (bars == null) {
            style = null
            glowFrames.reset()
        }
        if (values.contentEquals(sent)) return
        values.copyInto(sent)
        send(values)
    }

    /**
     * The letterbox cut to draw with now (AmbientPass.letterboxInset): the presenter asked for its copy, a due new one handed to the
     * detector, the trim moved to its cut. Remove letterboxing off: the trim eases back to the whole picture.
     */
    private fun letterboxInset(settings: AmbientSettings, picture: AmbientRect, reducedMotion: Boolean): LetterboxInset {
        val now = clock()
        if (!settings.removeLetterbox) {
            detector = LetterboxDetector()
            trim.move(LetterboxInset.NONE, now, reducedMotion)
            return trim.shown(now)
        }
        values[NativeHdrPresentation.AMBIENT_PROFILE_SIZE] = picture.width.roundToInt().coerceIn(1, PROFILE_WIDTH).toFloat()
        values[NativeHdrPresentation.AMBIENT_PROFILE_SIZE + 1] = picture.height.roundToInt().coerceIn(1, PROFILE_HEIGHT).toFloat()
        if (now - lastSample >= LetterboxDetector.SAMPLE_INTERVAL_MS) {
            val next = letterbox(profileCopy, profilePixels, profileSize)
            val w = profileSize[0]
            val h = profileSize[1]
            if (next != 0L && w > 0 && h > 0 && w * h <= profilePixels.size) {
                profileCopy = next
                lastSample = now
                if (rows.size != h) rows = FloatArray(h)
                if (columns.size != w) columns = FloatArray(w)
                LetterboxDetector.profile(profilePixels, w, h, true, rows)
                LetterboxDetector.profile(profilePixels, w, h, false, columns)
                if (detector.sample(rows, columns)) trim.move(detector.inset, now, reducedMotion)
            }
        }
        return trim.shown(now)
    }

    /** The fill in [bars] around [picture], the kept part [shown] of the whole picture (Remove letterboxing's cut). */
    private fun fill(settings: AmbientSettings, width: Float, height: Float, picture: AmbientRect, shown: AmbientRect, bars: AmbientBars) {
        if (settings.style != style) {
            style = settings.style
            glowFrames.reset()
        }
        val scale = AmbientGeometry.scale(width, height)
        val margin = AmbientGlow.margin(settings.blur, scale)
        values[NativeHdrPresentation.AMBIENT_ENABLED] = 1f
        values[NativeHdrPresentation.AMBIENT_OPACITY] = settings.opacity / 100f
        // The bars as Android's composite draws them: whole pixels, those at least one thick
        var count = 0
        for (bar in bars.rectangles(width, height)) {
            val x = bar.x.roundToInt()
            val y = bar.y.roundToInt()
            val w = (bar.x + bar.width).roundToInt() - x
            val h = (bar.y + bar.height).roundToInt() - y
            if (w <= 0 || h <= 0) continue
            val at = NativeHdrPresentation.AMBIENT_BARS + 4 * count++
            values[at] = x.toFloat()
            values[at + 1] = y.toFloat()
            values[at + 2] = w.toFloat()
            values[at + 3] = h.toFloat()
        }
        values[NativeHdrPresentation.AMBIENT_BAR_COUNT] = count.toFloat()
        when (settings.style) {
            AmbientSettings.Style.BLUR -> {
                val crop = AmbientGeometry.within(shown, AmbientGeometry.blurCrop(picture.width, picture.height, width, height, margin))
                setCopy(AmbientGeometry.blurCopySize(crop, width, height))
                setKernel(settings.blur * scale / AmbientGeometry.BLUR_DIVISOR)
                setCrop(crop)
                values[NativeHdrPresentation.AMBIENT_SATURATION] = AmbientSettings.BLUR_SATURATION
            }
            AmbientSettings.Style.GLOW -> {
                values[NativeHdrPresentation.AMBIENT_STYLE] = 1f
                val perEdge = AmbientGlow.slices(bars.topAndBottom)
                // The whole picture is copied: its kept part has four pixels per slice (AmbientPass.copy)
                val size = AmbientGeometry.glowCopySize(perEdge, bars.topAndBottom, picture.width, picture.height)
                setCopy(intArrayOf(maxOf(1, (size[0] / shown.width).roundToInt()), maxOf(1, (size[1] / shown.height).roundToInt())))
                pullGlow(bars.topAndBottom, shown)
                values[NativeHdrPresentation.AMBIENT_FIELD_SIZE] = ceil(width / AmbientGeometry.GLOW_DIVISOR)
                values[NativeHdrPresentation.AMBIENT_FIELD_SIZE + 1] = ceil(height / AmbientGeometry.GLOW_DIVISOR)
                setKernel(AmbientGlow.SOFTNESS * settings.blur * scale / AmbientGeometry.GLOW_DIVISOR)
                setCrop(AmbientRect(0f, 0f, 1f, 1f))
                values[NativeHdrPresentation.AMBIENT_SATURATION] = 1f
                values[NativeHdrPresentation.AMBIENT_SIZE] = width
                values[NativeHdrPresentation.AMBIENT_SIZE + 1] = height
                values[NativeHdrPresentation.AMBIENT_VIEWPORT] = picture.x
                values[NativeHdrPresentation.AMBIENT_VIEWPORT + 1] = picture.y
                values[NativeHdrPresentation.AMBIENT_VIEWPORT + 2] = picture.width
                values[NativeHdrPresentation.AMBIENT_VIEWPORT + 3] = picture.height
                values[NativeHdrPresentation.AMBIENT_TOP_AND_BOTTOM] = if (bars.topAndBottom) 1f else 0f
                values[NativeHdrPresentation.AMBIENT_TIME] = glowFrames.time
                values[NativeHdrPresentation.AMBIENT_MARGIN] = margin
                values[NativeHdrPresentation.AMBIENT_BAR_SIZES] = bars.first
                values[NativeHdrPresentation.AMBIENT_BAR_SIZES + 1] = bars.second
                values[NativeHdrPresentation.AMBIENT_SEEDS] = AmbientGlow.SEED_FIRST
                values[NativeHdrPresentation.AMBIENT_SEEDS + 1] = AmbientGlow.SEED_SECOND
                // Black until the first copy: no slice has any strength
                val glow = glowFrames.glow
                values[NativeHdrPresentation.AMBIENT_COUNT] = (glow?.slices ?: perEdge).toFloat()
                if (glow != null) AmbientGeometry.sliceData(glow, slices).copyInto(values, NativeHdrPresentation.AMBIENT_SLICES)
            }
        }
    }

    /** Glow's newest copy from the presenter, if there is one: a changed picture steps the glow; [shown] is its kept part. */
    private fun pullGlow(topAndBottom: Boolean, shown: AmbientRect) {
        val next = pull(copy, pixels, size)
        if (next == 0L) return
        copy = next
        val w = size[0]
        val h = size[1]
        if (w > 0 && h > 0 && w * h <= pixels.size) glowFrames.copied(pixels, w, h, topAndBottom, clock(), shown)
    }

    private fun setCopy(size: IntArray) {
        values[NativeHdrPresentation.AMBIENT_COPY_SIZE] = size[0].toFloat()
        values[NativeHdrPresentation.AMBIENT_COPY_SIZE + 1] = size[1].toFloat()
    }

    private fun setKernel(sigma: Float) {
        val kernel = AmbientGeometry.blurKernel(sigma)
        values[NativeHdrPresentation.AMBIENT_SIGMA] = kernel[0]
        values[NativeHdrPresentation.AMBIENT_RADIUS] = kernel[1]
    }

    private fun setCrop(crop: AmbientRect) {
        values[NativeHdrPresentation.AMBIENT_CROP] = crop.x
        values[NativeHdrPresentation.AMBIENT_CROP + 1] = crop.y
        values[NativeHdrPresentation.AMBIENT_CROP + 2] = crop.width
        values[NativeHdrPresentation.AMBIENT_CROP + 3] = crop.height
    }

    private companion object {
        /**
         * Room for any Glow copy: 256 pixels along a top edge, 144 along a side, the other side by the picture's shape, the whole
         * picture's for Remove letterboxing's cut (at most [LetterboxDetector.MAXIMUM_BAR] each side).
         */
        const val COPY_CAPACITY = 1 shl 18

        /** Remove letterboxing's copy is at most this big (the picture's on-screen size, capped; one copy for both profiles). */
        const val PROFILE_WIDTH = 640
        const val PROFILE_HEIGHT = 360
    }
}
