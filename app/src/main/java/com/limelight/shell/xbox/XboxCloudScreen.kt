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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import com.limelight.R
import com.limelight.shell.ContextMenu
import com.limelight.shell.Layer
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.LocalShell
import com.limelight.shell.MenuItem
import com.limelight.shell.Screen
import com.limelight.shell.platform.BackHandler
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.pluralStringResource
import com.limelight.shell.platform.stringResource
import com.limelight.shell.data.LastStreamed
import com.limelight.shell.keyboard.TextKeyboardMetrics
import com.limelight.shell.keyboard.hintBarHeight
import com.limelight.shell.screens.NoAutoScroll
import com.limelight.shell.screens.SHOULDER_OUTSET
import com.limelight.shell.screens.ShoulderLabel
import com.limelight.shell.screens.SettingsLayout
import com.limelight.shell.screens.TabPill
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.*
import com.limelight.xbox.CloudGame
import com.limelight.xbox.CloudPicture
import com.limelight.xbox.CloudPause
import com.limelight.xbox.XboxLibrary
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Where the focus is on the cloud's page: it decides what B, X and the hints do. */
internal enum class CloudZone { GRID, BOX, BAR, MESSAGE, SEARCH }

/** What the shell's bars say for the cloud's page now ([Shell]): it writes them, they read them. Main thread. */
internal object XboxCloudBar {
    var hints by mutableStateOf<List<Hint>>(emptyList())
    var note by mutableStateOf<CloudNote?>(null)

    /** A game's own page is open: the bar has no buttons over it. */
    val info: Boolean get() = XboxCloudState.current?.info != null

    /** X in the filter: everything as it was at first. */
    fun clearFilter(shell: com.limelight.shell.ShellState, feedback: Feedback) {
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
    val now by library.state.collectAsStateWithLifecycle()
    val state = remember(library, locale) { XboxCloudState.of(context, library, locale) }
    LaunchedEffect(library) { library.shown() }
    DisposableEffect(Unit) {
        XboxCloudBackdrop.shown = true
        onDispose {
            XboxCloudBackdrop.shown = false
            XboxCloudBar.hints = emptyList()
            XboxCloudBar.note = null
            shell.onShoulder = null
            shell.onTrigger = null
            shell.onScreenX = null
            shell.onSettingsSearch = null
        }
    }
    // The page comes with its list already in order: an empty one would take the focus down to its message
    val ready = now.games.isNotEmpty() && now.opening == null && state.catalog.library.games.isNotEmpty()
    LaunchedEffect(now, ready) { if (!ready) state.take(now) { true } }
    // The loader leaves over the covers that come, with what it showed last
    val waited = remember { arrayOf(now) }
    if (!ready) waited[0] = now
    FadeThrough(ready, Modifier.fillMaxSize(), travel = { _, _ -> 0 }, contentKey = { it }, label = "cloudReady") { shown ->
        if (shown) CloudDashboard(state, appearance) else XboxCloudOpening(waited[0], onRetry = library::refresh, onBack = { shell.back() })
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
    val now by library.state.collectAsStateWithLifecycle()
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
    val layout = remember(stage, recents.isNotEmpty(), state.columnsVersion, searching, keyboard) {
        XboxCloudLayout(stage, recents.isNotEmpty(), state.columns(XboxCloudLayout.kind(stage)), searching, keyboard)
    }
    val page = state.page
    val games = page.games
    val grid = page.grid

    // The first game played last, or the first cover; later where the player left
    val zone = when (val kept = state.zone) {
        null, CloudZone.BOX -> if (recents.isNotEmpty() && !searching) CloudZone.BOX else CloudZone.GRID
        else -> kept
    }
    val enter = remember { FocusRequester() }
    val box = remember { FocusRequester() }
    val bar = remember { FocusRequester() }
    val message = remember { FocusRequester() }
    // The first row under the tools: often only its edge shows, too little for the row-first moves to find it
    val firstRow = remember { List(XboxCloudLayout.MOST) { FocusRequester() } }
    fun under(column: Int) = if (games.isEmpty()) message else firstRow[column.coerceIn(0, minOf(layout.columns, games.size) - 1)]
    val transfer = rememberFocusTransfer()
    val row = rememberLazyListState(state.recent)
    val rowAnchor = rememberRowAnchor(row)

    // How far the page is scrolled: every row is as high as the others
    fun scrolled(of: LazyGridState = state.page.grid) = of.firstVisibleItemIndex / layout.columns * layout.pitch * k + of.firstVisibleItemScrollOffset
    val glide = remember(grid, k, reduced, tv) { FocusScroller(grid, scope, k, reduced || tv) }
    fun rest(at: Float) = PointerFocus.scrollFor(at * k - scrolled() - glide.remaining).let { if (abs(it) >= 1f) glide.request(it) }
    suspend fun jump(at: Float) {
        val index = (at / layout.pitch).toInt()
        grid.scrollToItem(index * layout.columns, ((at - index * layout.pitch) * k).roundToInt())
    }
    val fold = layout.fold

    // What a check changed settles while the player is at the page's top, or on no cover
    val top by remember(grid) { derivedStateOf { grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0 } }
    LaunchedEffect(now) { state.take(now) { top && state.zone != CloudZone.GRID } }
    LaunchedEffect(top, zone) { if (top && zone != CloudZone.GRID) state.settle() }
    LaunchedEffect(grid, layout) {
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String } to state.focused }.distinctUntilChanged().collectLatest { (shown, focused) ->
            delay(60)
            library.visible(listOfNotNull(focused?.takeIf { it in shown }) + (shown - focused).filterNotNull() + recents.map { it.id })
        }
    }

