package com.limelight.shell.ui

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/** Coloured triangles a [MeshPainter] draws: x, y of each vertex, its colour (ARGB), three of [indices] to a triangle. */
internal interface Mesh {
    val vertices: FloatArray
    val colors: IntArray
    val indices: ShortArray
    val vertexCount: Int
    val indexCount: Int
}

/**
 * The focus border as liquid metal, "mercury" (owner, 2026-12-30; prototype `build/focus-wave-proto`, 2; then a little larger, glossier, and with a rush): a thin
 * film with heavy drops that run round it, stretch and flow into each other. The light comes from the upper left: a drop lights up softly
 * from within where it faces it, deepens towards the element and gives off a little of its glow. No line, no edge.
 *
 * Pure numbers in stage pixels, all of them in [Mercury]: [MercuryMotion] is where the drops of one border are, [MercuryShape] what that looks
 * like as one mesh of coloured triangles. Nothing here allocates while a border runs.
 */
internal object Mercury {
    /** How far a drop rises over the film at most, and how high an ordinary one is before it nears that. */
    const val DROP = 14.3f
    const val HEIGHT = 11.85f
    const val HEIGHTS_APART = 3.1f
    const val SWELLING = 1.05f

    /** The film's outer edge over the centre line, in band widths; its inner one is today's border's, half a band. */
    const val FILM = .18f

    /** The tempo of everything below, and the shine's and the glow's strength. */
    const val TEMPO = 1.7f
    const val SHINE = 2f
    const val GLOW = 1.7f

    /** The drops run one way only, px a second: [SPEED], each up to [SPEED_APART] slower or faster in turn; they wander up to twice [WANDER] px. */
    const val SPEED = 92f
    const val SPEED_APART = 44f
    const val WANDER = 88f

    /** A drop's length behind and ahead of its top, px, and what its speed adds. */
    const val BEHIND = 33f
    const val BEHIND_SPEED = .4f
    const val AHEAD = 23f
    const val AHEAD_SPEED = .055f

    /**
     * The rush (owner, 2026-12-30): with every change of the focus the drops run fast for a moment and ease back to their speed, always the same
     * way round, like a flywheel that gets a push: they gather speed softly ([RISE]), are fastest about .15 s later, as the border lands, and
     * coast down for long ([PART]). Both are time constants in seconds of the tempo. All drops run [RUSH] rounds ahead; where a border
     * appears, they part from the place the focus arrived at, which is [PARTING] of that way on average.
     *
     * A round is the outline, but never more than [ROUND], the one of a Home circle, px: round a wide row or a cover the drops run as far and
     * as fast as round the circle, not once round all of it (owner, 2026-12-30).
     */
    const val ROUND = 830f
    const val RISE = .1f
    const val PART = 1f
    const val RUSH = 1.15f
    const val PARTING = .45f

    /** Seconds (of the tempo) in which a drop comes or goes. */
    const val FADE = .5f

    /** One drop for so much outline, at least [LEAST_DROPS]. */
    const val SPACING = 340f
    const val LEAST_DROPS = 3
    const val MOST_DROPS = 32

    /** An outline shorter than this has smaller, shorter and slower drops, in proportion: a key is no cover. */
    const val WHOLE = 480f

    /** The drops of a list's row. */
    const val ROW = .62f

    /** What stays between a drop and whatever is next to the focused element: a neighbour, its own label, a clip (L11). */
    const val AIR = 12f

    /** How far beyond the outer edge of a [band] wide border the drops reach that are [drops] of their size. */
    fun past(band: Float, drops: Float): Float = max(0f, DROP * drops - (.5f - FILM) * band)

    /** The largest drops of a [band] wide border that leave [AIR] of the focus air. */
    fun fitting(band: Float): Float = min(1f, (FocusSpacing.AIR - AIR + (.5f - FILM) * band) / DROP)
}

/**
 * Where the drops of one border are. They keep to shares of the outline, so they run on while it moves and changes its size, and nothing ever
 * takes one back: whatever changes, a drop's share only grows.
 */
internal class MercuryMotion {
    private var time = 0.0

