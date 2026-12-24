package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The interface's frame line of the diagnostic log ([FrameCount]). */
class FrameCountTest {
    private fun FrameCount.draw(ms: Int, times: Int) = repeat(times) { add(ms * 1_000_000L, 0) }

    @Test
    fun `late frames are counted against the display's own rate`() {
        val count = FrameCount()
        fun fill() { count.draw(6, 80); count.draw(12, 15); count.draw(300, 5) }
        fill()
        assertEquals("Interface frames: 100 at 120 Hz, median 6 ms, 95 % under 13 ms, over 8 ms: 20 %, unreported 0", count.take(120f))
        fill()
        assertEquals("Interface frames: 100 at 60 Hz, median 6 ms, 95 % under 13 ms, over 16 ms: 5 %, unreported 0", count.take(60f))
    }

    @Test
    fun `a line starts the count again and a few frames make none`() {
        val count = FrameCount()
        count.draw(6, 100)
        count.take(60f)
        count.draw(6, 10)
        assertNull(count.take(60f))
    }
}
