package com.limelight.binding.audio

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Lets the sound catch up after a stall. Playback and network run at the same speed, so the sound that piles up behind a Wi-Fi
 * hiccup would stay waiting, and the sound would stay late, until the clocks drift apart. While even the *lowest* backlog of the last
 * [FIRST_WINDOW_MS] is well above [keepMs], this shortens packets by 2 to 5 ms with a crossfade between two similar places,
 * at most one every [CUT_GAP_MS], which speeds the sound up by about 3 % without changing its pitch.
 *
 * A stream without a backlog is never touched. If the sound runs dry after a cut, the network needs that backlog: the next window is
 * [WINDOW_GROWTH] times as long, and after the third time this stream is left alone.
 *
 * Used by the thread that plays the packets; not thread-safe. The same rules as AudioCatchUp.swift of DELOS for Apple.
 */
class AudioCatchUp(keepMs: Float, private val rate: Int, private val channels: Int) {
    /** The backlog that stays, in milliseconds. Less than before: the network no longer needs what made the windows longer. */
    var keepMs = keepMs
        set(value) {
            if (value < field) windowMs = FIRST_WINDOW_MS
            field = value
        }
    private var windowMs = FIRST_WINDOW_MS
    private var highSinceMs = NEVER
    private var lowestMs = 0f
    private var toRemoveMs = 0f
    private var lastCutMs = 0L
    private var cutSinceDry = false

    private var removedMs = 0f
    private var finishedMs = 0f
    private var lastAddedMs = -2 * CUT_GAP_MS

    /** For the log: the milliseconds a catch-up that has just ended took out of the sound, once; 0 otherwise. */
    fun takeFinishedMs(): Int = finishedMs.toInt().also { finishedMs = 0f }

    /**
     * The packet [samples] (interleaved) as it should be played: itself, or a shorter copy. [backlogMs] is the least sound that waited
     * behind the output since the last packet, negative when unknown; [ranDry] whether the output ran out of sound since then.
     */
    fun play(samples: ShortArray, backlogMs: Float, ranDry: Boolean, nowMs: Long): ShortArray {
        if (ranDry) {
            if (cutSinceDry) windowMs *= WINDOW_GROWTH
            cutSinceDry = false
            settle()
            return samples
        }
        if (backlogMs < 0 || windowMs > LONGEST_WINDOW_MS) return samples
        if (backlogMs < if (toRemoveMs > 0) keepMs else keepMs + START_ABOVE_MS) {
            settle()
            return samples
        }
        if (highSinceMs == NEVER) { highSinceMs = nowMs; lowestMs = backlogMs }
        lowestMs = min(lowestMs, backlogMs)
        if (toRemoveMs <= 0) {
            if (nowMs - highSinceMs < windowMs) return samples
            toRemoveMs = lowestMs - keepMs
            lastCutMs = nowMs - CUT_GAP_MS
        }
        val sinceCut = nowMs - lastCutMs
        if (sinceCut < CUT_GAP_MS) return samples
        val cut = AudioCut.find(samples, rate, channels, toRemoveMs)
        if (cut == null) { settle(); return samples }
        if (cut.likeness < ALIKE && sinceCut < 2 * CUT_GAP_MS) return samples
        toRemoveMs -= cut.frames * 1000f / rate
        removedMs += cut.frames * 1000f / rate
        lastCutMs = nowMs
        cutSinceDry = true
        return AudioCut.apply(samples, channels, cut)
    }