    /** How far the drops have run, in outlines. */
    private var turn = 0.0
    private var age = 0f
    private var count = 0
    private val apart = FloatArray(Mercury.MOST_DROPS)
    private val goal = FloatArray(Mercury.MOST_DROPS)
    private val stays = BooleanArray(Mercury.MOST_DROPS)
    private val taken = BooleanArray(Mercury.MOST_DROPS)
    private val weight = FloatArray(Mercury.MOST_DROPS)

    /** The last move's rush, in outlines: the push still to come, and the swing it became, whose speed goes with what is left of it. */
    private var push = 0f
    private var swing = 0f

    /** The drops as [place] leaves them: where, how long ahead and behind, how high. */
    val at = FloatArray(Mercury.MOST_DROPS)
    val ahead = FloatArray(Mercury.MOST_DROPS)
    val behind = FloatArray(Mercury.MOST_DROPS)
    val height = FloatArray(Mercury.MOST_DROPS)
    var drops = 0
        private set

    /** The focus arrives at the share [hit] of the outline: all drops start there and part. */
    fun arrive(hit: Float) {
        turn = hit.toDouble()
        age = 0f
        count = 0
        apart.fill(0f)
        goal.fill(0f)
        stays.fill(false)
        weight.fill(0f)
        push = Mercury.RUSH - Mercury.PARTING
        swing = 0f
    }

    /** The focus moved on: the drops rush ahead. A next move while they do keeps their speed and fills the way up again; nothing adds up. */
    fun rush() { push = Mercury.RUSH - swing }

    /** Goes on exactly where [other] is: one border takes over from another. */
    fun takeOver(other: MercuryMotion) {
        time = other.time
        turn = other.turn
        age = other.age
        count = other.count
        push = other.push
        swing = other.swing
        other.apart.copyInto(apart)
        other.goal.copyInto(goal)
        other.stays.copyInto(stays)
        other.weight.copyInto(weight)
    }

    /** [seconds] later, on an outline [length] long now. */
    fun advance(seconds: Float, length: Float) {
        val dt = seconds * Mercury.TEMPO
        time += dt
        age += dt
        val pushed = push * (1f - exp(-dt / Mercury.RISE))
        push -= pushed
        swing += pushed
        // The way is summed up, never set: the drops' places have no jump, and through the swing their speed has none either
        val ahead = swing * (1f - exp(-dt / Mercury.PART))
        swing -= ahead
        // Parting gathers speed the same way
        val part = 1f - exp(-dt / Mercury.PART * (1f - exp(-age / Mercury.RISE)))
        val round = min(1f, Mercury.ROUND / length)
        turn += Mercury.SPEED * scale(length) * dt / length + ahead * round
        val wanted = (length / Mercury.SPACING + .5f).toInt().coerceIn(Mercury.LEAST_DROPS, Mercury.MOST_DROPS / 2)
        if (count == 0) for (i in 0 until wanted) {
            weight[i] = 1f
            stays[i] = true
            goal[i] = i / wanted.toFloat()
            // None parts farther than the last one of a circle does
            apart[i] = max(0f, goal[i] - (1f - 1f / Mercury.LEAST_DROPS) * round)
        } else if (wanted != count) settle(wanted)
        count = wanted
        val fade = dt / Mercury.FADE
        for (i in 0 until Mercury.MOST_DROPS) {
            weight[i] = (weight[i] + if (stays[i]) fade else -fade).coerceIn(0f, 1f)
            apart[i] += (goal[i] - apart[i]) * part
        }
    }

    /** Another number of drops: each of the [wanted] places takes the nearest drop behind it, a free place grows a new one, the rest go. */
    private fun settle(wanted: Int) {
        for (i in taken.indices) { taken[i] = stays[i]; stays[i] = false }
        for (place in 0 until wanted) {
            val to = place / wanted.toFloat()
            var nearest = -1
            var least = 1f / wanted
            for (i in taken.indices) if (taken[i] && !stays[i]) {
                val way = (to - apart[i]).mod(1f)
                if (way < least) { least = way; nearest = i }
            }
            if (nearest >= 0) goal[nearest] = apart[nearest] + least
            else {
                nearest = weight.indices.firstOrNull { !taken[it] && !stays[it] && weight[it] == 0f } ?: continue
                apart[nearest] = to
                goal[nearest] = to
            }
            stays[nearest] = true
        }
        for (i in taken.indices) if (!stays[i]) goal[i] = apart[i]
    }

