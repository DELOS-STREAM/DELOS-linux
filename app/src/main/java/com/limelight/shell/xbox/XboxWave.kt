package com.limelight.shell.xbox

import androidx.compose.ui.graphics.Color
import com.limelight.shell.ui.GameColors
import com.limelight.shell.xbox.XboxWave.mix
import com.limelight.shell.xbox.XboxWave.step01
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/**
 * "Esíčko", the background of the XBOX side (owner, 2026-12-27; prototype `xbox-proto/scenes.js`, its `NOTES.md` explains every number):
 * one large wave of wide, filled ribbons nested side by side crosses the picture. Each ribbon has its own green, is brightest at its
 * leading edge and fades at its ends; a white line runs along some leading edges, thick and glowing in the bends; thin lines run ahead.
 * An original drawing from formulas, not a copy of the console's.
 *
 * It is laid out in 1920 × 1080 units fitted to the stage; the widths of lines and glows stay stage px, so the program is drawn on a canvas
 * scaled to stage px. The time never starts over and its motions have no common period: there is no loop and no seam. It answers to
 * nothing on the screen: no focus, text or press changes it (owner, 2026-12-27).
 */
internal object XboxWave {
    /** How often the moving wave is drawn, at most: the PlayStation background's pace. */
    const val FRAME_NANOS = 31_000_000L

    /** Seconds added to the clock: the first picture. */
    const val START = 40f

    /** How many seconds of the clock pass in one second: on a device the prototype's own pace looked still (owner, 2026-12-27). */
    const val PACE = 2.5

    /** The clock's second of the one picture a TV and reduced motion show. */
    const val STILL = 140f

    /** What does not change from frame to frame: the uniforms by name. */
    val SHAPE: Map<String, FloatArray> = mapOf(
        // origin x, y, the axis in degrees (rising to the right), how far the whole wave rises and sinks across it
        "uPlace" to floatArrayOf(930f, 640f, -27f, 60f),
        // amplitude and length (wave length / 2π) of the large bend and of the small one that makes it irregular
        "uBend" to floatArrayOf(172f, 285f, 26f, 126f),
        // the bends' phases, how fast they travel along the wave (rad/s), the brightness of the fills
        "uPhase" to floatArrayOf(2.2f, .7f, .036f, 1.15f),
        // where the first ribbon lives along the axis, how much further along each newer one does, the length of the ends' fade
        "uEnds" to floatArrayOf(-900f, 1600f, 220f, 460f),
        // the strength of the white line and its glow
        "uEdge" to floatArrayOf(1.15f),
    )

    // A ribbon's width, the filled ribbons, how many ribbons a second pass, the thin lines ahead of them
    private val RIBBON = floatArrayOf(84f, 6f, .05f, 2f)

    /** The wave's colours in the [dark] or the light theme: its ground and the four the ribbons take. */
    class Greens(val dark: Boolean, val base: Color, private val deep: Color, private val mid: Color, private val leaf: Color, private val lime: Color) {
        /** The uniforms by name. */
        val uniforms = mapOf("cBase" to base.rgb(), "cMid" to mid.rgb(), "cLeaf" to leaf.rgb(), "cLime" to lime.rgb(), "cEdge" to floatArrayOf(1f, 1f, 1f))

        /** The fills the ribbons take in turn. */
        internal val fills = arrayOf(mid.rgb(), lime.rgb(), deep.rgb(), leaf.rgb())

        /**
         * As the wave lies over a game's picture: on a ground that adds nothing to it ([over] 0…1 of the way there), its ribbons in the
         * [hues] of the game's cover where it has any, each as bright as the green it stands for.
         */
        fun over(over: Float, hues: GameColors?): Greens {
            val ground = lerp(base, if (dark) Color.Black else Color.White, over)
            if (hues == null) return Greens(dark, ground, deep, mid, leaf, lime)
            fun own(green: Color, i: Int) = hued(hues.hues[i], hues.saturations[i], brightness(green) * if (dark) .62f else 1f)
            return Greens(dark, ground, own(deep, 0), own(mid, 0), own(leaf, 1), own(lime, 2))
        }

        fun towards(to: Greens, share: Float) = if (share >= 1f) to else
            Greens(to.dark, lerp(base, to.base, share), lerp(deep, to.deep, share), lerp(mid, to.mid, share), lerp(leaf, to.leaf, share), lerp(lime, to.lime, share))

