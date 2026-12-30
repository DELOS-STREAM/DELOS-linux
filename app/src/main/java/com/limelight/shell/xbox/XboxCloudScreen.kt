package com.limelight.shell.xbox

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.limelight.R
import com.limelight.shell.ContextMenu
import com.limelight.shell.Layer
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.LocalShell
import com.limelight.shell.MenuItem
import com.limelight.shell.Screen
import com.limelight.shell.ShellState
import com.limelight.shell.data.ArtDecode
import com.limelight.shell.data.LastStreamed
import com.limelight.shell.keyboard.TextKeyboardMetrics
import com.limelight.shell.keyboard.hintBarHeight
import com.limelight.shell.platform.BackHandler
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.pluralStringResource
import com.limelight.shell.platform.stringResource
import com.limelight.shell.screens.NoAutoScroll
import com.limelight.shell.screens.SHOULDER_OUTSET
import com.limelight.shell.screens.SettingsLayout
import com.limelight.shell.screens.ShoulderLabel
import com.limelight.shell.screens.TabFocus
import com.limelight.shell.screens.TabPill
import com.limelight.shell.screens.rememberTabTurn
import com.limelight.shell.screens.tabSwipe
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.*
import com.limelight.xbox.CloudGame
import com.limelight.xbox.CloudLibrary
import com.limelight.xbox.CloudPause
import com.limelight.xbox.CloudPicture
import com.limelight.xbox.XboxFailure
import com.limelight.xbox.XboxLibrary
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where the focus is on the cloud's page: it decides what B, X and the hints do. */
internal enum class CloudZone { GRID, BOX, BAR, MESSAGE, SEARCH }

/** What the shell's bars say for the cloud's page now ([Shell]): it writes them, they read them. Main thread. */
internal object XboxCloudBar {
    var hints by mutableStateOf<List<Hint>>(emptyList())
    var note by mutableStateOf<CloudNote?>(null)

    /** What A does on the start card's focused way to play; null: the card has no ways. */
    var way by mutableStateOf<Int?>(null)

    /** A game's own page is open: the bar has no buttons over it. */
    val info: Boolean get() = XBOX_BUILT && XboxCloudState.current?.info != null

    /** X in the filter: everything as it was at first. */
    fun clearFilter(shell: com.limelight.shell.ShellState, feedback: Feedback) {
        if (!XBOX_BUILT) return
        val state = XboxCloudState.current ?: return
        if ((shell.layer as? Layer.XboxCloud)?.sheet != XboxCloudSheet.Filter || state.filter == state.filter.cleared()) return
        feedback.play(Cue.SELECT)
        state.filter { it.cleared() }
    }
}

/** Draws [note]; its name alone where the bar is too narrow for [all] of it. */
@Composable
internal fun CloudNoteLook(note: CloudNote, all: Boolean) {
    val colors = LocalDelosColors.current
    val size = if (LocalStage.current.compact) 22 else 24
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
        if (note.busy) Spinner(28f) else if (note.icon != null) Symbol(note.icon, 28.tpx, if (note.warns) StatusColors.warnText(colors.dark) else colors.accentText)
        if (note.strong != null) BasicText(note.strong, maxLines = 1, softWrap = false, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = size.tpx))
        if (note.text != null && (all || note.strong == null)) BasicText(note.text, maxLines = 1, softWrap = false, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = size.tpx))
    }
}

/** The line at the bottom left: a name or a count in the text's own colour, what is said of it, and a mark before them. */
internal data class CloudNote(val strong: String?, val text: String?, val icon: String? = null, val busy: Boolean = false, val warns: Boolean = false)

/** What the page shows of the [library]; how far the covers are changes every second while they come, and is the bar's alone ([CloudBarTexts]). */
@Composable
private fun rememberCloudLists(library: XboxLibrary): State<CloudLibrary> {
    val whole = library.state.collectAsStateWithLifecycle()
    return remember(library) { derivedStateOf { whole.value.copy(ahead = null) } }
}

/**
 * The cloud's games (owner, 2026-12-28; prototype C): the player's strip, the box with the games played last, the tabs and the grid of covers.
 * Its first opening is [XboxCloudOpening]. What is on the device shows in the first frame.
 */
@Composable
internal fun XboxCloudScreen(appearance: Appearance) {
    val shell = LocalShell.current
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val library = rememberXboxLibrary()
    val now by rememberCloudLists(library)
    val state = remember(library, locale) { XboxCloudState.of(context, library, locale) }
    // Also when the player comes back from a stream or another app. While a check fails the page tries again by itself
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(library, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // What changed settles when the player comes back to the page
            state.settle()
            library.shown()
            launch { library.awaitCount() }
            while (true) {
                delay(TRIES_AGAIN)
                if (library.state.value.run { failure != null || checkedAt == null }) library.shown()
            }
        }
    }
    DisposableEffect(state) {
        XboxCloudState.shown = state
        onDispose { if (XboxCloudState.shown === state) XboxCloudState.shown = null }
    }
    DisposableEffect(Unit) {
        XboxCloudBackdrop.shown = true
        onDispose {
            XboxCloudBackdrop.shown = false
            XboxCloudBar.hints = emptyList()
            XboxCloudBar.note = null
        }
    }
    // The page comes with its list already in order: an empty one would take the focus down to its message
    val ready = now.games.isNotEmpty() && now.opening == null && state.catalog.library.games.isNotEmpty()
    LaunchedEffect(now, ready) { if (!ready) state.take(now) { true } }
    // The loader leaves over the covers that come, with what it showed last
    val waited = remember { arrayOf(now) }
    if (!ready) waited[0] = now
    FadeThrough(ready, Modifier.fillMaxSize(), travel = { _, _ -> 0 }, contentKey = { it }, label = "cloudReady") { shown ->
        if (shown) CloudDashboard(state, appearance) else XboxCloudOpening(waited[0], onRetry = library::refresh,
            onSignIn = { shell.navigate(Screen.Xbox(XboxStep.Notice(XboxWant.CLOUD), back = Screen.Start)) }, onBack = { shell.back() })
    }
}

