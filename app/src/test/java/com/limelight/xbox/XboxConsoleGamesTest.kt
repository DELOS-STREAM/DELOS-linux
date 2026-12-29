package com.limelight.xbox

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What is installed on the consoles: asked for when a card opens, never taken for "not installed" without an answer. */
class XboxConsoleGamesTest {
    private val clock = FakeClock()
    private val asked = ArrayList<String>()
    private var answer: (String) -> Set<String> = { setOf("9NGAME1") }
    private val games = XboxLiveConsoleGames(CoroutineScope(Dispatchers.Unconfined), clock, XboxLog {}, Dispatchers.Unconfined) { asked += it; answer(it) }
    private fun installed(product: String, console: String = "A") = games.state.value.installed(console, product)

    @Test fun anAnswerSaysYesOrNoAndHoldsForAMinute() {
        assertEquals(XboxInstalled.UNKNOWN, installed("9NGAME1"))
        games.look(listOf("A"))
        assertEquals(listOf(XboxInstalled.YES, XboxInstalled.YES, XboxInstalled.NO), listOf("9NGAME1", "9ngame1", "9NOTHER").map { installed(it) })
        assertEquals("another console was not asked", XboxInstalled.UNKNOWN, installed("9NGAME1", "B"))
        games.look(listOf("A", "B"))
        assertEquals(listOf("A", "B"), asked)
        clock.sleep(XboxLiveConsoleGames.FRESH_MS)
        answer = { setOf("9NOTHER") }
        games.look(listOf("A"))
        assertEquals(listOf(XboxInstalled.NO, XboxInstalled.YES), listOf("9NGAME1", "9NOTHER").map { installed(it) })
    }

    @Test fun aConsoleThatDoesNotAnswerIsNotKnownAndAskedAgain() {
        games.look(listOf("A"))
        clock.sleep(XboxLiveConsoleGames.FRESH_MS)
        answer = { throw XboxException(XboxFailure.NO_NETWORK, "installed list") }
        games.look(listOf("A"))
        assertEquals("not the old answer, and no 'not installed'", XboxInstalled.UNKNOWN, installed("9NGAME1"))
        answer = { emptySet() }
        games.look(listOf("A"))
        assertEquals("at once at the next look", 3, asked.size)
        assertEquals(XboxInstalled.NO, installed("9NGAME1"))
        games.forget()
        assertTrue(games.state.value.isEmpty())
        games.look(listOf("A"))
        assertEquals("another account starts anew", 4, asked.size)
    }
}
