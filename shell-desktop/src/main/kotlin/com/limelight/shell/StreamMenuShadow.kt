package com.limelight.shell

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asSkiaPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import org.jetbrains.skia.ClipMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PathBuilder
import org.jetbrains.skia.PathDirection
import org.jetbrains.skia.PathFillMode
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import com.limelight.shell.StreamMenuLayout as L

/*
 * DELOS for Linux's stream menu shadows (Android: StreamMenuShadow.android.kt, Paint.setShadowLayer): the same shadows as Skia
 * drop shadows. Android's shadow layer also paints the black shape, which every caller clips away, so only the shadow is drawn here.
 */

/** Android's shadow layer blur radius ([shadowRadius]) as a Gaussian sigma, the conversion Android's own Skia makes. */
private fun sigma(radius: Float): Float = if (radius > 0f) .57735f * radius + .5f else 0f

/**
 * The shadow of [path] with Android's shadow layer blur [radius] ([shadowRadius]), moved down by [offsetY], in [color]. The callers
 * clip the path itself away, so only the shadow shows.
 */
internal fun DrawScope.drawShadowLayer(path: Path, radius: Float, offsetY: Float, color: Color) {
    drawIntoCanvas { canvas ->
        val paint = Paint().apply {
            isAntiAlias = true
            imageFilter = ImageFilter.makeDropShadowOnly(0f, offsetY, sigma(radius), sigma(radius), color.toArgb(), null, null)
        }
        canvas.nativeCanvas.drawPath(path.asSkiaPath(), paint)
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
    private val builder = PathBuilder(PathFillMode.WINDING)
    private var inner = org.jetbrains.skia.Path()
    private var frame = org.jetbrains.skia.Path()
    private val paint = Paint().apply { isAntiAlias = true }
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
            inner.close()
            frame.close()
            inner = builder.reset().setFillType(PathFillMode.WINDING)
                .addRRect(RRect.makeLTRB(stroke, stroke, width - stroke, height - stroke, radius), PathDirection.CLOCKWISE, 0).detach()
            // Even-odd: with winding the whole frame (hole included) paints black
            frame = builder.reset().setFillType(PathFillMode.EVEN_ODD)
                .addRect(Rect.makeLTRB(stroke - margin, stroke - margin, width - stroke + margin, height - stroke + margin), PathDirection.CLOCKWISE, 0)
                .addRRect(
                    RRect.makeLTRB(stroke - spread, stroke - spread, width - stroke + spread, height - stroke + spread, radius + spread),
                    PathDirection.CLOCKWISE, 0,
                ).detach()
        }
        val color = accent.copy(alpha = .22f * alpha).toArgb()
        if (!shadowReady || shadowColor != color) {
            shadowColor = color
            shadowReady = true
            val s = sigma(shadowRadius(blur))
            paint.imageFilter = ImageFilter.makeDropShadowOnly(0f, 0f, s, s, color, null, null)
        }
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val save = native.save()
            native.clipPath(inner, ClipMode.INTERSECT, true)
            native.drawPath(frame, paint)
            native.restoreToCount(save)
        }
    }
}