/**
 * The keys the page has while it is composed. The next screen may have set its own before this one leaves, so only the page's own are taken
 * away again (on the Odin L1 / R1 and L2 / R2 were dead on the start screen after Back, 2026-12-29).
 */
@Composable
internal fun CloudKeys(shell: ShellState, shoulder: (Int) -> Unit, trigger: (Int) -> Unit, x: () -> Unit, y: () -> Unit) = DisposableEffect(shell) {
    shell.onShoulder = shoulder
    shell.onTrigger = trigger
    shell.onScreenX = x
    shell.onSettingsSearch = y
    onDispose {
        if (shell.onShoulder === shoulder) shell.onShoulder = null
        if (shell.onTrigger === trigger) shell.onTrigger = null
        if (shell.onScreenX === x) shell.onScreenX = null
        if (shell.onSettingsSearch === y) shell.onSettingsSearch = null
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CloudDashboard(state: XboxCloudState, appearance: Appearance) {
    val shell = LocalShell.current
    val tracker = LocalFocusTracker.current
    val feedback = LocalFeedback.current
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val res = textResources()
    val scope = rememberCoroutineScope()
    val reduced = LocalReducedMotion.current
    val tv = rememberTv()
    val k = stageUnit()
    val library = state.library
    val now by rememberCloudLists(library)
    val source = rememberXbox()
    val account by source.account.collectAsStateWithLifecycle()
    val player = source.player.collectAsStateWithLifecycle().value ?: account.player()
    val catalog = state.catalog
    val searching = state.search != null
    val recents = catalog.recentGames
    // The DELOS keyboard stands over the lower part; the results keep to what is left
    val keyboard = if (searching && shell.textEntry.isOpen) shell.textEntry.state.rows.let { rows ->
        TextKeyboardMetrics.of(stage.stageWidth, stage.stageHeight, stage.compact, rows.maxOf { row -> row.sumOf { it.weight.toDouble() } }.toFloat() / 100f, rows.size, hintBarHeight(stage)).barHeight
    } else 0f
    val page = state.page
    val games = page.games
    val layout = remember(stage, recents.isNotEmpty(), games.isEmpty(), state.columnsVersion, searching, keyboard) {
        XboxCloudLayout.of(stage, recents.isNotEmpty(), games.isEmpty(), state.columns(XboxCloudLayout.kind(stage)), searching, keyboard)
    }
    val grid = page.grid

    // The first game played last, or the first cover; later where the player left
    val zone = when (val kept = state.zone) {
        null, CloudZone.BOX -> if (layout.hasRecent && !searching) CloudZone.BOX else CloudZone.GRID
        else -> kept
    }
    val enter = remember { FocusRequester() }
    val box = remember { FocusRequester() }
    val cards = remember(recents.size) { List(recents.size) { FocusRequester() } }
    val bar = remember { FocusRequester() }
    val message = remember { FocusRequester() }
    // The first row under the tools: often only its edge shows, too little for the row-first moves to find it
    val firstRow = remember { List(XboxCloudLayout.MOST) { FocusRequester() } }
    fun under(column: Int) = if (games.isEmpty()) message else firstRow[column.coerceIn(0, minOf(layout.columns, games.size) - 1)]
    val transfer = rememberFocusTransfer()
    val row = rememberLazyListState(state.recent)
    val rowAnchor = rememberRowAnchor(row)
    // A pad has L1 / R1 for the tabs and Y for the tools, so their row takes no focus; on a TV everything does, whatever is used there (owner, 2026-12-29)
    val skips = !tv
    val boxed = layout.hasRecent && recents.isNotEmpty()
    /** Up from the first row: the card Down came from, else the one nearest to the cover in [column]. */
    fun above(column: Int): FocusRequester = Snapshot.withoutReadObservation {
        if (state.camePast.let { it != null && it == state.focused }) return@withoutReadObservation box
        val x = layout.left + column * (layout.coverWidth + layout.gapX) + layout.coverWidth / 2
        row.layoutInfo.visibleItemsInfo.minByOrNull { abs(layout.left + it.offset / k + layout.cardWidth / 2 - x) }?.let { cards.getOrNull(it.index) } ?: box
    }
    /** Down from the box: the cover of the first row left last, else its first; null: the page is scrolled away from that row. */
    fun below(): FocusRequester? = Snapshot.withoutReadObservation {
        if (games.isEmpty()) return@withoutReadObservation message
        val at = games.indexOfFirst { it.id == state.focused }
        firstRow[if (at in 0 until layout.columns) at else 0].takeIf { page.grid.layoutInfo.visibleItemsInfo.firstOrNull()?.index == 0 }
    }

    // How far the page is scrolled: every row is as high as the others
    fun scrolled(of: LazyGridState = state.page.grid, with: XboxCloudLayout = layout) = of.firstVisibleItemIndex / with.columns * with.pitch * k + of.firstVisibleItemScrollOffset
    /** Up where no games were played last: the page's head shows first and the focus stays; null once it does: on to the status bar's buttons. */
    val lifts = remember { booleanArrayOf(false) }
    fun head(): FocusRequester? = if (lifts[0]) FocusRequester.Cancel else null
    val glide = remember(grid, k, reduced) { FocusScroller(grid, scope, k, reduced) }
    fun rest(at: Float) = PointerFocus.scrollFor(at * k - scrolled() - glide.remaining).let { if (abs(it) >= 1f) glide.request(it) }
    suspend fun jump(at: Float) {
        val index = (at / layout.pitch).toInt()
        grid.scrollToItem(index * layout.columns, ((at - index * layout.pitch) * k).roundToInt())
    }
    val fold = layout.fold
    // With other covers a row the focused one stays in view, and a page whose tabs stand stays that way
    DisposableEffect(state, layout, k, zone, recents.isNotEmpty()) {
        val place = { to: Int ->
            val next = XboxCloudLayout(stage, recents.isNotEmpty(), to)
            val games = state.page.games
            val at = games.indexOfFirst { it.id == state.focused }
            val from = scrolled() / k
            val y = if (zone == CloudZone.GRID && at >= 0) next.rest(at / to, from, games.size) else if (from >= layout.fold) max(from, next.fold).coerceAtMost(max(next.end(games.size), next.fold)) else from
            val row = (y / next.pitch).toInt()
            LazyGridState(row * to, ((y - row * next.pitch) * k).roundToInt())
        }
        state.place = place
        onDispose { if (state.place === place) state.place = null }
    }
    /** The middle of the focused cover on [of], in raw px: what a change of the covers a row scales round. */
    fun pivot(of: XboxCloudPage, with: XboxCloudLayout): Offset {
        val at = of.games.indexOfFirst { it.id == state.focused }.takeIf { zone == CloudZone.GRID } ?: -1
        val y = scrolled(of.grid, with) / k
        if (at < 0) return Offset(stage.stageWidth / 2 * k, max(with.pinnedY, with.gridY - y) * k)
        return Offset((with.left + at % with.columns * (with.coverWidth + with.gapX) + with.coverWidth / 2) * k,
            (with.gridY + at / with.columns * with.pitch - y + with.coverHeight / 2).coerceIn(with.pinnedY, with.bottom) * k)
    }

    // What a check changed settles while the player is at the page's top, or on no cover
    val top by remember(grid, layout) { derivedStateOf { grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset <= layout.opening * k + 1f } }
    LaunchedEffect(now) { state.take(now) { top && state.zone != CloudZone.GRID } }
    LaunchedEffect(top, zone, state.info == null) { if (top && zone != CloudZone.GRID) state.settle() }
    LaunchedEffect(recents) { if (zone == CloudZone.BOX && state.recent < recents.size) rowAnchor.anchor(state.recent, true) }
    LaunchedEffect(grid, layout) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String } to state.focused }.distinctUntilChanged().collectLatest { (shown, focused) ->
            delay(60)
            library.visible(listOfNotNull(focused?.takeIf { it in shown }) + (shown - focused).filterNotNull() + recents.map { it.id })
        }
    }

    // The game under the focus, for the background, X and the note
    // Each reads it by itself: a move of the focus composes them and its two covers, not the page
    val current = remember(state, zone, recents, games) {
        derivedStateOf { if (zone == CloudZone.BOX) recents.getOrNull(state.recent) else games.firstOrNull { it.id == state.focused } ?: games.firstOrNull() }
    }
    // Game info of the game the player rests on is ready before it is opened: its record, the ratings and the time to beat
    LaunchedEffect(library, current) {
        snapshotFlow { current.value?.id }.collectLatest { id ->
            if (id == null) return@collectLatest
            delay(RESTS_MS)
            XboxCloudRecords.of(library, id)
            library.facts(id)
        }
    }
    CloudHero(library, state, current, appearance)

    fun open(game: CloudGame) = shell.openLayer(Layer.XboxCloud(XboxCloudSheet.Start(game, tracker.bounds())), tracker)
    fun info(game: CloudGame) { feedback.play(Cue.OPEN); state.info = game }
    fun similar(game: CloudGame) {
        state.zone = CloudZone.GRID
        state.search(null)
        state.filter { CloudFilter(everything = it.everything, sort = it.sort, genres = setOfNotNull(game.categories.firstOrNull())) }
    }
    fun menu(game: CloudGame) = ContextMenu(game.name, listOfNotNull(
        MenuItem(Symbols.PLAY_ARROW, res.getString(R.string.xbox_cloud_start)) { open(game) },
        MenuItem(Symbols.INFO, res.getString(R.string.overview_game_info)) { info(game) },
        if (game.categories.isEmpty()) null else MenuItem(Symbols.GENRE_UNKNOWN, res.getString(R.string.xbox_cloud_similar)) { similar(game) },
        MenuItem(Symbols.SETTINGS, res.getString(R.string.xbox_settings_title)) { shell.navigate(Screen.XboxSettings()) },
    ))

    // Another list: the focus goes along into it where it was in the grid. The tools and a layer keep theirs
    var turned by remember { mutableStateOf(page.number) }
    LaunchedEffect(page.number) {
        if (turned == page.number) return@LaunchedEffect
        turned = page.number
        // Its game may stand far down in the new list: only a cover in sight can take the focus, now or once a layer over the page closes
        val at = games.indexOfFirst { it.id == state.focused }
        if (zone == CloudZone.GRID && !searching && !page.zooms && at >= layout.columns) jump(layout.rest(at / layout.columns, scrolled() / k, games.size))
        // By touch no cover takes the focus and brings the page to its place
        if (!page.zooms) layout.back(scrolled() / k, games.size)?.let { withFrameNanos { }; rest(it) }
        if (zone != CloudZone.GRID && zone != CloudZone.MESSAGE || shell.layer != null || state.info != null) return@LaunchedEffect
        repeat(60) {
            withFrameNanos { }
            feedback.silenceNextFocus()
            if (runCatching { (if (games.isEmpty()) message else enter).requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
    fun leaveGrid() { if (zone == CloudZone.GRID || zone == CloudZone.MESSAGE) transfer.request() }
    /** The same list again ([before] is still its number): what [leaveGrid] took comes back. */
    fun regain(before: Int) {
        if (state.page.number != before || state.zone != CloudZone.GRID && state.zone != CloudZone.MESSAGE) return
        scope.launch {
            withFrameNanos { }
            feedback.silenceNextFocus()
            runCatching { (if (state.page.games.isEmpty()) message else enter).requestFocus() }
        }
    }
    fun shelf(shelf: CloudShelf) {
        if (shelf == state.filter.shelf) return
        val before = state.page.number
        val tabs = catalog.shelves(state.filter.everything)
        val from = tabs.indexOf(state.filter.shelf)
        leaveGrid()
        val rested = abs(scrolled() - layout.end(games.size) * k) < 1f
        val keep = if (scrolled() >= fold * k - 1f) (fold * k).roundToInt() else if (rested) scrolled().roundToInt() else minOf(scrolled(), layout.opening * k).roundToInt()
        state.focused = null
        state.filter(travel = if (tabs.indexOf(shelf) > from) 1 else -1, scroll = keep) { it.copy(shelf = shelf) }
        regain(before)
    }
    val openFilter = { shell.openLayer(Layer.XboxCloud(XboxCloudSheet.Filter), tracker) }
    fun openSearch() { feedback.play(Cue.OPEN); leaveGrid(); state.zone = CloudZone.SEARCH; state.search("") }
    fun closeSearch() { feedback.play(Cue.BACK); state.zone = CloudZone.GRID; val before = state.page.number; state.search(null); regain(before) }

    val active = state.info == null && shell.layer == null
    if (active) {
        val shoulder by rememberUpdatedState { step: Int -> if (!searching) state.shelf(step)?.let { feedback.play(Cue.TAB); shelf(it) } }
        val columns by rememberUpdatedState { step: Int ->
            val to = (layout.columns - step).coerceIn(layout.choices)
            if (to != layout.columns && !searching) {
                feedback.play(Cue.TAB)
                state.setColumns(XboxCloudLayout.kind(stage), to)
                shell.showToast(res.getString(R.string.xbox_cloud_columns_tip, to), Symbols.GRID_VIEW)
            }
        }
        val x by rememberUpdatedState {
            if (zone == CloudZone.GRID && games.isNotEmpty() || zone == CloudZone.BOX) current.value?.let(::info) else if (tv && !searching) openSearch()
        }
        val y by rememberUpdatedState { if (!searching) { feedback.play(Cue.OPEN); openFilter() } }
        CloudKeys(shell, { shoulder(it) }, { columns(it) }, { x() }, { y() })
    }

    // B: from deep in the covers up to the box, from the bar back to the covers, then out
    val deep by remember(grid, layout) { derivedStateOf { grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > (layout.opening + 40f) * k } }
    val inRows by remember(zone, games, layout.columns, deep) { derivedStateOf { zone == CloudZone.GRID && (deep || games.indexOfFirst { it.id == state.focused } >= layout.columns) } }
    BackHandler(enabled = active && (searching || inRows || zone == CloudZone.BAR && games.isNotEmpty())) {
        when {
            searching -> closeSearch()
            zone == CloudZone.BAR -> { feedback.play(Cue.BACK); runCatching { under(0).requestFocus() } }
            else -> {
                feedback.play(Cue.BACK)
                feedback.silenceNextFocus()
                rest(layout.opening)
                if (layout.hasRecent) scope.launch {
                    state.recent = 0
                    row.scrollToItem(0)
                    // [box] is still the card before this one
                    runCatching { (cards.firstOrNull() ?: box).requestFocus() }
                } else {
                    state.focused = games.firstOrNull()?.id
                    transfer.request()
                    scope.launch { jump(layout.opening); withFrameNanos { }; runCatching { enter.requestFocus() } }
                }
            }
        }
    }

    // The list itself turns (SheetThrough); the swipe only leads to the next one and follows the finger
    val swipe = rememberTabTurn(Unit, { 0 }, 1)
    val swiped = if (tv) Modifier else Modifier.tabSwipe(swipe, canStep = { !searching && state.shelf(it) != null }) { step -> state.shelf(step)?.let { feedback.play(Cue.TAB); shelf(it) } }

    // Holding Down through the names shows where one is
    var held by remember { mutableStateOf(0) }
    // Everything here is brought into view by the page itself; a focused card would otherwise move the grid it can be dragged with
    var focused by remember { mutableStateOf(false) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides NoAutoScroll) { Box(Modifier.fillMaxSize().onFocusChanged {
        // Up to the head's buttons: a page that opened one block down shows the player again
        if (focused && !it.hasFocus && layout.opening > 0f && shell.layer == null && state.info == null && state.zone.let { zone -> zone == CloudZone.BOX || zone == CloudZone.BAR }) rest(0f)
        focused = it.hasFocus
    }.onPreviewKeyEvent { event ->
        held = if (event.type == KeyEventType.KeyUp || directionOf(event.key) == null) 0 else held + 1
        // Up from the first row without games played last ([head])
        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
            lifts[0] = skips && !boxed && !searching && scrolled() >= 1f && (zone == CloudZone.MESSAGE || zone == CloudZone.GRID && games.indexOfFirst { it.id == state.focused } < layout.columns)
            if (lifts[0]) rest(0f)
        }
        false
    }) {
        // A game's info stands on the same background, which simply stays: the page makes way for it
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (state.info == null) 1f else 1f - state.infoOpen.value }) {
            FocusTransferTarget(transfer)
            // The first opening composes the strip, the tabs, the box and the covers in a frame each: together they took 60 to 110 ms on the Odin,
            // and they enter one after the other anyway. Come back to, the page is there at once
            var parts by remember { mutableIntStateOf(if (state.zone == null) 1 else PARTS) }
            LaunchedEffect(Unit) { while (parts < PARTS) { withFrameNanos { }; parts++ } }
            val vertical = Modifier.scrollable(grid, Orientation.Vertical, reverseDirection = true)
            SheetThrough(page, Modifier.fillMaxSize().then(swiped), contentKey = { it.number }, move = { from, to ->
                val old = from.layout
                if (reduced || tv) SheetMove()
                else if (to.zooms && old != null) SheetMove(zoom = layout.coverWidth / old.coverWidth, leaves = pivot(from, old), comes = pivot(to, layout))
                else SheetMove(to.travel)
            }) { shown ->
                val current = shown.number == state.page.number
                // A page on its way out keeps its own covers a row
                if (current) shown.layout = layout
                val layout = shown.layout ?: layout
                // The covers and their focus live between the tabs and the content area's end, and are gone there
                val reach = ceil(XboxCloudLayout.COVER.reach(layout.coverHeight))
                val from = layout.pinnedY - reach
                val until = layout.bottom
                val state0 = shown.grid
                // The covers fade and dissolve under the tabs and over the hints while more of them follow (docs/DESIGN_SYSTEM.md, "Edge dissolve")
                // Beside a focused cover the fade gives way to its ring; while the focus is elsewhere it is whole
                val fadeEnd by animateFloatAsState(if (zone == CloudZone.GRID) layout.fadeEnd else XboxCloudLayout.FADE_END, tween(if (reduced || tv) 0 else Motion.FADE, easing = Motion.Ease), label = "coversEnd")
                val back = { scrolled(state0, layout) - layout.fold * k }
                val fades = if (tv) {
                    val under by remember(shown, layout) { derivedStateOf { back() > 0f } }
                    Modifier.pageEdgeFade(stage, FadeSpec.Fixed(0f, if (under) layout.fadeTop else 0f, if (state0.canScrollForward) fadeEnd else 0f, 0f))
                } else {
                    val shows = edgeShows(back, { if (state0.canScrollForward) layout.end(shown.games.size) * k - scrolled(state0, layout) else 0f })
                    Modifier.fadeMask(stage, vertical = true, startClear = 0f, startSolid = layout.fadeTop, endSolid = fadeEnd, endClear = 0f, startShow = shows.start, endShow = shows.end)
                }
                // A short list that comes in the place of a longer one stands where that one stood and glides back; it never scrolls further by itself
                val tail by remember(shown, layout) { derivedStateOf { layout.tail(shown.games.size, scrolled(state0, layout) / k) } }
                // Other covers a row arrive as one sheet
                if (parts >= PARTS) EntranceScope(enabled = !shown.zooms) {
                    LazyVerticalGrid(
                        GridCells.Fixed(layout.columns), state = state0,
                        modifier = Modifier.offset(y = from.px).height((until - from).px).width(stage.stageWidth.px).smoothWheelScrolling(state0).then(fades).rowNavGrid(),
                        contentPadding = PaddingValues(start = layout.left.px, end = (stage.stageWidth - layout.left - layout.width).px, top = (layout.gridY - from).px,
                            bottom = (reach + tail).px),
                        horizontalArrangement = Arrangement.spacedBy(layout.gapX.px), verticalArrangement = Arrangement.spacedBy(layout.gapY.px),
                    ) {
                        itemsIndexed(shown.games, key = { _, game -> game.id }) { i, game ->
                            val here by remember(game.id, i, current) { derivedStateOf { current && (if (state.focused == null) i == 0 else game.id == state.focused) } }
                            CloudCover(library, game, CloudMark.of(game.id, catalog, state.changes), layout, lent = state.lent == game.id, menu = remember(game) { menu(game) },
                                modifier = Modifier.staggerEntrance(3 + i / layout.columns)
                                    .then(if (here) Modifier.focusRequester(enter) else Modifier)
                                    .then(if (current && i < layout.columns && i < firstRow.size) Modifier.focusRequester(firstRow[i]) else Modifier)
                                    .focusProperties { if (i < layout.columns && !searching) (if (!skips) bar else if (boxed) above(i) else head())?.let { up = it } },
                                hint = !searching,
                                onFocused = {
                                    if (state.zone == CloudZone.BOX) state.camePast = game.id else if (state.camePast != game.id) state.camePast = null
                                    state.zone = CloudZone.GRID
                                    state.focused = game.id
                                    rest(layout.rest(i / layout.columns, (scrolled() + glide.remaining) / k, shown.games.size))
                                },
                                onInfo = { info(game) }) { open(game) }
                        }
                    }
                }
            }
            if (!searching) {
                // The strip and the box leave with the covers, the strip fading by itself, the box at the content's top
                // Not before a whole px: a page that opened one block down stands there by a rounded one, and a layer that is not whole cuts the focus off at its edge
                fun leaving(y: Float, height: Float): Float = 1f - ((scrolled() / k - y - 1f) / (height * .7f)).coerceIn(0f, 1f)
                Box(Modifier.offset { IntOffset(0, (layout.top * k - scrolled()).roundToInt()) }.then(vertical)) {
                    CloudPlayerStrip(player, now, catalog.library.playable.size, layout, Modifier.offset(x = layout.left.px).staggerEntrance(0).graphicsLayer { alpha = leaving(0f, layout.stripHeight) })
                    if (layout.hasRecent && recents.isNotEmpty() && parts >= 3) {
                        CloudRecentRow(layout, row, recents.map { it.id }, Modifier.offset(y = layout.rowY.px).staggerEntrance(1), gone = { scrolled() / k - layout.rowY }) { i ->
                            val game = recents[i]
                            val time = rememberPlayed(library, game.id)
                            val played = state.lastPlayed(game.id, time)?.let { LastStreamed.format(res, it) }
                            CloudRecentCard(library, game, played, time?.let { playedText(res, it) }, layout.cardWidth, layout.cardHeight, remember(game) { menu(game) }, lent = false,
                                (if (i == state.recent.coerceAtMost(recents.lastIndex)) Modifier.focusRequester(box) else Modifier).then(cards.getOrNull(i)?.let { Modifier.focusRequester(it) } ?: Modifier)
                                    .focusProperties { if (!skips) down = bar else if (parts < PARTS) down = FocusRequester.Cancel else below()?.let { down = it } },
                                onFocused = {
                                    state.zone = CloudZone.BOX
                                    state.recent = i
                                    rest(layout.opening)
                                    scope.launch { rowAnchor.anchor(i, reduced) }
                                }, onInfo = { info(game) }) { open(game) }
                        }
                    }
                }
                if (parts >= 2) CloudTabs(state, layout, Modifier.offset { IntOffset(0, (max(layout.top, layout.tabsY - scrolled() / k) * k).roundToInt()) }.then(vertical).focusProperties { canFocus = !skips }, bar, box.takeIf { recents.isNotEmpty() }, under = { fromEnd -> under(layout.columns - 1 - fromEnd) },
                    onFocused = { if (zone != CloudZone.BAR) { state.zone = CloudZone.BAR; if (ControllerGlyphs.kind == InputKind.CONTROLLER || ControllerGlyphs.kind == InputKind.KEYBOARD) rest(layout.opening) } }, onShelf = ::shelf, onScope = { state.filter { it.copy(everything = !it.everything) } },
                    onSearch = ::openSearch, onFilter = openFilter)
            } else CloudSearchField(state, layout, onDone = { if (games.isNotEmpty()) runCatching { enter.requestFocus() } }, onFocused = { state.zone = CloudZone.SEARCH })
            if (games.isEmpty()) CloudNothing(state, layout, message, Modifier.focusProperties { if (skips) (if (boxed) box else head())?.let { up = it } }, onFocused = { state.zone = CloudZone.MESSAGE })
            CloudScrollbar(layout, games.size) { scrolled() / k }
            CloudLetter { if (held > 6 && zone == CloudZone.GRID && state.filter.sort == CloudSort.NAME) games.firstOrNull { it.id == state.focused }?.name else null }
        }
        state.info?.let { game -> XboxCloudInfo(library, game, appearance, onStart = { open(it) }) { state.info = null } }
    } }

    // Come back to with a game's info open (from its stream): the focus is the info's, and the covers' only once it closes
    val bare = remember { state.info == null }
    val first = if (zone == CloudZone.BOX) box else if (games.isEmpty()) message else enter
    if (!searching && (bare || state.info == null)) InitialFocus(first)
    // After a card: what is open now takes the focus, never the page under a game's info. A search without a result leaves it to its field
    val own by rememberUpdatedState(first.takeUnless { searching && games.isEmpty() })
    DisposableEffect(shell, state) {
        val restore = { runCatching { if (state.info != null) state.infoFocus?.invoke() else own?.requestFocus() }.getOrNull() == true }
        shell.restoreScreenFocus = restore
        onDispose { if (shell.restoreScreenFocus === restore) shell.restoreScreenFocus = null }
    }
    LaunchedEffect(Unit) {
        // Back from the settings the page stands where it was, with the focused row in sight
        val at = games.indexOfFirst { it.id == state.focused }
        if (zone == CloudZone.GRID && at >= 0) jump(layout.rest(at / layout.columns, scrolled() / k, games.size))
    }

    if (state.info == null) CloudBarTexts(state, layout, zone, current, inRows)
}

