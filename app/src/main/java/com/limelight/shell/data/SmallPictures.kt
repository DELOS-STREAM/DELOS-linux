package com.limelight.shell.data

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.WeakHashMap

/**
 * A picture drawn at less than half its size (docs/DESIGN_SYSTEM.md, "Small picture"). Drawing reads the four pixels nearest to each
 * point, so a picture made much smaller skips the rest and looks jagged; Android has no mipmaps for it (`FilterQuality.Medium` draws like
 * `Low` there). Such a picture is halved first, off the main thread, as often as it stays as large as it is drawn; drawing the last half
 * takes the rest of the way in one step that reads every pixel, also while a focused tile grows.
 *
 * Where the picture comes from a file, its cache makes both in one decode ([rememberArtworkResult], [rememberBoxArtResult]); a picture that
 * is already in memory goes through [rememberSmallPicture].
 */
internal object SmallPictures {
    /**
     * The half, quarter, … of [width] x [height] pixels to draw them from in [box], cropped to fill it or ([fit]) whole: the smallest that
     * is still larger than it is drawn there. Null when that is the picture itself, at half its size or more, where drawing reads every pixel.
     */
    fun target(width: Int, height: Int, box: IntSize, fit: Boolean = false): IntSize? {
        if (width <= 0 || height <= 0 || box.width <= 0 || box.height <= 0) return null
        val x = box.width.toFloat() / width
        val y = box.height.toFloat() / height
        val scale = if (fit) minOf(x, y) else maxOf(x, y)
        var w = width
        var h = height
        while (w / 2 > maxOf(width * scale, 1f) && h / 2 > maxOf(height * scale, 1f)) {
            w /= 2
            h /= 2
        }
        return if (w == width) null else IntSize(w, h)
    }

    /** [image] scaled to [target] through halves ([halvings]), so every pixel counts. Without [keep] its own pixels are freed. */
    fun halved(image: ImageBitmap, target: IntSize, keep: Boolean = false): ImageBitmap {
        var out = image
        for ((w, h) in halvings(image.width, image.height, target.width, target.height)) out = scaledImage(out, w, h, keep = keep && out === image)
        return out
    }

    /** What one decode gives: the picture as it is, when asked for, and the one to draw, where it is drawn small. */
    class Made(val whole: ImageBitmap?, val drawn: ImageBitmap?)

    /** [image] (readable pixels, not used afterwards) for a [box] it is cropped to, both ready for drawing; the large one only when [whole]. */
    fun split(image: ImageBitmap, box: IntSize, whole: Boolean): Made {
        val target = target(image.width, image.height, box) ?: return Made(forDrawing(image), null)
        val drawn = forDrawing(halved(image, target, keep = whole))
        return Made(if (whole) forDrawing(image) else null, drawn)
    }

    /** The sizes made of a picture in memory: they live as long as it does, at most [SIZES] of each. */
    private val made = WeakHashMap<ImageBitmap, LinkedHashMap<IntSize, ImageBitmap>>()
    private const val SIZES = 3
    private val one = Mutex()

    fun cached(image: ImageBitmap, target: IntSize): ImageBitmap? = synchronized(made) { made[image]?.get(target) }

    /** [image], which stays as it is, at [target]. One at a time: a picture in graphics memory is copied back whole for it, then freed. */
    suspend fun of(image: ImageBitmap, target: IntSize): ImageBitmap? = withContext(ArtDecode.dispatcher) {
        one.withLock {
            // A cache may have freed the picture meanwhile
            cached(image, target) ?: runCatching { forDrawing(halved(image, target, keep = true)) }.getOrNull()?.also { small ->
                synchronized(made) {
                    val sizes = made.getOrPut(image) { LinkedHashMap() }
                    sizes[target] = small
                    if (sizes.size > SIZES) sizes.remove(sizes.keys.first())
                }
            }
        }
    }
}

/**
 * The picture to draw for [image] in [box] (pixels; cropped to fill it, or [fit] whole): itself from half its size on and until the
 * filtered one is there. [box] is where it comes to rest, never a size that animates.
 */
@Composable
internal fun rememberSmallPicture(image: ImageBitmap?, box: IntSize, fit: Boolean = false): ImageBitmap? {
    val target = image?.let { SmallPictures.target(it.width, it.height, box, fit) }
    var small by remember(image, target) { mutableStateOf(if (image != null && target != null) SmallPictures.cached(image, target) else null) }
    LaunchedEffect(image, target) { if (image != null && target != null && small == null) small = SmallPictures.of(image, target) }
    return small ?: image
}
