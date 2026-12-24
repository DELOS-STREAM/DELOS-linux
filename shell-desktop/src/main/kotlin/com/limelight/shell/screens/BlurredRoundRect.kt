package com.limelight.shell.screens

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.MaskFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.RRect

/**
 * A rounded rectangle blurred by a mask filter on the Skia canvas, as Android draws it with a BlurMaskFilter (the same radius, turned
 * into Skia's sigma the way Android does): stroked `strokeWidth` wide, or filled when it is 0. The filter is made again only when its
 * radius changes. The TV look draws no glow, as on Android.
 */
internal class BlurredRoundRect {
    private val paint = Paint().apply { isAntiAlias = true }
    private var blur: Pair<Float, MaskFilter>? = null

    fun draw(scope: DrawScope, left: Float, top: Float, right: Float, bottom: Float, corner: Float, color: Color, blurRadius: Float, strokeWidth: Float = 0f) {
        if (com.limelight.shell.ui.TvLook.on) return
        paint.mode = if (strokeWidth > 0f) PaintMode.STROKE else PaintMode.FILL
        paint.strokeWidth = strokeWidth
        paint.maskFilter = blurFilter(blurRadius)
        paint.color = color.toArgb()
        scope.drawContext.canvas.nativeCanvas.drawRRect(RRect.makeLTRB(left, top, right, bottom, corner), paint)
    }

    private fun blurFilter(radius: Float): MaskFilter {
        blur?.let { if (it.first == radius) return it.second }
        return androidBlur(radius).also { blur = radius to it }
    }
}

/** Android's BlurMaskFilter of [radius] pixels as a Skia mask filter (Android turns the radius into a sigma the same way). */
internal fun androidBlur(radius: Float): MaskFilter =
    MaskFilter.makeBlur(FilterBlurMode.NORMAL, MaskFilter.convertRadiusToSigma(radius), true)
