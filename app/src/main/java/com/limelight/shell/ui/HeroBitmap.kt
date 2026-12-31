package com.limelight.shell.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import com.limelight.shell.platform.LruCache
import kotlin.math.roundToInt

/**
 * A game's three main colors (main, secondary, accent): their hues and how saturated they are
 * (1 = as vivid as the palette colors, down to .28 for nearly grey ones, up to 1.18 = fully saturated).
 */
data class GameColors(val hues: List<Float>, val saturations: List<Float>)

/**
 * How bright a game background is where, as drawn (blurred and faded, before the theme color under it): a coarse grid of the
 * relative luminance times the coverage ([premultiplied]), of the coverage ([alpha]) and of the color ([rgb], premultiplied, 0 to 1), [columns] × [rows] cells over the hero area.
 * Text over the background reads it to stay legible ([Legibility]; owner, 2026-12-21).
 */
class HeroLuma(val columns: Int, val rows: Int, private val premultiplied: FloatArray, private val alpha: FloatArray, private val rgb: FloatArray) {
    /**
     * The luminance over the hero area's fractions [left]…[right] × [top]…[bottom] with [under] (the luminance of what lies under the
     * background, the theme color) where the background does not cover it, at [opacity].
     */
    fun over(left: Float, top: Float, right: Float, bottom: Float, under: Float, opacity: Float): Float {
        var p = 0f
        var a = 0f
        var n = 0
        cells(left, top, right, bottom) { i -> p += premultiplied[i]; a += alpha[i]; n++ }
        val covered = p / n + (1f - a / n) * under
        return opacity * covered + (1f - opacity) * under
    }

    /** The color that shows there: the background at [opacity] over [under], the theme color. */
    fun seen(left: Float, top: Float, right: Float, bottom: Float, under: Color, opacity: Float): Color {
        val sum = FloatArray(3)
        var a = 0f
        var n = 0
        cells(left, top, right, bottom) { i -> a += alpha[i]; n++; for (k in 0..2) sum[k] += rgb[3 * i + k] }
        val rest = 1f - opacity * a / n
        fun mix(k: Int, u: Float) = (opacity * sum[k] / n + rest * u).coerceIn(0f, 1f)
        return Color(mix(0, under.red), mix(1, under.green), mix(2, under.blue))
    }

    /** The background's own mean color there; null where it does not cover anything. */
    fun color(left: Float, top: Float, right: Float, bottom: Float): Color? {
        val sum = FloatArray(3)
        var a = 0f
        cells(left, top, right, bottom) { i -> a += alpha[i]; for (k in 0..2) sum[k] += rgb[3 * i + k] }
        return if (a <= 0f) null else Color((sum[0] / a).coerceIn(0f, 1f), (sum[1] / a).coerceIn(0f, 1f), (sum[2] / a).coerceIn(0f, 1f))
    }

    private inline fun cells(left: Float, top: Float, right: Float, bottom: Float, each: (Int) -> Unit) {
        val c0 = (left * columns).toInt().coerceIn(0, columns - 1)
        val c1 = (right * columns).toInt().coerceIn(c0 + 1, columns)
        val r0 = (top * rows).toInt().coerceIn(0, rows - 1)
        val r1 = (bottom * rows).toInt().coerceIn(r0 + 1, rows)
        for (r in r0 until r1) for (c in c0 until c1) each(r * columns + c)
    }

