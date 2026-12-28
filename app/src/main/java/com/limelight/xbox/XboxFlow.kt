package com.limelight.xbox

/**
 * Where a stream's pictures go, second by second: how many the console sent whole, how many the decoder gave back and how many were shown, with
 * what could hold them up in between. It tells a console that sends fewer from a device that is behind.
 */
internal class XboxFlow {
    /** One second: whole pictures that arrived, came out of the decoder, were shown. */
    private class Second(val arrived: Int, val decoded: Int, val shown: Int)

    private val seconds = ArrayDeque<Second>()
    private var first = 1
    private var before = intArrayOf(0, 0)
    private var behind = 0
    private var refused = 0
    private var queue = 0
    private var held = 0
    private var gap = 0

    /** Takes [second] and what the decoder has [decoded] and [shown] since the start; every tenth time a line for the log. */
    fun add(second: XboxSecond, decoded: Int, shown: Int, decodeMs: Int): String? {
        // The decoder counts on threads of its own: a figure read in the middle may be one lower than the last
        seconds += Second(second.frames, (decoded - before[0]).coerceAtLeast(0), (shown - before[1]).coerceAtLeast(0))
        before = intArrayOf(maxOf(decoded, before[0]), maxOf(shown, before[1]))
        if (seconds.size > KEPT) { seconds.removeFirst(); first++ }
        queue = maxOf(queue, second.queueMost)
        held = maxOf(held, second.submitMostMs)
        gap = maxOf(gap, second.gapMostMs)
        if (second.number % WINDOW != 0) return null
        val window = seconds.takeLast(WINDOW)
        fun mean(of: (Second) -> Int) = XboxReport.rounded(window.sumOf(of).toDouble() / window.size)
        val line = "flow ${second.number}: a second ${mean { it.arrived }} arrived, ${mean { it.decoded }} decoded, ${mean { it.shown }} shown; " +
            "at most $queue waiting, held $held ms, $gap ms apart by the console's clock; " +
            "${second.behindTotal - behind} times behind, ${second.refusedTotal - refused} refused; decoding $decodeMs ms"
        behind = second.behindTotal
        refused = second.refusedTotal
        queue = 0
        held = 0
        gap = 0
        return line
    }

    /** Every second kept, a minute in a line. */
    fun lines(): List<String> = seconds.chunked(60).mapIndexed { i, minute ->
        "from second ${first + i * 60} (arrived/decoded/shown): " + minute.joinToString(" ") { "${it.arrived}/${it.decoded}/${it.shown}" }
    }

    private companion object {
        const val WINDOW = 10
        const val KEPT = 3600
    }
}
