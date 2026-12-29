package com.limelight.shell.xbox

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.limelight.shell.platform.Context
import com.limelight.xbox.CloudGame
import com.limelight.xbox.CloudLibrary
import com.limelight.xbox.CloudPlayTime
import com.limelight.xbox.XboxLibrary
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the grid shows: one list with its own scroll. Another list is another page, turned to from the side of [travel] (−1, 0, +1); so are other covers a row ([zooms]). */
internal class XboxCloudPage(val number: Int, val games: List<CloudGame>, val travel: Int, val grid: LazyGridState, val zooms: Boolean = false) {
    /** The layout it was drawn with last: a page that leaves keeps it. */
    var layout: XboxCloudLayout? = null
    val rows get() = games.size
}

/** A layer over the cloud's page ([com.limelight.shell.Layer.XboxCloud]). */
internal sealed interface XboxCloudSheet {
    data object Filter : XboxCloudSheet

    /** The start of [game], whose pressed cover flies from [from] (root pixels) into the card. */
    data class Start(val game: CloudGame, val from: androidx.compose.ui.geometry.Rect?) : XboxCloudSheet
}

/**
 * The cloud's page while the app runs: the filter, the list and the focus stay when the player goes to the settings or into a game. What a check of
 * the library changes waits until he is at the page's top ([settle]); nothing moves under his hand. Main thread.
 */
@Stable
internal class XboxCloudState(val library: XboxLibrary, private val columnsKept: XboxCloudColumns, private val locale: Locale, made: CloudCatalog = CloudCatalog(library.state.value, locale)) {
    /** How far a game's info is open, 0 to 1: the page leaves as it comes. */
    val infoOpen = Animatable(0f)
    /** Gives its button to play the focus again: what a card over it returns to while it is open. */
    var infoFocus: (() -> Boolean)? = null

    var catalog by mutableStateOf(made)
        private set
    var filter by mutableStateOf(CloudFilter())
        private set
    var page by mutableStateOf(XboxCloudPage(0, catalog.list(filter), 0, LazyGridState()))
        private set

    /** Where the focus is; null before the page showed first. */
    var zone by mutableStateOf<CloudZone?>(null)

    /** The focused game of the grid; it keeps the focus in another list while it is there. */
    var focused by mutableStateOf<String?>(null)

    /** The first-row cover that Down from the box went to: Up goes back to the same card, until another cover has the focus. */
    var camePast: String? = null

    /** The card of the box the focus was on last. */
    var recent by mutableIntStateOf(0)

    /** What waits to be settled. */
    var changes by mutableStateOf(CloudChanges(emptySet(), emptySet()))
        private set
    private var waiting: CloudCatalog? = null

    /** What the player looks for; null: he does not. */
    var search by mutableStateOf<String?>(null)
        private set

    /** The game whose page is open. */
    var info by mutableStateOf<CloudGame?>(null)

    /** The cover that is on its way into a layer: its place in the grid is empty. */
    var lent by mutableStateOf<String?>(null)

    /** The library changed to [now]; [atTop]: nothing would move under the player's hand. */
    suspend fun take(now: CloudLibrary, atTop: () -> Boolean) {
        val before = catalog.library
        // The state also changes with every cover that comes: the same lists need no new order
        if (now.games === before.games && now.recent === before.recent && now.new === before.new && now.leaving === before.leaving && now.popular === before.popular) return
        val next = withContext(Dispatchers.Default) { CloudCatalog(now, locale) }
        when {
            CloudChanges.sameLists(before, now) -> {
                // Hours, counts and details of the same games: the lists stay as they are
                waiting = null
                changes = CloudChanges(emptySet(), emptySet())
                show(next)
                // The same games in the same places, with what is new about them: another cover, another way to start
                page = XboxCloudPage(page.number, page.games.map { now.byId[it.id] ?: it }, 0, page.grid, page.zooms)
            }
            // Under an open Game info nothing moves: the page has no focus there, and the player does not see it
            before.games.isEmpty() || info == null && atTop() -> adopt(next)
            else -> {
                waiting = next
                changes = CloudChanges.between(before, now)
            }
        }
    }

    /** The player is at the top again, or turns to another list: what waited takes its place. */
    fun settle() {
        if (info == null) waiting?.let { adopt(it) }
    }

    /** The box's focus stays on its game, wherever that stands now. */
    private fun show(next: CloudCatalog) {
        val game = catalog.recentGames.getOrNull(recent)?.id
        catalog = next
        next.recentGames.indexOfFirst { it.id == game }.let { if (it >= 0) recent = it }
        info = info?.let { next.library.byId[it.id] ?: it }
    }

    private fun adopt(next: CloudCatalog, travel: Int = 0, scroll: Int = 0) {
        waiting = null
        changes = CloudChanges(emptySet(), emptySet())
        show(next)
        filter = offered(filter)
        if (search == null) turn(travel, scroll)
    }

