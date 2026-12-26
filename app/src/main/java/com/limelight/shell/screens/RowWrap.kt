package com.limelight.shell.screens

/**
 * Left on the library's first game goes round to the last one, right on the last one back to the first: once per press. A held direction
 * repeats its key many times a second, and every repeat used to start another trip round while the first still ran: the row crept along with
 * no cover focused until the button was let go (owner, 2026-12-25). Now the trip runs alone, a button still held then runs on from the
 * other end, and a run that reaches an end stops there: going round takes a new press.
 */
internal class RowWrap {
    enum class Step {
        /** The row's own focus step. */
        PASS,
        /** Nothing moves: a trip round still runs. */
        STAY,
        /** Nothing moves: a held direction has come to the end of the row. */
        END,
        /** Go round to the other end; [finished] when the focus is there. */
        ROUND,
    }

    private var held = 0
    private var running = false

    /** A left (-1) or right (1) key going [down] or up, with the focus on [index] of a row that ends at [last]. */
    fun onKey(direction: Int, down: Boolean, index: Int, last: Int): Step {
        if (!down) {
            if (held == direction) held = 0
            return if (running) Step.STAY else Step.PASS
        }
        val repeat = held == direction
        held = direction
        val atEnd = index == if (direction < 0) 0 else last
        return when {
            running -> Step.STAY
            !atEnd || last < 1 -> Step.PASS
            repeat -> Step.END
            else -> Step.ROUND.also { running = true }
        }
    }

    fun finished() { running = false }
}