        private fun hued(hue: Float, saturation: Float, brightness: Float): Color {
            var lightness = if (dark) .14f else .72f
            var color: Color
            do {
                color = Color.hsl((hue % 360f + 360f) % 360f, (.85f * saturation).coerceAtMost(1f), lightness)
                lightness += .01f
            } while (brightness(color) < brightness && lightness < .9f)
            return color
        }

        private companion object {
            fun Color.rgb() = floatArrayOf(red, green, blue)
            fun lerp(from: Color, to: Color, share: Float) = Color(mix(from.red, to.red, share), mix(from.green, to.green, share), mix(from.blue, to.blue, share))
            fun brightness(color: Color) = .2126f * color.red.pow(2.2f) + .7152f * color.green.pow(2.2f) + .0722f * color.blue.pow(2.2f)
        }
    }

    // The base is the owner's dark green (2026-12-27), no longer the prototype's near black
    private val dark = Greens(true, Color(0xFF0F1B0E), Color(0xFF0A4F0A), Color(0xFF107C10), Color(0xFF4F9A12), Color(0xFF8CC00A))
    private val light = Greens(false, Color(0xFFF3F6F1), Color(0xFF93C27A), Color(0xFFABD386), Color(0xFFC4E39A), Color(0xFFDBF08A))

    /** The XBOX side's own colours. */
    fun greens(darkTheme: Boolean): Greens = if (darkTheme) dark else light

    /** The ribbons a picture has: the filled ones, the thin lines ahead and the one that comes; the program's arrays have this size. */
    const val RIBBONS = 9

    /** How far the whole wave stands across its axis at [time]. */
    fun lift(time: Float) = SHAPE.getValue("uPlace")[3] * (.66f * sin(time * .041f) + .34f * sin(time * .025f + 1.3f))

    /** What ribbon [i] has the same everywhere in the picture at [time] in [greens]. */
    class Ribbon(i: Int, time: Float, greens: Greens) {
        private val turn = time * ribbon[2]

        // m counts ribbons: 0 is the wave's front, negative behind it, positive ahead of it (a line only); k keeps its colour as it slides
        private val m = ribbon[3] - i + (turn - floor(turn))
        val k = floor(turn) + i
        val s = edgeAt(m)
        val prev = edgeAt(m - 1f)
        val ageF = step01(1f, -.2f, m)
        private val ageB = step01(-ribbon[1], -ribbon[1] + 2.6f, m)
        val age = ageF * ageB
        val start = ends[0] + ends[2] * m
        val end = ends[1] + ends[2] * m
        val glint = 300f + 40f * sin(k)
        private val far = step01(-4.4f, -1.6f, m)
        val on = sin(time * .037f + k * 1.31f).let { .62f + .38f * it * it } * mix(.25f, 1f, far)
        val lineShare = ageB * step01(ribbon[3] + .3f, ribbon[3] - .7f, m) * mix(.35f, 1f, far)
        val tint = FloatArray(3) { c ->
            val (mid, lime, deep, leaf) = greens.fills
            val q = (k * .3819f + .21f).let { it - floor(it) } * 4f
            var a = mix(mid[c], lime[c], step01(.6f, 1f, q))
            a = mix(a, deep[c], step01(1.6f, 2f, q))
            a = mix(a, leaf[c], step01(2.6f, 3f, q))
            mix(a, mid[c], step01(3.6f, 4f, q))
        }

        private fun edgeAt(m: Float) = ribbon[0] * (m + .13f * sin(1.7f * m))

        private companion object {
            val ribbon = RIBBON
            val ends = SHAPE.getValue("uEnds")
        }
    }

    /** What the program needs anew for every frame: the uniforms by name, written into the same arrays. */
    class Frame {
        private val edge = FloatArray(4 * RIBBONS)
        private val run = FloatArray(4 * RIBBONS)
        private val ink = FloatArray(4 * RIBBONS)
        private val on = FloatArray(RIBBONS)
        private val time = FloatArray(1)
        private val lift = FloatArray(1)
        private val uniforms = mapOf("time" to time, "uLift" to lift, "rEdge" to edge, "rRun" to run, "rInk" to ink, "rOn" to on)

        fun at(seconds: Float, greens: Greens): Map<String, FloatArray> {
            time[0] = seconds + START
            lift[0] = lift(time[0])
            for (i in 0 until RIBBONS) {
                val r = Ribbon(i, time[0], greens)
                edge.four(i, r.s, r.prev, r.age, r.ageF)
                run.four(i, r.start, r.end, r.glint, r.k)
                ink.four(i, r.tint[0], r.tint[1], r.tint[2], r.lineShare)
                on[i] = r.on
            }
            return uniforms
        }

