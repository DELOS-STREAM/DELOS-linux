package com.limelight.xbox

/**
 * The plan's hours while a game of the cloud is played: what Microsoft said last, less what was played since. An answer says when Microsoft last
 * counted ([CloudTime.countedAt]), so one that does not know this stream yet never sets the time back. The main thread's.
 *
 * [known]: the library's hours as the stream begins. [played]: for how long this stream has shown its picture, in ms. [ask] fetches Microsoft's
 * answer for [take]; [ended] gets what is left once the stream is over.
 */
internal class XboxHours(
    known: CloudTime?, private val played: () -> Long, private val clock: () -> Long, private val wall: () -> Long,
    private val ask: (XboxHours) -> Unit, private val ended: (CloudTime?) -> Unit,
) {
    private var base = known
    /** How much had been played when [base] was right. */
    private var from = 0L
    private var askedAt: Long? = null
    private var over = false

    private fun leftMs(): Long? = base?.takeUnless { it.unlimited }?.let { (it.leftSeconds * 1000L - (played() - from)).coerceAtLeast(0) }

    /** What is left now; null when it is not known or the plan has no limit. */
    val time: CloudTime? get() = leftMs()?.let { base?.leaving((it / 1000).toInt()) }

    /** In how many ms [time] shows another minute; null when it never will by itself. */
    val untilNextMinute: Long? get() = leftMs()?.takeIf { it > 0 }?.let { it % 60_000 + 1 }

    /** The player looks at it: Microsoft is asked, unless it was within [ASK_MS]. */
    fun look() {
        val now = clock()
        if (over || askedAt?.let { now - it < ASK_MS } == true) return
        askedAt = now
        ask(this)
    }

    /** Microsoft's [answer]; null: it names no hours for this account. A call without an answer brings nothing here, and the count goes on. False: DELOS's own count stays. */
    fun take(answer: CloudTime?): Boolean {
        if (over || answer != null && answer.knowsNoMoreThan(time, base)) return false
        val now = played()
        base = answer
        // Counted before this stream, all of it is still to come off; the device's own clock may be wrong by any amount
        from = answer?.countedAt?.let { now - (wall() - it * 1000).coerceIn(0, now) } ?: now
        return true
    }

    /** The stream is over; only the first call counts. */
    fun end() {
        if (over) return
        over = true
        ended(time)
    }

    companion object {
        const val ASK_MS = 3 * 60_000L

        /** Whether this answer is the one [counted] was worked out from ([of]): Microsoft has not counted what was played since. */
        fun CloudTime.knowsNoMoreThan(counted: CloudTime?, of: CloudTime? = counted): Boolean =
            counted != null && of != null && !unlimited && countedAt == of.countedAt && leftSeconds >= counted.leftSeconds
    }
}
