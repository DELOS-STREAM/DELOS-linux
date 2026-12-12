package com.limelight.utils

/**
 * Keeps rumble out of the rolling diagnostic log (docs/RUMBLE.md, "Rumble diagnostics"): a game sends a rumble value many times a
 * second, which pushed the stream's start out of the log. One gate per source (a gamepad, a vibrator output): the event that starts
 * a rumble (zero to non-zero) and the one that ends it (back to zero) keep their own line; the events in between are counted, and
 * while a rumble goes on a summary of them is due every [windowMs]. Not thread-safe: each source calls it from its own lock.
 */
class RumbleLogGate(private val windowMs: Long = WINDOW_MS) {
    private var on = false
    private var since = 0L
    private var count = 0
    private var max = 0

    /** Records one event of [level] (0 is off) at [nowMs]; true when it starts or ends a rumble, so its own line is logged. */
    fun record(nowMs: Long, level: Int): Boolean {
        val nowOn = level != 0
        if (nowOn == on) {
            if (nowOn) { count++; max = maxOf(max, level) }
            return false
        }
        on = nowOn
        if (nowOn) since = nowMs
        return true
    }

    /**
     * The summary of the events counted since the last line, or null: due [windowMs] after the last line while the rumble goes on,
     * and at once with [flush] (the event that ended it: [record] returned true; log the summary before that event's line).
     * Taking it starts a new window.
     */
    fun summary(nowMs: Long, flush: Boolean = false): String? {
        if (count == 0 || (!flush && nowMs - since < windowMs)) return null
        val text = "$count more event(s) in ${nowMs - since} ms, max $max"
        count = 0
        max = 0
        since = nowMs
        return text
    }

    companion object {
        const val WINDOW_MS = 5_000L
    }
}