    /** A shelf without a game is not offered; its place takes the list of all. */
    private fun offered(filter: CloudFilter) = if (filter.shelf in catalog.shelves(filter.everything)) filter else filter.copy(shelf = CloudShelf.ALL)

    /** Shows what [change] makes of the filter; [travel]: the side the new list comes from. [scroll]: where it starts, in pixels. */
    fun filter(travel: Int = 0, scroll: Int = 0, change: (CloudFilter) -> CloudFilter) {
        val next = offered(change(filter))
        if (next == filter) return
        filter = next
        waiting?.let { adopt(it, travel, scroll) } ?: turn(travel, scroll)
    }

    private fun turn(travel: Int, scroll: Int = 0, games: List<CloudGame> = search?.let(catalog::search) ?: catalog.list(filter)) {
        if (games.map { it.id } == page.games.map { it.id }) {
            page = XboxCloudPage(page.number, games, 0, page.grid, page.zooms)
            return
        }
        if (games.none { it.id == focused }) focused = games.firstOrNull()?.id
        page = XboxCloudPage(page.number + 1, games, travel, LazyGridState(0, scroll))
    }

    /** Looks for [text] in the whole catalogue; null ends the search and brings the list back. */
    fun search(text: String?) {
        if (text == search) return
        search = text
        focused = null
        turn(0)
    }

    /** [search] while the player writes: thousands of names are looked through beside the frames. */
    suspend fun look(text: String) {
        if (text == search) return
        val within = catalog
        val found = withContext(Dispatchers.Default) { within.search(text) }
        // Left meanwhile
        if (search == null) return
        search = text
        focused = null
        turn(0, games = found)
    }

    /** When the game [id] was played last, by the service or by DELOS itself. */
    fun lastPlayed(id: String, here: CloudPlayTime?): Long? = listOfNotNull(catalog.library.recent.firstOrNull { it.id == id }?.at, here?.lastAt).maxOrNull()

    fun shelf(step: Int): CloudShelf? = catalog.shelves(filter.everything).filter { it.tab }.let { tabs -> tabs.getOrNull(tabs.indexOf(filter.shelf).coerceAtLeast(0) + step) }

    /** The player's own number of covers a row on a stage like [layout]'s; null: the stage's. */
    fun columns(kind: String): Int? = columnsKept[kind]

    var columnsVersion by mutableIntStateOf(0)
        private set

    /** Where the grid stands with another number of covers a row; the page on the screen knows. */
    var place: ((columns: Int) -> LazyGridState)? = null

    fun setColumns(kind: String, columns: Int) {
        columnsKept[kind] = columns
        columnsVersion++
        page = XboxCloudPage(page.number + 1, page.games, 0, place?.invoke(columns) ?: LazyGridState(), zooms = true)
    }

    companion object {
        private var last: XboxCloudState? = null

        /** The state of the page on the screen now. */
        var shown: XboxCloudState? = null

        /** The state of the page that is, or was, on the screen. */
        val current: XboxCloudState? get() = last

        /**
         * Puts the kept lists in order before the page is opened for the first time: thousands of names take longer than a frame. Later changes come
         * through the page itself ([take]).
         */
        suspend fun prepare(context: Context, library: XboxLibrary, locale: Locale) {
            // Signed out: the next account's lists are others
            if (library.state.value.games.isEmpty()) {
                if (last?.library === library) last = null
                return
            }
            // The page on the screen keeps its state: the layers and Game info ask [current] for it
            val known = (shown ?: last)?.takeIf { it.library === library && it.locale == locale }?.also { last = it }
            if (known != null) {
                if (known.zone == null) known.take(library.state.value) { true }
                return
            }
            val made = withContext(Dispatchers.Default) { CloudCatalog(library.state.value, locale) }
            if (last?.library !== library || last?.locale != locale) last = XboxCloudState(library, XboxCloudColumns(context), locale, made)
        }

        /** The state of [library], kept while the app runs and the same account is signed in: signing out empties the library. */
        fun of(context: Context, library: XboxLibrary, locale: Locale): XboxCloudState =
            last?.takeIf { it.library === library && it.locale == locale && (library.state.value.games.isNotEmpty() || it.catalog.library.games.isEmpty()) } ?: XboxCloudState(library, XboxCloudColumns(context), locale).also { last = it }
    }
}

/** The numbers of covers a row the player chose, one for each kind of stage; kept on the device. */
internal class XboxCloudColumns(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("xbox_cloud", Context.MODE_PRIVATE)

    operator fun get(kind: String): Int? = prefs.getInt("columns_$kind", 0).takeIf { it > 0 }
    operator fun set(kind: String, columns: Int) = prefs.edit().putInt("columns_$kind", columns).apply()
}