/** The background follows the focus once it rests, a TV's too; only then the picture is fetched, decoded and prepared ([XboxCloudTint]). */
@Composable
private fun CloudHero(library: XboxLibrary, state: XboxCloudState, focused: State<CloudGame?>, appearance: Appearance) {
    val game = state.info ?: focused.value
    val stage = LocalStage.current
    LaunchedEffect(library, game?.id, appearance.heroBackground, appearance.dark, stage) {
        if (game == null) return@LaunchedEffect
        delay(HERO_RESTS)
        val key = cloudKey(game.id)
        // The hues of the info page's tags: only the rested game's, a cover that runs by is not read
        launch {
            val art = game.cover?.let { XboxCloudPictures.cached(it, CloudPicture.COVER) ?: XboxCloudPictures.load(library, it, CloudPicture.COVER, 0) }
            if (art != null) withContext(ArtDecode.dispatcher) { HeroBitmaps.analyzeCover(key, art) }
        }
        val address = if (appearance.heroBackground) XboxCloudRecords.of(library, game.id)?.wide else null
        // No larger than it is prepared for
        val picture = address?.let { XboxCloudPictures.load(library, it, CloudPicture.WIDE, 2 * HeroBitmaps.WIDTH) }
        XboxCloudBackdrop.picture = picture?.let { withContext(ArtDecode.hero) { XboxCloudTint.prepare(key, it, stage, appearance.dark) } }
    }
}

