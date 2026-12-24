package com.limelight.shell.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lists of the stream state never scroll: the grid's pages and its columns. */
class CompanionPagingTest {
    // ---- Pages of a grid ----

    @Test fun everythingThatFitsIsOnePageOfAsManyRowsAsItNeeds() {
        // The Thor's More page: 15 items in 3 columns are 5 rows of 112 with 18 between, 632 of the 696 there are
        assertEquals(GridPlan(rows = 5, perPage = 15, pages = 1), GridPaging.plan(height = 696f, rowHeight = 112f, gap = 18f, columns = 3, count = 15))
        // Few entries take few rows (they grow), and a row fits to the pixel
        assertEquals(GridPlan(2, 6, 1), GridPaging.plan(696f, 112f, 18f, 3, 5))
        assertEquals(GridPlan(3, 9, 1), GridPaging.plan(372f, 112f, 18f, 3, 9))
        assertEquals(GridPlan(2, 6, 2), GridPaging.plan(371f, 112f, 18f, 3, 9))
    }

    @Test fun aLongListIsPagedWithEveryEntryOnce() {
        // The lowest panel: 516 holds 4 rows
        for (count in listOf(13, 15, 24, 30, 31)) {
            val plan = GridPaging.plan(516f, 112f, 18f, 3, count)
            assertEquals(4, plan.rows)
            assertTrue(plan.pages > 1)
            assertEquals((0 until count).toList(), (0 until plan.pages).flatMap { plan.range(it, count) })
            assertTrue("no empty page of $count", (0 until plan.pages).none { plan.range(it, count).isEmpty() })
        }
    }

    @Test fun aRoomTooLowForARowStillShowsOne() {
        assertEquals(GridPlan(rows = 1, perPage = 3, pages = 4), GridPaging.plan(height = 70f, rowHeight = 112f, gap = 18f, columns = 3, count = 10))
        assertEquals(GridPlan(1, 2, 1), GridPaging.plan(516f, 112f, 18f, 2, 0))
    }

    @Test fun aLabelThatNeedsMoreRoomTakesAColumnAway() {
        assertEquals(3, GridPaging.columns(3) { true })
        assertEquals(2, GridPaging.columns(3) { it <= 2 })
        assertEquals("one column is the last there is", 1, GridPaging.columns(3) { false })
        assertEquals(2, GridPaging.plan(516f, 112f, 18f, 2, 15).columns)
    }
}
