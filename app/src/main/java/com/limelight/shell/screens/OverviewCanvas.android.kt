package com.limelight.shell.screens

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * The card's focus ring flying with the cover ([k] pixels per stage pixel): a stroke [width] pixels wide (the card's own band) and its
 * glow ([FlightGlow]; none on a TV, whose cards have none), drawn on the platform canvas.
 */
internal class FlightRing(k: Float, width: Float) {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = width
    }
    private val glow = if (com.limelight.shell.ui.TvLook.on) null else FlightGlow(k)

    /** The ring on the frame [left]..[bottom] (the stroke's centre line) with [corner], in [ring], over its glow in [glowColor]. */
    fun draw(scope: DrawScope, left: Float, top: Float, right: Float, bottom: Float, corner: Float, ring: Color, glowColor: Color) {
        paint.color = ring.toArgb()
        val canvas = scope.drawContext.canvas.nativeCanvas
        glow?.draw(canvas, left, top, right, bottom, glowColor.toArgb())
        canvas.drawRoundRect(left, top, right, bottom, corner, corner, paint)
    }
}

/**
 * The glow of the flying focus ring (an 8 px stroke blurred 30 px, [k] pixels per stage pixel), blurred once into a small nine-slice
 * picture and stretched to the frame on every frame: a blur filter on a shape that changes every frame would be rasterized again on
 * every one. Its corner is the header's (the card's is 2.6 px smaller, invisible under the blur).
 */
private class FlightGlow(k: Float) {
    /** Room outside and inside the stroke for the blur, the corner, and the corner slice that holds the corner and both rooms. */
    private val room = kotlin.math.ceil(2f * 30f * k + 4f * k).toInt()
    private val corner = OverviewMotion.TO_CORNER * k
    private val slice = 2 * room + kotlin.math.ceil(corner).toInt()
    private val side = 2 * slice + 1
    private val bitmap = android.graphics.Bitmap.createBitmap(side, side, android.graphics.Bitmap.Config.ALPHA_8).also {
        android.graphics.Canvas(it).drawRoundRect(
            room.toFloat(), room.toFloat(), (side - room).toFloat(), (side - room).toFloat(), corner, corner,
            android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = 8f * k
                maskFilter = android.graphics.BlurMaskFilter(30f * k, android.graphics.BlurMaskFilter.Blur.NORMAL)
            },
        )
    }
    private val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
    private val src = android.graphics.Rect()
    private val dst = android.graphics.RectF()
    private val cuts = intArrayOf(0, slice, slice + 1, side)
    private val xs = FloatArray(4)
    private val ys = FloatArray(4)

    /** The glow around the frame [left]..[bottom] (the stroke's centre line) in [color]. */
    fun draw(canvas: android.graphics.Canvas, left: Float, top: Float, right: Float, bottom: Float, color: Int) {
        paint.color = color
        val l = left - room
        val t = top - room
        val r = right + room
        val b = bottom + room
        // A frame narrower than both corner slices would need them overlapping: none of the covers' frames is
        xs[0] = l; xs[1] = l + slice; xs[2] = max(l + slice, r - slice); xs[3] = r
        ys[0] = t; ys[1] = t + slice; ys[2] = max(t + slice, b - slice); ys[3] = b
        for (i in 0 until 3) for (j in 0 until 3) {
            src.set(cuts[i], cuts[j], cuts[i + 1], cuts[j + 1])
            dst.set(xs[i], ys[j], xs[i + 1], ys[j + 1])
            canvas.drawBitmap(bitmap, src, dst, paint)
        }
    }
}

/**
 * The Play pill's sweeping band: a conic gradient of [colors] (ARGB) at [stops] around ([cx], [cy]), stroked [band] wide on the
 * platform canvas (Compose's sweep gradient cannot be turned without a new brush every frame).
 */
internal class PlaySweep(private val cx: Float, private val cy: Float, colors: IntArray, stops: FloatArray, band: Float) {
    private val shader = android.graphics.SweepGradient(cx, cy, colors, stops)
    private val matrix = android.graphics.Matrix()
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = band
        this.shader = this@PlaySweep.shader
    }

    /** The band on the rounded rectangle [left]..[bottom] with [corner], the gradient turned by [degrees] (0: it starts at 3 o'clock). */
    fun draw(scope: DrawScope, degrees: Float, left: Float, top: Float, right: Float, bottom: Float, corner: Float) {
        matrix.setRotate(degrees, cx, cy)
        shader.setLocalMatrix(matrix)
        scope.drawContext.canvas.nativeCanvas.drawRoundRect(left, top, right, bottom, corner, corner, paint)
    }
}

/**
 * The overview backdrop's left shade: [color] fading out over the left 38 % of [width], masked by a ramp that begins at [top] and is
 * whole from [solid] down (two gradients composed DST_IN on the platform canvas).
 */
internal class LeftShade(width: Float, top: Float, solid: Float, color: Color) {
    private val paint = android.graphics.Paint().apply {
        val left = android.graphics.LinearGradient(0f, 0f, width * com.limelight.shell.ui.HeroShade.LEFT, 0f, color.toArgb(), 0, android.graphics.Shader.TileMode.CLAMP)
        val below = android.graphics.LinearGradient(0f, top, 0f, solid, 0, android.graphics.Color.BLACK, android.graphics.Shader.TileMode.CLAMP)
        shader = android.graphics.ComposeShader(left, below, android.graphics.PorterDuff.Mode.DST_IN)
    }

    /** Fills the draw scope with the shade at [alpha]. */
    fun draw(scope: DrawScope, alpha: Float = 1f) {
        paint.alpha = (alpha * 255f).roundToInt()
        scope.drawContext.canvas.nativeCanvas.drawRect(0f, 0f, scope.size.width, scope.size.height, paint)
    }
}