    companion object {
        /** One cell per this many pixels each way. */
        private const val CELL = 12

        /** The grid of ARGB [pixels], [width] × [height]. */
        fun of(pixels: IntArray, width: Int, height: Int): HeroLuma {
            val columns = (width + CELL - 1) / CELL
            val rows = (height + CELL - 1) / CELL
            val premultiplied = FloatArray(columns * rows)
            val alpha = FloatArray(columns * rows)
            val rgb = FloatArray(3 * columns * rows)
            val counts = IntArray(columns * rows)
            for (y in 0 until height step 2) for (x in 0 until width step 2) {
                val argb = pixels[y * width + x]
                val a = (argb ushr 24 and 0xFF) / 255f
                val cell = (y / CELL) * columns + x / CELL
                premultiplied[cell] += a * Legibility.luminance(argb ushr 16 and 0xFF, argb ushr 8 and 0xFF, argb and 0xFF)
                alpha[cell] += a
                for (k in 0..2) rgb[3 * cell + k] += a * (argb ushr (16 - 8 * k) and 0xFF) / 255f
                counts[cell]++
            }
            for (i in counts.indices) if (counts[i] > 0) {
                premultiplied[i] /= counts[i]
                alpha[i] /= counts[i]
                for (k in 0..2) rgb[3 * i + k] /= counts[i].toFloat()
            }
            return HeroLuma(columns, rows, premultiplied, alpha, rgb)
        }
    }
}

/** A color in Material's HCT space: its CAM16 [hue] (degrees) and [chroma], and its L* [tone] (0..100). */
internal class HctColor(val hue: Double, val chroma: Double, val tone: Double)

/**
 * Legacy Gaussian background snapshots for the launch scene and pre-Android 13 devices. The live
 * Android 13+ hero uses a separately cached GPU disk blur, so changing its optics does not change
 * [latest] or the launch handoff's visuals. Both paths draw the hero composition of [HeroGeometry] into the
 * overscanned [HeroArea] (2100 × 1260 at the 1920 × 1080 stage; a wide hero fitted to the width over its blurred extension,
 * any other image cropped), saturate by 1.15 and fade diagonally at a bounded resolution: 420 pixels wide, as high as the
 * area's aspect gives (252 at 5 : 3).
 */
object HeroBitmaps {
    const val WIDTH = 420

    /** The bitmap's height for [area]: 252 for the standard area. */
    fun height(area: HeroArea): Int = (WIDTH * area.height / area.width).roundToInt().coerceAtLeast(1)

    /** Scale from the hero area in stage pixels to the small bitmap. */
    private fun scale(area: HeroArea): Float = WIDTH / area.width

    private val cache = LruCache<String, ImageBitmap>(24)
    private val latest = LruCache<String, ImageBitmap>(24)

    /** Bumped when the composition changes, so bitmaps of an older one are never reused. */
    private const val COMPOSITION_VERSION = 2

    /** The blurred, darkened copy of each wide hero that fills the area under its band (a tenth of the area: it is blurred 40 px). */
    private val extensions = LruCache<String, ImageBitmap>(24)
    private const val EXTENSION_SCALE = .1f

    /**
     * The three main hues of each game's background, strongest first (null: grey), observed by the
     * animated background and the title's gradient.
     */
    private val hues = mutableStateMapOf<String, GameColors?>()

    /** The brightness of a picture ([source]: its identity) as it lies in a hero area of this [shape]. */
    private class Measured(val source: Int, val shape: Float, val luma: HeroLuma)

    /**
     * By game, one for every shape of area it was shown in: a preview's crop says nothing about the one on the screen, but the status bar's
     * stage ([ZoomedBar]) is the same crop in fewer stage pixels. Kept for longer than the renders, which are not measured again.
     */
    private val lumas = LruCache<String, List<Measured>>(64)

    /** The crops kept of one game: the screen's, the settings' preview's and one of a window that changed its shape. */
    private const val SHAPES = 3

    /** Areas whose shapes differ by less are one crop: the measurement's own rows are coarser than that. */
    private const val SAME_SHAPE = .002f

    private fun shape(area: HeroArea): Float = area.width / area.height
    private fun Measured.isOf(area: HeroArea): Boolean = kotlin.math.abs(shape - shape(area)) < SAME_SHAPE

    /** Counts the measurements, so that whoever asked for one hears of it. */
    private var measurements by mutableIntStateOf(0)

    private fun find(key: String, area: HeroArea): Measured? = lumas[key]?.firstOrNull { it.isOf(area) }

