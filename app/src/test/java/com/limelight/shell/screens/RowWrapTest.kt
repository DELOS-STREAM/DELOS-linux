package com.limelight.shell.screens

import com.limelight.shell.screens.RowWrap.Step.END
import com.limelight.shell.screens.RowWrap.Step.PASS
import com.limelight.shell.screens.RowWrap.Step.ROUND
import com.limelight.shell.screens.RowWrap.Step.STAY
import org.junit.Assert.assertEquals
import org.junit.Test

/** One press at an end of the library goes round once; a held one neither starts a second trip nor goes round again (owner, 2026-12-25). */
class RowWrapTest {
    private val last = 63
    private val wrap = RowWrap()

    @Test fun aHeldDirectionGoesRoundOnceAndRunsOnFromTheOtherEnd() {
        for ((direction, from, to) in listOf(Triple(-1, 0, last), Triple(1, last, 0))) {
            assertEquals(ROUND, wrap.onKey(direction, true, from, last))
            repeat(20) { assertEquals(STAY, wrap.onKey(direction, true, from, last)) }
            wrap.finished()
            assertEquals(PASS, wrap.onKey(direction, true, to, last))
            // The run comes to the end it started from: it stops there until the button is pressed anew
            repeat(5) { assertEquals(END, wrap.onKey(direction, true, from, last)) }
            assertEquals(PASS, wrap.onKey(direction, false, from, last))
            assertEquals(ROUND, wrap.onKey(direction, true, from, last))
            wrap.finished()
            wrap.onKey(direction, false, to, last)
        }
    }

    @Test fun nothingMovesTheFocusWhileTheRowGoesRound() {
        assertEquals(ROUND, wrap.onKey(-1, true, 0, last))
        assertEquals(STAY, wrap.onKey(-1, false, 0, last))
        assertEquals(STAY, wrap.onKey(1, true, 0, last))
        assertEquals(STAY, wrap.onKey(1, false, 0, last))
        wrap.finished()
        assertEquals(PASS, wrap.onKey(-1, true, last, last))
    }

    @Test fun stepsInsideTheRowAndASingleGameAreLeftToTheRow() {
        assertEquals(PASS, wrap.onKey(1, true, 0, last))
        assertEquals(PASS, wrap.onKey(1, true, 1, last))
        assertEquals(PASS, RowWrap().onKey(-1, true, 0, 0))
        assertEquals(PASS, RowWrap().onKey(1, true, 0, 0))
    }
}
