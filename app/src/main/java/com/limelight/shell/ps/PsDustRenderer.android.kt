package com.limelight.shell.ps

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.nativeCanvas
import java.nio.ByteBuffer

internal typealias PsDustSprite = Bitmap

internal fun psDustSprite(size: Int, bytes: ByteArray): PsDustSprite =
    Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8).apply { copyPixelsFromBuffer(ByteBuffer.wrap(bytes)) }

internal class PsDustRenderer(glintWidth: Float) {
    private val add = PorterDuffXfermode(PorterDuff.Mode.ADD)
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; xfermode = add }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = glintWidth; xfermode = add }
    private val spritePaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = add }
    private val rect = RectF()

    fun points(canvas: Canvas, data: FloatArray, offset: Int, count: Int, width: Float, color: Int) {
        pointPaint.strokeWidth = width
        pointPaint.color = color
        canvas.nativeCanvas.drawPoints(data, offset, count, pointPaint)
    }

    fun lines(canvas: Canvas, data: FloatArray, offset: Int, count: Int, color: Int) {
        linePaint.color = color
        canvas.nativeCanvas.drawLines(data, offset, count, linePaint)
    }

    fun sprite(canvas: Canvas, bitmap: PsDustSprite, x: Float, y: Float, half: Float, color: Int) {
        spritePaint.color = color
        rect.set(x - half, y - half, x + half, y + half)
        canvas.nativeCanvas.drawBitmap(bitmap, null, rect, spritePaint)
    }

    /** Ends the frame: here every call above has drawn at once (the desktop's renderer collects them and draws them now). */
    fun finish(canvas: Canvas) = Unit
}
