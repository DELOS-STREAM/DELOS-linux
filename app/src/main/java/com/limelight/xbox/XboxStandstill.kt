package com.limelight.xbox

/**
 * Tells a picture that stands still although pictures come. The decoder gets them and gives none back: its fault. Or the transport holds them back,
 * because after a loss no keyframe arrives whole: the connection's. A game that shows the same picture for long sends nothing and is neither.
 */
internal class XboxStandstill {
    private var stuck = 0
    private var waiting = 0
    private var givenBefore = 0
    private var decodedBefore = 0

    /**
     * After every second: [frames] whole pictures came in it; [given] came to the decoder and [decoded] out of it so far; [busy]: it still takes one.
     * Returns why the stream cannot go on, null while it can.
     */
    fun second(frames: Int, given: Int, busy: Boolean, decoded: Int): XboxFailure? {
        val got = given > givenBefore || busy
        if (decoded > decodedBefore) {
            stuck = 0
            waiting = 0
        } else if (frames > 0) if (got) stuck++ else waiting++
        givenBefore = given
        decodedBefore = decoded
        return if (stuck >= STUCK_SECONDS) XboxFailure.DECODER else if (waiting >= KEYFRAME_SECONDS) XboxFailure.CONNECTION_LOST else null
    }

    companion object {
        const val STUCK_SECONDS = 10
        /** Longer than any keyframe was waited for on a connection that still plays. */
        const val KEYFRAME_SECONDS = 15
    }
}
