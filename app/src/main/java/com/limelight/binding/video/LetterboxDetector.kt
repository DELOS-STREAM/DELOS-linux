package com.limelight.binding.video

import com.limelight.shell.ui.Motion
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * How much of a picture Ambient mode's letterbox trim cuts off (#289; DELOS for Apple `LetterboxInset`, LetterboxDetector.swift):
 * [vertical] from its top and from its bottom alike, [horizontal] from its left and from its right alike, as parts of its height
 * and width.
 */
data class LetterboxInset(val vertical: Double, val horizontal: Double) {
    companion object {
        @JvmField val NONE = LetterboxInset(0.0, 0.0)
    }
}

/**
 * Ambient mode's letterbox detector (#289; DELOS for Apple `LetterboxDetector`, LetterboxDetector.swift, the reference: the same
 * rules and numbers). Black bars a game draws inside its own picture (a film-like cutscene's letterbox, a 4:3 game's pillarbox)
 * are found in the picture's luma. A profile holds, for each row (or column) of the picture, the brightest of [SAMPLES_ACROSS]
 * samples spread across it (0 black, 1 white).
 *
 * - A bar is the rows at the picture's edge whose every sample is at most [BLACK_LUMA]. The two bars of an axis must be about as
 *   thick (within [SYMMETRY]) and each must end at a clear edge of the picture (a sample of at least [EDGE_LUMA] within
 *   [EDGE_DEPTH] past it), so a dark scene's soft edge or a night sky is no bar. A picture that is black all through or has bars
 *   thicker than [MAXIMUM_BAR] tells nothing (a fade, a loading screen). Bars thinner than [MINIMUM_BAR] are none. Both bars are
 *   cut alike, by the thinner one.
 * - The cut changes only when a new measure holds for [SETTLE_SAMPLES] samples in a row, or [RELEASE_SAMPLES] when the picture
 *   grows back, so nothing of the game stays hidden long. Samples that tell nothing neither count nor break a run.
 * - Hysteresis: once cut, the cut part stays cut while all of it stays at most [CONTENT_LUMA] (compression noise, a fade or a
 *   dark scene do not bring the bars back); anything brighter there is picture, and the cut gives way to it.
 *
 * The renderer takes a sample at most every [SAMPLE_INTERVAL_MS], from new frames only.
 */
class LetterboxDetector {
    /** The cut of one axis and the run of the measure that may replace it. */
    class Axis {
        var inset = 0.0
            private set
        private var candidate: Double? = null
        private var count = 0

        /** One sample of this axis's [profile]; true when the cut changed. */
        fun observe(profile: FloatArray): Boolean {
            val observed: Double? = when {
                // Picture in the cut part: the cut gives way to it
                inset > 0 && !clear(profile, inset) -> free(profile)
                // A cut part that is still clear stays cut
                else -> measure(profile)?.let { if (inset > 0) max(it, inset) else it }
            }
            if (observed == null) return false
            if (abs(observed - inset) <= TOLERANCE) {
                candidate = null
                count = 0
                return false
            }
            val last = candidate
            count = if (last != null && abs(observed - last) <= TOLERANCE) count + 1 else 1
            candidate = observed
            if (count < (if (observed < inset) RELEASE_SAMPLES else SETTLE_SAMPLES)) return false
            inset = observed
            candidate = null
            count = 0
            return true
        }
    }

    val vertical = Axis()
    val horizontal = Axis()

    /** The cut as it stands. */
    val inset: LetterboxInset get() = LetterboxInset(vertical.inset, horizontal.inset)

    /** One sample: the [rows] profile (top to bottom) and the [columns] profile (left to right). True when the cut changed. */
    fun sample(rows: FloatArray, columns: FloatArray): Boolean {
        val letterbox = vertical.observe(rows)
        val pillarbox = horizontal.observe(columns)
        return letterbox || pillarbox
    }