    private fun measured(key: String, source: ImageBitmap, area: HeroArea): Boolean = find(key, area)?.source == System.identityHashCode(source)

    /** How bright [key]'s game background is where in [area] (its [HeroLuma]), once it has been rendered or [measure]d; null before. */
    fun luma(key: String, area: HeroArea): HeroLuma? {
        measurements
        return find(key, area)?.luma
    }

    /** Measures a [source] that is drawn sharp, so never rendered here, once; call off the main thread. */
    fun measure(key: String, source: ImageBitmap, area: HeroArea) {
        if (!measured(key, source, area)) composed(key, source, area) { pixels -> fadeAndMeasure(key, source, area, pixels) }
    }

    /** Fades the composition's [pixels] as they are shown and takes their brightness. */
    private fun fadeAndMeasure(key: String, source: ImageBitmap, area: HeroArea, pixels: IntArray) {
        val height = height(area)
        fadeDiagonally(pixels, height)
        if (measured(key, source, area)) return
        val now = Measured(System.identityHashCode(source), shape(area), HeroLuma.of(pixels, WIDTH, height))
        com.limelight.shell.platform.Handler(com.limelight.shell.platform.Looper.getMainLooper()).post {
            lumas.put(key, (lumas[key].orEmpty().filterNot { it.isOf(area) } + now).takeLast(SHAPES))
            measurements++
        }
    }

    /** The image each game's hue was taken from: another one (SteamGridDB) takes it again. */
    private val hueSources = HashMap<String, Int>()

    /** Renders are kept per image too, so a game's new image (e.g. from SteamGridDB) is rendered again. */
    private fun cacheKey(key: String, source: ImageBitmap, blurPx: Int, area: HeroArea) =
        "v$COMPOSITION_VERSION/$key/${System.identityHashCode(source)}/$blurPx/${area.width}x${area.height}"

    private fun extensionKey(key: String, source: ImageBitmap, area: HeroArea) =
        "v$COMPOSITION_VERSION/$key/${System.identityHashCode(source)}/${area.width}x${area.height}"

    /** The extension of [source]'s hero when it has been built. */
    internal fun cachedExtension(key: String, source: ImageBitmap, area: HeroArea): ImageBitmap? = extensions.get(extensionKey(key, source, area))

    /**
     * The blurred, darkened copy of [source] stretched over the whole hero area ([area] at
     * [EXTENSION_SCALE]); only a wide hero shows it ([HeroGeometry.Layout.extended]). Call off the main thread.
     */
    internal fun extension(key: String, source: ImageBitmap, area: HeroArea): ImageBitmap {
        cachedExtension(key, source, area)?.let { return it }
        val w = (area.width * EXTENSION_SCALE).roundToInt()
        val h = (area.height * EXTENSION_SCALE).roundToInt()
        val cover = HeroGeometry.cover(area, source.width, source.height)
        return HeroDraw.stretched(
            source, w, h,
            cover.left * EXTENSION_SCALE, cover.top * EXTENSION_SCALE, cover.right * EXTENSION_SCALE, cover.bottom * EXTENSION_SCALE,
        ) { pixels -> extensionPixels(pixels, w, h) }.also { extensions.put(extensionKey(key, source, area), it) }
    }

    /** Blurs the extension's pixels and darkens them toward [HeroGeometry.EXTENSION_TINT_COLOR], opaque. */
    private fun extensionPixels(pixels: IntArray, w: Int, h: Int) {
        val radius = (HeroGeometry.EXTENSION_BLUR * EXTENSION_SCALE).roundToInt()
        repeat(3) {
            boxBlur(pixels, w, h, radius, horizontal = true)
            boxBlur(pixels, w, h, radius, horizontal = false)
        }
        val tint = HeroGeometry.EXTENSION_TINT_COLOR
        val keep = 1f - HeroGeometry.EXTENSION_TINT
        for (i in pixels.indices) {
            val c = pixels[i]
            fun mix(shift: Int) = ((((c shr shift) and 0xFF) * keep + ((tint shr shift) and 0xFF) * HeroGeometry.EXTENSION_TINT).roundToInt()) shl shift
            pixels[i] = (0xFF shl 24) or mix(16) or mix(8) or mix(0)
        }
    }

