package com.limelight.shell.ui

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asComposeImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data

/**
 * The animation of [source] for DELOS for Linux, decoded by Skia's codec (animated WebP and GIF, as on Android), or null when
 * it is not an animation or cannot be decoded. Frames are decoded one at a time while it plays and drawn scaled to the size
 * [AnimatedPlayback.decodeSize] allows.
 */
internal suspend fun decodeAnimation(
    source: AnimatedSource, maxWidth: Int, maxHeight: Int, fit: Boolean, repeat: Int = AnimatedImage.REPEAT_INFINITE,
): AnimatedImage? = withContext(Dispatchers.Default) {
    runCatching {
        val bytes = when (source) {
            is AnimatedSource.OfFile -> source.file.readBytes()
            is AnimatedSource.OfBytes -> source.bytes
        }
        val codec = Codec.makeFromData(Data.makeFromBytes(bytes))
        if (codec.width.toLong() * codec.height > com.limelight.shell.data.AnimatedWebp.MAX_PIXELS || codec.frameCount < 2) return@runCatching null
        val (w, h) = AnimatedPlayback.decodeSize(codec.width, codec.height, maxWidth, maxHeight, fit)
        SkiaAnimation(codec, w, h).apply { repeatCount = repeat }
    }.getOrNull()
}

/** [AnimatedImage] on Skia: one bitmap the frames are decoded into, advanced by the frames' own durations. */
private class SkiaAnimation(private val codec: Codec, override val intrinsicWidth: Int, override val intrinsicHeight: Int) : AnimatedImage {
    override var repeatCount = AnimatedImage.REPEAT_INFINITE
    override var onFrame: (() -> Unit)? = null

    private val durations = codec.framesInfo.map { it.duration.coerceAtLeast(MIN_FRAME_MS).toLong() }
    private val bitmap = Bitmap().apply { allocPixels(codec.imageInfo) }
    @Volatile private var frame: ImageBitmap = decode(0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var player: Job? = null
    private val paint = Paint()

    private fun decode(index: Int): ImageBitmap {
        codec.readPixels(bitmap, index)
        bitmap.notifyPixelsChanged()
        return bitmap.asComposeImageBitmap()
    }

    override fun start() {
        player?.cancel()
        frame = decode(0)
        onFrame?.invoke()
        player = scope.launch {
            var pass = 0
            while (isActive) {
                for (i in durations.indices) {
                    if (i > 0) {
                        frame = decode(i)
                        onFrame?.invoke()
                    }
                    delay(durations[i])
                }
                pass++
                if (repeatCount != AnimatedImage.REPEAT_INFINITE && pass > repeatCount) break
                frame = decode(0)
                onFrame?.invoke()
            }
        }
    }

    override fun stop() {
        player?.cancel()
        player = null
    }

    override fun draw(canvas: Canvas, left: Int, top: Int, right: Int, bottom: Int, colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        val image = frame
        canvas.drawImageRect(
            image, srcSize = androidx.compose.ui.unit.IntSize(image.width, image.height),
            dstOffset = androidx.compose.ui.unit.IntOffset(left, top), dstSize = androidx.compose.ui.unit.IntSize(right - left, bottom - top),
            paint = paint,
        )
    }

    companion object {
        /** The shortest frame time used: a file that gives 0 ms would otherwise spin the player. */
        const val MIN_FRAME_MS = 20
    }
}
