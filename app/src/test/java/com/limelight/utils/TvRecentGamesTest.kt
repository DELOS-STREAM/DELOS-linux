package com.limelight.utils

import com.limelight.utils.TvRecentGames.ArtSource
import com.limelight.utils.TvRecentGames.Program
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvRecentGamesTest {
    @Test fun aLaterStartWeighsMore() {
        val first = TvRecentGames.weight(1_765_000_000_000L)
        assertEquals(265_000_000, first)
        assertTrue(TvRecentGames.weight(1_765_000_001_000L) > first)
    }

    @Test fun onlyTheNewestGamesStay() {
        val programs = (1L..13L).map { Program(it, "$it", weight = (100 + it).toInt()) }.shuffled()
        val stale = TvRecentGames.stale(programs, null)
        assertEquals(setOf(1L, 2L, 3L), stale.map { it.id }.toSet())
    }

    @Test fun equalWeightsKeepTheNewerProgram() {
        // Two starts within the same second weigh the same; the program inserted later is the newer one
        val programs = (1L..11L).map { Program(it, "$it", weight = 500) }
        assertEquals(listOf(1L), TvRecentGames.stale(programs, null).map { it.id })
    }

    @Test fun gamesThePcNoLongerListsGoFirstAndDoNotCount() {
        val programs = (1L..11L).map { Program(it, "$it", weight = it.toInt()) }
        val stale = TvRecentGames.stale(programs, (1..11).map { "$it" }.toSet() - "11")
        // Game 11 left the library; the ten others now fit
        assertEquals(listOf(11L), stale.map { it.id })
    }

    @Test fun anEmptyConfirmedListEmptiesTheRow() {
        val programs = listOf(Program(1, "1", 1), Program(2, "2", 2))
        assertEquals(2, TvRecentGames.stale(programs, emptySet()).size)
    }

    @Test fun aShortRowStaysWhole() {
        assertTrue(TvRecentGames.stale(listOf(Program(1, "1", 1)), null).isEmpty())
    }

    @Test fun builtInArtWinsThenTheWideCoverThenThePoster() {
        assertEquals(ArtSource.BUNDLED_WIDE, TvRecentGames.artSource(bundled = true, hasWide = true, hasPoster = true))
        assertEquals(ArtSource.WIDE, TvRecentGames.artSource(bundled = false, hasWide = true, hasPoster = true))
        assertEquals(ArtSource.POSTER_CARD, TvRecentGames.artSource(bundled = false, hasWide = false, hasPoster = true))
        assertEquals(ArtSource.TITLE_CARD, TvRecentGames.artSource(bundled = false, hasWide = false, hasPoster = false))
    }
}
