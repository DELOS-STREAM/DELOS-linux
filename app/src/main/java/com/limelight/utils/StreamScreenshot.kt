package com.limelight.utils

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.SurfaceView
import com.limelight.LimeLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Copies only the video, never the menu or the overlays: the video surface ([capture]), or, where the video stage draws the picture
 * on a layer of its own, the stage's own frame ([captureStage]). The MediaStore entry stays hidden until PNG encoding succeeds.
 */
object StreamScreenshot {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(Dispatchers.Main)
    private var busy = false

    /** The video stage's frame read back from GL: RGBA floats, the bottom row first. */
    class StagePicture(val pixels: java.nio.FloatBuffer, val width: Int, val height: Int)

    /**
     * The picture from the video stage itself ([read] hands its frame over, null when it cannot): an HDR stream drawn by the upscaler
     * or sharpen stage (P010) shows on a SurfaceControl layer of its own, and the stream window under it holds only one black frame,
     * which PixelCopy cannot get past (a PS5's HDR stream: "Could not save screenshot", owner 2026-12-05). [pq], [onPicture] and
     * [onResult] as in [capture].
     */
    @JvmStatic
    fun captureStage(context: Context, read: java.util.function.Consumer<java.util.function.Consumer<StagePicture?>>, pq: Boolean,
                     onPicture: java.util.function.Consumer<Bitmap>?, onResult: java.util.function.Consumer<Boolean>) {
        if (busy) return
        busy = true
        read.accept { picture ->
            scope.launch {
                val saved = try {
                    val sdr = picture?.let {
                        converted { Bitmap.createBitmap(stageArgb(it.pixels, it.width, it.height, pq), it.width, it.height, Bitmap.Config.ARGB_8888) }
                    }
                    deliver(context, sdr, onPicture)
                } finally {
                    busy = false
                }
                onResult.accept(saved)
            }
        }
    }

    /** The 8-bit picture [convert] makes; null when the memory for it is not there (a 4K picture on a small heap): the stream goes on. */
    private suspend fun converted(convert: () -> Bitmap): Bitmap? = withContext(Dispatchers.IO) {
        try {
            convert()
        } catch (e: OutOfMemoryError) {
            LimeLog.warning("Screenshot: $e")
            null
        }
    }

    /** Hands [sdr] to [onPicture] and writes it; false without a picture. */
    private suspend fun deliver(context: Context, sdr: Bitmap?, onPicture: java.util.function.Consumer<Bitmap>?): Boolean {
        if (sdr == null) return false
        onPicture?.accept(sdr)
        // Kept for the effect when it has it (the garbage collector frees it after the effect)
        return withContext(Dispatchers.IO) { try { save(context.applicationContext, sdr) } finally { if (onPicture == null) sdr.recycle() } }
    }

    /**
     * [pq]: the stream runs in HDR (BT.2020 PQ): the copied values are PQ code values and are tone-mapped to SDR. [onPicture] gets
     * the 8-bit picture on the main thread before it is written (the capture effect bends it); it must not recycle it.
     */
    @JvmStatic
    fun capture(context: Context, view: SurfaceView?, pq: Boolean, onPicture: java.util.function.Consumer<Bitmap>?,
                onResult: java.util.function.Consumer<Boolean>) {
        if (busy) return
        val holder = view?.holder
        val surface = holder?.surface
        val frame = holder?.surfaceFrame
        if (surface == null || !surface.isValid || frame == null || frame.isEmpty) {
            onResult.accept(false)
            return
        }
        // An extended-range copy keeps an HDR picture's code values at full precision; the readback does not convert PQ,
        // so written as sRGB they looked washed out (owner, 2026-11-27): [toSdr] decodes and tone-maps them instead
        val bitmap = Bitmap.createBitmap(frame.width(), frame.height(), Bitmap.Config.RGBA_F16, false,
            android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.EXTENDED_SRGB))
        busy = true
        try {
            PixelCopy.request(surface, bitmap, { result ->
                scope.launch {
                    val saved = try {
                        val sdr = if (result == PixelCopy.SUCCESS) converted { toSdr(bitmap, pq) } else null
                        deliver(context, sdr, onPicture)
                    } finally {
                        bitmap.recycle()
                        busy = false
                    }
                    onResult.accept(saved)
                }
            }, main)
        } catch (_: IllegalArgumentException) {
            bitmap.recycle()
            busy = false
            onResult.accept(false)
        }
    }

    /**
     * The video stage's frame ([pixels]: RGBA floats, the bottom row first, as GL reads them) as 8-bit sRGB pixels, the top row first:
     * HDR ([pq]) tone-mapped as [toSdr] does.
     */
    internal fun stageArgb(pixels: java.nio.FloatBuffer, width: Int, height: Int, pq: Boolean): IntArray {
        val out = IntArray(width * height)
        for (row in 0 until height) {
            val from = (height - 1 - row) * width * 4
            for (x in 0 until width) {
                val i = from + x * 4
                out[row * width + x] = ScreenshotPixels.argb(pixels.get(i), pixels.get(i + 1), pixels.get(i + 2), pq)
            }
        }
        return out
    }

    /**
     * The copy as 8-bit sRGB. SDR: as it is. HDR ([pq]): each PQ code value (SMPTE ST 2084) to light, SDR white at 203 nits
     * (ITU-R BT.2408) as 1.0, BT.2020 to BT.709 primaries, then an extended Reinhard curve on the luminance with white at 1000
     * nits, so highlights roll off instead of clipping and the contrast of an SDR picture stays; then the sRGB curve.
     */
    // The shorts are the bitmap's half floats, read through Half.toFloat as lint asks; its check misreads the ShortBuffer
    @android.annotation.SuppressLint("HalfFloat")
    internal fun toSdr(source: Bitmap, pq: Boolean): Bitmap {
        val w = source.width
        val h = source.height
        val halfs = java.nio.ByteBuffer.allocateDirect(w * h * 8).order(java.nio.ByteOrder.nativeOrder())
        source.copyPixelsToBuffer(halfs)
        halfs.rewind()
        val shorts = halfs.asShortBuffer()
        val out = IntArray(w * h)
        val toneMap = ScreenshotPixels
        for (i in 0 until w * h) {
            val r = android.util.Half.toFloat(shorts.get(i * 4))
            val g = android.util.Half.toFloat(shorts.get(i * 4 + 1))
            val b = android.util.Half.toFloat(shorts.get(i * 4 + 2))
            out[i] = toneMap.argb(r, g, b, pq)
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun save(context: Context, bitmap: Bitmap): Boolean = runCatching {
        val resolver = context.contentResolver
        val values = screenshotValues(System.currentTimeMillis())
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        var published = false
        try {
            if (resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } != true) return false
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            published = resolver.update(uri, values, null, null) == 1
            published
        } finally {
            if (!published) resolver.delete(uri, null, null)
        }
    }.getOrDefault(false)

}

internal fun screenshotValues(timestampMs: Long) = ContentValues().apply {
    put(MediaStore.Images.Media.DISPLAY_NAME, "DELOS_${timestampMs}.png")
    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/DELOS")
    put(MediaStore.Images.Media.IS_PENDING, 1)
}