    /** Puts the drops on an outline [length] long. */
    fun place(length: Float) {
        val q = scale(length)
        val spread = 1f - exp(-age / Mercury.PART)
        var n = 0
        for (i in 0 until Mercury.MOST_DROPS) {
            val w = weight[i]
            if (w <= 0f) continue
            val phase = i * 2.4 + time * .5
            val speed = Mercury.SPEED + Mercury.SPEED_APART * cos(phase).toFloat()
            // From 0 up, so that not even parting takes a drop back
            at[n] = (((turn + apart[i]) * length + Mercury.WANDER * q * spread * (1.0 + sin(phase))).mod(length.toDouble())).toFloat()
            behind[n] = (Mercury.BEHIND + speed * Mercury.BEHIND_SPEED) * q
            ahead[n] = (Mercury.AHEAD + speed * Mercury.AHEAD_SPEED) * q
            height[n] = w * (Mercury.HEIGHT + Mercury.HEIGHTS_APART * sin(i * 1.7f + 1f) + Mercury.SWELLING * sin(time * 2.3 + i * 1.9).toFloat())
            n++
        }
        drops = n
    }

    companion object {
        fun scale(length: Float): Float = min(1f, length / Mercury.WHOLE)
    }
}

/**
 * One border as a mesh: along the outline a point every [STEP], across it [ACROSS] of them, from the glow inside over the metal to the glow
 * outside, each with the colour the prototype's stacked shapes add up to there. One draw, no blur, no layer, nothing painted twice. The
 * buffers are shared by every border, as only one is drawn at a time, and grow to the largest.
 */
internal class MercuryShape : Mesh {
    private var x = FloatArray(0)
    private var y = FloatArray(0)
    private var nx = FloatArray(0)
    private var ny = FloatArray(0)
    private var s = FloatArray(0)
    private var swell = FloatArray(0)
    private var glow = FloatArray(0)
    private var shine = FloatArray(0)
    private var deep = FloatArray(0)
    var points = 0
        private set
    var length = 0f
        private set
    private var w = Float.NaN
    private var h = Float.NaN
    private var r = Float.NaN

    /** x, y of each vertex, pixels; its colour; three of them to a triangle. */
    override var vertices = FloatArray(0)
        private set
    override var colors = IntArray(0)
        private set
    override var indices = ShortArray(0)
        private set
    override val vertexCount get() = (points + 1) * ACROSS
    override val indexCount get() = points * (ACROSS - 1) * 6

    /** The centre line of a border [width] × [height] with [corner], clockwise from the end of the corner at the top left. */
    fun outline(width: Float, height: Float, corner: Float) {
        if (width == w && height == h && corner == r) return
        w = width
        h = height
        r = corner
        val c = corner.coerceIn(1f, max(1f, min(width, height) / 2f))
        val arc = c * HALF_PI
        val top = max(0f, width - 2f * c)
        val side = max(0f, height - 2f * c)
        length = 2f * (top + side) + 4f * arc
        // In steps, so that a border that changes its size keeps its buffers
        val n = (ceil(length / STEP / 16f).toInt() * 16).coerceIn(48, MOST_POINTS)
        if (n > x.size) {
            x = FloatArray(n); y = FloatArray(n); nx = FloatArray(n); ny = FloatArray(n); s = FloatArray(n)
            swell = FloatArray(n); glow = FloatArray(n); shine = FloatArray(n); deep = FloatArray(n)
            vertices = FloatArray((n + 1) * ACROSS * 2)
            // Android before 12 wants as many colours as there are coordinates
            colors = IntArray((n + 1) * ACROSS * 2)
            indices = ShortArray(n * (ACROSS - 1) * 6)
            var i = 0
            for (p in 0 until n) for (a in 0 until ACROSS - 1) {
                val v = p * ACROSS + a
                indices[i++] = v.toShort(); indices[i++] = (v + 1).toShort(); indices[i++] = (v + ACROSS).toShort()
                indices[i++] = (v + 1).toShort(); indices[i++] = (v + ACROSS + 1).toShort(); indices[i++] = (v + ACROSS).toShort()
            }
        }
        points = n
        val right = width - c
        val bottom = height - c
        for (i in 0 until n) {
            var d = i * length / n
            s[i] = d
            if (d < top) { put(i, c + d, 0f, 0f, -1f); continue }
            d -= top
            if (d < arc) { turn(i, right, c, d / c - HALF_PI, c); continue }
            d -= arc
            if (d < side) { put(i, width, c + d, 1f, 0f); continue }
            d -= side
            if (d < arc) { turn(i, right, bottom, d / c, c); continue }
            d -= arc
            if (d < top) { put(i, right - d, height, 0f, 1f); continue }
            d -= top
            if (d < arc) { turn(i, c, bottom, HALF_PI + d / c, c); continue }
            d -= arc
            if (d < side) { put(i, 0f, bottom - d, -1f, 0f); continue }
            d -= side
            turn(i, c, c, 2f * HALF_PI + d / c, c)
        }
    }

