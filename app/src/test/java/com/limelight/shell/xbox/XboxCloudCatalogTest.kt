package com.limelight.shell.xbox

import com.limelight.xbox.CloudGame
import com.limelight.xbox.CloudLibrary
import com.limelight.xbox.CloudPlayed
import com.limelight.xbox.CloudPlayers
import com.limelight.xbox.XboxOffering
import com.limelight.xbox.XboxTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** What the filter, the shelves and the search leave of an invented library, and in what order. */
class XboxCloudCatalogTest {
    private fun game(id: String, name: String, playable: Boolean = true, genres: List<String> = listOf("Akce"), players: Set<CloudPlayers>? = null, touch: Boolean = false) =
        CloudGame(id, XboxTarget(XboxOffering.CLOUD, id), name, playable, categories = genres, players = players, touch = touch)

    private val library = CloudLibrary(
        games = listOf(
            game("z", "Zahrada", players = setOf(CloudPlayers.SOLO)),
            game("t", "The Anchor", genres = listOf("Strategie", "Akce"), players = setOf(CloudPlayers.ONLINE), touch = true),
            game("c", "Čekárna", genres = listOf("Rolové")),
            game("d", "Dům", playable = false, genres = listOf("Rolové")),
            game("b", "Bouře", playable = false),
        ),
        recent = listOf(CloudPlayed("z", 2), CloudPlayed("d", 1), CloudPlayed("gone", 1)), new = listOf("b", "c"), popular = listOf("c", "d", "z"),
    )
    private val catalog = CloudCatalog(library, Locale.forLanguageTag("cs"))

    private fun ids(filter: CloudFilter) = catalog.list(filter).joinToString("") { it.id }

    @Test fun onlyPlayableGamesShowAtFirst() {
        assertEquals("the one played last leads, the others by name without their article", "ztc", ids(CloudFilter()))
        assertEquals("zdtbc", ids(CloudFilter(everything = true)))
    }

    @Test fun theOrdersKeepTheNamesUnderThem() {
        assertEquals("tbcdz", ids(CloudFilter(everything = true, sort = CloudSort.NAME)))
        assertEquals("cdztb", ids(CloudFilter(everything = true, sort = CloudSort.POPULAR)))
    }

    @Test fun answersOfOneQuestionAddUpAndQuestionsNarrow() {
        assertEquals("tcz", ids(CloudFilter(genres = setOf("Akce", "Rolové"), sort = CloudSort.NAME)))
        assertEquals("t", ids(CloudFilter(genres = setOf("Akce"), players = setOf(CloudPlayers.ONLINE))))
        assertEquals("a game whose players are not known is not claimed", "zt", ids(CloudFilter(players = setOf(CloudPlayers.SOLO, CloudPlayers.ONLINE))))
        assertEquals("t", ids(CloudFilter(touch = true)))
        assertEquals("c", ids(CloudFilter(shelf = CloudShelf.NEW)))
    }

    @Test fun aCountIsTheListsLength() {
        for (everything in listOf(false, true)) for (shelf in CloudShelf.entries) {
            val filter = CloudFilter(everything, shelf)
            assertEquals("$filter", catalog.list(filter).size, catalog.count(filter))
        }
    }

    @Test fun theFiltersCountsAreWhatEachAnswerWouldLeave() {
        val answers = listOf(CloudFilter(), CloudFilter(genres = setOf("Akce")), CloudFilter(players = setOf(CloudPlayers.ONLINE)), CloudFilter(touch = true),
            CloudFilter(genres = setOf("Rolové"), shelf = CloudShelf.POPULAR), CloudFilter(players = setOf(CloudPlayers.SOLO), shelf = CloudShelf.RECENT))
        for (filter in answers + answers.map { it.copy(everything = true) }) {
            val counts = catalog.counts(filter)
            assertEquals("$filter", catalog.count(filter.copy(everything = false)), counts.mine)
            assertEquals("$filter", catalog.count(filter.copy(everything = true)), counts.everything)
            assertEquals("$filter", CloudShelf.entries.associateWith { catalog.count(filter.copy(shelf = it)) }, counts.shelves)
            assertEquals("$filter", CloudPlayers.entries.associateWith { catalog.count(filter.copy(players = setOf(it))) }, counts.players)
            assertEquals("$filter", catalog.count(filter.copy(touch = true)), counts.touch)
            for ((genre, games) in catalog.genres(filter)) assertEquals("$filter, $genre", catalog.count(filter.copy(genres = setOf(genre))), games)
        }
    }

