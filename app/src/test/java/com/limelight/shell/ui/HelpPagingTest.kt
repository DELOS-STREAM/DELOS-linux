package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** With reduced motion the help pages instead of travelling: a controller, which never focuses it, still reaches every line. */
class HelpPagingTest {
    @Test fun `pages reach the end and then the top`() {
        // A text 500 px longer than its view, pages of 200
        val positions = generateSequence(0) { HelpPaging.next(it, 500, 200) }.take(5).toList()
        assertEquals(listOf(0, 200, 400, 500, 0), positions)
    }

    @Test fun `a page never stands still`() {
        // A view smaller than both fades still moves on
        assertEquals(1, HelpPaging.next(0, 10, 0))
        assertEquals(10, HelpPaging.next(9, 10, -5))
    }

    @Test fun `a page rests as long as the animated help travels over it`() {
        // 20 stage px a second at 2 window px a stage px: 200 px is 5 s
        assertEquals(5000L, HelpPaging.rest(200, 2f))
        assertEquals(HelpPaging.travelMs(200, 2f).toLong(), HelpPaging.rest(200, 2f))
        // Never under 300 ms
        assertEquals(300L, HelpPaging.rest(1, 2f))
    }
}
