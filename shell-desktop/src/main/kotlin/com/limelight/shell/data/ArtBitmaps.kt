package com.limelight.shell.data

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.limelight.shell.ui.finished
import com.limelight.shell.platform.Context
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.Image
import java.awt.GraphicsEnvironment
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream

/*
 * DELOS for Linux's decoding and scaling of artwork, with Skia (Android: BitmapFactory, data/ArtBitmaps.android.kt). The callers
 * keep the sizes, limits and caches.
 */

/** The size in the header of the image file at [path], without decoding it (-1 x -1 when it cannot be read). */
internal fun imageBounds(path: String): IntSize = runCatching { imageBounds(File(path).readBytes()) }.getOrDefault(NO_BOUNDS)

/** The size in the header of the encoded image [bytes], without decoding it (-1 x -1 when it cannot be read). */
internal fun imageBounds(bytes: ByteArray): IntSize =
    runCatching { Codec.makeFromData(Data.makeFromBytes(bytes)).use { IntSize(it.width, it.height) } }.getOrDefault(NO_BOUNDS)

/**
 * The decoded artwork kept in memory ([ArtworkStore]). A game's cover, background and logo take about 7 MB, so Android's 96 MB held
 * some 14 games: on the Steam Deck every pass of a fast Home scroll decoded them all again (owner, 2026-12-20: hitches up to 190 ms;
 * 512 MB, measured: the decoding left the scroll's profile). A PC or a Steam Deck has the memory.
 */
internal const val ART_MEMORY_KIB = 512 * 1024

/**
 * The image file at [path] decoded at 1/[sample] of its size (a power of two); null when it cannot be decoded. [upload] has no
 * effect here: Skia's raster images have nothing to upload ahead of their first draw.
 */
internal fun decodeImageFile(path: String, sample: Int = 1, @Suppress("UNUSED_PARAMETER") upload: Boolean = false): ImageBitmap? =
    runCatching { File(path).readBytes() }.getOrNull()?.let { decodeImageBytes(it, sample) }

/** The image file at [path] decoded to [width] x [height]; null when it cannot be decoded. */
internal fun decodeImageFitted(path: String, width: Int, height: Int): ImageBitmap? = decodeImageFile(path)?.let { scaledImage(it, width, height) }

/** The encoded image [bytes] decoded at 1/[sample] of their size ([decodeImageFile]). */
internal fun decodeImageBytes(bytes: ByteArray, sample: Int = 1, @Suppress("UNUSED_PARAMETER") upload: Boolean = false): ImageBitmap? {
    val image = runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull() ?: return null
    if (sample <= 1) return image
    return scaledImage(image, maxOf(1, image.width / sample), maxOf(1, image.height / sample))
}

/** [image], which is only drawn from now on; Skia keeps it as it is. */
internal fun forDrawing(image: ImageBitmap): ImageBitmap = image

/** The image read from [input] at full size; null when it cannot be decoded. */
internal fun decodeImageStream(input: InputStream): ImageBitmap? = decodeImageBytes(input.readBytes())

/** [image] scaled with filtering to [width] x [height]; it always stays as it is ([keep] is Android's). */
internal fun scaledImage(image: ImageBitmap, width: Int, height: Int, @Suppress("UNUSED_PARAMETER") keep: Boolean = false): ImageBitmap {
    if (image.width == width && image.height == height) return image
    val out = ImageBitmap(width, height)
    Canvas(out).drawImageRect(
        image,
        dstSize = IntSize(width, height),
        dstOffset = IntOffset.Zero,
        paint = Paint().apply { filterQuality = FilterQuality.Low },
    )
    return out.finished()
}

/** The ARGB pixels of [image] scaled with filtering to [width] x [height], row by row. */
internal fun scaledPixels(image: ImageBitmap, width: Int, height: Int): IntArray {
    val pixels = IntArray(width * height)
    scaledImage(image, width, height).readPixels(pixels, 0, 0, width, height)
    return pixels
}

/** The size of the main screen in pixels (1920 x 1080 without a screen). */
@Suppress("UNUSED_PARAMETER")
internal fun displayPixels(context: Context): IntSize {
    if (GraphicsEnvironment.isHeadless()) return IntSize(1920, 1080)
    val mode = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode
    return IntSize(mode.width, mode.height)
}

/**
 * The bundled asset at [path] (app/src/main/assets, packaged under /delos/assets/ on the class path); throws
 * [FileNotFoundException] when it is not in the app, as Android's AssetManager does.
 */
@Suppress("UNUSED_PARAMETER")
internal fun openAsset(context: Context, path: String): InputStream =
    Context::class.java.getResourceAsStream("/delos/assets/$path") ?: throw FileNotFoundException(path)

/** Java's thread priorities, which the JVM on Linux only applies when it is allowed to (ThreadPriorityPolicy); a hint otherwise. */
internal fun lowerThreadPriority() {
    Thread.currentThread().priority = Thread.MIN_PRIORITY
}

private val NO_BOUNDS = IntSize(-1, -1)
