package com.limelight.shell.ui

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asAndroidColorFilter
import androidx.compose.ui.graphics.nativeCanvas
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.ByteBuffer

/**
 * The animation of [source] decoded at the size [AnimatedPlayback.decodeSize] gives, or null when it is not an animation or cannot be decoded.
 * It repeats [repeat] times after the first pass (forever by default).
 */
internal suspend fun decodeAnimation(
    source: AnimatedSource, maxWidth: Int, maxHeight: Int, fit: Boolean, repeat: Int = AnimatedImage.REPEAT_INFINITE,
): AnimatedImage? = withContext(Dispatchers.Default) {
    runCatching {
        val decoderSource = when (source) {
            is AnimatedSource.OfFile -> ImageDecoder.createSource(source.file)
            is AnimatedSource.OfBytes -> ImageDecoder.createSource(ByteBuffer.wrap(source.bytes))
        }
        val drawable = ImageDecoder.decodeDrawable(decoderSource) { decoder, info, _ ->
            if (info.size.width.toLong() * info.size.height > com.limelight.shell.data.AnimatedWebp.MAX_PIXELS) throw IOException("canvas too big")
            val (w, h) = AnimatedPlayback.decodeSize(info.size.width, info.size.height, maxWidth, maxHeight, fit)
            decoder.setTargetSize(w, h)
        }
        (drawable as? AnimatedImageDrawable)?.let { DrawableAnimation(it.apply { repeatCount = repeat }) }
    }.getOrNull()
}

/** [AnimatedImage] on Android's AnimatedImageDrawable (REPEAT_INFINITE is the same -1). */
private class DrawableAnimation(private val drawable: AnimatedImageDrawable) : AnimatedImage {
    override val intrinsicWidth: Int get() = drawable.intrinsicWidth
    override val intrinsicHeight: Int get() = drawable.intrinsicHeight
    override var repeatCount: Int
        get() = drawable.repeatCount
        set(value) { drawable.repeatCount = value }

    // Held strongly here: a drawable only keeps a weak reference to its callback
    private val callback = object : Drawable.Callback {
        override fun invalidateDrawable(who: Drawable) { onFrame?.invoke() }
        override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) = Unit
        override fun unscheduleDrawable(who: Drawable, what: Runnable) = Unit
    }
    override var onFrame: (() -> Unit)? = null
        set(value) {
            field = value
            drawable.callback = if (value == null) null else callback
        }

    // The android filter of the last compose filter: the idle one is the same object every frame
    private var lastFilter: ColorFilter? = null
    private var lastNative: android.graphics.ColorFilter? = null

    override fun start() = drawable.start()
    override fun stop() = drawable.stop()

    override fun draw(canvas: Canvas, left: Int, top: Int, right: Int, bottom: Int, colorFilter: ColorFilter?) {
        if (colorFilter !== lastFilter) {
            lastFilter = colorFilter
            lastNative = colorFilter?.asAndroidColorFilter()
        }
        drawable.setBounds(left, top, right, bottom)
        drawable.colorFilter = lastNative
        drawable.draw(canvas.nativeCanvas)
    }
}
