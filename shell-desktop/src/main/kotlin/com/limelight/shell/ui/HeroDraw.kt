package com.limelight.shell.ui

import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Color4f
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Gradient
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Shader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * The bitmap drawing of [HeroBitmaps] with Skia, the same steps as Android's (HeroDraw.android.kt): each call draws into a
 * new bitmap, hands its pixels (non-premultiplied ARGB) to `process`, which changes them in place, and returns the result.
 */
internal object HeroDraw {
    /** [source] stretched over (left, top, right, bottom) of a [width] × [height] bitmap. */
    fun stretched(source: ImageBitmap, width: Int, height: Int, left: Float, top: Float, right: Float, bottom: Float, process: (IntArray) -> Unit): ImageBitmap {
        val out = canvasBitmap(width, height)
        Canvas(out).use { draw(it, source, Rect(left, top, right, bottom), null) }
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
        val out = canvasBitmap(width, height)
        val band = Rect(left, top, right, bottom)
        Canvas(out).use { canvas ->
            // One layer for the whole composition, so the saturation is applied after the band is blended over the extension
            val whole = canvas.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), Paint().apply { colorFilter = saturation() })
            draw(canvas, extension, Rect(0f, 0f, width.toFloat(), height.toFloat()), null)
            val layer = canvas.saveLayer(band, null)
            draw(canvas, source, band, Paint().apply { isAntiAlias = true })
            // Black at each stop's alpha (Android: the alpha byte of the stop's colour)
            val colors = Array(HeroGeometry.FADE_STOPS.size) { Color4f(0f, 0f, 0f, (HeroGeometry.FADE_STOPS[it].second * 255f).roundToInt() / 255f) }
            val positions = FloatArray(HeroGeometry.FADE_STOPS.size) { HeroGeometry.FADE_STOPS[it].first }
            val mask = Paint().apply {
                shader = Shader.makeLinearGradient(0f, band.bottom - fade, 0f, band.bottom, Gradient(Gradient.Colors(colors, positions, FilterTileMode.CLAMP), Gradient.Interpolation()))
                blendMode = BlendMode.DST_IN
            }
            canvas.drawRect(band, mask)
            canvas.restoreToCount(layer)
            canvas.restoreToCount(whole)
        }
        return processed(out, process)
    }

    /** Center crop of [source] to [width] × [height], like ContentScale.Crop, with saturate(1.15). */
    fun coverCrop(source: ImageBitmap, width: Int, height: Int, process: (IntArray) -> Unit): ImageBitmap =
        processed(coverCrop(source, width, height), process)

    /** The pixels of [coverCrop] of [source]. */
    fun coverCropPixels(source: ImageBitmap, width: Int, height: Int): IntArray = coverCrop(source, width, height).use { pixels(it) }

    /** The pixels of [source] scaled to [width] × [height] (filtered). */
    fun scaledPixels(source: ImageBitmap, width: Int, height: Int): IntArray = canvasBitmap(width, height).use { out ->
        Canvas(out).use { draw(it, source, Rect(0f, 0f, width.toFloat(), height.toFloat()), null) }
        pixels(out)
    }

    /** [argb] in Material's HCT space (CAM16 under the default viewing conditions, L* tone), as Material's Hct.fromInt. */
    fun hct(argb: Int): HctColor = Cam16.hct(argb)

    /** [argb] as hue (0..360), saturation and lightness (0..1) into [out], as AndroidX's ColorUtils.colorToHSL. */
    fun colorToHsl(argb: Int, out: FloatArray) {
        val rf = ((argb shr 16) and 0xFF) / 255f
        val gf = ((argb shr 8) and 0xFF) / 255f
        val bf = (argb and 0xFF) / 255f
        val max = maxOf(rf, gf, bf)
        val min = minOf(rf, gf, bf)
        val deltaMaxMin = max - min
        var h: Float
        val s: Float
        val l = (max + min) / 2f
        if (max == min) {
            h = 0f
            s = 0f
        } else {
            h = when (max) {
                rf -> ((gf - bf) / deltaMaxMin) % 6f
                gf -> (bf - rf) / deltaMaxMin + 2f
                else -> (rf - gf) / deltaMaxMin + 4f
            }
            s = deltaMaxMin / (1f - abs(2f * l - 1f))
        }
        h = (h * 60f) % 360f
        if (h < 0) h += 360f
        out[0] = h.coerceIn(0f, 360f)
        out[1] = s.coerceIn(0f, 1f)
        out[2] = l.coerceIn(0f, 1f)
    }

    /** [bitmap] filtered into [dst] (Android's drawBitmap with FILTER_BITMAP_FLAG). */
    private fun draw(canvas: Canvas, bitmap: ImageBitmap, dst: Rect, paint: Paint?) {
        val image = Image.makeFromBitmap(bitmap.asSkiaBitmap())
        canvas.drawImageRect(image, Rect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()), dst, SamplingMode.LINEAR, paint, true)
    }

    private fun canvasBitmap(width: Int, height: Int) = Bitmap().apply { allocPixels(ImageInfo.makeN32Premul(width, height)) }

    private fun pixelInfo(width: Int, height: Int) = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL)

    /** The bitmap's pixels as non-premultiplied ARGB ints (BGRA bytes, little-endian). */
    private fun pixels(bitmap: Bitmap): IntArray {
        val w = bitmap.width
        val h = bitmap.height
        val bytes = checkNotNull(bitmap.readPixels(pixelInfo(w, h), w * 4, 0, 0))
        return IntArray(w * h).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(it) }
    }

    private fun processed(out: Bitmap, process: (IntArray) -> Unit): ImageBitmap {
        val w = out.width
        val h = out.height
        val pixels = out.use { pixels(it) }
        process(pixels)
        val bytes = ByteArray(w * h * 4)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().put(pixels)
        val result = Bitmap()
        check(result.installPixels(pixelInfo(w, h), bytes, w * 4))
        result.setImmutable()
        return result.asComposeImageBitmap()
    }

    private fun saturation(): ColorFilter =
        ColorFilter.makeMatrix(org.jetbrains.skia.ColorMatrix(ColorMatrix().apply { setToSaturation(1.15f) }.values))

    private fun coverCrop(source: ImageBitmap, width: Int, height: Int): Bitmap {
        val out = canvasBitmap(width, height)
        val scale = max(width / source.width.toFloat(), height / source.height.toFloat())
        val dx = (width - source.width * scale) / 2f
        val dy = (height - source.height * scale) / 2f
        val paint = Paint().apply {
            isAntiAlias = true
            colorFilter = saturation()
        }
        Canvas(out).use {
            draw(it, source, Rect(dx, dy, dx + source.width * scale, dy + source.height * scale), paint)
        }
        return out
    }
}

