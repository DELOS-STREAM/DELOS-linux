package com.limelight.shell.screens

/**
 * The quality a Steam trailer plays at, on every platform (owner, 2026-12-04): the best variant from the start, whatever the
 * screen's size; only when the connection cannot keep up does it step down, one variant per stall and never back up. A stall
 * is the trailer running dry after it played (re-buffering that no seek and no step caused), or the part loaded ahead
 * draining below [RESUME_AHEAD_MS] after it once held that much.
 *
 * The trailer players (OverviewNativeVideo on Android and on the desktop) order their variants with [ladder], play [rung] of it
 * and feed their state to [update] whenever they read it; when it returns true they switch to the new [rung] at the position
 * they are at.
 */
internal class TrailerQuality {
    /** The variant playing: 0 is the best, each one after it a step down. */
    var rung = 0
        private set

    /** How many variants the trailer has; 1 (nothing to step down to) until the player knows them. */
    var rungs = 1
        set(value) {
            field = value.coerceAtLeast(1)
            rung = rung.coerceAtMost(field - 1)
        }

    /** The trailer has played since the start, the last seek or the last step: re-buffering now is a stall. */
    private var played = false

    /** The part loaded ahead has held [RESUME_AHEAD_MS] since then: draining below it is a stall. */
    private var filled = false

    /** A seek (or the start again): the re-buffering that follows is the jump's, not a stall, and the part ahead fills anew. */
    fun restart() {
        played = false
        filled = false
    }

    /**
     * The player's state now. [playing]: it plays; [buffering]: it waits for data while it should play (neither while paused);
     * [aheadMs]: what is loaded ahead of the position; [loadedToEnd]: the rest of the trailer is loaded. True when the trailer
     * stalled and stepped down: the player switches to [rung] where it is.
     */
    fun update(playing: Boolean, buffering: Boolean, aheadMs: Long, loadedToEnd: Boolean): Boolean {
        if (buffering) return played && stepDown()
        if (!playing) return false
        played = true
        if (loadedToEnd) return false
        if (aheadMs >= RESUME_AHEAD_MS) filled = true else if (filled) return stepDown()
        return false
    }

    private fun stepDown(): Boolean {
        if (rung >= rungs - 1) return false
        rung++
        restart()
        return true
    }

    companion object {
        /** Media3's DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS: what a trailer needs ahead to play on. */
        const val RESUME_AHEAD_MS = 5_000L

        /** [variants] best first: the most pixels, then the most bits per second. */
        fun <T> ladder(variants: Iterable<T>, pixels: (T) -> Long, bitrate: (T) -> Long): List<T> =
            variants.sortedWith(compareByDescending(pixels).thenByDescending(bitrate))
    }
}
