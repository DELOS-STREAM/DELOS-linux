package com.limelight.shell.ui

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb

/** The live blur of the game background ([heroEffect]) runs here (Android 12+); below it the animated hero keeps its first frame. */
@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
internal fun liveBlurAvailable(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** The shader backgrounds ([BackgroundShaders]) run here (Android 13+); below it the drawn ones stand in. */
@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.TIRAMISU)
internal fun shaderBackgroundsAvailable(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/** CSS blur(σ) uses σ directly; Android blur radii map to σ ≈ 0.577·r + 0.5. */
internal fun heroEffect(sigmaPx: Float): androidx.compose.ui.graphics.RenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val saturate = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.15f) }))
    if (sigmaPx <= .5f) return saturate.asComposeRenderEffect()
    val radius = (sigmaPx - .5f) / .57735f
    return RenderEffect.createChainEffect(RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP), saturate).asComposeRenderEffect()
}

/** The stroke of the drawn Contour background's lines, reused between frames: butt caps, one batched draw per level. */
internal class ContourPaint {
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeCap = android.graphics.Paint.Cap.BUTT
    }

    /** Draws the first [count] floats of [lines] (x0, y0, x1, y1 per segment), adding light when [plus]. */
    fun draw(scope: DrawScope, lines: FloatArray, count: Int, color: Color, strokeWidth: Float, plus: Boolean) {
        paint.blendMode = if (plus) android.graphics.BlendMode.PLUS else android.graphics.BlendMode.SRC_OVER
        paint.color = color.toArgb()
        paint.strokeWidth = strokeWidth
        scope.drawIntoCanvas { it.nativeCanvas.drawLines(lines, 0, count, paint) }
    }
}