    private fun put(i: Int, px: Float, py: Float, ox: Float, oy: Float) { x[i] = px; y[i] = py; nx[i] = ox; ny[i] = oy }

    private fun turn(i: Int, cx: Float, cy: Float, angle: Float, c: Float) {
        val ox = cos(angle)
        val oy = sin(angle)
        put(i, cx + ox * c, cy + oy * c, ox, oy)
    }

    /** The share of the outline nearest to a point, both in the outline's own coordinates. */
    fun nearest(px: Float, py: Float): Float {
        var best = 0
        var least = Float.MAX_VALUE
        for (i in 0 until points) {
            val dx = x[i] - px
            val dy = y[i] - py
            val d = dx * dx + dy * dy
            if (d < least) { least = d; best = i }
        }
        return if (length > 0f) s[best] / length else 0f
    }

    /**
     * The mesh of [motion] ([MercuryMotion.place] was called) around the outline for a border [band] wide whose drops are [drops] of their
     * size. [unit]: pixels for one stage pixel; [originX], [originY]: the outline's corner in pixels.
     */
    fun build(motion: MercuryMotion, band: Float, drops: Float, unit: Float, originX: Float, originY: Float, alpha: Float, accent: Int, light: Int, dark: Int) {
        val k = max(.001f, drops * MercuryMotion.scale(length))
        val film = band * (Mercury.FILM + .5f)
        val inner = -band * .5f
        var glowTop = 0f
        var shineTop = 0f
        var deepTop = 0f
        val half = length / 2f
        for (i in 0 until points) {
            var sum = 0f
            for (d in 0 until motion.drops) {
                var q = s[i] - motion.at[d]
                if (q > half) q -= length
                if (q < -half) q += length
                val w = if (q > 0f) motion.ahead[d] else motion.behind[d]
                val e = q * q / (w * w)
                if (e < 9f) sum += motion.height[d] * exp(-e)
            }
            val full = tanh(sum / Mercury.DROP)
            val rise = Mercury.DROP * full * k
            val facing = .5f + .5f * (nx[i] * -.5f + ny[i] * -.866f)
            swell[i] = rise
            glow[i] = 18.7f * k * GLOW_POW.of(full) * (.42f + .58f * facing)
            shine[i] = (rise + film) * 1.02f * SHINE_POW.of(full) * (.45f + .6f * facing)
            deep[i] = (rise + film) * .5f * DEEP_POW.of(full)
            glowTop = max(glowTop, glow[i])
            shineTop = max(shineTop, shine[i])
            deepTop = max(deepTop, deep[i])
        }
        // Half a pixel to each side of the metal's edge, as nothing smooths a mesh's
        val soft = .5f / unit
        for (p in 0..points) {
            val i = if (p == points) 0 else p
            val outer = band * Mercury.FILM + swell[i]
            val mid = band * .2f + swell[i] * .7f
            val from = min(inner - 2f * soft, mid - glow[i])
            val to = max(outer + 2f * soft, mid + glow[i])
            val v = p * ACROSS
            fun shining(at: Float) = GLOW.at(glow[i] - abs(at - mid), glowTop)
            vertex(v, i, from, unit, originX, originY, accent, 0f)
            vertex(v + 1, i, inner - soft, unit, originX, originY, accent, alpha * shining(inner - soft))
            for (m in 0..METAL) {
                val o = when (m) { 0 -> inner + soft; METAL -> outer - soft; else -> inner + (outer - inner) * m / METAL }
                val body = inner + (swell[i] + film) * .58f
                val low = DEEP.at(deep[i] - abs(o - inner), deepTop)
                val high = LIGHT.at(shine[i] - abs(o - body), shineTop)
                vertex(v + 2 + m, i, o, unit, originX, originY, mix(mix(accent, dark, low), light, high), alpha)
            }
            val edge = outer + soft
            for (g in 0 until OUTSIDE) {
                val o = edge + (to - edge) * g / OUTSIDE
                vertex(v + 3 + METAL + g, i, o, unit, originX, originY, accent, alpha * shining(o))
            }
            vertex(v + ACROSS - 1, i, to, unit, originX, originY, accent, 0f)
        }
    }