        private fun FloatArray.four(i: Int, x: Float, y: Float, z: Float, w: Float) {
            this[4 * i] = x
            this[4 * i + 1] = y
            this[4 * i + 2] = z
            this[4 * i + 3] = w
        }
    }

    internal fun mix(from: Float, to: Float, share: Float) = from + (to - from) * share

    internal fun step01(from: Float, to: Float, value: Float): Float {
        val v = ((value - from) / (to - from)).coerceIn(0f, 1f)
        return v * v * (3f - 2f * v)
    }

    /**
     * The program (AGSL on Android 13+, SkSL on the desktop). `step01` is smoothstep written out, because the edges are often given from high
     * to low, which the built-in one leaves undefined. What is the same for the whole picture is worked out once per frame ([Frame]), and a
     * pixel works out only the ribbons that reach it: on the Thor the program cost 20 ms of the GPU without either.
     */
    const val PROGRAM = """
uniform float2 size;
uniform float time;
uniform float light;
uniform float3 cBase; uniform float3 cMid; uniform float3 cLeaf; uniform float3 cLime; uniform float3 cEdge;
uniform float4 uPlace; uniform float4 uBend; uniform float4 uPhase; uniform float4 uEnds;
uniform float uLift;
uniform float4 rEdge[9]; uniform float4 rRun[9]; uniform float4 rInk[9]; uniform float rOn[9];
uniform float uEdge;

float step01(float from, float to, float v) { v = clamp((v - from) / (to - from), 0.0, 1.0); return v * v * (3.0 - 2.0 * v); }
half4 main(float2 px) {
    float2 fit = float2(1920.0, 1080.0) / size;
    float2 p = px * fit;
    // The point in the wave's own axes: along it (a) and across it towards the leading side (b)
    float an = radians(uPlace.z);
    float2 dir = float2(cos(an), sin(an));
    float2 nor = float2(dir.y, -dir.x);
    float2 from0 = p - uPlace.xy;
    float a = dot(from0, dir);
    float b = dot(from0, nor);
    // The curve, its slope and its bend
    float x1 = a / uBend.y + uPhase.x - time * uPhase.z;
    float x2 = a / uBend.w + uPhase.y - time * uPhase.z * 1.37;
    float g = uBend.x * sin(x1) + uBend.z * sin(x2) + uLift;
    float g1 = uBend.x / uBend.y * cos(x1) + uBend.z / uBend.w * cos(x2);
    float g2 = -uBend.x / (uBend.y * uBend.y) * sin(x1) - uBend.z / (uBend.w * uBend.w) * sin(x2);
    float u = b - g;
    float2 gr = (nor - dir * g1) * fit;
    float toPx = 1.0 / max(length(gr), 0.2);
    float bend = clamp(abs(g2) / pow(1.0 + g1 * g1, 1.5) * 430.0, 0.0, 1.0);

    float3 rib = float3(0.0);
    float cov = 0.0;
    float white = 0.0;
    float halo = 0.0;
    for (int i = 0; i < 9; i++) {
        float2 edges = rEdge[i].xy;
        float d = (u - edges.x) * toPx;
        float db = (u - edges.y) * toPx;
        float4 run = rRun[i];
        if (d < 1.1 && db > -1.1) {
            float x = clamp((u - edges.y) / max(edges.x - edges.y, 1.0), 0.0, 1.0);
            float shown = step01(1.1, -1.1, d) * step01(-1.1, 1.1, db) * step01(run.x, run.x + uEnds.w, a) * step01(run.y, run.y - uEnds.w, a) * rEdge[i].z;
            float shade = mix(0.4, 1.0, pow(x, 1.3)) * (0.8 + 0.2 * step01(0.86, 1.0, x));
            float breath = 0.82 + 0.18 * sin(a / 430.0 + time * 0.05 + run.w * 1.9);
            rib += rInk[i].rgb * (shown * shade * breath);
            cov += shown;
        }
        // Further away than this the edge's glow is under a thousandth
        if (abs(d) < 180.0) {
            // The lit edge comes and goes along the curve and with time, thick in the bends
            float on = step01(0.1, 0.75, 0.5 + 0.5 * sin(a / run.z - time * 0.11 + run.w * 2.3)) * rOn[i];
            float thick = mix(0.55, 2.7, bend * on) * mix(0.8, 1.0, rEdge[i].w);
            float lineA = step01(run.x - 220.0, run.x + 160.0, a) * step01(run.y + 120.0, run.y - uEnds.w, a) * rInk[i].a * (0.2 + 0.8 * on);
            // A bell across the line, never narrower than the pixels can carry: a hard edge crawled in steps as the wave moved
            // (owner, 2026-12-27). Its peak stays as bright as the hard line was.
            float soft = 0.8 + 0.12 * thick * thick;
            white += min(1.0, (thick + 0.9) / (2.507 * sqrt(soft))) * exp(-0.5 * d * d / soft) * lineA;
            float side = d < 0.0 ? mix(16.0, 26.0, bend) : mix(7.0, 13.0, bend);
            halo += exp((1.7 - sqrt(d * d + 2.9)) / side) * lineA * on * mix(0.12, 0.62, bend);
        }
    }
    float3 col = cBase;
    if (light < 0.5) {
        col = col * (1.0 - cov * 0.85) + rib * uPhase.w;
        col += cEdge * white * min(1.0, uEdge * 1.1) + mix(cLime, cEdge, 0.55) * halo * uEdge * 0.7;
    } else {
        float mean = dot(rib, float3(0.333));
        float amt = clamp(mean / 0.8, 0.0, 1.0);
        float3 ink = cov > 0.001 ? rib / max(mean, 0.001) * dot(mix(cMid, cLeaf, 0.5), float3(0.333)) : cBase;
        col = mix(col, clamp(ink, 0.0, 1.0), clamp(amt * 1.6, 0.0, 1.0));
        col = mix(col, cEdge, clamp(white * uEdge, 0.0, 1.0));
        col -= float3(0.16, 0.07, 0.16) * halo * 0.5 * min(uEdge, 1.0) * (1.0 - white);
    }
    float dither = fract(sin(dot(px, float2(12.9898, 78.233))) * 43758.5453) - 0.5;
    return half4(half3(clamp(col + dither / 255.0, 0.0, 1.0)), 1.0);
}"""
}

