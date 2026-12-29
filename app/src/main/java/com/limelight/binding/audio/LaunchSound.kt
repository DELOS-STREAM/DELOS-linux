package com.limelight.binding.audio

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The game is heard only when its picture is seen (owner, 2026-12-29): while a start's loader covers the stream its sound is silent, and it
 * rises with the opening. The one owner of that gain: a loader takes a [Hold], the stream's renderer follows it ([LaunchFade]). Only the
 * volume; decoding, buffers and the clock run as ever. The player's volume and DELOS's own sounds have nothing to do with it.
 */
object LaunchSound {
    /** A loader that is stopped from drawing (its window hidden) cannot open: after this long the sound is there whatever it does. */
    const val LONGEST_NS = 25_000_000_000L

    /** What a stream that ends still plays stays behind its loader; nothing of it is left after this. */
    const val ENDS_NS = 2_000_000_000L

    @Volatile private var hold: Hold? = null

    /** A start begins: silent from now on. A loader that was there before has no say any more. */
    fun hold(): Hold = Hold().also { hold = it }

    /** The gain now, 0 to 1; 1 without a loader. */
    fun gain(nowNs: Long): Float = hold?.gain(nowNs) ?: 1f

    /**
     * The gain at [opening], when the picture is seen from [from] on: silent until then, full at the end, and as much louder with every step.
     * Loudness goes with the amplitude to the power of .6 (Stevens), so half way it is half as loud: 10 dB below.
     */
    fun rise(opening: Float, from: Float): Float =
        if (opening.isNaN() || opening >= 1f) 1f else ((opening - from) / (1f - from)).coerceIn(0f, 1f).pow(1f / .6f)

    class Hold internal constructor() {
        @Volatile private var gain = 0f
        @Volatile private var untilNs = Long.MAX_VALUE

        /** The connection stands: from here on it cannot stay silent for ever. */
        fun connected(nowNs: Long) { if (untilNs == Long.MAX_VALUE) untilNs = nowNs + LONGEST_NS }

        fun opening(opening: Float, from: Float) { gain = maxOf(gain, rise(opening, from)) }

        /** The loader is gone, however it went. */
        fun full() { gain = 1f }

        /** The stream ends behind its loader. */
        fun ends(nowNs: Long) { untilNs = minOf(untilNs, nowNs + ENDS_NS) }

        internal fun gain(nowNs: Long): Float = if (nowNs - untilNs >= 0 && untilNs != Long.MAX_VALUE) 1f else gain
    }
}

/** Puts [LaunchSound]'s gain on a stream's samples, without a step that would click. One renderer's; its playing thread only. */
class LaunchFade {
    private var applied = Float.NaN

    /** [samples]: interleaved, changed in place. */
    fun apply(samples: ShortArray, channels: Int, rate: Int, nowNs: Long) {
        val wanted = LaunchSound.gain(nowNs)
        if (applied.isNaN()) applied = wanted
        if (applied == 1f && wanted == 1f) return
        val frames = samples.size / channels
        if (frames == 0) return
        if (applied == 0f && wanted == 0f) return samples.fill(0)
        val most = frames.toFloat() / (rate * SHORTEST_S)
        val from = applied
        val to = from + (wanted - from).coerceIn(-most, most)
        for (frame in 0 until frames) {
            val gain = from + (to - from) * (frame + 1) / frames
            for (i in frame * channels until (frame + 1) * channels) samples[i] = (samples[i] * gain).roundToInt().toShort()
        }
        applied = to
    }

    private companion object {
        /** From silent to full at the least: what has no opening comes softly too. */
        const val SHORTEST_S = .05f
    }
}
