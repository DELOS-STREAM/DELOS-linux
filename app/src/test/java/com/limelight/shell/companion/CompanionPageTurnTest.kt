package com.limelight.shell.companion

import androidx.compose.runtime.Composable
import com.limelight.shell.data.Playtime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What turns the companion's page: every frame of a turn takes one from the main display (issue #329). */
class CompanionPageTurnTest {
    private fun game(key: String) = GamePage(
        CompanionGame(
            key, key, running = false, otherRunning = null, logo = null, year = null, studio = null, rating = null, summary = null,
            genres = emptyList(), completionSeconds = null, hdr = null, playtime = Playtime.NONE, onAction = {},
        ),
    )

    private class Other(override val key: String) : CompanionPage {
        override val priority = 0
        @Composable override fun Content() = Unit
    }

    @Test fun theNextGameDoesNotTurnThePageAndEveryOtherPageDoes() {
        assertNotEquals(game("a").key, game("b").key)
        assertEquals(CompanionPageTurn.keyOf(game("a")), CompanionPageTurn.keyOf(game("b")))
        val others = listOf(Other("clock"), Other("help/one"), Other("help/two"), game("a"))
        assertEquals(others.size, others.map(CompanionPageTurn::keyOf).toSet().size)
    }

    /** On a black panel the edge must never be seen (owner, 2026-12-23): the texts stay inside the place they come to rest in. */
    @Test fun theNextGameArrivesFromItsSideWithoutReachingTheEdge() {
        for (side in -1..1) {
            val looks = (0..100).map { CompanionArrival.at(it / 100f, side) }
            for (look in looks) {
                val half = look.scale / 2f
                assertTrue("reaches out of its place", look.shift - half >= -.5f - 1e-4f && look.shift + half <= .5f + 1e-4f)
            }
            assertTrue(looks.first().shift * side >= 0f && (side == 0 || looks.first().shift != 0f))
            assertTrue("dark at first", looks.first().alpha < .3f)
            assertEquals(looks.map { it.alpha }.sorted(), looks.map { it.alpha })
            assertEquals(1f, looks.last().alpha, 1e-3f); assertEquals(1f, looks.last().scale, 1e-3f); assertEquals(0f, looks.last().shift, 1e-3f)
        }
    }
}