    companion object {
        /** A sample at most this bright is black: limited-range black with compression noise (16 of 255 above black). */
        const val BLACK_LUMA = 0.0625f
        /** Once cut, the cut part is still bars while it stays at most this bright. */
        const val CONTENT_LUMA = 0.125f
        /** The picture past a bar starts with a sample at least this bright within [EDGE_DEPTH] (a saturated red is 0.21). */
        const val EDGE_LUMA = 0.15f
        /** How deep past a bar the picture's clear edge is looked for, as a part of the axis. */
        const val EDGE_DEPTH = 0.02
        /** Thinner bars are none (a few dark rows of an encoder's padding). */
        const val MINIMUM_BAR = 0.01
        /** Thicker bars tell nothing: a black screen, a fade or a loading screen, not a letterbox. */
        const val MAXIMUM_BAR = 0.3
        /** The two bars of an axis differ by at most this much. */
        const val SYMMETRY = 0.01
        /** Measures this close are the same cut. */
        const val TOLERANCE = 0.004
        /** Milliseconds between two samples (DELOS for Apple `sampleInterval`, 0.1 s). */
        const val SAMPLE_INTERVAL_MS = 100L
        /** Samples in a row before a new or thicker cut is made (a second). */
        const val SETTLE_SAMPLES = 10
        /** Samples in a row before the cut gives way to the picture. */
        const val RELEASE_SAMPLES = 3
        /** Samples across each row and each column. */
        const val SAMPLES_ACROSS = 32

        /** The bars of [profile], a part of its length cut from each end; null when the profile tells nothing. */
        @JvmStatic fun measure(profile: FloatArray): Double? {
            val length = profile.size
            if (length == 0) return null
            val first = profile.indexOfFirst { it > BLACK_LUMA }
            // Black all through: a fade or a black screen
            if (first < 0) return null
            val last = profile.indexOfLast { it > BLACK_LUMA }
            val n = length.toDouble()
            val top = first / n
            val bottom = (length - 1 - last) / n
            if (max(top, bottom) > MAXIMUM_BAR || abs(top - bottom) > SYMMETRY) return null
            val bar = min(top, bottom)
            if (bar < MINIMUM_BAR) return 0.0
            // The picture starts with a clear edge after each bar
            val depth = max(1, ceil(EDGE_DEPTH * n).toInt())
            val start = (first until min(length, first + depth)).maxOf { profile[it] }
            val end = (max(0, last + 1 - depth)..last).maxOf { profile[it] }
            return if (start >= EDGE_LUMA && end >= EDGE_LUMA) bar else null
        }

        /** The cut part of [profile] ([inset] of its length from each end) is all at most [CONTENT_LUMA]. */
        @JvmStatic fun clear(profile: FloatArray, inset: Double): Boolean {
            val cut = min(profile.size / 2, (inset * profile.size).toInt())
            return (0 until cut).none { profile[it] > CONTENT_LUMA } &&
                (profile.size - cut until profile.size).none { profile[it] > CONTENT_LUMA }
        }

        /** The thickest cut of both ends of [profile] that is all at most [CONTENT_LUMA]; 0 below [MINIMUM_BAR]. */
        @JvmStatic fun free(profile: FloatArray): Double {
            val length = profile.size
            if (length == 0) return 0.0
            val top = profile.indexOfFirst { it > CONTENT_LUMA }.let { if (it < 0) length else it }
            val bottom = length - 1 - profile.indexOfLast { it > CONTENT_LUMA }
            val free = min(top, bottom).toDouble() / length
            return if (free < MINIMUM_BAR) 0.0 else min(free, MAXIMUM_BAR)
        }

        /**
         * The profiles of a picture copied as `0xAARRGGBB` [pixels] ([width] × [height], rows from the top): each row's brightest
         * luma (BT.709 weights of the encoded values, as the decoded luma plane DELOS for Apple reads) over its pixels, into
         * [into] (its length [height]); [rows] false reads each column's instead (length [width]).
         */
        @JvmStatic fun profile(pixels: IntArray, width: Int, height: Int, rows: Boolean, into: FloatArray = FloatArray(if (rows) height else width)): FloatArray {
            val count = if (rows) height else width
            val across = if (rows) width else height
            for (i in 0 until count) {
                var brightest = 0f
                for (j in 0 until across) {
                    val p = if (rows) pixels[i * width + j] else pixels[j * width + i]
                    val y = 0.2126f * ((p shr 16) and 0xFF) + 0.7152f * ((p shr 8) and 0xFF) + 0.0722f * (p and 0xFF)
                    if (y > brightest) brightest = y
                }
                into[i] = brightest / 255f
            }
            return into
        }
    }
}

/**
 * Ambient mode's letterbox trim as it is shown (#289; DELOS for Apple `LetterboxTrim`): it eases to each new [LetterboxDetector]
 * cut over [DURATION_MS] on CSS `ease` ([Motion.Ease]) from wherever it is, so the bars shrink away as the fill grows in, and the
 * picture grows back to its full size the same way. With reduced motion it is at once where it goes. Times in milliseconds.
 */
class LetterboxTrim {
    var target = LetterboxInset.NONE
        private set
    private var from = LetterboxInset.NONE
    /** When the movement to [target] started; null when it is there. */
    private var start: Long? = null

    /** Moves to [inset] from where it is shown at [now]. */
    fun move(inset: LetterboxInset, now: Long, reducedMotion: Boolean) {
        if (inset == target) return
        from = if (reducedMotion) inset else shown(now)
        target = inset
        start = if (reducedMotion) null else now
    }

    /** The cut shown at [now]. */
    fun shown(now: Long): LetterboxInset {
        val start = start ?: return target
        if (now - start >= DURATION_MS) return target
        val eased = Motion.Ease.transform(max(0L, now - start).toFloat() / DURATION_MS).toDouble()
        return LetterboxInset(from.vertical + (target.vertical - from.vertical) * eased,
            from.horizontal + (target.horizontal - from.horizontal) * eased)
    }

    /** Still on its way at [now]: the fill needs drawing again even without a new copy. */
    fun moving(now: Long): Boolean = start?.let { now - it < DURATION_MS } ?: false

    companion object {
        /** The interface's [Motion.RING]. */
        const val DURATION_MS = Motion.RING.toLong()
    }
}