    private fun vertex(v: Int, i: Int, off: Float, unit: Float, originX: Float, originY: Float, rgb: Int, alpha: Float) {
        vertices[2 * v] = originX + (x[i] + nx[i] * off) * unit
        vertices[2 * v + 1] = originY + (y[i] + ny[i] * off) * unit
        colors[v] = ((alpha.coerceIn(0f, 1f) * 255f + .5f).toInt() shl 24) or (rgb and 0xFFFFFF)
    }

    /** For tests: how far the vertex [across] of the point [along] stands from the outline, stage px, and how the metal lies in it. */
    internal fun rise(along: Int): Float = swell[along]
    internal fun normalX(along: Int): Float = nx[along]
    internal fun normalY(along: Int): Float = ny[along]
    internal fun pointX(along: Int): Float = x[along]
    internal fun pointY(along: Int): Float = y[along]

    /**
     * The prototype's soft spot without a blur: [layers] shapes in each other, each narrower, each [alpha] strong, that add up towards the
     * middle; the innermost keeps a third of the width, as a peak would read as a line. Here the sum of them, by how deep a point lies.
     */
    private class Spot(private val layers: Int, private val alpha: Float) {
        private val sums = FloatArray(SIZE + 1) { i ->
            val inside = acos(1f - 2f * min(1f, i / SIZE.toFloat() / .68f)) / (2f * HALF_PI)
            1f - (1f - alpha).pow(min(layers.toFloat(), layers * inside + .5f))
        }

        /** [depth] below 0: outside it. */
        fun at(depth: Float, top: Float): Float {
            if (depth <= 0f || top <= 0f) return 0f
            val p = min(1f, depth / top) * SIZE
            val i = min(p.toInt(), SIZE - 1)
            return sums[i] + (sums[i + 1] - sums[i]) * (p - i)
        }
    }

    /** x to a power, from a table: a border asks for thousands of them in a frame. */
    private class Power(exponent: Float) {
        private val values = FloatArray(SIZE + 1) { (it / SIZE.toFloat()).pow(exponent) }
        fun of(v: Float): Float {
            val p = v.coerceIn(0f, 1f) * SIZE
            val i = min(p.toInt(), SIZE - 1)
            return values[i] + (values[i + 1] - values[i]) * (p - i)
        }
    }

    companion object {
        const val STEP = 5f
        private const val METAL = 6
        private const val OUTSIDE = 4

        /** Vertices across the border: the glow's inner end and edge, the metal, the glow outside and its end. */
        const val ACROSS = 2 + METAL + 1 + OUTSIDE + 1
        private const val MOST_POINTS = 2048
        private const val HALF_PI = (Math.PI / 2).toFloat()
        private const val SIZE = 64
        private val GLOW = Spot(12, .042f * Mercury.GLOW)
        private val DEEP = Spot(7, .032f)
        private val LIGHT = Spot(18, .062f * Mercury.SHINE)
        private val GLOW_POW = Power(1.7f)
        private val SHINE_POW = Power(2.1f)
        private val DEEP_POW = Power(1.3f)

        fun mix(a: Int, b: Int, share: Float): Int {
            if (share <= 0f) return a
            val t = (share.coerceAtMost(1f) * 256f).toInt()
            fun part(shift: Int): Int { val from = a shr shift and 0xFF; return from + ((b shr shift and 0xFF) - from) * t / 256 shl shift }
            return part(16) or part(8) or part(0)
        }
    }
}