    fun cached(key: String, source: ImageBitmap, blurPx: Int, area: HeroArea = HeroArea.Standard): ImageBitmap? =
        cache.get(cacheKey(key, source, blurPx, area))

    /** The dominant hue of [key]'s background once it has been rendered; null while unknown or grey. */
    fun hue(key: String): Float? = hues[key]?.hues?.firstOrNull()

    /** The three main hues of [key]'s background (main, secondary, accent) once rendered; null while unknown or grey. */
    fun hues(key: String): GameColors? = hues[key]

    /** Whether [key]'s colors have been worked out yet (they may be null: a grey image). */
    fun huesKnown(key: String): Boolean = key in hues

    /** The three main hues of each game's cover (null: grey), from every cover the dashboard has decoded. */
    private val covers = CoverColorCache()

    /** The three main hues of [key]'s cover (main, secondary, accent); null while unknown or grey. */
    fun coverHues(key: String): GameColors? = covers.get(key)

    fun coverKnown(key: String): Boolean = covers.known(key)

    /** The colors the interface takes from [key]: its cover's, the game background's while those are unknown; null while unknown or grey. */
    fun gameColors(key: String): GameColors? = if (covers.known(key)) covers.get(key) else hues[key]

    /**
     * Works out the main hues of [key]'s [cover] (once per image); call off the main thread, as soon as the cover is decoded,
     * so the colors are there before anything asks for them.
     */
    fun analyzeCover(key: String, cover: ImageBitmap) {
        val sourceId = System.identityHashCode(cover)
        if (!covers.claim(key, sourceId)) return
        // A failure here only costs the game its colors (the palette's stay), never the app
        val result = runCatching {
            dominantHues(HeroDraw.scaledPixels(cover, 120, (120f * cover.height / cover.width.coerceAtLeast(1)).toInt().coerceIn(1, 360)))
        }.onFailure { com.limelight.LimeLog.warning("Cover colors $key: $it") }.getOrNull() // l10n-ignore
        com.limelight.shell.platform.Handler(com.limelight.shell.platform.Looper.getMainLooper()).post { covers.store(key, sourceId, result) }
    }

    /** The background rendered last for [key] (whatever the blur and the area), e.g. for the launch scene. */
    fun latest(key: String): ImageBitmap? = latest.get(key)

    /** Builds the background for [source]; call off the main thread. */
    fun render(key: String, source: ImageBitmap, blurPx: Int, area: HeroArea = HeroArea.Standard): ImageBitmap {
        cache.get(cacheKey(key, source, blurPx, area))?.let { return it }
        return composed(key, source, area) { pixels -> renderSnapshot(key, source, blurPx, area, pixels) }.also {
            cache.put(cacheKey(key, source, blurPx, area), it)
            latest.put(key, it)
        }
    }

    /** Takes the game's colors from the composition's [pixels] (once per image), then blurs and fades them in place. */
    private fun renderSnapshot(key: String, source: ImageBitmap, blurPx: Int, area: HeroArea, pixels: IntArray) {
        val height = height(area)
        val sourceId = System.identityHashCode(source)
        if (synchronized(hueSources) { hueSources.put(key, sourceId) != sourceId }) {
            val hue = runCatching { dominantHues(huePixels(source, pixels, area)) }.getOrNull()
            com.limelight.shell.platform.Handler(com.limelight.shell.platform.Looper.getMainLooper()).post { hues[key] = hue }
        }
        // CSS blur(σ) in stage pixels → σ at this scale; three box blurs approximate a Gaussian
        val radius = (blurPx * scale(area)).roundToInt()
        if (radius > 0) repeat(3) {
            boxBlur(pixels, WIDTH, height, radius, horizontal = true)
            boxBlur(pixels, WIDTH, height, radius, horizontal = false)
        }
        fadeAndMeasure(key, source, area, pixels)
    }