/**
 * Material's CAM16 / HCT conversion of a color (material-color-utilities: Cam16.fromInt, ViewingConditions.DEFAULT,
 * ColorUtils.lstarFromArgb), ported as it is for the hue, chroma and tone [HeroBitmaps.dominantHues] reads.
 */
private object Cam16 {
    private val WHITE_POINT_D65 = doubleArrayOf(95.047, 100.0, 108.883)
    private val XYZ_TO_CAM16RGB = arrayOf(
        doubleArrayOf(0.401288, 0.650173, -0.051461),
        doubleArrayOf(-0.250268, 1.204414, 0.045854),
        doubleArrayOf(-0.002079, 0.048952, 0.953127),
    )

    // ViewingConditions.DEFAULT: D65, adapting luminance 200/π · Y(L* 50) / 100, background L* 50, surround 2, no discounting
    private val n: Double
    private val aw: Double
    private val nbb: Double
    private val ncb: Double
    private val c: Double
    private val nc: Double
    private val rgbD: DoubleArray
    private val fl: Double
    private val z: Double

    init {
        val adaptingLuminance = 200.0 / Math.PI * yFromLstar(50.0) / 100.0
        val backgroundLstar = 50.0
        val surround = 2.0
        val (rW, gW, bW) = XYZ_TO_CAM16RGB.map { it[0] * WHITE_POINT_D65[0] + it[1] * WHITE_POINT_D65[1] + it[2] * WHITE_POINT_D65[2] }
        val f = 0.8 + surround / 10.0
        c = if (f >= 0.9) lerp(0.59, 0.69, (f - 0.9) * 10.0) else lerp(0.525, 0.59, (f - 0.8) * 10.0)
        val d = (f * (1.0 - 1.0 / 3.6 * exp((-adaptingLuminance - 42.0) / 92.0))).coerceIn(0.0, 1.0)
        nc = f
        rgbD = doubleArrayOf(d * (100.0 / rW) + 1.0 - d, d * (100.0 / gW) + 1.0 - d, d * (100.0 / bW) + 1.0 - d)
        val k = 1.0 / (5.0 * adaptingLuminance + 1.0)
        val k4 = k * k * k * k
        val k4F = 1.0 - k4
        fl = k4 * adaptingLuminance + 0.1 * k4F * k4F * cbrt(5.0 * adaptingLuminance)
        n = yFromLstar(backgroundLstar) / WHITE_POINT_D65[1]
        z = 1.48 + sqrt(n)
        nbb = 0.725 / n.pow(0.2)
        ncb = nbb
        val factors = doubleArrayOf((fl * rgbD[0] * rW / 100.0).pow(0.42), (fl * rgbD[1] * gW / 100.0).pow(0.42), (fl * rgbD[2] * bW / 100.0).pow(0.42))
        val rgbA = DoubleArray(3) { 400.0 * factors[it] / (factors[it] + 27.13) }
        aw = (2.0 * rgbA[0] + rgbA[1] + 0.05 * rgbA[2]) * nbb
    }

