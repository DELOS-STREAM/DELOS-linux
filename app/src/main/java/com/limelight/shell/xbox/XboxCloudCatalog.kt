package com.limelight.shell.xbox

import com.limelight.R
import com.limelight.xbox.CloudGame
import com.limelight.xbox.CloudLibrary
import com.limelight.xbox.CloudPlayers
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/** The service's own choices of games. [tab]: it has a tab over the grid, the others stand in the filter alone. */
internal enum class CloudShelf(val label: Int, val tab: Boolean = true) {
    ALL(R.string.xbox_cloud_shelf_all),
    NEW(R.string.xbox_cloud_shelf_new),
    LEAVING(R.string.xbox_cloud_shelf_leaving),
    POPULAR(R.string.xbox_cloud_shelf_popular),
    RECENT(R.string.xbox_cloud_shelf_recent, tab = false),
}

internal enum class CloudSort(val label: Int) {
    RECENT(R.string.xbox_cloud_shelf_recent),
    NAME(R.string.xbox_cloud_sort_name),
    POPULAR(R.string.xbox_cloud_shelf_popular),
}

/** What the grid shows. [everything]: the whole catalogue, not only what the account may play. */
internal data class CloudFilter(
    val everything: Boolean = false,
    val shelf: CloudShelf = CloudShelf.ALL,
    val genres: Set<String> = emptySet(),
    val players: Set<CloudPlayers> = emptySet(),
    val touch: Boolean = false,
    val sort: CloudSort = CloudSort.RECENT,
) {
    /** How many answers were given in the filter itself; the shelf and the whole catalogue have their own switches over the grid. */
    val count: Int get() = genres.size + players.size + if (touch) 1 else 0

    val plain: Boolean get() = count == 0 && shelf == CloudShelf.ALL

    /** Everything as it was at first, but for the order, which hides nothing. */
    fun cleared() = CloudFilter(sort = sort)
}

/** The library as the page asks it: what a filter leaves, how many games an answer would leave, and the search. */
internal class CloudCatalog(val library: CloudLibrary, locale: Locale) {
    private val collator = Collator.getInstance(locale).apply { strength = Collator.SECONDARY }
    private val recent = library.recent.withIndex().associate { (i, played) -> played.id to i }
    private val popular = library.popular.withIndex().associate { (i, id) -> id to i }
    private val new = library.new.toHashSet()
    private val leaving = library.leaving.toHashSet()
    private val byName: List<CloudGame> = library.games.map { it to collator.getCollationKey(it.name.withoutArticle()) }.sortedBy { it.second }.map { it.first }
    private val folded by lazy(LazyThreadSafetyMode.PUBLICATION) { byName.map { fold(it.name) } }

    fun isNew(id: String) = id in new
    fun isLeaving(id: String) = id in leaving

    /** The games played last that can still be played, for the box over the tabs. */
    val recentGames: List<CloudGame> = library.recent.mapNotNull { library.byId[it.id] }.filter { it.playable }.take(BOX)

    private fun on(game: CloudGame, shelf: CloudShelf) = when (shelf) {
        CloudShelf.ALL -> true
        CloudShelf.NEW -> game.id in new
        CloudShelf.LEAVING -> game.id in leaving
        CloudShelf.POPULAR -> game.id in popular
        CloudShelf.RECENT -> game.id in recent
    }

    private fun matches(game: CloudGame, filter: CloudFilter) = (filter.everything || game.playable) && on(game, filter.shelf) &&
        (filter.genres.isEmpty() || game.categories.any { it in filter.genres }) &&
        (filter.players.isEmpty() || game.players?.any { it in filter.players } == true) && (!filter.touch || game.touch)

    fun list(filter: CloudFilter): List<CloudGame> = byName.filter { matches(it, filter) }.let { games ->
        // Both orders keep the names' under them: sorting is stable
        when (filter.sort) {
            CloudSort.NAME -> games
            CloudSort.RECENT -> games.sortedBy { recent[it.id] ?: Int.MAX_VALUE }
            CloudSort.POPULAR -> games.sortedBy { popular[it.id] ?: Int.MAX_VALUE }
        }
    }

