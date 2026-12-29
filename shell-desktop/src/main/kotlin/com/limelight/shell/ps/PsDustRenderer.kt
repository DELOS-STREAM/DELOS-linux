package com.limelight.shell.ps

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.nativeCanvas
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.VertexMode
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** A sprite's bitmap as a texture of premultiplied white (its value in every channel) and the frame's quads that use it. */
internal class PsDustSprite(size: Int, coverage: ByteArray) {
    val quads = Quads(texture(size, size, coverage), size.toFloat(), size.toFloat())
}

internal fun psDustSprite(size: Int, bytes: ByteArray): PsDustSprite = PsDustSprite(size, bytes)

/**
 * The dust's drawing on the desktop. Skia on the GPU turns each round point into its own circle draw and each glint stroke into
 * its own stroked path: about 6 500 draws a frame took 7.5 ms of a Steam Deck's frame, and the shell repaints the recorded dust
 * at every frame. Here every point, stroke and sprite is a textured quad, collected over the frame and drawn by [finish] in one
 * vertex draw per texture. In the dark theme everything adds up, so the order does not matter and the picture stays the same:
 * - a point is a texture of its disc as Skia anti-aliases it, a stroke one of its round-capped bar, made once per size at the
 *   canvas's scale, one texel to a device px; filtered, it moves smoothly between pixels as the anti-aliased shape does;
 * - a sprite is its bitmap with the sampling drawImageRect used.
 */
internal class PsDustRenderer(private val glintWidth: Float, @Suppress("UNUSED_PARAMETER") pxPerPicture: Float) {
    /** The point discs by diameter, the glint bars by length (both in 1/16 device px), for [scale]. */
    private val discs = HashMap<Int, Quads>()
    private val bars = HashMap<Int, Quads>()
    /** Device px per canvas unit, read at a frame's first call. */
    private var scale = 0f
    private var framed = false
    private val used = ArrayList<Quads>()
    private val paint = Paint()

    /** The disc of a point [width] across, to draw with [point] in this frame. */
    fun disc(canvas: Canvas, width: Float): Quads {
        frame(canvas)
        return disc(width)
    }

    fun point(disc: Quads, x: Float, y: Float, color: Int) {
        use(disc)
        val h = disc.half
        disc.add(x - h, y - h, x + h, y - h, x + h, y + h, x - h, y + h, color)
    }

    fun lines(canvas: Canvas, data: FloatArray, offset: Int, count: Int, color: Int) {
        frame(canvas)
        var quads: Quads? = null
        var key = -1
        for (i in offset until offset + count step 4) {
            val x0 = data[i]
            val y0 = data[i + 1]
            val dx = data[i + 2] - x0
            val dy = data[i + 3] - y0
            val length = sqrt(dx * dx + dy * dy)
            val lengthKey = (length * scale * 16f).roundToInt()
            if (quads == null || lengthKey != key) {
                key = lengthKey
                quads = bars.getOrPut(lengthKey) { bar(length) }
                use(quads)
            }
            // Along the stroke and across it, half the bar's texture each way; a zero-length stroke is a round dot
            val ux = if (length > 0f) dx / length else 1f
            val uy = if (length > 0f) dy / length else 0f
            val ax = ux * quads.half
            val ay = uy * quads.half
            val nx = -uy * quads.halfAcross
            val ny = ux * quads.halfAcross
            val cx = x0 + dx / 2f
            val cy = y0 + dy / 2f
            quads.add(cx - ax - nx, cy - ay - ny, cx + ax - nx, cy + ay - ny, cx + ax + nx, cy + ay + ny, cx - ax + nx, cy - ay + ny, color)
        }
    }

    fun sprite(canvas: Canvas, bitmap: PsDustSprite, x: Float, y: Float, half: Float, color: Int) {
        val quads = bitmap.quads
        use(quads)
        quads.add(x - half, y - half, x + half, y - half, x + half, y + half, x - half, y + half, color)
    }

    /** A piece of a band: [bitmap] between [x0] and [x1], [up] over and [down] under the line from [y0] to [y1], in one colour. */
    fun band(bitmap: PsDustSprite, x0: Float, y0: Float, x1: Float, y1: Float, up: Float, down: Float, color: Int) {
        val quads = bitmap.quads
        use(quads)
        quads.add(x0, y0 - up, x1, y1 - up, x1, y1 + down, x0, y0 + down, color)
    }

    /** Draws the frame's quads: [add]ed to what is there, or laid over it (the light theme). */
    fun finish(canvas: Canvas, add: Boolean) {
        val native = canvas.nativeCanvas
        paint.blendMode = if (add) BlendMode.PLUS else BlendMode.SRC_OVER
        for (quads in used) quads.draw(native, paint)
        used.clear()
        framed = false
    }

    private fun frame(canvas: Canvas) {
        if (framed) return
        framed = true
        val matrix = canvas.nativeCanvas.localToDeviceAsMatrix33.mat
        val now = hypot(matrix[0], matrix[3])
        if (now == scale) return
        scale = now
        discs.clear()
        bars.clear()
    }

    private fun use(quads: Quads) {
        if (quads.count == 0) used += quads
    }

    private fun disc(width: Float): Quads = discs.getOrPut((width * scale * 16f).roundToInt()) { capsule(0f, width * scale / 2f) }

    private fun bar(length: Float): Quads = capsule(length * scale, glintWidth * scale / 2f)

