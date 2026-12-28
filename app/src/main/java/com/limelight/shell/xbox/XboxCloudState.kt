package com.limelight.shell.xbox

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

/** What the grid shows: one list with its own scroll. Another list is another page, turned to from the side of [travel] (−1, 0, +1). */
internal class XboxCloudPage(val number: Int, val games: List<CloudGame>, val travel: Int, val grid: LazyGridState) {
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
internal class XboxCloudState(val library: XboxLibrary, private val columnsKept: XboxCloudColumns, private val locale: Locale) {
    var catalog by mutableStateOf(CloudCatalog(library.state.value, locale))
        private set
    var filter by mutableStateOf(CloudFilter())
        private set
    var page by mutableStateOf(XboxCloudPage(0, catalog.list(filter), 0, LazyGridState()))
        private set

    /** Where the focus is; null before the page showed first. */
    var zone by mutableStateOf<CloudZone?>(null)

    /** The focused game of the grid; it keeps the focus in another list while it is there. */
    var focused by mutableStateOf<String?>(null)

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
                catalog = next
            }
            before.games.isEmpty() || atTop() -> adopt(next)
            else -> {
                waiting = next
                changes = CloudChanges.between(before, now)
            }
        }
    }

    /** The player is at the top again, or turns to another list: what waited takes its place. */
    fun settle() {
        waiting?.let(::adopt)
    }

    private fun adopt(next: CloudCatalog) {
        waiting = null
        changes = CloudChanges(emptySet(), emptySet())
        catalog = next
        if (filter.shelf !in catalog.shelves) filter = filter.copy(shelf = CloudShelf.ALL)
        if (search == null) turn(0)
    }

    /** Shows what [change] makes of the filter; [travel]: the side the new list comes from. [scroll]: where it starts, in pixels. */
    fun filter(travel: Int = 0, scroll: Int = 0, change: (CloudFilter) -> CloudFilter) {
        val next = change(filter)
        if (next == filter) return
        filter = next
        if (waiting != null) settle() else turn(travel, scroll)
    }

    private fun turn(travel: Int, scroll: Int = 0) {
        val games = search?.let(catalog::search) ?: catalog.list(filter)
        if (games.map { it.id } == page.games.map { it.id }) {
            page = XboxCloudPage(page.number, games, 0, page.grid)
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

    /** When the game [id] was played last, by the service or by DELOS itself. */
    fun lastPlayed(id: String, here: CloudPlayTime?): Long? = listOfNotNull(catalog.library.recent.firstOrNull { it.id == id }?.at, here?.lastAt).maxOrNull()

    fun shelf(step: Int): CloudShelf? = catalog.shelves.filter { it.tab }.let { tabs -> tabs.getOrNull(tabs.indexOf(filter.shelf).coerceAtLeast(0) + step) }

    /** The player's own number of covers a row on a stage like [layout]'s; null: the stage's. */
    fun columns(kind: String): Int? = columnsKept[kind]

    var columnsVersion by mutableIntStateOf(0)
        private set

    fun setColumns(kind: String, columns: Int) {
        columnsKept[kind] = columns
        columnsVersion++
    }

    companion object {
        private var last: XboxCloudState? = null

        /** The state of the page that is, or was, on the screen. */
        val current: XboxCloudState? get() = last

        /** The state of [library], kept while the app runs. */
        fun of(context: Context, library: XboxLibrary, locale: Locale): XboxCloudState =
            last?.takeIf { it.library === library && it.locale == locale } ?: XboxCloudState(library, XboxCloudColumns(context), locale).also { last = it }
    }
}

/** The numbers of covers a row the player chose, one for each kind of stage; kept on the device. */
internal class XboxCloudColumns(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("xbox_cloud", Context.MODE_PRIVATE)

    operator fun get(kind: String): Int? = prefs.getInt("columns_$kind", 0).takeIf { it > 0 }
    operator fun set(kind: String, columns: Int) = prefs.edit().putInt("columns_$kind", columns).apply()
}