    // The game under the focus, for the background, X and the note
    val current: CloudGame? = when (zone) {
        CloudZone.BOX -> recents.getOrNull(state.recent)
        else -> games.firstOrNull { it.id == state.focused } ?: games.firstOrNull()
    }
    CloudHero(library, state.info ?: current, appearance)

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
        if (zone != CloudZone.GRID && zone != CloudZone.MESSAGE || shell.layer != null) return@LaunchedEffect
        repeat(60) {
            withFrameNanos { }
            feedback.silenceNextFocus()
            if (runCatching { (if (games.isEmpty()) message else enter).requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
    fun leaveGrid() { if (zone == CloudZone.GRID || zone == CloudZone.MESSAGE) transfer.request() }
    fun shelf(shelf: CloudShelf) {
        val tabs = catalog.shelves
        val from = tabs.indexOf(state.filter.shelf)
        leaveGrid()
        val keep = if (scrolled() >= fold * k - 1f) (fold * k).roundToInt() else 0
        state.focused = null
        state.filter(travel = if (tabs.indexOf(shelf) > from) 1 else -1, scroll = keep) { it.copy(shelf = shelf) }
    }
    val openFilter = { shell.openLayer(Layer.XboxCloud(XboxCloudSheet.Filter), tracker) }
    fun openSearch() { feedback.play(Cue.OPEN); leaveGrid(); state.zone = CloudZone.SEARCH; state.search("") }
    fun closeSearch() { feedback.play(Cue.BACK); state.zone = CloudZone.GRID; state.search(null) }

    val active = state.info == null && shell.layer == null
    if (active) {
        val shoulder by rememberUpdatedState { step: Int -> if (!searching) state.shelf(step)?.let { feedback.play(Cue.TAB); shelf(it) } }
        val columns by rememberUpdatedState { step: Int ->
            val to = (layout.columns - step).coerceIn(layout.choices)
            if (to != layout.columns && !searching) {
                feedback.play(Cue.TAB)
                val at = games.indexOfFirst { it.id == state.focused }
                state.setColumns(XboxCloudLayout.kind(stage), to)
                val next = XboxCloudLayout(stage, recents.isNotEmpty(), to)
                if (zone == CloudZone.GRID && at >= 0) scope.launch {
                    val y = next.rest(at / to, scrolled() / k, games.size)
                    val index = (y / next.pitch).toInt()
                    grid.scrollToItem(index * to, ((y - index * next.pitch) * k).roundToInt())
                }
                shell.showToast(res.getString(R.string.xbox_cloud_columns_tip, to), Symbols.GRID_VIEW)
            }
        }
        val x by rememberUpdatedState { if (searching) Unit else if ((zone == CloudZone.GRID || zone == CloudZone.BOX) && current != null) info(current) else openSearch() }
        val y by rememberUpdatedState { if (!searching) { feedback.play(Cue.OPEN); openFilter() } }
        DisposableEffect(shell) {
            shell.onShoulder = { shoulder(it) }
            shell.onTrigger = { columns(it) }
            shell.onScreenX = { x() }
            shell.onSettingsSearch = { y() }
            onDispose {
                shell.onShoulder = null
                shell.onTrigger = null
                shell.onScreenX = null
                shell.onSettingsSearch = null
            }
        }
    }

    // B: from deep in the covers up to the box, from the bar back to the covers, then out
    val deep by remember(grid) { derivedStateOf { grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 40 * k } }
    val inRows = zone == CloudZone.GRID && (deep || games.indexOfFirst { it.id == state.focused } >= layout.columns)
    BackHandler(enabled = active && (searching || inRows || zone == CloudZone.BAR && games.isNotEmpty())) {
        when {
            searching -> closeSearch()
            zone == CloudZone.BAR -> { feedback.play(Cue.BACK); runCatching { under(0).requestFocus() } }
            else -> {
                feedback.play(Cue.BACK)
                feedback.silenceNextFocus()
                rest(0f)
                if (recents.isNotEmpty()) scope.launch {
                    state.recent = 0
                    row.scrollToItem(0)
                    runCatching { box.requestFocus() }
                } else {
                    state.focused = games.firstOrNull()?.id
                    transfer.request()
                    scope.launch { grid.scrollToItem(0); withFrameNanos { }; runCatching { enter.requestFocus() } }
                }
            }
        }
    }

    // Holding Down through the names shows where one is
    var held by remember { mutableStateOf(0) }
    // Everything here is brought into view by the page itself; a focused card would otherwise move the grid it can be dragged with
    CompositionLocalProvider(LocalBringIntoViewSpec provides NoAutoScroll) { Box(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
        held = if (event.type == KeyEventType.KeyUp || directionOf(event.key) == null) 0 else held + 1
        false
    }) {
        // A TV does not draw the background a second time under a game's info (OverviewBackdrop): the page makes way instead
        Box(Modifier.fillMaxSize().then(if (tv) Modifier.graphicsLayer { alpha = if (state.info == null) 1f else 0f } else Modifier)) {
            FocusTransferTarget(transfer)
            CloudHeadShade(appearance)
            val vertical = Modifier.scrollable(grid, Orientation.Vertical, reverseDirection = true)
            FadeThrough(page, Modifier.fillMaxSize(), travel = { _, to -> if (reduced || tv) 0 else to.travel }, contentKey = { it.number }, label = "cloudGrid") { shown ->
                val current = shown.number == state.page.number
                val reach = XboxCloudLayout.reach(layout.coverHeight) + 8f
                val from = minOf(layout.pinnedY, layout.gridY) - reach
                val until = layout.bottom + 12f
                val state0 = shown.grid
                // The covers fade under the tabs once they stand still, and over the hints while more of them follow
                val fading: () -> Float = { ((scrolled(state0) / k - fold + if (fold > 0f) 40f else 0f) * 1.4f / XboxCloudLayout.FADE).coerceIn(0f, 1f) }
                val fades = if (tv) {
                    val under by remember(shown) { derivedStateOf { fading() > 0f } }
                    Modifier.pageEdgeFade(stage, FadeSpec.Fixed(0f, if (under) XboxCloudLayout.FADE else 0f, if (state0.canScrollForward) 84f else 0f, 0f))
                } else Modifier.fadeMask(stage, vertical = true, startClear = 0f, startSolid = XboxCloudLayout.FADE, endSolid = 84f, endClear = 0f, dissolve = false,
                    startShow = fading, endShow = { if (state0.canScrollForward) 1f else 0f })
                EntranceScope {
                    LazyVerticalGrid(
                        GridCells.Fixed(layout.columns), state = state0,
                        modifier = Modifier.offset(y = from.px).height((until - from).px).width(stage.stageWidth.px).smoothWheelScrolling(state0).then(fades).rowNavGrid(),
                        contentPadding = PaddingValues(start = layout.left.px, end = (stage.stageWidth - layout.left - layout.width).px, top = (layout.gridY - from).px,
                            bottom = (until - layout.bottom + reach).px),
                        horizontalArrangement = Arrangement.spacedBy(layout.gapX.px), verticalArrangement = Arrangement.spacedBy(layout.gapY.px),
                    ) {
                        itemsIndexed(shown.games, key = { _, game -> game.id }) { i, game ->
                            val here = current && (if (state.focused == null) i == 0 else game.id == state.focused)
                            CloudCover(library, game, CloudMark.of(game.id, catalog, state.changes), layout, lent = state.lent == game.id, menu = remember(game) { menu(game) },
                                modifier = Modifier.staggerEntrance(3 + i / layout.columns)
                                    .then(if (here) Modifier.focusRequester(enter) else Modifier)
                                    .then(if (current && i < layout.columns && i < firstRow.size) Modifier.focusRequester(firstRow[i]) else Modifier)
                                    .focusProperties { if (i < layout.columns && !searching) up = bar },
                                hint = !searching,
                                onFocused = {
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
                // The strip and the box leave with the covers, each fading by itself under the bar
                fun leaving(y: Float, height: Float): Float = 1f - ((scrolled() / k - y) / (height * .7f)).coerceIn(0f, 1f)
                Box(Modifier.offset { IntOffset(0, (layout.top * k - scrolled()).roundToInt()) }.then(vertical)) {
                    if (layout.stripHeight > 0f) CloudPlayerStrip(player, now, catalog.library.playable.size, layout, Modifier.offset(x = layout.left.px).staggerEntrance(0).graphicsLayer { alpha = leaving(0f, layout.stripHeight) })
                    if (recents.isNotEmpty()) {
                        CloudRecentBox(layout, row, recents.size, Modifier.offset(layout.left.px, layout.boxY.px).staggerEntrance(1).graphicsLayer { alpha = leaving(layout.boxY, layout.boxHeight) }) { i ->
                            val game = recents[i]
                            val time = rememberPlayed(library, game.id)
                            val played = state.lastPlayed(game.id, time)?.let { LastStreamed.format(res, it) }
                            CloudRecentCard(library, game, played, time?.let { playedText(res, it) }, layout.cardWidth, layout.cardHeight, remember(game) { menu(game) }, lent = false,
                                (if (i == state.recent.coerceAtMost(recents.lastIndex)) Modifier.focusRequester(box) else Modifier).focusProperties { down = bar },
                                onFocused = {
                                    state.zone = CloudZone.BOX
                                    state.recent = i
                                    rest(0f)
                                    scope.launch { rowAnchor.anchor(i, reduced) }
                                }, onInfo = { info(game) }) { open(game) }
                        }
                    }
                }
                CloudTabs(state, layout, Modifier.offset { IntOffset(0, (max(layout.top, layout.tabsY - scrolled() / k) * k).roundToInt()) }.then(vertical), bar, box.takeIf { recents.isNotEmpty() }, under = { fromEnd -> under(layout.columns - 1 - fromEnd) },
                    onFocused = { if (zone != CloudZone.BAR) { state.zone = CloudZone.BAR; rest(0f) } }, onShelf = ::shelf, onScope = { state.filter { it.copy(everything = !it.everything) } },
                    onSearch = ::openSearch, onFilter = openFilter)
            } else CloudSearchField(state, layout, onDone = { if (games.isNotEmpty()) runCatching { enter.requestFocus() } }, onFocused = { state.zone = CloudZone.SEARCH })
            if (games.isEmpty()) CloudNothing(state, layout, message, onFocused = { state.zone = CloudZone.MESSAGE })
            CloudScrollbar(layout, games.size) { scrolled() / k }
            CloudLetter(games.firstOrNull { it.id == state.focused }?.name.takeIf { held > 6 && zone == CloudZone.GRID && state.filter.sort == CloudSort.NAME })
        }
        state.info?.let { game -> XboxCloudInfo(library, game, appearance, onStart = { open(it) }) { state.info = null } }
    } }

    // Come back to with a game's info open (from its stream): the focus is the info's, and the covers' only once it closes
    val bare = remember { state.info == null }
    val first = if (zone == CloudZone.BOX) box else if (games.isEmpty()) message else enter
    if (!searching) {
        if (bare || state.info == null) InitialFocus(first)
        RestoresScreenFocus(first)
    }
    LaunchedEffect(Unit) {
        // Back from the settings the page stands where it was, with the focused row in sight
        val at = games.indexOfFirst { it.id == state.focused }
        if (zone == CloudZone.GRID && at >= 0) jump(layout.rest(at / layout.columns, scrolled() / k, games.size))
    }

    if (state.info == null) CloudBarTexts(state, layout, zone, current, now.ahead?.takeIf { !it.finished && it.pause != CloudPause.STREAM && it.pause != CloudPause.METERED && now.failure == null }, inRows)
}

/** The background follows the focus once it rests, a TV's too; only then the picture is fetched and decoded. */
@Composable
private fun CloudHero(library: XboxLibrary, game: CloudGame?, appearance: Appearance) {
    val shell = LocalShell.current
    val width = (LocalStage.current.stageWidth * stageUnit()).roundToInt()
    LaunchedEffect(library, game?.id, appearance.heroBackground) {
        if (game == null) return@LaunchedEffect
        delay(HERO_RESTS)
        val key = cloudKey(game.id)
        val address = if (appearance.heroBackground) XboxCloudRecords.of(library, game.id)?.wide else null
        val picture = address?.let { XboxCloudPictures.load(library, it, CloudPicture.WIDE, width) }
        val hue = cloudHue(game.id)
        shell.hero = picture?.let { GameArt(key, hue, (hue + 40f) % 360f, Symbols.CLOUD, it) }
        XboxCloudBackdrop.game = key
    }
}

/** Over a bright picture the ground comes in behind the head and the tabs, just as much as their words need (in the light theme over a dark one). */
@Composable
private fun CloudHeadShade(appearance: Appearance) {
    val colors = LocalDelosColors.current
    val hero = LocalShell.current.hero ?: return
    val opacity = appearance.heroOpacity / 100f
    val light = HeroBitmaps.luma(hero.id)?.over(.05f, .1f, .95f, .5f, colors.bg.luminance(), opacity)
    val need = if (light == null) 0f else if (colors.dark) 1f - .16f / light.coerceAtLeast(.001f) else 1f - (1f - .5f) / (1f - light).coerceAtLeast(.001f)
    val shade by animateFloatAsState(need.coerceIn(0f, .8f), tween(if (LocalReducedMotion.current || rememberTv()) 0 else XboxCloudBackdrop.TURNS), label = "cloudShade")
    Box(Modifier.fillMaxSize().drawBehind {
        if (shade > 0f) drawRect(Brush.verticalGradient(0f to colors.bg.copy(alpha = shade), .3f to colors.bg.copy(alpha = shade), .55f to colors.bg.copy(alpha = 0f)))
    })
}

/** The tabs and the tools at their end. Tabs give way to the tools: the shoulder badges go first, then the others' counts. */
@Composable
private fun CloudTabs(state: XboxCloudState, layout: XboxCloudLayout, modifier: Modifier, bar: FocusRequester, above: FocusRequester?, under: (fromEnd: Int) -> FocusRequester, onFocused: () -> Unit,
                      onShelf: (CloudShelf) -> Unit, onScope: () -> Unit, onSearch: () -> Unit, onFilter: () -> Unit) {
    val filter = state.filter
    val catalog = state.catalog
    val tabs = catalog.shelves.filter { it.tab }
    val badges = !layout.narrow && !rememberTv()
    val scope = stringResource(if (layout.narrow) R.string.xbox_cloud_only_mine_short else R.string.xbox_cloud_only_mine)
    // A narrow stage where long names leave the switch's words no room shows its mark alone; the tabs are never cut
    val worded = !layout.narrow || run {
        val measurer = rememberTextMeasurer()
        val label = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = SettingsLayout.TAB_LABEL.tpx)
        val names = tabs.map { stringResource(it.label) }
        val count = groupedNumber(catalog.count(filter))
        val k = stageUnit()
        remember(names, count, scope, label, k, layout) {
            fun width(text: String) = measurer.measure(text, label).size.width / k
            val row = names.sumOf { (width(it) + 32f).toDouble() }.toFloat() + 10f + width(count)
            row + TOOLS_GAP + 48f + 42f + width(scope) + 2 * (12f + 60f) <= layout.width
        }
    }

    fun beside(fromEnd: Int) = Modifier.focusProperties {
        if (above != null) up = above
        down = under(fromEnd)
    }
    Row(modifier.offset(x = layout.left.px).width(layout.width.px).height(XboxCloudLayout.TABS_HEIGHT.px).staggerEntrance(2),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        // The badge's border stands on the content's edge
        SelectionPillHost(Modifier.weight(1f, fill = false).offset(x = if (!badges) 0.px else (-SHOULDER_OUTSET).px).height(XboxCloudLayout.TABS_HEIGHT.px)) {
            if (badges) ShoulderLabel(GlyphRole.LEFT_SHOULDER)
            tabs.forEach { shelf ->
                val selected = shelf == filter.shelf || shelf == CloudShelf.ALL && !filter.shelf.tab
                val count = remember(catalog, filter, shelf) { catalog.count(filter.copy(shelf = shelf)) }
                TabPill(null, stringResource(shelf.label), selected, Modifier, note = groupedNumber(count).takeIf { selected || !layout.compact }, padding = if (layout.narrow) 16f else 24f) { onShelf(shelf) }
            }
            if (badges) ShoulderLabel(GlyphRole.RIGHT_SHOULDER)
        }
        FocusRow(FocusSpacing.PILL, if (layout.narrow) 12f else 16f, anchor = BreathAnchor.END) {
            CloudTool(if (filter.everything) Symbols.CLOUD else Symbols.CHECK, scope, on = !filter.everything,
                beside(1).focusRequester(bar), words = worded, onFocused = onFocused, onClick = onScope)
            CloudTool(Symbols.SEARCH, stringResource(R.string.shell_hint_search), on = false, beside(0), onFocused = onFocused, cue = Cue.OPEN, onClick = onSearch)
            CloudTool(Symbols.FILTER, stringResource(R.string.shell_hint_filter), on = filter.count > 0, beside(0), count = filter.count, onFocused = onFocused, cue = Cue.OPEN, onClick = onFilter)
        }
    }
}

/** The least room between the tabs and the tools. */
private const val TOOLS_GAP = 16f

/** Nothing to show: which question left nothing, and the way back. */
@Composable
private fun CloudNothing(state: XboxCloudState, layout: XboxCloudLayout, first: FocusRequester, onFocused: () -> Unit) {
    val colors = LocalDelosColors.current
    val filter = state.filter
    val outside = if (state.search != null || filter.everything) 0 else remember(state.catalog, filter) { state.catalog.count(filter.copy(everything = true)) }
    if (state.search?.isBlank() == true) return
    val top = if (state.search != null) layout.pinnedY else layout.gridY
    Column(Modifier.offset(layout.left.px, top.px).width(layout.width.px).height((layout.bottom - top).px),
        verticalArrangement = Arrangement.spacedBy(16.px, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        val title = when {
            state.search != null -> stringResource(R.string.xbox_cloud_search_none)
            filter.shelf != CloudShelf.ALL -> stringResource(R.string.xbox_cloud_empty_shelf, stringResource(filter.shelf.label))
            else -> stringResource(R.string.xbox_cloud_empty)
        }
        BasicText(title, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 38.tpx, textAlign = TextAlign.Center))
        val note = if (state.search != null) stringResource(R.string.xbox_cloud_search_none_note) else if (outside > 0) pluralStringResource(R.plurals.xbox_cloud_empty_outside, outside, groupedNumber(outside)) else null
        if (note != null) BasicText(note, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 26.tpx, textAlign = TextAlign.Center))
        if (state.search == null) FocusRow(FocusSpacing.PILL, 24f) {
            if (outside > 0) PillButton(stringResource(R.string.xbox_cloud_show_others), Symbols.CLOUD, { state.filter { it.copy(everything = true) } }, Modifier.focusRequester(first).zoneFocus(onFocused), primary = true)
            PillButton(stringResource(R.string.xbox_cloud_clear), Symbols.REFRESH, { state.filter { it.cleared() } }, (if (outside > 0) Modifier else Modifier.focusRequester(first)).zoneFocus(onFocused), primary = outside == 0)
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
private fun CloudLetter(name: String?) {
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
    LaunchedEffect(field) { snapshotFlow { field.text.toString() }.collectLatest { state.search(it) } }
    TextFieldPill(field, Symbols.SEARCH, Modifier.offset(layout.left.px, (layout.top - (FIELD_HEIGHT - XboxCloudLayout.TABS_HEIGHT) / 2).px).zoneFocus(onFocused),
        placeholder = stringResource(R.string.xbox_cloud_search_field), maxLength = 60, width = layout.width, onDone = onDone, opened = true)
}

/** Writes the hint bar's buttons and its note ([XboxCloudBar]). */
@Composable
private fun CloudBarTexts(state: XboxCloudState, layout: XboxCloudLayout, zone: CloudZone, game: CloudGame?, ahead: com.limelight.xbox.CloudAhead?, inRows: Boolean) {
    val res = textResources()
    val failed = state.library.state.collectAsStateWithLifecycle().value.failure != null
    val onGame = zone == CloudZone.GRID && state.page.games.isNotEmpty() || zone == CloudZone.BOX
    val hints = listOfNotNull(
        Hint(Glyph.A, res.getString(if (onGame) R.string.shell_hint_start else R.string.shell_hint_select)),
        if (state.search != null) null else Hint(Glyph.X, res.getString(if (onGame) R.string.overview_game_info else R.string.shell_hint_search)),
        if (state.search != null) null else Hint(Glyph.Y, res.getString(R.string.shell_hint_filter)),
        if (state.search != null || !onGame) null else Hint(Glyph.L2, res.getString(R.string.xbox_cloud_hint_size), pair = Glyph.R2),
        if (onGame) Hint(Glyph.MENU_RIGHT, res.getString(R.string.shell_hint_options)) else null,
        Hint(Glyph.B, res.getString(if (inRows && state.search == null) R.string.xbox_cloud_hint_up else R.string.shell_hint_back)),
    )
    val changes = state.changes
    val games = state.page.games.size
    val note = when {
        failed -> CloudNote(null, stringResource(R.string.xbox_cloud_offline_note), Symbols.WIFI_OFF, warns = true)
        ahead != null -> CloudNote(null, stringResource(R.string.xbox_cloud_covers, groupedNumber(ahead.kept), groupedNumber(ahead.total)), busy = true)
        changes.any -> CloudNote(
            listOfNotNull(changes.came.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.xbox_cloud_came, it, it) }, changes.going.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.xbox_cloud_going, it, it) }).joinToString(" · "),
            stringResource(R.string.xbox_cloud_settles), Symbols.SPARKLE)
        state.search != null -> if (state.search.isNullOrBlank()) CloudNote(null, stringResource(R.string.xbox_cloud_search_all)) else CloudNote(pluralStringResource(R.plurals.xbox_cloud_games, games, groupedNumber(games)), stringResource(R.string.xbox_cloud_in_catalogue))
        onGame && game != null -> CloudNote(game.name, listOfNotNull(game.categories.firstOrNull(), rememberPlayed(state.library, game.id)?.let { playedText(res, it) }).joinToString(" · ").ifEmpty { null })
        else -> CloudNote(pluralStringResource(R.plurals.xbox_cloud_games, games, groupedNumber(games)),
            state.filter.genres.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: stringResource(if (state.filter.everything) R.string.xbox_cloud_in_catalogue else R.string.xbox_cloud_in_plan))
    }
    SideEffect {
        XboxCloudBar.hints = hints
        XboxCloudBar.note = note
    }
}

/** The focus rests this long before the background follows it. */
private const val HERO_RESTS = 260L