    /**
     * A round-capped bar [length] device px long (0: a disc) and [r] px in radius as a texture of its coverage, one texel to a
     * device px, as quads of that size in canvas units. The coverage is Skia's anti-aliasing of a circle on the GPU (the
     * distance to the edge plus half a pixel, at the texel's centre), so a small point is as bright as Skia drew it; the
     * texture's centre is a texel's, and its outer texels are empty so the filtering fades it out.
     */
    private fun capsule(length: Float, r: Float): Quads {
        val reach = r + .5f
        val halfWidth = ceil(length / 2f + reach).toInt()
        val halfHeight = ceil(reach).toInt()
        val width = halfWidth * 2 + 1
        val height = halfHeight * 2 + 1
        val bytes = ByteArray(width * height)
        for (ty in 0 until height) for (tx in 0 until width) {
            val dx = max(abs(tx - halfWidth.toFloat()) - length / 2f, 0f)
            val dy = ty - halfHeight.toFloat()
            bytes[ty * width + tx] = ((reach - sqrt(dx * dx + dy * dy)).coerceIn(0f, 1f) * 255f).roundToInt().toByte()
        }
        return Quads(texture(width, height, bytes), width.toFloat(), height.toFloat(), width / 2f / scale, height / 2f / scale)
    }
}

/** One coverage channel as premultiplied white: tinted by the vertex colours, it adds that colour at that coverage. */
private fun texture(width: Int, height: Int, coverage: ByteArray): Image {
    val pixels = ByteArray(width * height * 4)
    for (i in coverage.indices) {
        val value = coverage[i]
        pixels[i * 4] = value; pixels[i * 4 + 1] = value; pixels[i * 4 + 2] = value; pixels[i * 4 + 3] = value
    }
    return Image.makeRaster(ImageInfo.makeN32Premul(width, height), pixels, width * 4)
}

/**
 * A frame's quads over one [u] × [v] texel texture (sampled as drawImageRect did: linear, no mipmaps), drawn as indexed
 * triangles in chunks of up to [CHUNK] quads. A chunk only grows; its quads beyond this frame's are made empty (all corners at
 * one place), so a frame hands over the same arrays and allocates nothing. Skia's vertex draw costs by the vertex (about 20 ns
 * each on a Steam Deck), so four per quad and little spare room. A shape's quads are [half] along and [halfAcross] across
 * (canvas units).
 */
internal class Quads(image: Image, private val u: Float, private val v: Float, val half: Float = 0f, val halfAcross: Float = 0f) {
    private val shader = image.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE), null)
    private val chunks = ArrayList<Chunk>()
    /** This frame's quads. */
    var count = 0
        private set

    /** A quad with corners 0 … 3 (clockwise from the texture's top left) in colour [color]. */
    fun add(x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float, color: Int) {
        val index = count / CHUNK
        val at = count - index * CHUNK
        if (index == chunks.size) chunks += Chunk(FIRST)
        var chunk = chunks[index]
        if (at == chunk.capacity) { chunk = chunk.grown(); chunks[index] = chunk }
        val p = at * 8
        val positions = chunk.positions
        positions[p] = x0; positions[p + 1] = y0; positions[p + 2] = x1; positions[p + 3] = y1
        positions[p + 4] = x2; positions[p + 5] = y2; positions[p + 6] = x3; positions[p + 7] = y3
        chunk.colours.fill(color, at * 4, at * 4 + 4)
        count++
    }

    fun draw(canvas: org.jetbrains.skia.Canvas, paint: Paint) {
        paint.shader = shader
        for (index in chunks.indices) {
            val chunk = chunks[index]
            val used = (count - index * CHUNK).coerceIn(0, chunk.capacity)
            if (used == 0) break
            if (chunk.filled > used) chunk.positions.fill(0f, used * 8, chunk.filled * 8)
            chunk.filled = used
            canvas.drawVertices(VertexMode.TRIANGLES, chunk.positions, chunk.colours, chunk.texCoords, indices(chunk.capacity), BlendMode.MODULATE, paint)
        }
        count = 0
    }

    private inner class Chunk(val capacity: Int) {
        val positions = FloatArray(capacity * 8)
        val colours = IntArray(capacity * 4)
        val texCoords = FloatArray(capacity * 8).also {
            for (p in it.indices step 8) { it[p + 2] = u; it[p + 4] = u; it[p + 5] = v; it[p + 7] = v }
        }
        /** The quads that may still hold an earlier frame's corners. */
        var filled = 0

        fun grown() = Chunk(capacity * 2).also {
            positions.copyInto(it.positions)
            colours.copyInto(it.colours)
            it.filled = filled
        }
    }

    private companion object {
        /** A chunk's first and largest size (quads); powers of two. */
        const val FIRST = 4
        const val CHUNK = 1024
        private val INDICES = arrayOfNulls<ShortArray>(Integer.numberOfTrailingZeros(CHUNK) + 1)

        /** Two triangles per quad, for a chunk of [capacity] quads. */
        fun indices(capacity: Int): ShortArray {
            val level = Integer.numberOfTrailingZeros(capacity)
            return INDICES[level] ?: ShortArray(capacity * 6) { (it / 6 * 4 + CORNERS[it % 6]).toShort() }.also { INDICES[level] = it }
        }

        private val CORNERS = intArrayOf(0, 1, 2, 0, 2, 3)
    }
}
