package com.limelight.shell.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import com.limelight.shell.platform.Context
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
 * The image file at [path] decoded at 1/[sample] of its size (a power of two); with [upload] it is uploaded to the GPU now, off the
 * main thread, rather than on its first draw. Null when it cannot be decoded.
 */
internal fun decodeImageFile(path: String, sample: Int = 1, upload: Boolean = false): ImageBitmap? =
    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        ?.also { if (upload) it.prepareToDraw() }?.asImageBitmap()

/** The encoded image [bytes] decoded at 1/[sample] of their size, uploaded at once with [upload] ([decodeImageFile]). */
internal fun decodeImageBytes(bytes: ByteArray, sample: Int = 1, upload: Boolean = false): ImageBitmap? =
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
        ?.also { if (upload) it.prepareToDraw() }?.asImageBitmap()

/** The image read from [input] at full size; null when it cannot be decoded. */
internal fun decodeImageStream(input: InputStream): ImageBitmap? = BitmapFactory.decodeStream(input)?.asImageBitmap()

/** [image] scaled with filtering to [width] x [height]; [image] is not used afterwards (its pixels are freed when it was copied). */
internal fun scaledImage(image: ImageBitmap, width: Int, height: Int): ImageBitmap {
    val bitmap = image.asAndroidBitmap()
    return Bitmap.createScaledBitmap(bitmap, width, height, true).also { if (it !== bitmap) bitmap.recycle() }.asImageBitmap()
}

/** The ARGB pixels of [image] scaled with filtering to [width] x [height], row by row. */
internal fun scaledPixels(image: ImageBitmap, width: Int, height: Int): IntArray {
    val small = Bitmap.createScaledBitmap(image.asAndroidBitmap(), width, height, true)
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
