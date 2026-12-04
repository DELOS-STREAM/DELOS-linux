package com.limelight.binding.video

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Ambient mode's Glow (#174; DELOS for Apple `AmbientGlow.swift`, tuned in a51d92bf, re-tuned with the flare fix e40720ac): light comes only
 * from where bright, colourful content touches the picture's edges. Each of the two edges that face bars is cut into slices
 * (64 along a long edge, 36 along a short one); every slice glows in place with its own smoothed colour and strength, so bright
 * neighbours merge into one larger light, a dimming slice fades where it is, and dark stretches leave the bars black. Every
 * smoothing step is an exponential moving average over time, independent of the frame rate.
 *
 * Steps 1–5 of the prototype's notes on the CPU (a few hundred numbers per frame); [AmbientRenderer] averages the edge bands
 * ([AmbientGeometry.bandProfiles]) and draws the light field from these values (its glow shader, step 6).
 *
 * Colours are kept as `r, g, b` triples in one array per edge (slice `i` at `3 i`), values 0–1.
 */
class AmbientGlow(val slices: Int) {
    /** One edge's smoothed state, slice by slice. */
    class Edge(slices: Int) {
        /** The edge band's colour per slice (step 1); null before the first sample. */
        var samples: FloatArray? = null

        /** The strength (step 3), 0–1. */
        val envelope = FloatArray(slices)

        /** The flare of a sudden rise, 0–1. */
        val flare = FloatArray(slices)

        /** The light's colour (step 4): the sample's hue, boosted saturation, full value. */
        val colour = FloatArray(slices * 3) { 1f }
    }

    val edges = arrayOf(Edge(slices), Edge(slices))

    /** One step of [dt] seconds with the edge bands' new colours (`profiles[edge]`, `r, g, b` per slice, 0–1). */
    fun step(profiles: List<FloatArray>, dt: Float) {
        val step = max(0f, min(MAXIMUM_STEP, dt))
        val sample = ease(step, SAMPLE_TAU)
        val attack = ease(step, ATTACK_TAU)
        val decay = ease(step, DECAY_TAU)
        val rise = ease(step, FLARE_RISE_TAU)
        val fade = ease(step, FLARE_FADE_TAU)
        val colourEase = ease(step, COLOUR_TAU)
        for (e in edges.indices) {
            val profile = profiles.getOrNull(e)?.takeIf { it.size == slices * 3 } ?: continue
            val edge = edges[e]
            // 1 The band's colour, smoothed per slice
            val samples = edge.samples
            if (samples == null) {
                edge.samples = profile.copyOf()
            } else {
                for (i in samples.indices) samples[i] += (profile[i] - samples[i]) * sample
            }
            val smoothed = edge.samples!!
            // 2 Strength through a contrast curve against the edge's mean, then [0.25, 0.5, 0.25] along the edge
            val weights = weights(smoothed)
            for (i in 0 until slices) {
                // 3 Envelope (soft attack, slow decay) and the flare of a sudden rise
                val change = weights[i] - edge.envelope[i]
                val flareTarget = if (change > 0.03f) min(1f, change * 4) else 0f
                edge.flare[i] += (flareTarget - edge.flare[i]) * (if (flareTarget > edge.flare[i]) rise else fade)
                edge.envelope[i] += change * (if (change > 0) attack else decay)
                // 4 Colour: the hue kept, the saturation pushed, full value
                val hsv = hsv(smoothed[3 * i], smoothed[3 * i + 1], smoothed[3 * i + 2])
                val boosted = rgb(hsv[0], min(1f, hsv[1] * SATURATION_GAIN + (if (hsv[1] > 0.04f) SATURATION_LIFT else 0f)), 1f)
                for (c in 0..2) edge.colour[3 * i + c] += (boosted[c] - edge.colour[3 * i + c]) * colourEase
            }
        }
    }

    /** One slice's lobe (step 6): [reach] outward and [halfWidth] along the edge in pixels, its peak [intensity], its [tilt] in radians. */
    data class Lobe(val reach: Float, val halfWidth: Float, val intensity: Float, val tilt: Float)

