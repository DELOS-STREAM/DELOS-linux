package com.limelight.shell.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import com.limelight.shell.platform.Context
import java.io.File
import java.io.InputStream

/*
 * Decoding and scaling of artwork with Android's BitmapFactory; DELOS for Linux decodes with Skia
 * (shell-desktop/.../data/ArtBitmaps.kt). The callers keep the sizes, limits and caches.
 */

/** The size in the header of the image file at [path], without decoding it (-1 x -1 when it cannot be read). */
internal fun imageBounds(path: String): IntSize {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    return IntSize(bounds.outWidth, bounds.outHeight)
}

/** The size in the header of the encoded image [bytes], without decoding it (-1 x -1 when it cannot be read). */
internal fun imageBounds(bytes: ByteArray): IntSize {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    return IntSize(bounds.outWidth, bounds.outHeight)
}

/** The decoded artwork kept in memory ([ArtworkStore]): a phone's or handheld's share. */
internal const val ART_MEMORY_KIB = 96 * 1024

/**
 * The image file at [path] decoded at 1/[sample] of its size (a power of two); with [upload] into graphics memory now, off the main
 * thread ([decoded]). Null when it cannot be decoded.
 */
internal fun decodeImageFile(path: String, sample: Int = 1, upload: Boolean = false): ImageBitmap? =
    decoded(sample, upload) { BitmapFactory.decodeFile(path, it) }

/**
 * The image file at [path] decoded to [width] x [height] in graphics memory, off the main thread: a picture that is only drawn, no larger
 * than it is shown. Null when it cannot be decoded.
 */
internal fun decodeImageFitted(path: String, width: Int, height: Int): ImageBitmap? = runCatching {
    ImageDecoder.decodeBitmap(ImageDecoder.createSource(File(path))) { decoder, _, _ -> decoder.setTargetSize(width, height) }.asImageBitmap()
}.getOrNull()

/** The encoded image [bytes] decoded at 1/[sample] of their size, uploaded at once with [upload] ([decodeImageFile]). */
internal fun decodeImageBytes(bytes: ByteArray, sample: Int = 1, upload: Boolean = false): ImageBitmap? =
    decoded(sample, upload) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }

/**
 * A picture that is only drawn ([upload]) is a hardware bitmap: it lives in graphics memory once. A bitmap in the heap is copied there
 * for drawing and that copy counts to the renderer's texture budget; two full-screen backgrounds fading into each other filled it, and
 * the covers on the screen were copied again on every frame (issue #329). Whoever reads its pixels copies it back ([HeroDraw]).
 */
private inline fun decoded(sample: Int, upload: Boolean, decode: (BitmapFactory.Options) -> Bitmap?): ImageBitmap? {
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    if (upload) {
        options.inPreferredConfig = Bitmap.Config.HARDWARE
        decode(options)?.let { return it.asImageBitmap() }
        options.inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return decode(options)?.asImageBitmap()
}

/** [image], which is only drawn from now on, in graphics memory ([decoded]). */
internal fun forDrawing(image: ImageBitmap): ImageBitmap {
    val bitmap = image.asAndroidBitmap()
    return bitmap.copy(Bitmap.Config.HARDWARE, false)?.also { bitmap.recycle() }?.asImageBitmap() ?: image
}

/** The image read from [input] at full size; null when it cannot be decoded. */
internal fun decodeImageStream(input: InputStream): ImageBitmap? = BitmapFactory.decodeStream(input)?.asImageBitmap()

/**
 * [image] scaled with filtering to [width] x [height]. Without [keep], [image] is not used afterwards (its pixels are freed when it was
 * copied). One step reads the nearest pixels only: to less than half the size go through [SmallPictures.shrink].
 */
internal fun scaledImage(image: ImageBitmap, width: Int, height: Int, keep: Boolean = false): ImageBitmap {
    val bitmap = image.asAndroidBitmap()
    val readable = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
    val scaled = Bitmap.createScaledBitmap(readable, width, height, true)
    if (readable !== bitmap && scaled !== readable) readable.recycle()
    if (!keep && scaled !== bitmap) bitmap.recycle()
    return scaled.asImageBitmap()
}

/** The ARGB pixels of [image] scaled with filtering to [width] x [height], row by row. */
internal fun scaledPixels(image: ImageBitmap, width: Int, height: Int): IntArray {
    val bitmap = image.asAndroidBitmap()
    val readable = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
    val small = Bitmap.createScaledBitmap(readable, width, height, true)
    val pixels = IntArray(width * height)
    small.getPixels(pixels, 0, width, 0, 0, width, height)
    return pixels
}

/** The size of the display the app runs on, in pixels. */
internal fun displayPixels(context: Context): IntSize {
    val metrics = context.resources.displayMetrics
    return IntSize(metrics.widthPixels, metrics.heightPixels)
}

/** The bundled asset at [path] (under app/src/main/assets); throws when it is not in the app. */
internal fun openAsset(context: Context, path: String): InputStream = context.assets.open(path)

/** Puts the calling thread at background priority, below the main and render threads. */
internal fun lowerThreadPriority() = android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
