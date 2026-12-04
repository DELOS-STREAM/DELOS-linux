package com.limelight.shell.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import java.io.File

/**
 * When animated artwork plays and how much of it plays at once. The animation of a hero, a tile or a logo follows the
 * same rules as the rest of the app's motion: nothing moves with reduced motion or the system's animations off, and
 * nothing runs where it cannot be seen.
 */
object AnimatedPlayback {
    /** The most pixels a decoded frame of a picker tile has across. */
    const val TILE_WIDTH = 520

    /** A hero frame is decoded at half the hero area (2100 px), which the blur hides anyway. */
    const val HERO_WIDTH = 1050

    /** How long a game must stay the focused one before its animated hero starts (the still hero shows meanwhile). */
    const val HERO_DWELL_MS = 500L

    /**
     * How long an animated hero that stopped (the focus moved on, a launch began) stays paused on its last frame before it is released and
     * the still hero shows. Longer than the 900 ms cross-fade to the next game and the 800 ms fade-out, which remove the hero themselves.
     */
    const val HERO_HOLD_MS = 1000L

    /** Whether the animated hero may start: playing is allowed ([animate]) and the game has been focused for [HERO_DWELL_MS]. */
    fun heroMayPlay(animate: Boolean, dwelledMillis: Long): Boolean = animate && dwelledMillis >= HERO_DWELL_MS

    /**
     * Whether the animation of a view plays now. [visible]: the view is on screen and not covered; [foreground]: the app's
     * window is resumed; [streaming]: a stream is being started or runs.
     */
    fun shouldPlay(visible: Boolean, foreground: Boolean, streaming: Boolean, reducedMotion: Boolean, animatorsOff: Boolean): Boolean =
        visible && foreground && !streaming && !reducedMotion && !animatorsOff

    /**
     * The size a [width] × [height] animation is decoded at: never enlarged, the shape kept, and no bigger than the view it
     * is drawn in needs. With only [maxWidth] it is that many pixels across at most. With a [maxHeight] too, the view is
     * [maxWidth] × [maxHeight]: a cropped animation (not [fit]) is decoded just big enough to cover it, a [fit] one just big
     * enough to fit in it.
     */
    fun decodeSize(width: Int, height: Int, maxWidth: Int, maxHeight: Int = Int.MAX_VALUE, fit: Boolean = false): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 1 to 1
        val byWidth = maxWidth.toDouble() / width
        val scale = when {
            maxHeight == Int.MAX_VALUE -> byWidth
            fit -> minOf(byWidth, maxHeight.toDouble() / height)
            else -> maxOf(byWidth, maxHeight.toDouble() / height)
        }.coerceAtMost(1.0)
        if (scale >= 1.0) return width to height
        return Math.round(width * scale).toInt().coerceAtLeast(1) to Math.round(height * scale).toInt().coerceAtLeast(1)
    }
}

/**
 * The one frame ticker of the animated images of a screen: every animation reports when it has a new frame, and the
 * ticker turns all reports of a frame into a single redraw of every view that reads [frame]. It only runs while
 * [rememberAnimationTicker] is active, so a paused screen costs nothing.
 */
@Stable
class AnimationTicker {
    /** Changes once per rendered frame while an animation reported a new image; read it in the draw phase. */
    val frame = mutableIntStateOf(0)
    private val reports = Channel<Unit>(Channel.CONFLATED)

    fun invalidate() {
        reports.trySend(Unit)
    }

    internal suspend fun run() {
        for (report in reports) {
            withFrameNanos { }
            frame.intValue++
        }
    }
}

@Composable
fun rememberAnimationTicker(active: Boolean): AnimationTicker {
    val ticker = remember { AnimationTicker() }
    LaunchedEffect(active, ticker) { if (active) ticker.run() }
    return ticker
}

/** What an animation is decoded from: a downloaded file or the bytes of a thumbnail. */
sealed interface AnimatedSource {
    /** [modified] is part of what identifies the animation: a file replaced by another animation is decoded again. */
    data class OfFile(val file: File, val modified: Long = file.lastModified()) : AnimatedSource
    class OfBytes(val bytes: ByteArray) : AnimatedSource {
        // Identity: the same bytes are the same animation
        override fun equals(other: Any?) = other is OfBytes && other.bytes === bytes
        override fun hashCode() = System.identityHashCode(bytes)
    }
}

/**
 * A decoded animation on the platform's decoder (Android: AnimatedImageDrawable, AnimatedArtPlayer.android.kt; DELOS for Linux:
 * Skia's codec). Frames are decoded on demand while it runs; each new one is reported to [onFrame].
 */
interface AnimatedImage {
    val intrinsicWidth: Int
    val intrinsicHeight: Int

    /** How many times it repeats after the first pass; [REPEAT_INFINITE] forever. */
    var repeatCount: Int

    /** Told on every new frame (the screen's [AnimationTicker]); null stops the reports. */
    var onFrame: (() -> Unit)?

    /** Plays from the first frame (a stopped animation that is started again starts over). */
    fun start()

    /** Stops on the frame it shows. */
    fun stop()

    /** Draws the frame it shows into the bounds, with [colorFilter]. */
    fun draw(canvas: Canvas, left: Int, top: Int, right: Int, bottom: Int, colorFilter: ColorFilter? = null)

