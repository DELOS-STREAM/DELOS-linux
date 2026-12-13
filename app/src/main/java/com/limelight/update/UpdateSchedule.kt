package com.limelight.update

/** When the updater speaks (docs/UPDATES.md "Schedule"); pure, the clock is passed in. */
object UpdateSchedule {
    /**
     * While the interface stays open, the check repeats after this time. The request carries the ETag of the last answer, so an
     * unchanged release costs GitHub's rate limit nothing (a 304).
     */
    const val RECHECK_WHILE_OPEN_MS = 15L * 60 * 1000

    /**
     * How long a check that wants to run at [now] waits, the last background check having started at [last] (0: none since the
     * interface opened): at once when that is [RECHECK_WHILE_OPEN_MS] or more ago (or the clock went back), else the rest of it.
     */
    fun nextCheckIn(now: Long, last: Long): Long {
        if (last <= 0L) return 0L
        val since = now - last
        return if (since !in 0 until RECHECK_WHILE_OPEN_MS) 0L else RECHECK_WHILE_OPEN_MS - since
    }

    /** "Later" hides the offer of one version for this time. */
    const val LATER_MS = 3L * 24 * 60 * 60 * 1000

    /** The time until which "Later" hides the offer pressed at [now]. */
    fun laterUntil(now: Long): Long = now + LATER_MS

    /**
     * Whether the offer of [tag] stays hidden: "Later" was pressed for this very tag ([laterTag]) and its time has not passed. A newer
     * tag is another version and shows at once. A [laterUntil] farther away than [LATER_MS] (the clock was set back) does not hide.
     */
    fun hidden(now: Long, tag: String, laterTag: String?, laterUntil: Long): Boolean =
        tag == laterTag && now < laterUntil && laterUntil - now <= LATER_MS
}
