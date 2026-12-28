package com.limelight.shell.xbox

import com.limelight.shell.xbox.GamePassCardFit.NONE
import com.limelight.shell.xbox.GamePassCardFit.Room
import com.limelight.shell.xbox.GamePassCardFit.Text
import com.limelight.shell.xbox.GamePassCardFit.Texts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GamePassCardFitTest {
    private val f = GamePassCardFit
    private val texts = Texts(name = Text(200f, 32f), plan = Text(190f, 27f), score = Text(110f, 28f), games = Text(100f, 28f), hours = Text(155f, 28f), go = Text(230f, 30f))

    private fun height(fit: GamePassCardFit.Fit): Float {
        val head = maxOf(f.PICTURE, 32f + if (fit.plan) f.LINE + 27f else 0f)
        return head + (if (fit.covers > 0) f.GAP + fit.cover.height else 0f) + f.GAP + 28f + (if (fit.bar) f.BAR_GAP + f.BAR else 0f) + f.GAP + 30f
    }

    @Test fun theUprightTileOfTheOdinShowsEverything() {
        assertEquals(GamePassCardFit.Fit(true, 3, f.tall(texts, Room(480f, 356f, false), 3).cover, score = true, games = true, hours = true, bar = true), f.tall(texts, Room(480f, 356f, false), 3))
    }

    @Test fun partsGiveWayInTheOwnersOrder() {
        val fits = (420 downTo 215).map { f.tall(texts, Room(440f, it.toFloat(), false), 3) to it }
        for ((fit, h) in fits) assertTrue("$h", height(fit) <= h - 2f * f.PAD + .1f)
        fits.map { it.first }.zipWithNext { more, less ->
            assertTrue("the bar first", more.bar || !less.bar)
            assertTrue(less.covers <= more.covers)
        }
        assertTrue("the covers fill the width on both sides", fits.first().first.let { it.covers * it.cover.width + (it.covers - 1) * f.COVER_GAP } == 440f - 2f * f.PAD)
        // The number of games goes before the hours
        val narrow = f.tall(texts, Room(340f, 356f, false), 3)
        assertFalse(narrow.games)
        assertTrue(narrow.hours && narrow.score)
    }

    @Test fun theLowTileIsAsWideAsWhatItShows() {
        val (small, narrow) = f.low(texts, 116f, 0)
        assertFalse("two lines only", small.plan || small.score)
        val (rich, wide) = f.low(texts, 176f, 2)
        assertTrue(rich.score && rich.hours && rich.plan)
        assertTrue(wide > narrow)
        assertTrue(f.low(texts.copy(name = Text(900f, 32f)), 116f, 0, text = 220f).second < 400f)
    }

    @Test fun whatTheServiceDidNotGiveTakesNoRoom() {
        val bare = Texts(name = Text(200f, 32f), plan = NONE, score = NONE, games = NONE, hours = NONE, go = Text(230f, 30f))
        val fit = f.tall(bare, Room(440f, 356f, false), 0)
        assertEquals(GamePassCardFit.Fit(false, 0, NONE, false, false, false, false), fit)
        assertFalse(f.low(bare, 176f, 0).first.score)
    }
}