    companion object {
        const val REPEAT_INFINITE = -1
    }
}

/**
 * The decoded animation of [source], running while [playing] and the window is resumed, null while it is not loaded or
 * [playing] is false (it is released then: a paused tile costs no memory). Frames are decoded on demand by the
 * platform, one at a time, at the size [AnimatedPlayback.decodeSize] gives for [maxWidth] (and [maxHeight], [fit]); every
 * new frame is reported to [ticker].
 */
@Composable
fun rememberAnimatedDrawable(
    source: AnimatedSource?, playing: Boolean, maxWidth: Int, ticker: AnimationTicker,
    maxHeight: Int = Int.MAX_VALUE, fit: Boolean = false,
): AnimatedImage? {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val drawable by produceState<AnimatedImage?>(null, source, playing, maxWidth, maxHeight, fit) {
        value = if (source != null && playing) decodeAnimation(source, maxWidth, maxHeight, fit) else null
        awaitDispose { value?.let { it.stop(); it.onFrame = null } }
    }
    val current = drawable
    LaunchedEffect(current, lifecycle) {
        if (current == null) return@LaunchedEffect
        current.onFrame = ticker::invalidate
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            current.start()
            try {
                awaitCancellation()
            } finally {
                current.stop()
            }
        }
    }
    return current
}

/**
 * [image] cropped to fill its box, drawn with [colorFilter] read while drawing (like `Image(contentScale = Crop)`, but a filter that
 * animates, the covers dimming behind a menu, redraws the cover without recomposing it).
 */
@Composable
fun CoverImage(image: ImageBitmap, contentDescription: String?, modifier: Modifier = Modifier, colorFilter: () -> ColorFilter?) {
    Canvas(modifier.semantics { this.contentDescription = contentDescription.orEmpty() }) {
        val scale = maxOf(size.width / image.width, size.height / image.height)
        val srcWidth = (size.width / scale).roundToInt().coerceIn(1, image.width)
        val srcHeight = (size.height / scale).roundToInt().coerceIn(1, image.height)
        drawImage(
            image,
            srcOffset = IntOffset((image.width - srcWidth) / 2, (image.height - srcHeight) / 2),
            srcSize = IntSize(srcWidth, srcHeight),
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            colorFilter = colorFilter(),
        )
    }
}

/**
 * Draws [drawable] over the whole [modifier] area, cropped to fill it or ([fit]) whole, fading in over the still image
 * underneath. The current frame is drawn whenever [ticker] has a new one, with no recomposition. [colorFilter] is the
 * one the still image underneath is drawn with (read while drawing), so both look alike; [alignX] (0 start, .5 center) where a fitted image
 * sits horizontally.
 */
@Composable
fun AnimatedDrawableView(
    drawable: AnimatedImage, ticker: AnimationTicker, modifier: Modifier = Modifier, fit: Boolean = false,
    colorFilter: (() -> ColorFilter?)? = null, alignX: Float = .5f,
) {
    val shown = remember(drawable) { Animatable(0f) }
    LaunchedEffect(shown) { shown.animateTo(1f, tween(Motion.FADE, easing = Motion.Ease)) }
    Canvas(modifier.graphicsLayer { alpha = shown.value }) {
        // Reading the frame is what redraws this view for the next image
        if (ticker.frame.intValue == Int.MIN_VALUE) return@Canvas
        val iw = drawable.intrinsicWidth.coerceAtLeast(1)
        val ih = drawable.intrinsicHeight.coerceAtLeast(1)
        val scale = if (fit) minOf(size.width / iw, size.height / ih) else maxOf(size.width / iw, size.height / ih)
        val w = iw * scale
        val h = ih * scale
        val left = ((size.width - w) * alignX).toInt()
        val top = ((size.height - h) / 2f).toInt()
        val wanted = colorFilter?.invoke()
        drawIntoCanvas { canvas ->
            canvas.save()
            canvas.clipRect(0f, 0f, size.width, size.height)
            drawable.draw(canvas, left, top, left + w.toInt(), top + h.toInt(), wanted)
            canvas.restore()
        }
    }
}

/**
 * The playing animation of a chosen artwork file over its still image (which the caller draws underneath): decoded for a view
 * of [width] × [height] pixels (cropped to fill it, or [fit] whole) only while [playing], released when it stops, drawn from
 * the screen's one [ticker]. Nothing is drawn until the first frame is decoded; then it fades in. [stamp] (the artwork store's
 * version) makes the file's date be read again, so a file replaced by another animation plays the new one.
 */
@Composable
fun AnimatedArtLayer(
    file: File?, playing: Boolean, ticker: AnimationTicker, width: Int, height: Int, modifier: Modifier = Modifier,
    fit: Boolean = false, colorFilter: (() -> ColorFilter?)? = null, alignX: Float = .5f, stamp: Int = 0,
) {
    val source = remember(file, stamp) { file?.let { AnimatedSource.OfFile(it) } }
    val drawable = rememberAnimatedDrawable(source, playing, width, ticker, height, fit)
    if (drawable != null) AnimatedDrawableView(drawable, ticker, modifier, fit, colorFilter, alignX)
}
