package com.limelight.shell.screens

import android.graphics.BlurMaskFilter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb

/**
 * A rounded rectangle blurred by a mask filter on the platform canvas (Compose has no blur for a single shape): the glows of the
 * focus rings and the Play halo. Stroked [draw]'s `strokeWidth` wide, or filled when it is 0. The blur filter is made again only when
 * its radius changes. A TV draws no glow: the filter blurs the shape again in every frame it is drawn (docs/gui/PERFORMANCE.md).
 */
internal class BlurredRoundRect {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
    private var blur: Pair<Float, BlurMaskFilter>? = null

    fun draw(scope: DrawScope, left: Float, top: Float, right: Float, bottom: Float, corner: Float, color: Color, blurRadius: Float, strokeWidth: Float = 0f) {
        if (com.limelight.shell.ui.TvLook.on) return
        paint.style = if (strokeWidth > 0f) android.graphics.Paint.Style.STROKE else android.graphics.Paint.Style.FILL
        paint.strokeWidth = strokeWidth
        paint.maskFilter = blurFilter(blurRadius)
        paint.color = color.toArgb()
        scope.drawContext.canvas.nativeCanvas.drawRoundRect(left, top, right, bottom, corner, corner, paint)
    }

    private fun blurFilter(radius: Float): BlurMaskFilter {
        blur?.let { if (it.first == radius) return it.second }
        return BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL).also { blur = radius to it }
    }
}
