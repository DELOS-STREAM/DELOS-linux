package com.limelight.shell.xbox

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.limelight.xbox.CloudAccess
import com.limelight.xbox.CloudDetails
import com.limelight.xbox.CloudFacts
import com.limelight.xbox.CloudGame
import com.limelight.xbox.CloudLibrary
import com.limelight.xbox.CloudPicture
import com.limelight.xbox.CloudPlayTime
import com.limelight.xbox.CloudPlayed
import com.limelight.xbox.CloudRunning
import com.limelight.xbox.CloudTime
import com.limelight.xbox.XboxFailure
import com.limelight.xbox.XboxLibrary
import com.limelight.xbox.XboxOffering
import com.limelight.xbox.XboxTarget
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private fun game(id: String, playable: Boolean = true) = CloudGame(id, XboxTarget(XboxOffering.CLOUD, id), "Game $id", playable)

/** What the cloud's page keeps, and when a change of the library may move something under the player's hand. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class XboxCloudStateTest {
    private class Library(now: CloudLibrary) : XboxLibrary {
        override val state = MutableStateFlow(now)
        override val playedChanges = MutableStateFlow(0)
        override fun shown() = Unit
        override fun glance() = Unit
        override fun refresh() = Unit
        override fun visible(ids: List<String>) = Unit
        override fun kept(address: String, kind: CloudPicture) = null
        override suspend fun picture(address: String, kind: CloudPicture) = null
        override suspend fun details(id: String): CloudDetails? = null
        override suspend fun facts(id: String, early: (CloudFacts?) -> Unit): CloudFacts? = null
        override fun played(id: String): CloudPlayTime? = null
        override suspend fun wait(id: String): Int? = null
        override suspend fun running(): CloudRunning? = null
        override suspend fun endRunning() = true
        override suspend fun picturesSize() = 0L
        override suspend fun deletePictures() = Unit
    }

    private val first = CloudLibrary(games = listOf(game("a"), game("b"), game("c")), new = listOf("b"))

    private fun state(now: CloudLibrary = first) =
        XboxCloudState(Library(now), XboxCloudColumns(ApplicationProvider.getApplicationContext<Context>()), Locale.ENGLISH)

    private fun XboxCloudState.shown() = page.games.joinToString("") { it.id }

    @Test fun aChangeWaitsUntilThePlayerIsAtTheTop() = runBlocking {
        val state = state()
        val before = state.page
        state.take(first.copy(games = first.games + game("d"))) { false }
        assertEquals("abc", state.shown())
        assertTrue("the bar tells of it", state.changes.any)
        state.settle()
        assertEquals("abcd", state.shown())
        assertFalse(state.changes.any)
        assertTrue("another list is another page", state.page.number != before.number)
    }

    @Test fun atTheTopItComesAtOnceAndTheSameGamesNeverTurnThePage() = runBlocking {
        val state = state()
        state.take(first.copy(games = first.games.drop(1))) { true }
        assertEquals("bc", state.shown())
        val page = state.page.number
        state.take(state.catalog.library.copy(time = CloudTime(10, 900))) { true }
        assertEquals(page, state.page.number)
    }

    @Test fun theSameGamesInTheSamePlacesShowWhatIsNewAboutThem() = runBlocking {
        val state = state(first.copy(recent = listOf(CloudPlayed("a", 9), CloudPlayed("b", 5))))
        state.recent = 1
        val page = state.page.number
        val next = state.catalog.library.copy(games = first.games.map { it.copy(cover = "new") })
        state.take(next) { true }
        assertEquals(page, state.page.number)
        assertEquals(listOf("new"), state.page.games.map { it.cover }.distinct())
        state.take(next.copy(recent = listOf(CloudPlayed("c", 20)) + next.recent)) { true }
        assertEquals("the box stays on its game", "b", state.catalog.recentGames[state.recent].id)
    }

    @Test fun anotherAccountStartsAnew() {
        val library = Library(first)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val state = XboxCloudState.of(context, library, Locale.ENGLISH)
        state.filter { it.copy(everything = true) }
        assertTrue(state === XboxCloudState.of(context, library, Locale.ENGLISH))
        library.state.value = CloudLibrary()
        assertTrue("signed out", XboxCloudState.of(context, library, Locale.ENGLISH).filter.plain)
    }

    @Test fun aChangeOfTheFilterBringsWhatWaited() = runBlocking {
        val state = state()
        state.take(first.copy(games = first.games + game("d", playable = false))) { false }
        state.filter { it.copy(everything = true) }
        assertEquals("abcd", state.shown())
    }

    @Test fun nothingSettlesUnderAnOpenInfo() = runBlocking {
        val state = state()
        val more = first.copy(games = first.games + game("d"))
        state.info = state.page.games[0]
        state.take(more) { true }
        state.settle()
        assertEquals("abc", state.shown())
        state.info = null
        state.settle()
        assertEquals("abcd", state.shown())
    }

    @Test fun anotherShelfWithAWaitingChangeStillSlidesAndKeepsItsPlace() = runBlocking {
        val state = state()
        state.take(first.copy(games = first.games + game("d"))) { false }
        state.filter(travel = 1, scroll = 40) { it.copy(shelf = CloudShelf.NEW) }
        assertEquals("b", state.shown())
        assertEquals(1 to 40, state.page.travel to state.page.grid.firstVisibleItemScrollOffset)
    }

    @Test fun aShelfWithoutAGameToPlayGivesWayToAllOfThem() {
        val state = state(first.copy(games = first.games + game("d", playable = false), leaving = listOf("d")))
        state.filter { it.copy(everything = true, shelf = CloudShelf.LEAVING) }
        assertEquals("d", state.shown())
        state.filter { it.copy(everything = false) }
        assertEquals(CloudShelf.ALL, state.filter.shelf)
        assertEquals("abc", state.shown())
    }

    @Test fun aShelfThatIsGoneGivesAllGames() = runBlocking {
        val state = state()
        state.filter { it.copy(shelf = CloudShelf.NEW) }
        assertEquals("b", state.shown())
        state.take(first.copy(new = emptyList())) { true }
        assertEquals(CloudShelf.ALL, state.filter.shelf)
        assertEquals("abc", state.shown())
    }

    @Test fun theFocusStaysOnItsGameWhileTheListHasIt() {
        val state = state()
        state.focused = "b"
        state.filter { it.copy(shelf = CloudShelf.NEW) }
        assertEquals("b", state.focused)
        state.focused = "c"
        state.filter { it.copy(shelf = CloudShelf.ALL) }
        state.filter { it.copy(shelf = CloudShelf.NEW) }
        assertEquals("b", state.focused)
    }

    @Test fun theSearchLooksEverywhereAndGivesTheListBack() {
        val state = state(first.copy(games = first.games + game("d", playable = false)))
        state.search("game d")
        assertEquals("d", state.shown())
        state.search(null)
        assertEquals("abc", state.shown())
    }

    @Test fun writingFindsTheSameAndAClosedSearchStaysClosed() = kotlinx.coroutines.runBlocking {
        val state = state(first.copy(games = first.games + game("d", playable = false)))
        state.look("game d")
        assertEquals("nobody looks for anything", "abc", state.shown())
        state.search("")
        state.look("game d")
        assertEquals("d", state.shown())
    }

    @Test fun theLaterOfBothTimesIsWhenItWasPlayed() {
        val state = state(first.copy(recent = listOf(CloudPlayed("a", 50))))
        assertEquals(50L, state.lastPlayed("a", null))
        assertEquals(80L, state.lastPlayed("a", CloudPlayTime(1, 80)))
        assertEquals(20L, state.lastPlayed("b", CloudPlayTime(1, 20)))
        assertNull(state.lastPlayed("c", null))
    }
}

/** What the start card says of a start: the strongest reason first. */
class CloudStartTest {
    private val hours = CloudLibrary(games = listOf(game("a")), time = CloudTime(60, 900))