    companion object {
        /** The band read along an edge: this part of the picture's height (top and bottom) or width (left and right). */
        const val BAND = 0.025f

        /** Slices along a top or bottom edge, and along a left or right one. */
        const val SLICES_ALONG_WIDTH = 64
        const val SLICES_ALONG_HEIGHT = 36

        /**
         * The time constants, seconds: the edge colour samples, the strength's soft attack and slow decay, the flare's rise and
         * fade, and the boosted colour.
         */
        const val SAMPLE_TAU = 0.30f
        const val ATTACK_TAU = 0.15f
        const val DECAY_TAU = 0.70f
        const val FLARE_RISE_TAU = 0.12f
        const val FLARE_FADE_TAU = 0.60f
        const val COLOUR_TAU = 0.25f

        /** The largest time step: a longer gap (a stalled stream) moves the values as far as one 50 ms step. */
        const val MAXIMUM_STEP = 0.05f

        /** A slice below this strength draws nothing. */
        const val VISIBLE = 0.01f

        /** Glow's beams are softened by this share of the blur value. */
        const val SOFTNESS = 0.35f

        /**
         * Step 2: a slice glows above `THRESHOLD_BASE + THRESHOLD_MEAN × the edge's mean luminance`; its contrast above that goes
         * through `min(1, CONTRAST_GAIN × contrast^CONTRAST_EXPONENT)` and is weighed `GREY_WEIGHT + (1 − GREY_WEIGHT) × saturation`.
         */
        const val THRESHOLD_BASE = 0.10f
        const val THRESHOLD_MEAN = 0.35f
        const val CONTRAST_EXPONENT = 1.2f
        const val CONTRAST_GAIN = 1.3f
        const val GREY_WEIGHT = 0.7f

        /** Step 4: the light's saturation, `min(1, SATURATION_GAIN × S + SATURATION_LIFT)`; greys (S ≤ 0.04) get no lift. */
        const val SATURATION_GAIN = 2.4f
        const val SATURATION_LIFT = 0.2f

        /**
         * The lobe's falloff from its anchor (0) to its ellipse's rim (1), linear between the stops (`r` then light, pairwise);
         * `ambientFalloff` of the glow shader has the same stops.
         */
        @JvmField val FALLOFF_STOPS = floatArrayOf(0f, 1f, 0.25f, 0.75f, 0.6f, 0.35f, 1f, 0f)

        /** The noise seeds of the first and second edge: the edges are never mirrored. */
        const val SEED_FIRST = 1.3f
        const val SEED_SECOND = 4.7f

        /** The exposure of the summed light: the brightest channel m becomes `1 − e^(−EXPOSURE m)`. */
        const val EXPOSURE = 1.6f

        /** The slices along an edge when the bars are [topAndBottom] (the edge runs along the picture's width). */
        @JvmStatic fun slices(topAndBottom: Boolean): Int = if (topAndBottom) SLICES_ALONG_WIDTH else SLICES_ALONG_HEIGHT

        /** The share of a step of [dt] seconds an average with time constant [tau] moves towards its target. */
        @JvmStatic fun ease(dt: Float, tau: Float): Float = 1 - exp(-dt / tau)

        /** Rec. 709 luminance. */
        private fun luma(r: Float, g: Float, b: Float) = 0.2126f * r + 0.7152f * g + 0.0722f * b

        /**
         * Step 2: each slice's light from its colour. The threshold follows the edge's mean luminance, so only what stands out
         * glows and dark slices give exactly 0; saturated colour counts more than grey. Smoothed with its neighbours.
         */
        @JvmStatic fun weights(samples: FloatArray): FloatArray {
            val count = samples.size / 3
            if (count == 0) return FloatArray(0)
            val luma = FloatArray(count) { luma(samples[3 * it], samples[3 * it + 1], samples[3 * it + 2]) }
            val threshold = THRESHOLD_BASE + THRESHOLD_MEAN * luma.sum() / count
            val raw = FloatArray(count) { i ->
                val contrast = max(0f, min(1f, (luma[i] - threshold) / (1 - threshold)))
                val saturation = hsv(samples[3 * i], samples[3 * i + 1], samples[3 * i + 2])[1]
                min(1f, CONTRAST_GAIN * contrast.pow(CONTRAST_EXPONENT)) * (GREY_WEIGHT + (1 - GREY_WEIGHT) * saturation)
            }
            val last = count - 1
            return FloatArray(count) { 0.25f * raw[max(0, it - 1)] + 0.5f * raw[it] + 0.25f * raw[min(last, it + 1)] }
        }

        /** Hue (0–1), saturation and value of an RGB colour. */
        @JvmStatic fun hsv(r: Float, g: Float, b: Float): FloatArray {
            val high = max(r, max(g, b))
            val low = min(r, min(g, b))
            val d = high - low
            var hue = 0f
            if (d > 0) {
                hue = when (high) {
                    r -> ((g - b) / d) % 6
                    g -> (b - r) / d + 2
                    else -> (r - g) / d + 4
                } / 6
                if (hue < 0) hue += 1
            }
            return floatArrayOf(hue, if (high > 0) d / high else 0f, high)
        }

        @JvmStatic fun rgb(hue: Float, saturation: Float, value: Float): FloatArray {
            val sector = floor(hue * 6).toInt()
            val f = hue * 6 - sector
            val p = value * (1 - saturation)
            val q = value * (1 - f * saturation)
            val u = value * (1 - (1 - f) * saturation)
            return when (Math.floorMod(sector, 6)) {
                0 -> floatArrayOf(value, u, p)
                1 -> floatArrayOf(q, value, p)
                2 -> floatArrayOf(p, value, u)
                3 -> floatArrayOf(p, q, value)
                4 -> floatArrayOf(u, p, value)
                else -> floatArrayOf(value, p, q)
            }
        }

        /** Smooth, low-frequency noise in -1…1 (the slow per-slice variation of reach, width and tilt). */
        @JvmStatic fun noise(x: Float, t: Float, seed: Float): Float =
            0.5f * sin(x * 0.9f + t * 0.23f + seed) + 0.3f * sin(x * 2.3f - t * 0.41f + seed * 1.7f) +
                0.2f * sin(x * 4.1f + t * 0.67f + seed * 2.9f)

        /**
         * Slice [index]'s lobe at time [t] (the glow shader computes the same): [slice] is a slice's length along the edge, [bar]
         * the bar's thickness plus the light's margin ([margin]).
         */
        @JvmStatic fun lobe(index: Int, strength: Float, flare: Float, t: Float, seed: Float, slice: Float, bar: Float): Lobe {
            val x = index.toFloat()
            val pulse = 1 + 0.05f * sin(t * 2.1f + x * 0.7f)
            val reach = bar * (0.5f + 1.35f * strength.pow(0.6f)) * (1 + 0.25f * noise(x * 0.21f, t, seed) + 0.35f * flare) * pulse
            val halfWidth = slice * (1.8f + 1.4f * strength) * (1 + 0.25f * noise(x * 0.3f, t * 0.8f, seed + 5))
            val intensity = min(1f, 2.8f * (slice / halfWidth) * strength.pow(0.6f) * (1 + 0.3f * flare))
            return Lobe(reach, halfWidth, intensity, 0.25f * noise(x * 0.25f, t * 0.6f, seed + 3))
        }

        /** The lobe's light at [r] (0 at its anchor, 1 at its ellipse's rim), through [FALLOFF_STOPS]. */
        @JvmStatic fun falloff(r: Float): Float {
            var previousR = FALLOFF_STOPS[0]
            var previousLight = FALLOFF_STOPS[1]
            var i = 2
            while (i < FALLOFF_STOPS.size) {
                val stopR = FALLOFF_STOPS[i]
                val stopLight = FALLOFF_STOPS[i + 1]
                if (r <= stopR) return previousLight + (stopLight - previousLight) * (max(0f, r) - previousR) / (stopR - previousR)
                previousR = stopR
                previousLight = stopLight
                i += 2
            }
            return 0f
        }

        /** The summed light's exposure (the glow shader's last step): the brightest channel lifted and rolled off, the hue kept. */
        @JvmStatic fun expose(r: Float, g: Float, b: Float): FloatArray {
            val m = max(r, max(g, b))
            if (m <= 0) return floatArrayOf(r, g, b)
            val k = (1 - exp(-EXPOSURE * m)) / m
            return floatArrayOf(r * k, g * k, b * k)
        }

        /**
         * The margin the lights reach beyond the bar, pixels: the prototype's layer margin (twice the blur plus 40 px of its
         * 1920-pixel stage) at [scale] screen pixels per stage pixel.
         */
        @JvmStatic fun margin(blur: Int, scale: Float): Float = (blur * 2 + 40) * scale
    }
}