    @Test fun anEmptyShelfIsNotOffered() {
        for (everything in listOf(true, false)) {
            val shelves = catalog.shelves(everything)
            assertFalse(CloudShelf.LEAVING in shelves)
            assertEquals("$everything", CloudShelf.entries.filter { it == CloudShelf.ALL || catalog.count(CloudFilter(everything = everything, shelf = it)) > 0 }, shelves)
        }
        assertEquals(listOf(CloudShelf.ALL), CloudCatalog(CloudLibrary(), Locale.ROOT).shelves(true))
    }

    @Test fun genresCountWithTheRestOfTheFilterAndAChosenOneStays() {
        assertEquals(listOf("Akce" to 2, "Rolové" to 1, "Strategie" to 1), catalog.genres(CloudFilter()))
        assertEquals(listOf("Akce" to 1, "Strategie" to 1, "Rolové" to 0), catalog.genres(CloudFilter(genres = setOf("Rolové"), touch = true)))
    }

    @Test fun theBoxHoldsOnlyWhatCanBePlayed() = assertEquals(listOf("z"), catalog.recentGames.map { it.id })

    @Test fun theSearchReadsWithoutAccentsAndPutsPlayableGamesFirst() {
        assertEquals(listOf("c"), catalog.search("cek").map { it.id })
        assertEquals("playable first, then the others", listOf("t", "z", "b"), catalog.search("r").map { it.id }.let { it.filter { id -> id != "c" } })
        assertEquals(listOf("d"), catalog.search(" DUM ").map { it.id })
        assertTrue(catalog.search("  ").isEmpty())
    }

    @Test fun aCheckTellsWhatCameAndWhatGoes() {
        val now = library.copy(games = library.games.map { if (it.id == "d") it.copy(playable = true) else if (it.id == "z") it.copy(playable = false) else it })
        val changes = CloudChanges.between(library, now)
        assertEquals(CloudChanges(setOf("d"), setOf("z")), changes)
        assertFalse(CloudChanges.between(library, library.copy(checking = true)).any)
        assertFalse(CloudChanges.sameLists(library, now))
        assertTrue(CloudChanges.sameLists(library, library.copy(checking = true)))
    }

    @Test fun aCoverCarriesItsMostPressingMark() {
        val shelves = CloudCatalog(library.copy(new = listOf("b", "c"), leaving = listOf("c")), Locale.ENGLISH)
        val changes = CloudChanges(emptySet(), setOf("b"))
        assertEquals("about to go comes before everything", CloudMark.GOING, CloudMark.of("b", shelves, changes))
        assertEquals("leaving soon comes before new", CloudMark.LEAVING, CloudMark.of("c", shelves, changes))
        assertEquals(CloudMark.NEW, CloudMark.of("b", shelves, CloudChanges(emptySet(), emptySet())))
        assertEquals(null, CloudMark.of("z", shelves, changes))
    }

    @Test fun theRenewalIsSaidOnlyWhenItIsKnown() {
        fun of(resets: com.limelight.xbox.CloudReset?, unlimited: Boolean = false, narrow: Boolean = false) = renewal(com.limelight.xbox.CloudTime(60, 900, unlimited, resets), narrow)
        assertEquals(null, of(null))
        assertEquals(com.limelight.R.string.xbox_cloud_hours_renew, of(com.limelight.xbox.CloudReset.MONTHLY))
        assertEquals(com.limelight.R.string.xbox_cloud_hours_renew_short, of(com.limelight.xbox.CloudReset.MONTHLY, narrow = true))
        assertEquals(com.limelight.R.string.xbox_cloud_hours_renew_week, of(com.limelight.xbox.CloudReset.WEEKLY))
        assertEquals(com.limelight.R.string.xbox_cloud_hours_renew_day, of(com.limelight.xbox.CloudReset.DAILY))
        assertEquals(com.limelight.R.string.xbox_cloud_hours_renew_week_short, of(com.limelight.xbox.CloudReset.WEEKLY, narrow = true))
        assertEquals(com.limelight.R.string.xbox_cloud_hours_renew_day_short, of(com.limelight.xbox.CloudReset.DAILY, narrow = true))
        assertEquals("unlimited hours have nothing to renew", com.limelight.R.string.xbox_cloud_hours_month, of(com.limelight.xbox.CloudReset.DAILY, unlimited = true))
    }
}