    fun count(filter: CloudFilter): Int = library.games.count { matches(it, filter) }

    /** How many games each answer of the filter would leave if it stood alone in its group, the other groups as they are; in one pass. */
    class Counts(val mine: Int, val everything: Int, val shelves: Map<CloudShelf, Int>, val players: Map<CloudPlayers, Int>, val touch: Int)

    fun counts(filter: CloudFilter): Counts {
        var mine = 0
        var everything = 0
        var touch = 0
        val onShelf = IntArray(CloudShelf.entries.size)
        val with = IntArray(CloudPlayers.entries.size)
        for (game in library.games) {
            if (filter.genres.isNotEmpty() && game.categories.none { it in filter.genres }) continue
            val scope = filter.everything || game.playable
            val shelf = on(game, filter.shelf)
            val players = filter.players.isEmpty() || game.players?.any { it in filter.players } == true
            val touches = !filter.touch || game.touch
            if (shelf && players && touches) {
                everything++
                if (game.playable) mine++
            }
            if (!scope) continue
            if (players && touches) for (one in CloudShelf.entries) if (on(game, one)) onShelf[one.ordinal]++
            if (!shelf) continue
            if (touches) game.players?.forEach { with[it.ordinal]++ }
            if (players && game.touch) touch++
        }
        return Counts(mine, everything, CloudShelf.entries.associateWith { onShelf[it.ordinal] }, CloudPlayers.entries.associateWith { with[it.ordinal] }, touch)
    }

    private val shelves = library.games.let { all -> listOf(all.filter { it.playable }, all) }.map { games -> CloudShelf.entries.filter { shelf -> shelf == CloudShelf.ALL || games.any { on(it, shelf) } } }

    /** The shelves with a game, of the whole catalogue ([everything]) or of what the account may play; the first with all of them. */
    fun shelves(everything: Boolean): List<CloudShelf> = shelves[if (everything) 1 else 0]

    /** The genres with a game under [filter] without its own, the largest first; a chosen one stays even without a game. */
    fun genres(filter: CloudFilter): List<Pair<String, Int>> {
        val open = filter.copy(genres = emptySet())
        val counts = HashMap<String, Int>()
        for (game in library.games) if (matches(game, open)) for (category in game.categories) counts[category] = (counts[category] ?: 0) + 1
        for (chosen in filter.genres) counts.putIfAbsent(chosen, 0)
        return counts.toList().sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy(collator) { it.first })
    }

    /** The whole catalogue's games with [text] in their name, whatever its accents: the playable ones first, then those that begin with it. */
    fun search(text: String): List<CloudGame> {
        val asked = fold(text.trim())
        if (asked.isEmpty()) return emptyList()
        return byName.indices.filter { asked in folded[it] }
            .sortedWith(compareByDescending<Int> { byName[it].playable }.thenByDescending { folded[it].startsWith(asked) }).map { byName[it] }
    }

    companion object {
        /** The most games in the box "Continue playing". */
        const val BOX = 12

        private val MARKS = Regex("\\p{Mn}+")

        fun fold(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)

        /** English titles are looked for by their first real word. */
        private fun String.withoutArticle() = removePrefix("The ").removePrefix("A ").ifEmpty { this }
    }
}

/** What a check of the library changed for the player: the playable games that came and those that will go. */
internal data class CloudChanges(val came: Set<String>, val going: Set<String>) {
    val any: Boolean get() = came.isNotEmpty() || going.isNotEmpty()

    companion object {
        fun between(shown: CloudLibrary, now: CloudLibrary): CloudChanges {
            val before = shown.playable.mapTo(HashSet()) { it.id }
            val after = now.playable.mapTo(HashSet()) { it.id }
            return CloudChanges(after - before, before - after)
        }

        /** Whether both show the same games in the same order, so that one can stand in for the other under the player's hand. */
        fun sameLists(a: CloudLibrary, b: CloudLibrary) = a.games.size == b.games.size && a.recent == b.recent && a.new == b.new && a.leaving == b.leaving && a.popular == b.popular &&
            a.games.indices.all { a.games[it].id == b.games[it].id && a.games[it].playable == b.games[it].playable && a.games[it].name == b.games[it].name }
    }
}