/**
 * One picture of [XboxWave.PROGRAM] worked out on the CPU, for a device that cannot run it (before Android 13): the same formulas line for
 * line, so a change there is a change here ([render] is compared with the program in `XboxWaveSceneTest`). [finest]: the stage pixels one of
 * its pixels covers when it is drawn larger; no line or edge gets thinner than that, or it would fall apart into dots.
 */
internal class XboxWavePicture(
    private val width: Float, private val height: Float, clock: Float, greens: XboxWave.Greens, finest: Float = 1f,
) {
    private val dark = greens.dark
    private val time = clock + XboxWave.START
    private val rim = 1.1f * max(finest, 1f)
    private val thinnest = .8f * max(finest, 1f)
    private val place = XboxWave.SHAPE.getValue("uPlace")
    private val bends = XboxWave.SHAPE.getValue("uBend")
    private val phase = XboxWave.SHAPE.getValue("uPhase")
    private val ends = XboxWave.SHAPE.getValue("uEnds")
    private val edge = XboxWave.SHAPE.getValue("uEdge")[0]
    private val colours = greens.uniforms
    private val base = colours.getValue("cBase")
    private val mid = colours.getValue("cMid")
    private val leaf = colours.getValue("cLeaf")
    private val lime = colours.getValue("cLime")

    private val fitX = 1920f / width
    private val fitY = 1080f / height
    private val dirX = cos(place[2] * PI.toFloat() / 180f)
    private val dirY = sin(place[2] * PI.toFloat() / 180f)
    private val lift = XboxWave.lift(time)
    private val ribbons = Array(XboxWave.RIBBONS) { XboxWave.Ribbon(it, time, greens) }

    /** The picture in [columns] × [rows] pixels (ARGB), worked out on every thread the calling dispatcher has. */
    suspend fun render(columns: Int, rows: Int): IntArray {
        val pixels = IntArray(columns * rows)
        val scale = width / columns
        val parts = Runtime.getRuntime().availableProcessors()
        coroutineScope {
            for (part in 0 until parts) launch {
                for (y in part until rows step parts) {
                    ensureActive()
                    for (x in 0 until columns) pixels[y * columns + x] = pixel((x + .5f) * scale, (y + .5f) * scale)
                }
            }
        }
        return pixels
    }

    private fun pixel(px: Float, py: Float): Int {
        val x0 = px * fitX - place[0]
        val y0 = py * fitY - place[1]
        val a = x0 * dirX + y0 * dirY
        val b = x0 * dirY - y0 * dirX
        val x1 = a / bends[1] + phase[0] - time * phase[2]
        val x2 = a / bends[3] + phase[1] - time * phase[2] * 1.37f
        val g1 = bends[0] / bends[1] * cos(x1) + bends[2] / bends[3] * cos(x2)
        val g2 = -bends[0] / (bends[1] * bends[1]) * sin(x1) - bends[2] / (bends[3] * bends[3]) * sin(x2)
        val u = b - (bends[0] * sin(x1) + bends[2] * sin(x2) + lift)
        val grX = (dirY - dirX * g1) * fitX
        val grY = (-dirX - dirY * g1) * fitY
        val toPx = 1f / max(sqrt(grX * grX + grY * grY), .2f)
        val bend = (abs(g2) / (1f + g1 * g1).pow(1.5f) * 430f).coerceIn(0f, 1f)
        var red = 0f
        var green = 0f
        var blue = 0f
        var cov = 0f
        var white = 0f
        var halo = 0f
        for (r in ribbons) {
            val d = (u - r.s) * toPx
            val db = (u - r.prev) * toPx
            val body = step01(rim, -rim, d) * step01(-rim, rim, db)
            if (body > 0f) {
                val shown = body * step01(r.start, r.start + ends[3], a) * step01(r.end, r.end - ends[3], a) * r.age
                val x = ((u - r.prev) / max(r.s - r.prev, 1f)).coerceIn(0f, 1f)
                val shade = mix(.4f, 1f, x.pow(1.3f)) * (.8f + .2f * step01(.86f, 1f, x))
                val al = shown * shade * (.82f + .18f * sin(a / 430f + time * .05f + r.k * 1.9f))
                red += r.tint[0] * al
                green += r.tint[1] * al
                blue += r.tint[2] * al
                cov += shown
            }
            // Further away than this the edge's glow is under a thousandth
            if (abs(d) > 180f) continue
            val lw = step01(r.start - 220f, r.start + 160f, a) * step01(r.end + 120f, r.end - ends[3], a) * r.lineShare
            if (lw <= 0f) continue
            val on = step01(.1f, .75f, .5f + .5f * sin(a / r.glint - time * .11f + r.k * 2.3f)) * r.on
            val thick = mix(.55f, 2.7f, bend * on) * mix(.8f, 1f, r.ageF)
            val lineA = lw * (.2f + .8f * on)
            val soft = thinnest + .12f * thick * thick
            white += min(1f, (thick + .9f) / (2.507f * sqrt(soft))) * exp(-.5f * d * d / soft) * lineA
            val side = if (d < 0f) mix(16f, 26f, bend) else mix(7f, 13f, bend)
            halo += exp((1.7f - sqrt(d * d + 2.9f)) / side) * lineA * on * mix(.12f, .62f, bend)
        }
        val dither = (sin(px * 12.9898f + py * 78.233f) * 43758.547f).let { it - floor(it) } - .5f
        if (dark) {
            val under = 1f - cov * .85f
            val glow = halo * edge * .7f
            val ink = white * min(1f, edge * 1.1f)
            return argb(
                base[0] * under + red * phase[3] + (ink + mix(lime[0], 1f, .55f) * glow),
                base[1] * under + green * phase[3] + (ink + mix(lime[1], 1f, .55f) * glow),
                base[2] * under + blue * phase[3] + (ink + mix(lime[2], 1f, .55f) * glow), dither,
            )
        }
        val mean = (red + green + blue) * .333f
        val share = ((mean / .8f).coerceIn(0f, 1f) * 1.6f).coerceIn(0f, 1f)
        val body = (mix(mid[0], leaf[0], .5f) + mix(mid[1], leaf[1], .5f) + mix(mid[2], leaf[2], .5f)) * .333f
        val shadow = halo * .5f * min(edge, 1f) * (1f - white)
        fun channel(c: Int, own: Float, drop: Float): Float {
            val ink = if (cov > .001f) (own / max(mean, .001f) * body).coerceIn(0f, 1f) else base[c]
            return mix(mix(base[c], ink, share), 1f, (white * edge).coerceIn(0f, 1f)) - drop * shadow
        }
        return argb(channel(0, red, .16f), channel(1, green, .07f), channel(2, blue, .16f), dither)
    }

    private fun argb(r: Float, g: Float, b: Float, dither: Float): Int {
        fun byte(v: Float) = (v * 255f + dither + .5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (byte(r) shl 16) or (byte(g) shl 8) or byte(b)
    }
}