/** The tabs and the tools at their end. What does not fit gives way ([CloudTabsFit]); a tab is never cut. */
@Composable
private fun CloudTabs(state: XboxCloudState, layout: XboxCloudLayout, modifier: Modifier, bar: FocusRequester, above: FocusRequester?, under: (fromEnd: Int) -> FocusRequester, onFocused: () -> Unit,
                      onShelf: (CloudShelf) -> Unit, onScope: () -> Unit, onSearch: () -> Unit, onFilter: () -> Unit) {
    val filter = state.filter
    val catalog = state.catalog
    val tabs = catalog.shelves(filter.everything).filter { it.tab }
    val scope = stringResource(if (layout.narrow) R.string.xbox_cloud_only_mine_short else R.string.xbox_cloud_only_mine)
    val tv = rememberTv()
    val names = tabs.map { stringResource(it.label) }
    val counts = tabs.map { shelf -> groupedNumber(remember(catalog, filter, shelf) { catalog.count(filter.copy(shelf = shelf)) }) }
    val chosen = tabs.indexOf(filter.shelf).coerceAtLeast(0)
    val padding = if (layout.narrow) 16f else 24f
    val gap = if (layout.narrow) 12f else 16f
    val measurer = rememberTextMeasurer()
    val k = stageUnit()
    val label = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = SettingsLayout.TAB_LABEL.tpx)
    val number = TextStyle(fontFamily = Figtree, fontSize = 22.tpx)
    val words = label.copy(fontSize = 24.tpx)
    val badge = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = SettingsLayout.TAB_SHOULDER.tpx)
    val family = ControllerGlyphs.family
    val look = remember(names, counts, chosen, scope, label, k, layout, tv, family) {
        fun width(text: String, style: TextStyle) = measurer.measure(text, style).size.width / k
        val shoulders = listOf(GlyphRole.LEFT_SHOULDER, GlyphRole.RIGHT_SHOULDER).map { (width(family.shoulderName(it), badge) + 28f + 2 * SHOULDER_OUTSET) }.sum()
        CloudTabsFit.of(layout.width, names.map { width(it, label) + 2 * (padding + if (tv) TabFocus.TV_PAD else 0f) }, counts.map { 10f + width(it, number) }, chosen,
            badges = shoulders.takeUnless { layout.narrow || tv || tabs.size < 2 }, everyCount = !layout.compact, words = 90f + width(scope, words), tools = 2 * (gap + 60f))
    }
    val badges = look.badges

    fun beside(fromEnd: Int) = Modifier.focusProperties {
        if (above != null) up = above
        down = under(fromEnd)
    }
    Row(modifier.offset(x = layout.left.px).width(layout.width.px).height(XboxCloudLayout.TABS_HEIGHT.px).staggerEntrance(2),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        // The badge's border stands on the content's edge, on a TV the first tab's pill, inside the room its focus keeps
        SelectionPillHost(Modifier.weight(1f, fill = false).offset(x = if (badges) (-SHOULDER_OUTSET).px else if (tv) (-TabFocus.TV_PAD).px else 0.px).height(XboxCloudLayout.TABS_HEIGHT.px)) {
            if (badges) ShoulderLabel(GlyphRole.LEFT_SHOULDER)
            tabs.forEachIndexed { i, shelf ->
                TabPill(null, names[i], i == chosen, Modifier, note = counts[i].takeIf { i == chosen || look.counts }, padding = padding) { onShelf(shelf) }
            }
            if (badges) ShoulderLabel(GlyphRole.RIGHT_SHOULDER)
        }
        FocusRow(FocusSpacing.PILL, gap, anchor = BreathAnchor.END) {
            CloudTool(if (filter.everything) Symbols.CLOUD else Symbols.CHECK, scope, on = !filter.everything,
                beside(1).focusRequester(bar), words = look.words, switch = true, onFocused = onFocused, onClick = onScope)
            CloudTool(Symbols.SEARCH, stringResource(R.string.shell_hint_search), on = false, beside(0), onFocused = onFocused, cue = Cue.OPEN, onClick = onSearch)
            CloudTool(Symbols.FILTER, stringResource(R.string.shell_hint_filter), on = filter.count > 0, beside(0), count = filter.count, onFocused = onFocused, cue = Cue.OPEN, onClick = onFilter)
        }
    }
}

