package com.limelight.shell.screens

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * docs/DESIGN_SYSTEM.md L10: the start screens never scroll. The fit of the block on every shape (16:9 at 100 % keeping today's column,
 * its gaps tightened toward their floor) is [StartFitTest]'s; this checks what a compact stage's column holds.
 */
class StartBlockTest {
    @Test
    fun theCompactColumnHoldsTheNoticeUnderThePill() {
        // The scrolling column only shows what its children report: the notice 48 under a 76 px pill must be part of the pill's height,
        // else the viewport cuts it away; a standard stage keeps it hanging in the notice's room
        val notice = 51
        assertEquals(76 + 48 + notice, StartBlock.pillExtent(76, notice, 48, compact = true))
        assertEquals(76, StartBlock.pillExtent(76, notice, 48, compact = false))
    }
}