    /**
     * The hero composition at the bitmap's size, with saturate(1.15), shared by both blur paths: a wide hero is a band
     * fitted to the width and aligned to the top, its bottom edge fading into [extension]; any other image is cropped to
     * fill ([coverCrop]). The geometry is [HeroGeometry.layout] of [area].
     */
    private fun composed(key: String, source: ImageBitmap, area: HeroArea, process: (IntArray) -> Unit): ImageBitmap {
        val layout = HeroGeometry.layout(area, source.width, source.height)
        val height = height(area)
        val scale = scale(area)
        if (!layout.extended) return HeroDraw.coverCrop(source, WIDTH, height, process)
        return HeroDraw.band(
            source, extension(key, source, area), WIDTH, height,
            layout.left * scale, layout.top * scale, layout.right * scale, layout.bottom * scale, layout.fade * scale, process,
        )
    }

    /** The pixels the game's colors are taken from: the composition's, or (a wide hero) the plain crop's, whose colors the extension's tint would mute. */
    private fun huePixels(source: ImageBitmap, composition: IntArray, area: HeroArea): IntArray {
        if (!HeroGeometry.layout(area, source.width, source.height).extended) return composition
        return HeroDraw.coverCropPixels(source, WIDTH, height(area))
    }

    /**
     * The image's main color as a hue: every pixel votes with its hue, weighted by how colorful and
     * bright it is, so grey and dark areas hardly count. Null when the image is (nearly) grey.
     */
    /**
     * The three main colors of the image. The pixels are grouped into color buckets, judged in Material
     * You's perceptual CAM16 space (chroma, tone, hue); only colorful ones count, not near-black or near-white tones (a dark background with a hint of red
     * would otherwise win). Their weight (share of the image × chroma², so a small vivid logo still counts) is summed per 15° of hue, so a color
     * split into many small clusters still counts as one big color; the three strongest hue groups at
     * least 30° apart win, each represented by its strongest cluster. Their hues are returned, strongest
     * first (as HSV hues, which the backgrounds' hsl() takes), with how saturated each one really is, so a
     * greyish blue stays muted. An image with one or two colors gets close shades of them (±14°); a grey
     * image null.
     */
    internal fun dominantHues(pixels: IntArray): GameColors? {
        val opaque = pixels.filter { (it ushr 24) >= 200 }.toIntArray()
        if (opaque.isEmpty()) return null
        // Buckets of 16 levels per channel, each one's average color: flat colors stay exactly themselves (the
        // Wu quantizer merges an image of a few flat colors into one average), photos split finely enough
        val sums = HashMap<Int, IntArray>()
        for (c in opaque) {
            val r = (c shr 16) and 255
            val g = (c shr 8) and 255
            val bl = c and 255
            val sum = sums.getOrPut(((r shr 4) shl 8) or ((g shr 4) shl 4) or (bl shr 4)) { IntArray(4) }
            sum[0] += r; sum[1] += g; sum[2] += bl; sum[3]++
        }
        val quantized = sums.values.associate { (0xFF shl 24) or ((it[0] / it[3]) shl 16) or ((it[1] / it[3]) shl 8) or (it[2] / it[3]) to it[3] }
        class Cluster(val argb: Int, val weight: Double, val bin: Int)
        val clusters = quantized.mapNotNull { (argb, count) ->
            val hct = HeroDraw.hct(argb)
            if (hct.chroma < MIN_CHROMA || hct.tone < 18.0 || hct.tone > 94.0) null
            // Chroma squared: a small but vivid color (a logo, an accent) counts the way the eye sees it
            else Cluster(argb, count * hct.chroma * hct.chroma, (hct.hue / 15.0).toInt().coerceIn(0, 23))
        }
        if (clusters.isEmpty()) return null
        fun binDistance(a: Int, b: Int): Int {
            val d = ((a - b) % 24 + 24) % 24
            return minOf(d, 24 - d)
        }
        val bins = DoubleArray(24)
        clusters.forEach { bins[it.bin] += it.weight }
        val groups = DoubleArray(24) { b -> bins[(b + 23) % 24] * .5 + bins[b] + bins[(b + 1) % 24] * .5 }
        val top = groups.max()
        val chosen = ArrayList<Cluster>(3)
        val usedBins = ArrayList<Int>(3)
        for (b in (0 until 24).sortedByDescending { groups[it] }) {
            if (chosen.size == 3 || groups[b] < top * .08) break
            if (usedBins.any { binDistance(it, b) < 2 }) continue
            val representative = clusters.filter { binDistance(it.bin, b) <= 1 && it !in chosen }.maxByOrNull { it.weight } ?: continue
            chosen += representative
            usedBins += b
        }
        if (chosen.isEmpty()) return null
        val hsl = FloatArray(3)
        val hues = ArrayList<Float>(3)
        val saturations = ArrayList<Float>(3)
        chosen.forEach { cluster ->
            HeroDraw.colorToHsl(cluster.argb, hsl)
            hues += hsl[0]
            // The backgrounds draw at about 85 % saturation: scale them to the color's own, never to grey, and
            // up to full saturation for really vivid colors (a deep red stays red instead of turning coral)
            saturations += (hsl[1] / .85f).coerceIn(.28f, 1.18f)
        }
        while (hues.size < 3) {
            hues += (hues[0] + if (hues.size == 1) 14f else 346f) % 360f
            saturations += saturations[0]
        }
        return GameColors(hues, saturations)
    }