/** Nothing to show: which question left nothing, and the way back. */
@Composable
private fun CloudNothing(state: XboxCloudState, layout: XboxCloudLayout, first: FocusRequester, buttons: Modifier, onFocused: () -> Unit) {
    val colors = LocalDelosColors.current
    val filter = state.filter
    val outside = if (state.search != null || filter.everything) 0 else remember(state.catalog, filter) { state.catalog.count(filter.copy(everything = true)) }
    if (state.search?.isBlank() == true) return
    val top = if (state.search != null) layout.pinnedY else layout.gridY
    Column(Modifier.offset(layout.left.px, top.px).width(layout.width.px).height((layout.bottom - top).px).staggerEntrance(1),
        verticalArrangement = Arrangement.spacedBy(16.px, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        val title = when {
            state.search != null -> stringResource(R.string.xbox_cloud_search_none)
            filter.shelf != CloudShelf.ALL -> stringResource(R.string.xbox_cloud_empty_shelf, stringResource(filter.shelf.label))
            // Nothing was asked for: the account itself has none
            !filter.everything && filter.count == 0 -> stringResource(R.string.xbox_cloud_empty_plan)
            else -> stringResource(R.string.xbox_cloud_empty)
        }
        BasicText(title, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 38.tpx, textAlign = TextAlign.Center))
        val note = if (state.search != null) stringResource(R.string.xbox_cloud_search_none_note) else if (outside > 0) pluralStringResource(R.plurals.xbox_cloud_empty_outside, outside, groupedNumber(outside)) else null
        if (note != null) BasicText(note, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 26.tpx, textAlign = TextAlign.Center))
        // The focus air over the focused button
        if (state.search == null) FocusRow(FocusSpacing.PILL, 24f, Modifier.padding(top = (ceil(FocusSpacing.AIR + FocusSpacing.PILL.reach(PILL_HEIGHT)) - 16f).px)) {
            if (outside > 0) PillButton(stringResource(R.string.xbox_cloud_show_others), Symbols.CLOUD, { state.filter { it.copy(everything = true) } }, buttons.focusRequester(first).zoneFocus(onFocused), primary = true)
            if (outside == 0 || filter != filter.cleared()) PillButton(stringResource(R.string.xbox_cloud_clear), Symbols.REFRESH, { state.filter { it.cleared() } }, (if (outside > 0) buttons else buttons.focusRequester(first)).zoneFocus(onFocused), primary = outside == 0)
        }
    }
}

