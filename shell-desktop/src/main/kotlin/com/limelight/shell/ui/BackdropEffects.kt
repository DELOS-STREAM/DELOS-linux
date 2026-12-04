package com.limelight.shell.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.ColorFilter
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap

/** Skia blurs live on every desktop GPU. */
internal fun liveBlurAvailable(): Boolean = true

/** Skia runs the background shaders ([BackgroundShaders]) on every desktop. */
internal fun shaderBackgroundsAvailable(): Boolean = true

/** The game background's blur (σ in pixels, like CSS blur) after a 1.15 saturation, as on Android, with Skia's filters. */
internal fun heroEffect(sigmaPx: Float): androidx.compose.ui.graphics.RenderEffect? {
    val matrix = ColorMatrix().apply { setToSaturation(1.15f) }
    val saturate = ImageFilter.makeColorFilter(ColorFilter.makeMatrix(org.jetbrains.skia.ColorMatrix(matrix.values)), null, null)
    if (sigmaPx <= .5f) return saturate.asComposeRenderEffect()
    return ImageFilter.makeBlur(sigmaPx, sigmaPx, FilterTileMode.CLAMP, saturate, null).asComposeRenderEffect()
}

/** The stroke of the drawn Contour background's lines, reused between frames: butt caps, as on Android. */
internal class ContourPaint {
    private val paint = Paint().apply {
        isAntiAlias = true
        mode = PaintMode.STROKE
        strokeCap = PaintStrokeCap.BUTT
    }

    /** Draws the first [count] floats of [lines] (x0, y0, x1, y1 per segment), adding light when [plus]. */
    fun draw(scope: DrawScope, lines: FloatArray, count: Int, color: Color, strokeWidth: Float, plus: Boolean) {
        paint.blendMode = if (plus) BlendMode.PLUS else BlendMode.SRC_OVER
        paint.color = color.toArgb()
        paint.strokeWidth = strokeWidth
        scope.drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            var i = 0
            while (i + 3 < count) {
                native.drawLine(lines[i], lines[i + 1], lines[i + 2], lines[i + 3], paint)
                i += 4
            }
        }
    }
}