    /**
     * The other way round: the sound runs dry a little again and again, because this device's clock runs faster than the PC's (by 0.2 %: many
     * gaps a second, each a fraction of a millisecond) or the packets come a little unevenly. The packet [samples] comes back 2 to 5 ms
     * longer, with the same crossfade, at most one every [CUT_GAP_MS], until [scarceMs] wait again: one block of the output and a little
     * more, so that a packet which comes just after the output asked is still there in time. [backlogMs] is negative when unknown.
     */
    fun refill(samples: ShortArray, backlogMs: Float, scarceMs: Float, nowMs: Long): ShortArray {
        val sinceAdded = nowMs - lastAddedMs
        if (backlogMs < 0 || backlogMs >= scarceMs || sinceAdded < CUT_GAP_MS) return samples
        val place = AudioCut.find(samples, rate, channels, 5f)
        if (place == null || (place.likeness < ALIKE && sinceAdded < 2 * CUT_GAP_MS)) return samples
        lastAddedMs = nowMs
        return AudioCut.add(samples, channels, place)
    }

    private fun settle() {
        highSinceMs = NEVER
        toRemoveMs = 0f
        finishedMs += removedMs
        removedMs = 0f
    }

    companion object {
        /** What a PC stream keeps waiting, in milliseconds. */
        const val KEEP_MS = 10f
        private const val START_ABOVE_MS = 10f
        private const val FIRST_WINDOW_MS = 2_000L
        private const val WINDOW_GROWTH = 8
        private const val LONGEST_WINDOW_MS = 130_000L
        private const val CUT_GAP_MS = 80L
        private const val ALIKE = .7f
        private const val NEVER = Long.MIN_VALUE
    }
}

/** Shortens a packet: [frames] are left out behind its start, [fade] frames long the start fades into what follows them; [add] lengthens it. */
internal class AudioCut(val frames: Int, val fade: Int, val likeness: Float) {
    companion object {
        private const val SHORTEST_MS = 2
        private const val LONGEST_MS = 5
        private const val FADE_MS = 2
        /** Mean square of a sample below which any cut is inaudible (about -50 dB). */
        private const val QUIET = 10_000f

        /** The best place to leave out 2 to 5 ms, at most [mostMs], of [samples]; null when the packet or [mostMs] is too short. */
        fun find(samples: ShortArray, rate: Int, channels: Int, mostMs: Float): AudioCut? {
            val total = samples.size / channels
            val fade = rate * FADE_MS / 1000
            val shortest = rate * SHORTEST_MS / 1000
            val longest = minOf(rate * LONGEST_MS / 1000, total - fade, (mostMs * rate / 1000).toInt())
            if (longest < shortest) return null
            val span = fade * channels
            var start = 0f
            for (i in 0 until span) start += samples[i].toFloat() * samples[i]
            var best = shortest
            var bestLikeness = -1f
            for (lag in shortest..longest step 2) {
                var both = 0f
                var later = 0f
                for (i in 0 until span) {
                    val b = samples[lag * channels + i].toFloat()
                    both += samples[i] * b
                    later += b * b
                }
                val likeness = if (max(start, later) < QUIET * span) 1f else both / sqrt(max(1f, start) * max(1f, later))
                if (likeness > bestLikeness) { best = lag; bestLikeness = likeness }
            }
            return AudioCut(best, fade, bestLikeness)
        }

        fun apply(samples: ShortArray, channels: Int, cut: AudioCut): ShortArray {
            val left = cut.frames * channels
            val out = samples.copyOfRange(left, samples.size)
            for (frame in 0 until cut.fade) {
                val into = (frame + .5f) / cut.fade
                for (c in 0 until channels) {
                    val i = frame * channels + c
                    out[i] = (samples[i] * (1 - into) + samples[left + i] * into).toInt().toShort()
                }
            }
            return out
        }

        /** Plays the packet's first [AudioCut.frames] twice: after them it fades back to its start, and its length grows by them. */
        fun add(samples: ShortArray, channels: Int, cut: AudioCut): ShortArray {
            val more = cut.frames * channels
            val out = samples.copyOf(samples.size + more)
            samples.copyInto(out, more)
            for (frame in 0 until cut.fade) {
                val into = (frame + .5f) / cut.fade
                for (c in 0 until channels) {
                    val i = frame * channels + c
                    out[more + i] = (samples[more + i] * (1 - into) + samples[i] * into).toInt().toShort()
                }
            }
            return out
        }
    }
}
