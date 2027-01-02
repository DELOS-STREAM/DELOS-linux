package com.limelight.binding.audio

import com.limelight.LimeLog
import kotlin.math.max
import kotlin.math.min

/**
 * The sound to hold back while the network pauses again and again (a radio that leaves the Wi-Fi channel about once a second to scan; the
 * sound of the pause then comes at once). The usual room is shorter than such a burst, so its end was thrown away and the next pause was
 * heard as a gap, every time. Once pauses repeat, as much sound as the longest one lasts is kept waiting, which covers the ones that
 * follow; when they stop, the room goes back and [AudioCatchUp] takes the sound out. A single pause changes nothing.
 *
 * Not thread-safe. The same rules as AudioStalls.swift of DELOS for Apple.
 */
class AudioStalls {
    private class Pause(val at: Long, val ms: Int)

    private var last = NEVER
    private var pending = 0
    private val pauses = ArrayDeque<Pause>()

    /** The sound to keep waiting, in milliseconds; 0 while the network is steady. */
    var reserveMs = 0
        private set

    /**
     * The next packet is taken at [nowMs], with [pendingMs] of sound in the queue behind it. An output whose write blocks takes the packets
     * at its own pace and plays from that queue through a pause: nothing came since the last packet when the queue got shorter.
     * True when [reserveMs] changed.
     */
    fun packet(nowMs: Long, pendingMs: Int = 0): Boolean {
        val came = pendingMs >= pending
        pending = pendingMs
        if (!came) return false
        val gap = if (last == NEVER) 0L else nowMs - last
        last = nowMs
        val before = reserveMs
        if (gap in PAUSES_MS) {
            pauses.removeAll { nowMs - it.at > WITHIN_MS }
            pauses += Pause(nowMs, gap.toInt())
            if (pauses.size >= REPEATS) reserveMs = max(reserveMs, min(MOST_MS, pauses.maxOf { it.ms } + 10))
        } else if (reserveMs > 0 && nowMs - pauses.last().at > QUIET_MS) {
            reserveMs = 0
            pauses.clear()
        }
        return reserveMs != before
    }

    companion object {
        /** What may come at once on top of the sound kept waiting. */
        const val BURST_MS = 20
        /** Shorter pauses fit the output's usual room; a longer one is an outage no reserve would cover. */
        private val PAUSES_MS = 40L..200L
        private const val REPEATS = 3
        private const val WITHIN_MS = 10_000L
        private const val QUIET_MS = 30_000L
        private const val MOST_MS = 150
        private const val NEVER = Long.MIN_VALUE
    }
}

/** How much of a stream's sound waits in front of its output, whichever that is. Used by the thread that plays the packets. */
class AudioBacklog(rate: Int, channels: Int) {
    private val catchUp = AudioCatchUp(AudioCatchUp.KEEP_MS, rate, channels)
    private val stalls = AudioStalls()
    private var roomMs = ROOM_MS

    /** Whether the packet taken at [nowMs] is played; false when [pendingMs] behind it in the core's queue are too much, and it is left out. */
    fun takes(pendingMs: Int, nowMs: Long): Boolean {
        if (stalls.packet(nowMs, pendingMs)) {
            catchUp.keepMs = max(AudioCatchUp.KEEP_MS, stalls.reserveMs.toFloat())
            LimeLog.info(if (stalls.reserveMs > 0) "Stream audio: the network pauses again and again, ${stalls.reserveMs} ms are kept waiting" else "Stream audio: the network is steady again")
        }
        val wanted = max(ROOM_MS, stalls.reserveMs + AudioStalls.BURST_MS)
        // Less room only once the catch-up has taken the sound out: nothing is cut off
        if (wanted > roomMs || pendingMs < wanted) roomMs = wanted
        return pendingMs < roomMs
    }

    /**
     * The packet [samples] as it should be played. [backlogMs] is what [AudioCatchUp.play] takes sound out of, [waitingMs] the least
     * sound the output itself still had, both negative when unknown; [blockMs] is what the output takes at once.
     */
    fun play(samples: ShortArray, backlogMs: Float, waitingMs: Float, blockMs: Float, ranDry: Boolean, nowMs: Long): ShortArray {
        val played = catchUp.refill(catchUp.play(samples, backlogMs, ranDry, nowMs), waitingMs, blockMs + 1, nowMs)
        val caughtUp = catchUp.takeFinishedMs()
        if (caughtUp > 0) LimeLog.info("Stream audio: caught up $caughtUp ms that a stall had left waiting")
        return played
    }

    private companion object {
        /** The most sound that waits in the core's queue before a packet is left out. */
        const val ROOM_MS = 40
    }
}
