package com.limelight.shell

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.limelight.shell.StreamMenuLayout as L

/*
 * The stream menu's shadows drawn with Android's shadow layer (Paint.setShadowLayer on the native canvas); DELOS for Linux draws
 * the same shadows with Skia's drop shadow (shell-desktop StreamMenuShadow.kt). The geometry stays in StreamMenuDraw.kt.
 */

/**
 * Draws [path] in black with a shadow layer of [radius] (Android's blur radius, [shadowRadius]) moved down by [offsetY] in
 * [color]. The callers clip the path itself away, so only the shadow shows.
 */
internal fun DrawScope.drawShadowLayer(path: Path, radius: Float, offsetY: Float, color: Color) {
    drawIntoCanvas { canvas ->
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.color = android.graphics.Color.BLACK
            setShadowLayer(radius, 0f, offsetY, color.toArgb())
        }
        canvas.nativeCanvas.drawPath(path.asAndroidPath(), paint)
    }
}

/** The popover's original inset ring/shadow, with reusable native paths and paint for moving plate frames. */
internal class PopoverRowFocusDecoration(k: Float) {
    private val corner = L.ROW_RADIUS * k
    private val stroke = L.ROW_RING * k
    private val strokeStyle = Stroke(stroke)
    private val blur = 36f * k
    private val spread = 6f * k
    private val margin = blur * 2f + 8f
    private val inner = android.graphics.Path()
    private val frame = android.graphics.Path().apply { fillType = android.graphics.Path.FillType.EVEN_ODD }
    private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.BLACK
    }
    private var width = Float.NaN
    private var height = Float.NaN
    private var shadowColor = 0
    private var shadowReady = false

    fun draw(scope: DrawScope, accent: Color, alpha: Float) = with(scope) {
        drawRoundRect(
            accent.copy(alpha = alpha), topLeft = Offset(stroke / 2f, stroke / 2f),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = CornerRadius(corner - stroke / 2f), style = strokeStyle,
        )
        // A TV draws only the ring: the inset glow is a shadow layer blurred again in every frame the plate moves (docs/gui/PERFORMANCE.md)
        if (com.limelight.shell.ui.TvLook.on) return@with
        if (width != size.width || height != size.height) {
            width = size.width
            height = size.height
            val radius = corner - stroke
            inner.rewind()
            inner.addRoundRect(stroke, stroke, width - stroke, height - stroke, radius, radius, android.graphics.Path.Direction.CW)
            frame.rewind()
            frame.fillType = android.graphics.Path.FillType.EVEN_ODD // rewind() may reset it: with winding the whole frame (hole included) paints black
            frame.addRect(stroke - margin, stroke - margin, width - stroke + margin, height - stroke + margin, android.graphics.Path.Direction.CW)
            frame.addRoundRect(
                stroke - spread, stroke - spread, width - stroke + spread, height - stroke + spread,
                radius + spread, radius + spread, android.graphics.Path.Direction.CW,
            )
        }
        val color = accent.copy(alpha = .22f * alpha).toArgb()
        if (!shadowReady || shadowColor != color) {
            shadowColor = color
            shadowReady = true
            paint.setShadowLayer(shadowRadius(blur), 0f, 0f, color)
        }
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val save = native.save()
            native.clipPath(inner)
            native.drawPath(frame, paint)
            native.restoreToCount(save)
        }
    }
}