    fun hct(argb: Int): HctColor {
        val red = linearized((argb shr 16) and 0xFF)
        val green = linearized((argb shr 8) and 0xFF)
        val blue = linearized(argb and 0xFF)
        val x = 0.41233895 * red + 0.35762064 * green + 0.18051042 * blue
        val y = 0.2126 * red + 0.7152 * green + 0.0722 * blue
        val zz = 0.01932141 * red + 0.11916382 * green + 0.95034478 * blue

        val rC = 0.401288 * x + 0.650173 * y - 0.051461 * zz
        val gC = -0.250268 * x + 1.204414 * y + 0.045854 * zz
        val bC = -0.002079 * x + 0.048952 * y + 0.953127 * zz
        val rD = rgbD[0] * rC
        val gD = rgbD[1] * gC
        val bD = rgbD[2] * bC
        val rAF = (fl * abs(rD) / 100.0).pow(0.42)
        val gAF = (fl * abs(gD) / 100.0).pow(0.42)
        val bAF = (fl * abs(bD) / 100.0).pow(0.42)
        val rA = sign(rD) * 400.0 * rAF / (rAF + 27.13)
        val gA = sign(gD) * 400.0 * gAF / (gAF + 27.13)
        val bA = sign(bD) * 400.0 * bAF / (bAF + 27.13)

        val a = (11.0 * rA + -12.0 * gA + bA) / 11.0
        val b = (rA + gA - 2.0 * bA) / 9.0
        val u = (20.0 * rA + 20.0 * gA + 21.0 * bA) / 20.0
        val p2 = (40.0 * rA + 20.0 * gA + bA) / 20.0
        val atanDegrees = Math.toDegrees(atan2(b, a))
        val hue = if (atanDegrees < 0) atanDegrees + 360.0 else if (atanDegrees >= 360) atanDegrees - 360.0 else atanDegrees
        val ac = p2 * nbb
        val j = 100.0 * (ac / aw).pow(c * z)
        val huePrime = if (hue < 20.14) hue + 360 else hue
        val eHue = 0.25 * (cos(Math.toRadians(huePrime) + 2.0) + 3.8)
        val p1 = 50000.0 / 13.0 * eHue * nc * ncb
        val t = p1 * hypot(a, b) / (u + 0.305)
        val alpha = (1.64 - 0.29.pow(n)).pow(0.73) * t.pow(0.9)
        val chroma = alpha * sqrt(j / 100.0)
        return HctColor(hue, chroma, 116.0 * labF(y / 100.0) - 16.0)
    }

    private fun linearized(rgbComponent: Int): Double {
        val normalized = rgbComponent / 255.0
        return if (normalized <= 0.040449936) normalized / 12.92 * 100.0 else ((normalized + 0.055) / 1.055).pow(2.4) * 100.0
    }

    private fun labF(t: Double): Double {
        val e = 216.0 / 24389.0
        val kappa = 24389.0 / 27.0
        return if (t > e) t.pow(1.0 / 3.0) else (kappa * t + 16) / 116
    }

    private fun labInvf(ft: Double): Double {
        val e = 216.0 / 24389.0
        val kappa = 24389.0 / 27.0
        val ft3 = ft * ft * ft
        return if (ft3 > e) ft3 else (116 * ft - 16) / kappa
    }

    private fun yFromLstar(lstar: Double): Double = 100.0 * labInvf((lstar + 16.0) / 116.0)

    private fun lerp(start: Double, stop: Double, amount: Double): Double = (1.0 - amount) * start + amount * stop
}
