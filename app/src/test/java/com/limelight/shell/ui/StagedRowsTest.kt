package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** How a settings list's rows come in ([StagedRows]): never all in one frame, and where the focus goes at once. */
class StagedRowsTest {
    /** The frames until all of [count] rows are laid out. */
    private fun frames(count: Int, first: Int, tv: Boolean): Int {
        val start = StagedRows.start(first, tv)
        var shown = start
        var frames = 0
        while (shown < count) {
            frames += StagedRows.wait(shown, start, tv)
            shown++
        }
        return frames
    }

    @Test
    fun aTabTakesOneRowAFrameFromItsFirst() {
        assertEquals(19, frames(count = 20, first = 0, tv = false))
        assertEquals(19, frames(count = 20, first = -1, tv = false))
    }

    /** Opened from the search further down: the row and the screen under it are there in the first frame, so the list stops where it always does. */
    @Test
    fun aListOpenedFurtherDownHasTheScreenAroundItsRow() {
        assertEquals(12 + 1 + StagedRows.SCREEN, StagedRows.start(first = 12, tv = false))
    }

    /** A TV rests once, after its first screen. */
    @Test
    fun aTvRestsBeforeWhatLiesUnderTheScreen() {
        assertEquals(13, StagedRows.start(first = 12, tv = true))
        assertEquals(18 + StagedRows.REST, frames(count = 20, first = 0, tv = true))
        assertEquals(StagedRows.SCREEN - 1, frames(count = StagedRows.SCREEN, first = 0, tv = true))
    }
}