private fun Modifier.zoneFocus(onFocused: () -> Unit) = onFocusChanged { if (it.hasFocus) onFocused() }

/** How far the page is, at its right edge. */
@Composable
private fun CloudScrollbar(layout: XboxCloudLayout, count: Int, y: () -> Float) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val end = layout.end(count)
    if (end <= 40f) return
    val height = layout.bottom - layout.pinnedY
    Box(Modifier.offset((stage.stageWidth - 34f - stage.safe.right).px, layout.pinnedY.px).size(6.px, height.px).drawBehind {
        val round = CornerRadius(size.width / 2)
        drawRoundRect(colors.text.copy(alpha = .12f), cornerRadius = round)
        val thumb = max(60f, height * height / (height + end)) / height * size.height
        drawRoundRect(colors.text.copy(alpha = .46f), Offset(0f, (size.height - thumb) * (y() / end).coerceIn(0f, 1f)), Size(size.width, thumb), round)
    })
}

/** The first letter of the focused name, large, while a held key runs through the names. */
@Composable
private fun CloudLetter(focused: () -> String?) {
    val name = focused()
    val colors = LocalDelosColors.current
    var letter by remember { mutableStateOf("") }
    name?.removePrefix("The ")?.removePrefix("A ")?.firstOrNull()?.let { letter = it.uppercase() }
    val shown by animateFloatAsState(if (name != null) 1f else 0f, tween(if (name != null) 90 else Motion.EXIT), label = "letter")
    if (shown == 0f) return
    val shape = RoundedCornerShape(40.px)
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown }, contentAlignment = Alignment.CenterEnd) {
        Box(Modifier.offset((-90).px).size(150.px).background(colors.surface3.copy(alpha = 1f), shape).border(1.px, colors.line, shape), contentAlignment = Alignment.Center) {
            BasicText(letter, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 78.tpx))
        }
    }
}

