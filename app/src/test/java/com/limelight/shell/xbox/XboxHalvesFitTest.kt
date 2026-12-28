package com.limelight.shell.xbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XboxHalvesFitTest {
    @Test
    fun `the switch keeps its air and gives way in height before it`() {
        val f = XboxSwitchFit
        assertEquals(46f, f.segment(140f, 27f), 0f)
        for (room in 85..98) assertTrue("$room", f.segment(room.toFloat(), 27f) + f.TRACK + 2f * f.AIR <= room)
        // Never lower than its text
        assertEquals(38f, f.segment(60f, 34f), 0f)
    }

    @Test
    fun `a circle that only peeks in shows no text`() {
        // 16:9, six consoles of 220 px, 64 apart, the first at the anchor
        val whole = (0..6).map { XboxRow.whole(100f + it * 284f, 220f, 1920f, 72f, 72f) }
        assertEquals(listOf(true, true, true, true, true, true, false), whole)
        assertFalse(XboxRow.whole(-120f, 220f, 1920f, 72f, 72f))
    }

    @Test
    fun `only an answer of the service says that there is no Game Pass`() {
        assertEquals(XboxPass.UNKNOWN, XboxPlayer("name").pass)
        assertEquals(XboxPass.NONE, XboxPlayer("name", subscribed = false).pass)
        assertEquals(XboxPass.ACTIVE, XboxPlayer("name", subscribed = true).pass)
    }
}
