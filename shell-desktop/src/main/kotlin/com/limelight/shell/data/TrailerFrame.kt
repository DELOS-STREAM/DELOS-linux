package com.limelight.shell.data

import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.OutputStream
import java.util.concurrent.TimeUnit

/** A frame decoded from a trailer, as a Skia image (Android: a Bitmap, data/TrailerFrame.android.kt). */
class TrailerFrame internal constructor(private val image: Image) {
    /** The frame scaled with filtering to [width] x [height], as ARGB pixels row by row. */
    fun pixels(width: Int, height: Int): IntArray = scaledPixels(image.toComposeImageBitmap(), width, height)

    /** Writes the frame to [out] as a JPEG of [quality] (0–100). */
    fun writeJpeg(out: OutputStream, quality: Int) {
        val data = image.encodeToData(EncodedImageFormat.JPEG, quality) ?: throw java.io.IOException("JPEG encoding failed")
        out.write(data.bytes)
    }

    /** Frees the frame's pixels. */
    fun recycle() = image.close()

    companion object {
        /**
         * The first frame of the video file at [path], decoded by the system's ffmpeg (the JVM has no video decoder); null when
         * ffmpeg is not installed or finds no frame within ten seconds.
         */
        fun first(path: String): TrailerFrame? = runCatching {
            val process = ProcessBuilder("ffmpeg", "-v", "error", "-i", path, "-frames:v", "1", "-f", "image2pipe", "-vcodec", "png", "-")
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            val png = process.inputStream.use { it.readBytes() }
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return@runCatching null
            }
            if (process.exitValue() != 0 || png.isEmpty()) null else TrailerFrame(Image.makeFromEncoded(png))
        }.getOrNull()
    }
}
