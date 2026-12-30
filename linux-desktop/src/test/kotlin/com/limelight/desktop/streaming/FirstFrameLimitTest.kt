// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import kotlin.test.Test
import kotlin.test.assertEquals

/** A start's limit without a shown picture: decoding has it from the connection on, drawing only while the window could draw. */
class FirstFrameLimitTest {
    /** The first look, in ms after the start, at which it is over; null: not within [until]. */
    private fun overAt(until: Long = 60_000, decoded: (Long) -> Boolean, drawing: (Long) -> Boolean): Long? {
        val limit = FirstFrameLimit(10_000, 1_000)
        return (250L..until step 250).firstOrNull { limit.over(1_000 + it, decoded(it), drawing(it)) }
    }

    @Test fun nothingDecodedIsOverInTimeWhereverTheWindowIs() {
        for (front in listOf(true, false)) assertEquals(10_000, overAt(decoded = { false }, drawing = { front }))
    }

    @Test fun timeInWhichTheWindowCannotDrawDoesNotCount() {
        assertEquals(null, overAt(decoded = { true }, drawing = { false }))
        assertEquals(25_000, overAt(decoded = { true }, drawing = { it <= 5_000 || it > 20_000 }))
    }

    @Test fun aLatePictureHasItsOwnTimeToBeDrawn() {
        assertEquals(19_500, overAt(decoded = { it > 9_500 }, drawing = { true }))
    }

    @Test fun aComputerThatSleptIsNotOver() {
        val limit = FirstFrameLimit(10_000, 0)
        limit.over(250, decoded = true, drawing = true)
        assertEquals(false, limit.over(3_600_000, decoded = true, drawing = true))
    }
}
