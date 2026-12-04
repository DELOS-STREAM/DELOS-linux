package com.limelight.shell.ps

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.nativeCanvas
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintStrokeCap

internal typealias PsDustSprite = Image

internal fun psDustSprite(size: Int, bytes: ByteArray): PsDustSprite =
    Image.makeRaster(ImageInfo.makeA8(size, size), bytes, size)

internal class PsDustRenderer(glintWidth: Float) {
    private val pointPaint = additivePaint()
    private val linePaint = additivePaint().apply { strokeWidth = glintWidth }
    private val spritePaint = additivePaint()
    private val sampling = FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE)

    fun points(canvas: Canvas, data: FloatArray, offset: Int, count: Int, width: Float, color: Int) {
        pointPaint.strokeWidth = width
        pointPaint.color = color
        canvas.nativeCanvas.drawPoints(data.copyOfRange(offset, offset + count), pointPaint)
    }

    fun lines(canvas: Canvas, data: FloatArray, offset: Int, count: Int, color: Int) {
        linePaint.color = color
        canvas.nativeCanvas.drawLines(data.copyOfRange(offset, offset + count), linePaint)
    }

    fun sprite(canvas: Canvas, bitmap: PsDustSprite, x: Float, y: Float, half: Float, color: Int) {
        spritePaint.color = color
        canvas.nativeCanvas.drawImageRect(bitmap, 0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(),
            x - half, y - half, x + half, y + half, sampling, spritePaint, true)
    }

    private fun additivePaint() = Paint().apply {
        isAntiAlias = true
        strokeCap = PaintStrokeCap.ROUND
        blendMode = BlendMode.PLUS
    }
}
