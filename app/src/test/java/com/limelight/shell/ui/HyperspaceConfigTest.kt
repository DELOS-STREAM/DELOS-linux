package com.limelight.shell.ui

import org.junit.Assert.assertTrue
import org.junit.Test

class HyperspaceConfigTest {
    @Test
    fun theWayIntoTheStreamKeepsItsOrder() {
        val c = HyperspaceConfig
        assertTrue(c.REDUCED_OPENING_MS in 1..c.OPENING_MS)
        assertTrue("the words are gone before the picture opens under them", c.INFO_FADE_END < c.OPENS_AT)
        assertTrue("the stream's picture stands still until it can be seen", c.STREAM_SETTLE_START <= c.OPENS_AT)
    }
}