    /** The least chroma (CAM16) a color needs to count: below it, it reads as white, black or grey. */
    private const val MIN_CHROMA = 16.0

    /** Opaque in the top-right corner, gone in the bottom-left one (gradient stops .3 → .95). */
    private fun fadeDiagonally(pixels: IntArray, height: Int) {
        val dx = -WIDTH.toFloat()
        val dy = height.toFloat()
        val len2 = dx * dx + dy * dy
        for (y in 0 until height) for (x in 0 until WIDTH) {
            val t = ((x - WIDTH) * dx + y * dy) / len2
            val a = ((.95f - t) / .65f).coerceIn(0f, 1f)
            if (a < 1f) {
                val i = y * WIDTH + x
                val c = pixels[i]
                pixels[i] = (((c ushr 24) * a).toInt() shl 24) or (c and 0xFFFFFF)
            }
        }
    }

    /** One box blur pass along a row or a column, edges clamped. */
    private fun boxBlur(px: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val length = if (horizontal) w else h
        val buf = IntArray(length)
        val div = 2 * r + 1
        for (line in 0 until lines) {
            fun at(i: Int): Int {
                val k = i.coerceIn(0, length - 1)
                return if (horizontal) px[line * w + k] else px[k * w + line]
            }
            var a = 0; var red = 0; var g = 0; var b = 0
            for (i in -r..r) {
                val c = at(i)
                a += c ushr 24; red += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF
            }
            for (i in 0 until length) {
                buf[i] = ((a / div) shl 24) or ((red / div) shl 16) or ((g / div) shl 8) or (b / div)
                val out = at(i - r)
                val inn = at(i + r + 1)
                a += (inn ushr 24) - (out ushr 24)
                red += ((inn shr 16) and 0xFF) - ((out shr 16) and 0xFF)
                g += ((inn shr 8) and 0xFF) - ((out shr 8) and 0xFF)
                b += (inn and 0xFF) - (out and 0xFF)
            }
            for (i in 0 until length) if (horizontal) px[line * w + i] = buf[i] else px[i * w + line] = buf[i]
        }
    }
}