/** The search field in the place of the tabs; it opens its keyboard at once. */
@Composable
private fun CloudSearchField(state: XboxCloudState, layout: XboxCloudLayout, onDone: () -> Unit, onFocused: () -> Unit) {
    val field = remember { TextFieldState(state.search.orEmpty()) }
    LaunchedEffect(field) { snapshotFlow { field.text.toString() }.collectLatest { state.look(it) } }
    // Its growth and its ring keep to the content area
    val width = (layout.width - 2 * (FIELD_LOOK.outset + FIELD_LOOK.band)) / FIELD_LOOK.scale
    TextFieldPill(field, Symbols.SEARCH, Modifier.offset((layout.left + (layout.width - width) / 2).px, layout.fieldY.px).staggerEntrance(0).zoneFocus(onFocused),
        placeholder = stringResource(R.string.xbox_cloud_search_field), maxLength = 60, width = width, onDone = onDone, opened = true)
}

/** Writes the hint bar's buttons and its note ([XboxCloudBar]). */
@Composable
private fun CloudBarTexts(state: XboxCloudState, layout: XboxCloudLayout, zone: CloudZone, current: State<CloudGame?>, inRows: Boolean) {
    val res = textResources()
    val tv = rememberTv()
    // One frame after the move: the bar's texts are laid out anew while the covers already run
    var game by remember { mutableStateOf(current.value) }
    LaunchedEffect(current) {
        snapshotFlow { current.value }.collectLatest {
            if (it != game) withFrameNanos { }
            game = it
        }
    }
    val library by state.library.state.collectAsStateWithLifecycle()
    val failure = library.failure
    val ahead = library.ahead?.takeIf { !it.finished && it.pause != CloudPause.STREAM && it.pause != CloudPause.METERED }
    val onGame = zone == CloudZone.GRID && state.page.games.isNotEmpty() || zone == CloudZone.BOX
    val hints = listOfNotNull(
        Hint(Glyph.A, res.getString(if (onGame) R.string.shell_hint_start else R.string.shell_hint_select)),
        if (onGame) Hint(Glyph.X, res.getString(R.string.overview_game_info)) else if (tv && state.search == null) Hint(Glyph.X, res.getString(R.string.shell_hint_search)) else null,
        if (state.search != null) null else Hint(Glyph.Y, res.getString(R.string.shell_hint_filter)),
        if (state.search != null || !onGame || layout.choices.first == layout.choices.last) null else Hint(Glyph.L2, res.getString(R.string.xbox_cloud_hint_size), pair = Glyph.R2),
        if (onGame) Hint(Glyph.MENU_RIGHT, res.getString(R.string.shell_hint_options)) else null,
        Hint(Glyph.B, res.getString(if (inRows && state.search == null) R.string.xbox_cloud_hint_up else R.string.shell_hint_back)),
    )
    val changes = state.changes
    val games = state.page.games.size
    val named = game
    val note = when {
        failure == XboxFailure.NO_NETWORK -> CloudNote(null, stringResource(R.string.xbox_cloud_offline_note), Symbols.WIFI_OFF, warns = true)
        failure != null -> CloudNote(null, stringResource(R.string.xbox_cloud_failed_note), Symbols.WARNING, warns = true)
        ahead != null -> CloudNote(null, stringResource(R.string.xbox_cloud_covers, groupedNumber(ahead.kept), groupedNumber(ahead.total)), busy = true)
        changes.any -> CloudNote(
            listOfNotNull(changes.came.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.xbox_cloud_came, it, it) }, changes.going.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.xbox_cloud_going, it, it) }).joinToString(" · "),
            stringResource(R.string.xbox_cloud_settles), Symbols.SPARKLE)
        state.search != null -> if (state.search.isNullOrBlank()) CloudNote(null, stringResource(R.string.xbox_cloud_search_all)) else CloudNote(pluralStringResource(R.plurals.xbox_cloud_games, games, groupedNumber(games)), stringResource(R.string.xbox_cloud_in_catalogue))
        onGame && named != null -> CloudNote(named.name, listOfNotNull(named.categories.firstOrNull(), rememberPlayed(state.library, named.id)?.let { playedText(res, it) }).joinToString(" · ").ifEmpty { null })
        else -> CloudNote(pluralStringResource(R.plurals.xbox_cloud_games, games, groupedNumber(games)),
            state.filter.genres.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: stringResource(if (state.filter.everything) R.string.xbox_cloud_in_catalogue else R.string.xbox_cloud_in_plan))
    }
    SideEffect {
        XboxCloudBar.hints = hints
        XboxCloudBar.note = note
    }
}

/** After a failed check the page asks again this often; the library itself holds it to once a minute. */
private const val TRIES_AGAIN = 30_000L

/** How many parts the page is composed in when it opens for the first time. */
private const val PARTS = 4

/** The focus rests this long before the background follows it. */
private const val HERO_RESTS = 260L

/** How long the focus stays on a game before its Game info is asked for: one that is only passed costs nothing. */
private const val RESTS_MS = 500L
