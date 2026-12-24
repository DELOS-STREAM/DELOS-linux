package com.limelight.shell.screens

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Color4f
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Gradient
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.IRect
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Shader
import org.jetbrains.skia.Surface
import kotlin.math.roundToInt

/**
 * The card's focus ring flying with the cover ([k] pixels per stage pixel): a stroke [width] pixels wide (the card's own band) and its
 * glow (none in the TV look), on the Skia canvas as Android draws it.
 */
internal class FlightRing(k: Float, width: Float) {
    private val paint = Paint().apply {
        isAntiAlias = true
        mode = PaintMode.STROKE
        strokeWidth = width
    }
    private val glow = if (com.limelight.shell.ui.TvLook.on) null else FlightGlow(k)

    /** The ring on the frame [left]..[bottom] (the stroke's centre line) with [corner], in [ring], over its glow in [glowColor]. */
    fun draw(scope: DrawScope, left: Float, top: Float, right: Float, bottom: Float, corner: Float, ring: Color, glowColor: Color) {
        paint.color = ring.toArgb()
        val canvas = scope.drawContext.canvas.nativeCanvas
        glow?.draw(canvas, left, top, right, bottom, glowColor.toArgb())
        canvas.drawRRect(RRect.makeLTRB(left, top, right, bottom, corner), paint)
    }
}

/**
 * The glow of the flying focus ring (an 8 px stroke blurred 30 px), blurred once into a small alpha picture and stretched to the frame
 * as a nine-slice on every frame, as on Android.
 */
private class FlightGlow(k: Float) {
    private val room = kotlin.math.ceil(2f * 30f * k + 4f * k).toInt()
    private val corner = OverviewMotion.TO_CORNER * k
    private val slice = 2 * room + kotlin.math.ceil(corner).toInt()
    private val side = 2 * slice + 1
    private val image = Surface.makeRaster(ImageInfo.makeA8(side, side)).run {
        canvas.drawRRect(
            RRect.makeLTRB(room.toFloat(), room.toFloat(), (side - room).toFloat(), (side - room).toFloat(), corner),
            Paint().apply {
                isAntiAlias = true
                mode = PaintMode.STROKE
                strokeWidth = 8f * k
                maskFilter = androidBlur(30f * k)
            },
        )
        makeImageSnapshot()
    }
    private val paint = Paint()
    private val center = IRect.makeLTRB(slice, slice, slice + 1, slice + 1)

    /** The glow around the frame [left]..[bottom] (the stroke's centre line) in [color]: an alpha picture takes the paint's color. */
    fun draw(canvas: org.jetbrains.skia.Canvas, left: Float, top: Float, right: Float, bottom: Float, color: Int) {
        paint.color = color
        canvas.drawImageNine(image, center, Rect.makeLTRB(left - room, top - room, right + room, bottom + room), FilterMode.LINEAR, paint)
    }
}

/** The Play pill's sweeping band: a conic gradient of [colors] (ARGB) at [stops] around ([cx], [cy]), stroked [band] wide on the Skia canvas. */
internal class PlaySweep(private val cx: Float, private val cy: Float, colors: IntArray, stops: FloatArray, band: Float) {
    private val shader = Shader.makeSweepGradient(cx, cy, gradient(colors, stops), null)
    private val paint = Paint().apply {
        isAntiAlias = true
        mode = PaintMode.STROKE
        strokeWidth = band
    }

    /** The band on the rounded rectangle [left]..[bottom] with [corner], the gradient turned by [degrees] (0: it starts at 3 o'clock). */
    fun draw(scope: DrawScope, degrees: Float, left: Float, top: Float, right: Float, bottom: Float, corner: Float) {
        paint.shader = shader.makeWithLocalMatrix(rotation(degrees, cx, cy))
        scope.drawContext.canvas.nativeCanvas.drawRRect(RRect.makeLTRB(left, top, right, bottom, corner), paint)
    }
}

/**
 * A turn by [degrees] round ([cx], [cy]), as Android's Matrix.setRotate. Skiko's Matrix33.makeRotate multiplies its degrees by 180/π
 * instead of converting them to radians, so Play's sweep spun 57 times too fast.
 */
internal fun rotation(degrees: Float, cx: Float, cy: Float): Matrix33 {
    val rad = Math.toRadians(degrees.toDouble())
    val sin = kotlin.math.sin(rad).toFloat()
    val cos = kotlin.math.cos(rad).toFloat()
    return Matrix33(cos, -sin, cx - cos * cx + sin * cy, sin, cos, cy - sin * cx - cos * cy, 0f, 0f, 1f)
}

/**
 * The overview backdrop's left shade: [color] fading out over the left 38 % of [width], masked by a ramp that begins at [top] and is
 * whole from [solid] down (two gradients blended DST_IN, as Android composes them).
 */
internal class LeftShade(width: Float, top: Float, solid: Float, color: Color) {
    private val paint = Paint().apply {
        val left = Shader.makeLinearGradient(0f, 0f, width * .38f, 0f, gradient(intArrayOf(color.toArgb(), 0), null), null)
        val below = Shader.makeLinearGradient(0f, top, 0f, solid, gradient(intArrayOf(0, Color.Black.toArgb()), null), null)
        shader = Shader.makeBlend(BlendMode.DST_IN, left, below)
    }

    /** Fills the draw scope with the shade at [alpha]. */
    fun draw(scope: DrawScope, alpha: Float = 1f) {
        paint.alpha = (alpha * 255f).roundToInt()
        scope.drawContext.canvas.nativeCanvas.drawRect(0f, 0f, scope.size.width, scope.size.height, paint)
    }
}

/** A clamped gradient of [colors] (ARGB) at [stops] (evenly spread when null), as Android's gradient shaders take them. */
private fun gradient(colors: IntArray, stops: FloatArray?): Gradient =
    Gradient(Gradient.Colors(Array(colors.size) { Color4f(colors[it]) }, stops, FilterTileMode.CLAMP, null), Gradient.Interpolation())