    @Test fun theStrongestReasonIsTold() {
        val a = game("a")
        val other = CloudAnswer(CloudRunning(game("b")), 5)
        val free = CloudRunning(null, 0)
        val none = hours.copy(time = CloudTime(0, 900))
        assertEquals(CloudStart.OUTSIDE, CloudStart.of(a.copy(playable = false), none, other))
        assertEquals(CloudStart.NO_HOURS, CloudStart.of(a, none, other))
        assertEquals(CloudStart.OTHER, CloudStart.of(a, hours, other))
        assertEquals("a session whose game is not known is in the way too", CloudStart.OTHER, CloudStart.of(a, hours, CloudAnswer(CloudRunning(null), 0)))
        assertEquals("the same game on another device as well", CloudStart.OTHER, CloudStart.of(a, hours, CloudAnswer(CloudRunning(a), null, asking = true)))
        assertEquals(CloudStart.WAIT, CloudStart.of(a, hours, CloudAnswer(free, 5)))
        assertEquals(CloudStart.NOW, CloudStart.of(a, hours, CloudAnswer(free, 0)))
        assertEquals("unlimited hours never run out", CloudStart.NOW, CloudStart.of(a, hours.copy(time = CloudTime(0, null, unlimited = true)), CloudAnswer(free, 0)))
    }

    @Test fun onlyTheAnswerOfNowSaysThatThereIsNoConnection() {
        val a = game("a")
        val before = hours.copy(failure = XboxFailure.NO_NETWORK)
        assertEquals("an older check says nothing of now", CloudStart.NOW, CloudStart.of(a, before, CloudAnswer(CloudRunning(null, 0), 0)))
        assertEquals("not asked yet", CloudStart.UNKNOWN, CloudStart.of(a, before, null))
        assertEquals("the wait is still asked for", CloudStart.UNKNOWN, CloudStart.of(a, hours, CloudAnswer(null, null, asking = true)))
        assertEquals(CloudStart.OFFLINE, CloudStart.of(a, hours, CloudAnswer(null, null)))
        assertEquals("the wait alone is not needed", CloudStart.UNKNOWN, CloudStart.of(a, hours, CloudAnswer(CloudRunning(null, 0), null)))
    }

    @Test fun thePlayerKeepsWhatTheLibraryDoesNotKnow() {
        val player = XboxPlayer("Name", null, null, plan = "Kept", subscribed = true, playtime = XboxPlaytime(30, 600))
        assertEquals(player, player.with(CloudLibrary()))
        val known = player.with(CloudLibrary(plan = "Other", access = CloudAccess.NO_PLAN, time = CloudTime(60, 900)))
        assertEquals("Other", known.plan)
        assertEquals(false, known.subscribed)
        assertEquals(XboxPlaytime(60, 900), known.playtime)
    }

    @Test fun theStoryIsNotToldTwice() {
        val short = "A calm game about a loud machine."
        val long = "$short It goes on, " + "and on ".repeat(30)
        assertNull(cloudStory(null))
        assertEquals(short, cloudStory(CloudDetails("a", summary = short)))
        assertEquals("a line only gives way to the text", long.trim(), cloudStory(CloudDetails("a", summary = short, description = long)))
        val summary = "Another beginning. ".repeat(9).trim()
        assertEquals("$summary\n\n${long.trim()}", cloudStory(CloudDetails("a", summary = summary, description = long)))
    }
}
