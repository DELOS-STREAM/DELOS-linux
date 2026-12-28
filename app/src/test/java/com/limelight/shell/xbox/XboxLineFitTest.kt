package com.limelight.shell.xbox

import com.limelight.shell.ui.CircleRowLayout
import com.limelight.shell.ui.StatusBarLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The consoles and the Game Pass tile in one line, from a phone's and the Thor's stage to an ultra-wide one. */
class XboxLineFitTest {
    private val gap = CircleRowLayout.GAP.gap
    private val edge = StatusBarLayout.edge(0f)
    private fun fit(count: Int, stage: Float = 1920f, item: Float = 220f, side: Float = 220f, tiles: List<Float> = GamePassCardFit.WIDTHS) =
        XboxLineFit.choose(List(count) { item }, gap, side, stage, 0f, 0f, tiles) to tiles

    @Test fun aFewConsolesAndTheTileAreOneGroupInTheMiddle() {
        for (count in 1..4) {
            val (fit, tiles) = fit(count)
            assertFalse(fit.scrolls)
            val left = fit.rowX + CircleRowLayout.logoStart(0f, 220f)
            val right = fit.tileX!! + tiles[fit.tile]
            assertEquals(1920f, left + right, .1f)
            assertTrue("clearly apart", fit.tileX!! - (left + count * 220f + (count - 1) * gap) > gap + 20f)
        }
    }

    @Test fun moreConsolesScrollBesideATileThatStands() {
        for (stage in listOf(1080f, 1440f, 1841f, 1920f, 2520f)) for (item in listOf(220f, 330f)) for (count in 2..12) {
            val (fit, tiles) = fit(count, stage, item, side = if (item > 220f) 120f else 220f)
            assertTrue("$stage $item $count", fit.tileX!! + tiles[fit.tile] <= stage - edge + .1f)
            if (fit.scrolls) {
                assertEquals(stage - edge, fit.tileX!! + tiles[fit.tile], .1f)
                assertTrue("nothing scrolls under the tile", fit.rowX + fit.rowWidth <= fit.tileX!! - XboxLineFit.CLEAR + .1f)
                assertTrue("$stage $item $count", fit.whole >= 1)
            }
        }
        // The last circle's ring stays in the scrolled area
        assertTrue(XboxLineFit.AIR - XboxLineFit.CLEAR > CircleRowLayout.LOOK.reach(CircleRowLayout.BIG_CIRCLE))
    }

    @Test fun withoutATileTheCirclesHaveTheWholeStage() {
        val (fit, _) = fit(2, tiles = emptyList())
        assertNull(fit.tileX)
        assertEquals(0f to 1920f, fit.rowX to fit.rowWidth)
    }
}
