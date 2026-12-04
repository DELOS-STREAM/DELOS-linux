package com.limelight.shell.screens

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import com.limelight.R
import com.limelight.shell.platform.Context

/** A font of the viewer's dock glyphs: Android's Typeface. */
internal typealias DockTypeface = Typeface

/** The dock's fonts, loaded once: Phosphor Regular and Fill, Figtree ExtraBold and Unbounded Bold. */
internal object DockFonts {
    private var regular: Typeface? = null
    private var fill: Typeface? = null
    private var figtree: Typeface? = null
    private var unbounded: Typeface? = null

    fun regular(context: Context) = regular ?: ResourcesCompat.getFont(context, R.font.phosphor_regular)!!.also { regular = it }
    fun fill(context: Context) = fill ?: ResourcesCompat.getFont(context, R.font.phosphor_fill)!!.also { fill = it }
    fun figtree(context: Context) = figtree ?: Typeface.create(ResourcesCompat.getFont(context, R.font.figtree)!!, 800, false).also { figtree = it }
    fun unbounded(context: Context) = unbounded ?: Typeface.create(ResourcesCompat.getFont(context, R.font.unbounded)!!, 700, false).also { unbounded = it }
}

/** Draws a text in a [DockTypeface] with its baseline's left end on a point, through the platform canvas. */
internal class GlyphPainter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(scope: DrawScope, text: String, face: DockTypeface, px: Float, color: Color, x: Float, y: Float) {
        paint.typeface = face
        paint.textSize = px
        paint.color = color.toArgb()
        scope.drawIntoCanvas { it.nativeCanvas.drawText(text, x, y, paint) }
    }
}

/**
 * [text] in [typeface] at [size] pixels drawn into an alpha mask: [GlyphMask.width] is the text's advance plus twice [size], the height
 * three times [size], and the baseline's left end is at ([size], 2 × [size]).
 */
internal fun glyphMask(text: String, typeface: DockTypeface, size: Float): GlyphMask {
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.typeface = typeface; textSize = size }
    val w = (paint.measureText(text) + size * 2f).toInt().coerceAtLeast(4)
    val h = (size * 3f).toInt().coerceAtLeast(4)
    val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
    android.graphics.Canvas(bitmap).drawText(text, size, size * 2f, paint)
    val alpha = ByteArray(w * h)
    bitmap.copyPixelsToBuffer(java.nio.ByteBuffer.wrap(alpha))
    bitmap.recycle()
    return GlyphMask(w, h, alpha)
}
