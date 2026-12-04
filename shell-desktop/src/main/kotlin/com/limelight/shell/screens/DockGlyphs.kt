package com.limelight.shell.screens

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.limelight.shell.platform.Context
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Data
import org.jetbrains.skia.Font
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontVariation
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Typeface

/** A font of the viewer's dock glyphs: a Skia typeface on DELOS for Linux. */
internal typealias DockTypeface = Typeface

/**
 * The dock's fonts, loaded once from the app's bundled fonts (`/fonts/`, as the desktop text uses them): Phosphor Regular and Fill,
 * Figtree ExtraBold and Unbounded Bold (the weight axis of the variable fonts, as Android's Typeface.create picks it).
 */
internal object DockFonts {
    private var regular: Typeface? = null
    private var fill: Typeface? = null
    private var figtree: Typeface? = null
    private var unbounded: Typeface? = null

    fun regular(@Suppress("UNUSED_PARAMETER") context: Context) = regular ?: load("phosphor_regular.ttf").also { regular = it }
    fun fill(@Suppress("UNUSED_PARAMETER") context: Context) = fill ?: load("phosphor_fill.ttf").also { fill = it }
    fun figtree(@Suppress("UNUSED_PARAMETER") context: Context) = figtree ?: load("figtree.ttf").makeClone(FontVariation("wght", 800f)).also { figtree = it }
    fun unbounded(@Suppress("UNUSED_PARAMETER") context: Context) = unbounded ?: load("unbounded.ttf").makeClone(FontVariation("wght", 700f)).also { unbounded = it }

    private fun load(file: String): Typeface {
        val bytes = DockFonts::class.java.getResourceAsStream("/fonts/$file")?.use { it.readBytes() } ?: error("Missing font $file")
        return FontMgr.default.makeFromData(Data.makeFromBytes(bytes)) ?: error("Unreadable font $file")
    }
}

/** Draws a text in a [DockTypeface] with its baseline's left end on a point, through the Skia canvas. */
internal class GlyphPainter {
    private val paint = Paint().apply { isAntiAlias = true }
    private val font = Font()

    fun draw(scope: DrawScope, text: String, face: DockTypeface, px: Float, color: Color, x: Float, y: Float) {
        font.setTypeface(face)
        font.size = px
        paint.color = color.toArgb()
        scope.drawIntoCanvas { it.nativeCanvas.drawString(text, x, y, font, paint) }
    }
}

/**
 * [text] in [typeface] at [size] pixels drawn into an alpha mask: [GlyphMask.width] is the text's advance plus twice [size], the height
 * three times [size], and the baseline's left end is at ([size], 2 × [size]).
 */
internal fun glyphMask(text: String, typeface: DockTypeface, size: Float): GlyphMask {
    val font = Font(typeface, size)
    val paint = Paint().apply { isAntiAlias = true }
    val w = (font.measureTextWidth(text) + size * 2f).toInt().coerceAtLeast(4)
    val h = (size * 3f).toInt().coerceAtLeast(4)
    val info = ImageInfo.makeA8(w, h)
    Bitmap().use { bitmap ->
        bitmap.allocPixels(info)
        bitmap.erase(0)
        Canvas(bitmap).drawString(text, size, size * 2f, font, paint)
        return GlyphMask(w, h, bitmap.readPixels(info, w, 0, 0) ?: ByteArray(w * h))
    }
}
