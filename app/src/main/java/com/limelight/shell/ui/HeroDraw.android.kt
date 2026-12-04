package com.limelight.shell.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The bitmap drawing of [HeroBitmaps] with Android's Canvas: each call draws into a new ARGB bitmap, hands its pixels
 * (non-premultiplied ARGB) to `process`, which changes them in place, and returns the result.
 */
internal object HeroDraw {
    /** [source] stretched over (left, top, right, bottom) of a [width] × [height] bitmap. */
    fun stretched(source: ImageBitmap, width: Int, height: Int, left: Float, top: Float, right: Float, bottom: Float, process: (IntArray) -> Unit): ImageBitmap {
        val src = source.asAndroidBitmap()
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val readable = if (src.config == Bitmap.Config.HARDWARE) checkNotNull(src.copy(Bitmap.Config.ARGB_8888, false)) else src
        try {
            Canvas(out).drawBitmap(readable, null, RectF(left, top, right, bottom), Paint(Paint.FILTER_BITMAP_FLAG))
        } finally {
            if (readable !== src) readable.recycle()
        }
        return processed(out, process)
    }

    /**
     * A wide hero: [source] as the band (left, top, right, bottom), its bottom [fade] pixels fading out by
     * [HeroGeometry.FADE_STOPS], over [extension] stretched over the whole bitmap; the whole saturated by 1.15.
     */
    fun band(
        source: ImageBitmap, extension: ImageBitmap, width: Int, height: Int,
        left: Float, top: Float, right: Float, bottom: Float, fade: Float, process: (IntArray) -> Unit,
    ): ImageBitmap {
        val src = source.asAndroidBitmap()
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val band = RectF(left, top, right, bottom)
        val saturate = Paint().apply { colorFilter = saturation() }
        val readable = if (src.config == Bitmap.Config.HARDWARE) checkNotNull(src.copy(Bitmap.Config.ARGB_8888, false)) else src
        try {
            // One layer for the whole composition, so the saturation is applied after the band is blended over the extension
            val whole = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), saturate)
            canvas.drawBitmap(extension.asAndroidBitmap(), null, RectF(0f, 0f, width.toFloat(), height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
            val layer = canvas.saveLayer(band, null)
            canvas.drawBitmap(readable, null, band, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            val colors = IntArray(HeroGeometry.FADE_STOPS.size) { (HeroGeometry.FADE_STOPS[it].second * 255f).roundToInt() shl 24 }
            val positions = FloatArray(HeroGeometry.FADE_STOPS.size) { HeroGeometry.FADE_STOPS[it].first }
            val mask = Paint().apply {
                shader = LinearGradient(0f, band.bottom - fade, 0f, band.bottom, colors, positions, Shader.TileMode.CLAMP)
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
            }
            canvas.drawRect(band, mask)
            canvas.restoreToCount(layer)
            canvas.restoreToCount(whole)
        } finally {
            if (readable !== src) readable.recycle()
        }
        return processed(out, process)
    }

    /** Center crop of [source] to [width] × [height], like ContentScale.Crop, with saturate(1.15). */
    fun coverCrop(source: ImageBitmap, width: Int, height: Int, process: (IntArray) -> Unit): ImageBitmap =
        processed(coverCrop(source.asAndroidBitmap(), width, height), process)

    /** The pixels of [coverCrop] of [source]. */
    fun coverCropPixels(source: ImageBitmap, width: Int, height: Int): IntArray {
        val crop = coverCrop(source.asAndroidBitmap(), width, height)
        return IntArray(width * height).also {
            crop.getPixels(it, 0, width, 0, 0, width, height)
            crop.recycle()
        }
    }

    /** The pixels of [source] scaled to [width] × [height] (filtered). */
    fun scaledPixels(source: ImageBitmap, width: Int, height: Int): IntArray {
        val src = source.asAndroidBitmap()
        val readable = if (src.config == Bitmap.Config.HARDWARE) src.copy(Bitmap.Config.ARGB_8888, false) else src
        val small = Bitmap.createScaledBitmap(readable, width, height, true)
        val pixels = IntArray(small.width * small.height)
        small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
        return pixels
    }

    /** [argb] in Material's HCT space. */
    @SuppressLint("RestrictedApi")
    fun hct(argb: Int): HctColor {
        val hct = com.google.android.material.color.utilities.Hct.fromInt(argb)
        return HctColor(hct.hue, hct.chroma, hct.tone)
    }

    /** [argb] as hue (0..360), saturation and lightness (0..1) into [out]. */
    fun colorToHsl(argb: Int, out: FloatArray) = androidx.core.graphics.ColorUtils.colorToHSL(argb, out)

    private fun processed(out: Bitmap, process: (IntArray) -> Unit): ImageBitmap {
        val w = out.width
        val h = out.height
        val pixels = IntArray(w * h)
        out.getPixels(pixels, 0, w, 0, 0, w, h)
        process(pixels)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out.asImageBitmap()
    }

    private fun saturation() = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.15f) })

    private fun coverCrop(src: Bitmap, width: Int, height: Int): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val scale = max(width / src.width.toFloat(), height / src.height.toFloat())
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate((width - src.width * scale) / 2f, (height - src.height * scale) / 2f)
        }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply { colorFilter = saturation() }
        val readable = if (src.config == Bitmap.Config.HARDWARE) checkNotNull(src.copy(Bitmap.Config.ARGB_8888, false)) else src
        try {
            Canvas(out).drawBitmap(readable, matrix, paint)
        } finally {
            if (readable !== src) readable.recycle()
        }
        return out
    }
}
