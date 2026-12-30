package com.limelight.shell.xbox

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.R
import com.limelight.shell.LocalShell
import com.limelight.shell.Screen
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.pluralStringResource
import com.limelight.shell.platform.stringResource
import com.limelight.shell.screens.ChipFocus
import com.limelight.shell.screens.FilterChip
import com.limelight.shell.screens.LibraryFilterLayout
import com.limelight.shell.ui.*
import com.limelight.xbox.CloudGame
import dev.chrisbanes.haze.HazeState
import com.limelight.xbox.CloudPlayers
import com.limelight.xbox.CloudReset
import com.limelight.xbox.CloudRunning
import com.limelight.xbox.XboxFailure
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The layers over the cloud's page: the filter from the right, the start card in the middle. The shell draws the scrim under them. */
@Composable
internal fun XboxCloudLayer(sheet: XboxCloudSheet?, haze: HazeState, onDismiss: () -> Unit) {
    val state = XboxCloudState.current ?: return
    val stage = LocalStage.current
    val reduced = LocalReducedMotion.current
    val tv = rememberTv()
    val k = stageUnit()
    var shown by remember { mutableStateOf(sheet) }
    if (sheet != null) shown = sheet
    val slide = if (reduced || tv) 0 else (60 * k).toInt()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopEnd) {
        AnimatedVisibility(sheet == XboxCloudSheet.Filter,
            enter = fadeIn(tween(if (tv) 0 else 460, easing = EaseOut)) + slideInHorizontally(tween(460, easing = EaseOut)) { slide },
            exit = fadeOut(tween(if (tv) 0 else 200, easing = Motion.In)) + slideOutHorizontally(tween(200, easing = Motion.In)) { slide }) {
            FilterSheet(state, haze, sheet == XboxCloudSheet.Filter)
        }
    }
    Box(Modifier.fillMaxSize().contentAreaPadding(), contentAlignment = Alignment.Center) {
        AnimatedVisibility(sheet is XboxCloudSheet.Start, enter = fadeIn(tween(if (tv) 0 else 300, easing = Motion.Ease)), exit = fadeOut(tween(if (tv) 0 else Motion.EXIT, easing = Motion.Ease))) {
            val start = shown as? XboxCloudSheet.Start ?: return@AnimatedVisibility
            val open = sheet is XboxCloudSheet.Start
            val flight = transition.animateFloat(transitionSpec = {
                if (reduced || tv) tween(0) else if (targetState == androidx.compose.animation.EnterExitState.Visible) tween(460, easing = Motion.Glide) else tween(230, easing = Motion.Ease)
            }, label = "cloudFlight") { if (it == androidx.compose.animation.EnterExitState.Visible) 1f else 0f }
            StartCard(state, haze, start, open, flight, stage, onDismiss)
        }
    }
}

/**
 * Draws what follows on its way between [from] (root pixels, a cover or a wide card) and its own place, [progress] 0 there and 1 here. A wide
 * card shows another picture: the cover grows out of its middle and fades in, never stretched.
 */
internal fun Modifier.cloudFlight(from: Rect?, progress: () -> Float): Modifier = if (from == null) this else composed {
    var place by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
    onGloballyPositioned { place = it }.graphicsLayer {
        val p = progress()
        if (p == 1f) return@graphicsLayer
        val to = place?.takeIf { it.isAttached }?.boundsInRoot()
        if (to == null || to.height <= 0f) {
            // Its place is known a frame later: until then the cover it comes from still stands there, and this one would flash at the end of its way
            alpha = 0f
            return@graphicsLayer
        }
        transformOrigin = TransformOrigin(0f, 0f)
        val wide = from.width > from.height
        val scale = from.height / to.height
        scaleX = Motion.lerp(scale, 1f, p)
        scaleY = scaleX
        translationX = (from.left + (from.width - to.width * scale) / 2f - to.left) * (1f - p)
        translationY = (from.top - to.top) * (1f - p)
        if (wide) alpha = p.coerceIn(0f, 1f)
    }
}

/** The window over the cloud's page, whose picture is [haze]'s; without live glass its solid plate. */
@Composable
private fun Modifier.layerPanel(shape: RoundedCornerShape, haze: HazeState): Modifier {
    val colors = LocalDelosColors.current
    return (if (windowLook() == GlassLook.GLASS) glassWindow(shape, haze) else clip(shape).background(colors.surface3.compositeOver(colors.bg))).border(1.px, colors.line, shape)
}

// ---- The filter ----

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun FilterSheet(state: XboxCloudState, haze: HazeState, open: Boolean) {
    val stage = LocalStage.current
    val feedback = LocalFeedback.current
    val shell = LocalShell.current
    val colors = LocalDelosColors.current
    val shape = RoundedCornerShape(40.px)
    val first = remember { FocusRequester() }
    if (open) InitialFocus(first)
    // A choice may take the focused chip away, X the button that rests then: the first chip takes the focus
    var held by remember { mutableStateOf(false) }
    var losses by remember { mutableIntStateOf(0) }
    LaunchedEffect(losses) {
        if (losses == 0 || held || !open) return@LaunchedEffect
        feedback.silenceNextFocus()
        runCatching { first.requestFocus() }
    }
    val filter = state.filter
    val catalog = state.catalog
    val layout = remember(stage, state.columnsVersion) { XboxCloudLayout(stage, true, state.columns(XboxCloudLayout.kind(stage))) }
    val area = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
    val sheet = minOf(if (layout.flat) 760f else 690f, layout.width)
    val room = sheet - 2 * SHEET_SIDE
    Column(Modifier.padding(top = area.top.px, bottom = area.bottom.px, end = StatusBarLayout.edge(stage.safe.right).px)
        .width(sheet.px).height(area.height.px)
        .onFocusChanged { if (held && !it.hasFocus) losses++; held = it.hasFocus }.focusTrap(open)
        .layerPanel(shape, haze)
        .padding(start = SHEET_SIDE.px, end = SHEET_SIDE.px, top = 32.px, bottom = 26.px), verticalArrangement = Arrangement.spacedBy(14.px)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val title = stringResource(R.string.shell_hint_filter)
            val search = stringResource(R.string.shell_hint_search)
            val titleStyle = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 38.tpx)
            val countStyle = TextStyle(color = if (filter.count > 0) colors.accentText else colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 24.tpx)
            val whole = catalog.library.games.size
            val longest = pluralStringResource(R.plurals.xbox_cloud_games, whole, groupedNumber(whole))
            val measurer = rememberTextMeasurer()
            val k = stageUnit()
            // By the largest number there can be, so a choice does not change the button
            val words = remember(title, search, longest, titleStyle, k, room) {
                fun width(text: String, style: TextStyle) = measurer.measure(text, style, maxLines = 1, softWrap = false).size.width / k
                width(title, titleStyle) + width(search, countStyle) + width(longest, countStyle) + SEARCH_SIDES + 2 * SEARCH_AIR <= room
            }
            BasicText(title, maxLines = 1, softWrap = false, style = titleStyle)
            // A pad skips the magnifier over the covers unless on a TV (owner, 2026-12-29): this is its way to the search. It takes no height: the
            // questions start where they would without it
            Box(Modifier.padding(start = SEARCH_AIR.px).height(0.px).wrapContentHeight(unbounded = true)) {
                CloudTool(Symbols.SEARCH, search, on = false, Modifier, words = words, onFocused = {}, cue = Cue.OPEN) {
                    // The field takes the focus, not the cover the sheet was opened from
                    shell.takeReturnFocus()
                    shell.closeLayer()
                    state.zone = CloudZone.SEARCH
                    state.search("")
                }
            }
            Spacer(Modifier.weight(1f))
            val count = state.page.games.size
            BasicText(pluralStringResource(R.plurals.xbox_cloud_games, count, groupedNumber(count)), maxLines = 1, softWrap = false, style = countStyle)
        }
        val scroll = rememberScrollState()
        val k = stageUnit()
        val intoView = rememberMarginBringIntoView(scroll, before = 90f * k, after = 76f * k, stagePx = k)
        RowGlideHost(ChipFocus.LOOK.ring, corner = 999f, focusScale = ChipFocus.LOOK.scale, fill = null, glow = null,
            modifier = Modifier.weight(1f).focusRoom(horizontal = 12.px).fadeEdges(stage, scroll, 46f, 46f)) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides intoView) {
                Column(Modifier.smoothWheelScrolling(scroll).verticalScroll(scroll).padding(horizontal = 12.px, vertical = 12.px), verticalArrangement = Arrangement.spacedBy(LibraryFilterLayout.SECTION_GAP.px)) {
                    @Composable fun Group(icon: String, title: Int, chips: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(CHIP_ROWS.px)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
                            Symbol(icon, 27.tpx, colors.accent2Text)
                            BasicText(stringResource(title), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 24.tpx))
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(ChipFocus.BASE_GAP.px), verticalArrangement = Arrangement.spacedBy(CHIP_ROWS.px)) { chips() }
                    }
                    @Composable fun Chip(label: String, on: Boolean, change: (CloudFilter) -> CloudFilter, modifier: Modifier = Modifier, count: Int? = null) =
                        FilterChip(label, on, { state.filter(change = change) }, modifier, count = count)
                    val counts = remember(catalog, filter) { catalog.counts(filter) }
                    Group(Symbols.CLOUD, R.string.xbox_cloud_filter_scope) {
                        Chip(stringResource(R.string.xbox_cloud_scope_mine), !filter.everything, { it.copy(everything = false) }, if (!filter.everything) Modifier.focusRequester(first) else Modifier, counts.mine)
                        Chip(stringResource(R.string.xbox_cloud_scope_all), filter.everything, { it.copy(everything = true) }, if (filter.everything) Modifier.focusRequester(first) else Modifier, counts.everything)
                    }
                    val shelves = catalog.shelves(filter.everything)
                    if (shelves.size > 1) Group(Symbols.SPARKLE, R.string.xbox_cloud_filter_shelf) {
                        shelves.forEach { shelf ->
                            Chip(stringResource(shelf.label), shelf == filter.shelf, { it.copy(shelf = if (it.shelf == shelf) CloudShelf.ALL else shelf) }, count = counts.shelves[shelf])
                        }
                    }
                    val genres = remember(catalog, filter) { catalog.genres(filter) }
                    if (genres.isNotEmpty()) Group(Symbols.GENRE_UNKNOWN, R.string.xbox_cloud_filter_genre) {
                        genres.forEach { (genre, games) -> Chip(genre, genre in filter.genres, { it.copy(genres = it.genres.toggle(genre)) }, count = games) }
                    }
                    Group(Symbols.SWITCH_ACCOUNT, R.string.xbox_cloud_filter_players) {
                        CloudPlayers.entries.forEach { players -> Chip(stringResource(players.label), players in filter.players, { it.copy(players = it.players.toggle(players)) }, count = counts.players[players]) }
                    }
                    Group(Symbols.TOUCH_APP, R.string.xbox_cloud_filter_controls) { Chip(stringResource(R.string.xbox_cloud_touch), filter.touch, { it.copy(touch = !it.touch) }, count = counts.touch) }
                    Group(Symbols.SORT, R.string.xbox_cloud_filter_sort) { CloudSort.entries.forEach { sort -> Chip(stringResource(sort.label), sort == filter.sort, { it.copy(sort = sort) }) } }
                    if (layout.choices.first < layout.choices.last) Group(Symbols.GRID_VIEW, R.string.xbox_cloud_filter_columns) {
                        layout.choices.forEach { n -> FilterChip("$n", n == layout.columns, { state.setColumns(XboxCloudLayout.kind(stage), n) }) }
                    }
                }
            }
        }
        val changed = !filter.plain || filter.everything
        PillButton(stringResource(R.string.xbox_cloud_clear), Symbols.REFRESH, { state.filter { it.cleared() } },
            Modifier.alpha(if (changed) 1f else .4f).then(if (changed) Modifier else Modifier.focusProperties { canFocus = false }), compact = true, glyph = Glyph.X)
    }
}

/** The filter's padding at each side; and what the search button adds to its word: its own padding, the magnifier and the gap after it. */
private const val SHEET_SIDE = 38f
private const val SEARCH_SIDES = 2 * 24f + 30f + 12f
/** Beside the search button: the focus air from its ring, at its usual width. */
private val SEARCH_AIR = kotlin.math.ceil(FocusSpacing.AIR + XboxCloudLayout.TOOL.reach(190f))

private fun <T> Set<T>.toggle(value: T): Set<T> = if (value in this) this - value else this + value

internal val CloudPlayers.label: Int get() = when (this) {
    CloudPlayers.SOLO -> R.string.xbox_cloud_players_solo
    CloudPlayers.ONLINE -> R.string.xbox_cloud_players_online
    CloudPlayers.LOCAL -> R.string.xbox_cloud_players_local
}

/** From a chip to the row under it and to its heading: the focus air beside the focused one. */
private val CHIP_ROWS = kotlin.math.ceil(FocusSpacing.AIR + ChipFocus.LOOK.reach(ChipFocus.HEIGHT))

/** Around and between the start card's parts: the focus air beside a button as wide as the longest. */
private const val CARD_AIR = 48f

// ---- The start ----

/** Why a game starts, or does not. The first that is true. */
internal enum class CloudStart(val icon: String, val starts: Boolean = false) {
    OUTSIDE(Symbols.PLAN), NO_HOURS(Symbols.TIMER), OFFLINE(Symbols.WIFI_OFF), OTHER(Symbols.WARNING, starts = true), WAIT(Symbols.HOURGLASS_TOP, starts = true), NOW(Symbols.CHECK, starts = true), UNKNOWN(Symbols.CLOUD, starts = true);

    companion object {
        /** [answer]: null while nothing is known yet. Only its own silence means that there is no connection, never an older check's. */
        fun of(game: CloudGame, library: com.limelight.xbox.CloudLibrary, answer: CloudAnswer?): CloudStart = when {
            !game.playable -> OUTSIDE
            library.time?.let { !it.unlimited && it.leftMinutes <= 0 } == true -> NO_HOURS
            answer == null -> UNKNOWN
            // Also the same game: the service starts nothing beside a running session
            answer.running != null && answer.running.sessions > 0 -> OTHER
            answer.asking -> UNKNOWN
            answer.running == null && answer.wait == null -> OFFLINE
            answer.wait == null -> UNKNOWN
            answer.wait > 0 -> WAIT
            else -> NOW
        }
    }
}

/** What the service says of a start now: what runs, and then the wait, while [asking]; both null: it did not answer. */
internal class CloudAnswer(val running: CloudRunning?, val wait: Int?, val asking: Boolean = false)

@Composable
internal fun rememberCloudAnswer(state: XboxCloudState, game: CloudGame, tries: Int = 0): State<CloudAnswer?> = produceState<CloudAnswer?>(null, state, game.id, tries) {
    value = null
    if (!game.playable) return@produceState
    // The sessions first: they decide whether a start is possible at all
    val running = state.library.running()
    value = CloudAnswer(running, null, asking = true)
    value = CloudAnswer(running, state.library.wait(game.id))
}

/** The start card: the pressed cover flies into it; what the start means, and the buttons. */
@Composable
private fun StartCard(state: XboxCloudState, haze: HazeState, start: XboxCloudSheet.Start, open: Boolean, flight: State<Float>, stage: StageMetrics, onDismiss: () -> Unit) {
    val shell = LocalShell.current
    val colors = LocalDelosColors.current
    val context = LocalContext.current
    val feedback = LocalFeedback.current
    val res = textResources()
    val scope = rememberCoroutineScope()
    val game = start.game
    val now = state.library.state.collectAsStateWithLifecycle()
    // Not again with every cover that comes
    val library by remember(now) { derivedStateOf { now.value.copy(ahead = null) } }
    val layout = remember(stage) { XboxCloudLayout(stage, false) }
    var tries by remember { mutableIntStateOf(0) }
    val answer by rememberCloudAnswer(state, game, tries)
    val verdict = CloudStart.of(game, library, answer)
    val stays by rememberUpdatedState(open)
    val cover = if (layout.narrow) 200f else if (layout.flat) 210f else 250f
    val shape = RoundedCornerShape(40.px)
    val first = remember { FocusRequester() }
    val second = remember { FocusRequester() }
    if (open) InitialFocus(first)
    var busy by remember { mutableStateOf(false) }
    val lends = start.from != null && start.from.width < start.from.height && !LocalReducedMotion.current && !rememberTv()
    DisposableEffect(game.id) {
        if (lends) state.lent = game.id
        // Not the cover that flies back out of Game info
        onDispose { if (lends) state.lent = null }
    }
    // A press meant for "Play" must not end the other device's game, or lead elsewhere, when the answer comes under the thumb
    val plain = verdict.starts && verdict != CloudStart.OTHER
    var settled by remember(plain, verdict) { mutableStateOf(plain) }
    LaunchedEffect(plain, verdict) {
        delay(BUTTON_SETTLES)
        settled = true
    }
    fun play() {
        if (busy) return
        busy = true
        scope.launch {
            val ended = verdict == CloudStart.OTHER
            if (ended && !state.library.endRunning()) {
                busy = false
                shell.showToast(res.getString(R.string.xbox_cloud_other_failed), Symbols.ERROR)
                return@launch
            }
            // A press before the answer waits for it; what then speaks against a start is shown first
            val known = snapshotFlow { answer }.filterNotNull().first()
            busy = false
            if (!ended && known.running?.sessions.let { it == null || it > 0 } && !CloudStart.of(game, library, known).let { it.starts && it != CloudStart.OTHER }) return@launch
            // The player went back meanwhile
            if (!stays) return@launch
            onDismiss()
            XboxHandOver.start(shell, context, feedback, game)
        }
    }
    val ways = rememberCloudWays(game, verdict)
    if (ways != null) {
        WaysCard(state, haze, start, ways, verdict, answer, library.time, busy, layout, flight, stage, open, first) { way ->
            when {
                way.console != null -> {
                    onDismiss()
                    XboxHandOver.startOnConsole(shell, context, feedback, way.console, game)
                }
                verdict == CloudStart.OFFLINE -> tries++
                settled -> play()
            }
        }
        return
    }
    val card = minOf(if (layout.narrow) 940f else 1040f, layout.width)
    Box(Modifier.width(card.px).focusTrap(open)) {
        Box(Modifier.matchParentSize().layerPanel(shape, haze))
        Row(Modifier.padding(CARD_AIR.px), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CARD_AIR.px)) {
            CloudCoverArt(state.library, game, cover, Modifier.cloudFlight(start.from, flight::value).size(cover.px, (cover * 1.5f).px).clip(RoundedCornerShape(24.px)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.px)) {
                BasicText(game.name, Modifier.staggerEntrance(0, Motion.MENU_DELAY), maxLines = 3, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = (if (game.name.length > 40 || layout.narrow) 32 else 42).tpx, lineHeight = 1.18.em))
                val warn = verdict < CloudStart.WAIT
                val several = (answer?.running?.sessions ?: 0) > 1
                val same = !several && answer?.running?.game?.id == game.id
                val title = when (verdict) {
                    CloudStart.OUTSIDE -> stringResource(R.string.xbox_cloud_outside_title)
                    CloudStart.NO_HOURS -> stringResource(if (library.time?.resets == CloudReset.MONTHLY) R.string.xbox_problem_playtime_title else R.string.xbox_cloud_hours_none)
                    CloudStart.OFFLINE -> stringResource(R.string.xbox_sign_in_failed_title)
                    CloudStart.OTHER -> if (several) stringResource(R.string.xbox_cloud_other_several) else if (same) stringResource(R.string.xbox_cloud_same) else answer?.running?.game?.name?.let { stringResource(R.string.xbox_cloud_other, it) } ?: stringResource(R.string.xbox_cloud_other_unknown)
                    CloudStart.WAIT -> answer?.wait?.let { stringResource(R.string.xbox_cloud_queue, it) }
                    CloudStart.NOW -> stringResource(R.string.xbox_cloud_no_wait)
                    CloudStart.UNKNOWN -> null
                }
                // Its line stands there while the service is asked, so the buttons stay where they are
                Row(Modifier.heightIn(min = 40.px).staggerEntrance(1, Motion.MENU_DELAY), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
                    if (title == null) {
                        if (answer?.asking != false) Spinner(30f)
                    } else {
                        Symbol(verdict.icon, 34.tpx, if (warn) StatusColors.warnText(colors.dark) else colors.accentText)
                        BasicText(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 28.tpx))
                    }
                }
                val note = when (verdict) {
                    CloudStart.OUTSIDE -> stringResource(R.string.xbox_cloud_outside_text)
                    CloudStart.NO_HOURS -> stringResource(if (library.time?.resets == CloudReset.MONTHLY) R.string.xbox_cloud_none_text else R.string.xbox_cloud_none_text_unknown)
                    CloudStart.OFFLINE -> stringResource(R.string.xbox_sign_in_failed)
                    CloudStart.OTHER -> stringResource(if (several) R.string.xbox_cloud_other_several_text else if (same) R.string.xbox_cloud_same_text else R.string.xbox_cloud_other_text)
                    CloudStart.WAIT -> if ((answer?.wait ?: 0) > BUSY_FROM) stringResource(R.string.xbox_cloud_wait_text) else null
                    else -> null
                }
                if (note != null) BasicText(note, Modifier.staggerEntrance(2, Motion.MENU_DELAY), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 25.tpx, lineHeight = 1.4.em))
                if (verdict.starts) library.time?.let { time ->
                    val low = !time.unlimited && time.leftMinutes < LOW_MINUTES
                    Row(Modifier.staggerEntrance(3, Motion.MENU_DELAY), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
                        Symbol(Symbols.TIMER, 30.tpx, if (low) StatusColors.warnText(colors.dark) else colors.text2)
                        BasicText(if (time.unlimited) stringResource(R.string.xbox_cloud_hours_free) else stringResource(if (time.resets == CloudReset.MONTHLY) R.string.xbox_cloud_hours_left_month else R.string.xbox_cloud_hours_left, xboxTime(time.leftMinutes)),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = if (low) StatusColors.warnText(colors.dark) else colors.text2, fontFamily = Figtree, fontSize = 24.tpx))
                    }
                }
                Spacer(Modifier.height(0.px))
                val small = layout.narrow
                val measurer = rememberTextMeasurer()
                val k = stageUnit()
                val pillText = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = (if (small) 24 else 26).tpx)
                val labels = listOfNotNull(when (verdict) {
                    CloudStart.OUTSIDE -> stringResource(R.string.xbox_cloud_similar_mine)
                    CloudStart.NO_HOURS -> stringResource(R.string.xbox_problem_playtime_action)
                    CloudStart.OFFLINE -> stringResource(R.string.stream_result_try_again)
                    CloudStart.OTHER -> stringResource(R.string.xbox_cloud_other_go)
                    else -> stringResource(R.string.xbox_cloud_start)
                }, stringResource(R.string.shell_hint_back))
                val room = card - 3 * CARD_AIR - cover
                val beside = remember(labels, room, pillText, k) { labels.sumOf { (measurer.measure(it, pillText).size.width / k + if (small) 98f else 126f).toDouble() } + FocusSpacing.AIR <= room }
                val alone = verdict == CloudStart.OUTSIDE && game.categories.isEmpty()
                // The answer may change the buttons under the player's thumb, or their line for a column: the focus stays on the one it was on, and in the card
                var onBack by remember { mutableStateOf(false) }
                val form = beside to alone
                val drawn = remember { arrayOf(form) }
                DisposableEffect(form) {
                    if (drawn[0] != form && open) {
                        feedback.silenceNextFocus()
                        runCatching { (if (onBack && !alone) second else first).requestFocus() }
                    }
                    drawn[0] = form
                    onDispose { }
                }
                val buttons = @Composable {
                    // One button for every verdict: another one in its place would come without the focus
                    val (icon, act) = when (verdict) {
                        CloudStart.OUTSIDE -> if (alone) Symbols.ARROW_BACK to onDismiss else Symbols.SPORTS_ESPORTS to {
                            onDismiss()
                            state.info = null
                            state.search(null)
                            state.filter { CloudFilter(sort = it.sort, genres = setOf(game.categories.first())) }
                        }
                        CloudStart.NO_HOURS -> Symbols.CONSOLE_XBOX to {
                            onDismiss()
                            XboxHalves.cloud = false
                            shell.navigate(Screen.Start)
                        }
                        CloudStart.OFFLINE -> Symbols.REFRESH to { tries++; Unit }
                        else -> Symbols.PLAY_ARROW to ::play
                    }
                    PillButton(if (alone) labels.last() else labels.first(), icon, { if (alone || settled) act() }, Modifier.focusRequester(first).onFocusChanged { if (it.isFocused) onBack = false },
                        primary = true, compact = small, clickCue = if (alone) Cue.BACK else if (verdict.starts) null else Cue.SELECT, trailing = if (busy) ({ Spinner(28f, color = colors.onFill) }) else null)
                    if (!alone) PillButton(labels.last(), Symbols.ARROW_BACK, onDismiss, Modifier.focusRequester(second).onFocusChanged { if (it.isFocused) onBack = true }, compact = small, clickCue = Cue.BACK)
                }
                // Long words put the buttons under each other, never out of the card
                val steps = Modifier.staggerEntrance(4, Motion.MENU_DELAY)
                if (beside) FocusRow(FocusSpacing.PILL, FocusSpacing.AIR, steps, anchor = BreathAnchor.START) { buttons() }
                else FocusColumn(FocusSpacing.AIR, steps, horizontalAlignment = Alignment.Start) { buttons() }
            }
        }
    }
}

/** A wait longer than this many minutes is said to come from many players. */
private const val BUSY_FROM = 9

/** So long the button takes no press after it changed to ending another device's game. */
/** The start card with a row for each way to play ("Cloud or console", variant B): the cover, the name and the rows, which scroll where the card has no room for all. */
@Composable
private fun WaysCard(state: XboxCloudState, haze: HazeState, start: XboxCloudSheet.Start, ways: List<CloudWay>, verdict: CloudStart, answer: CloudAnswer?, time: com.limelight.xbox.CloudTime?, busy: Boolean, layout: XboxCloudLayout,
                     flight: State<Float>, stage: StageMetrics, open: Boolean, first: FocusRequester, onWay: (CloudWay) -> Unit) {
    val colors = LocalDelosColors.current
    val context = LocalContext.current
    val game = start.game
    val account by rememberXbox().account.collectAsStateWithLifecycle()
    val texts = ways.map { wayText(it, account, verdict, answer, time) }
    val most = wayTextsAtMost(ways, texts, account)
    val memory = remember { CloudWayMemory(context) }
    val begins = remember(game.id) { CloudWay.first(ways) { memory.last(game, it) }.id }
    val shape = RoundedCornerShape(40.px)
    val area = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
    val card = minOf(WAYS_CARD, layout.width)
    val cover = minOf(if (layout.narrow) 200f else 250f, (area.height - 60f) / 1.5f)
    val measure = WayStyle.measure()
    val measurer = rememberTextMeasurer()
    val k = stageUnit()
    val name = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = (if (game.name.length > 40 || layout.narrow) 32 else 42).tpx, lineHeight = 1.18.em)
    val fit = remember(most.map { it.title to it.line }, card, cover, area.height, measure, name, stage) {
        fun inner(padding: Float) = card - 2 * padding - cover - WAYS_BESIDE
        CloudWaysFit.of(
            fits = { low ->
                val form = CloudWaysFit(false, low)
                most.all { text ->
                    val one = text.first?.let { measure(it, WayStyle.first, WayStyle.FIRST) } ?: 0f
                    val two = text.second?.let { measure(if (low) " · $it" else it, WayStyle.second, WayStyle.SECOND) } ?: 0f
                    measure(text.title, WayStyle.label, WayStyle.LABEL) + FocusSpacing.AIR + (if (low) one + two else maxOf(one, two)) + form.sides <= inner(form.padding)
                }
            },
            height = { form -> 2 * form.padding + maxOf(cover * 1.5f, nameHeight(measurer, game.name, name, inner(form.padding), k) + form.gap + ways.size * rowHeight(form, stage) + (ways.size - 1) * form.gap) }, room = area.height)
    }
    val titled = remember(fit, name, card, cover, k) { nameHeight(measurer, game.name, name, card - 2 * fit.padding - cover - WAYS_BESIDE, k) }
    Box(Modifier.width(card.px).focusTrap(open)) {
        Box(Modifier.matchParentSize().layerPanel(shape, haze))
        Row(Modifier.padding(fit.padding.px), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WAYS_BESIDE.px)) {
            CloudCoverArt(state.library, game, cover, Modifier.cloudFlight(start.from, flight::value).size(cover.px, (cover * 1.5f).px).clip(RoundedCornerShape(24.px)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(fit.gap.px)) {
                BasicText(game.name, Modifier.staggerEntrance(0, Motion.MENU_DELAY), maxLines = 2, overflow = TextOverflow.Ellipsis, style = name)
                CloudWayRows(ways, texts, asking = verdict == CloudStart.UNKNOWN && answer?.asking != false, busy, fit, area.height - 2 * fit.padding - titled - fit.gap, begins, open, first, onWay = { way ->
                    if (verdict != CloudStart.OFFLINE || way.console != null) memory.use(game, way)
                    onWay(way)
                })
            }
        }
    }
}

private fun nameHeight(measurer: androidx.compose.ui.text.TextMeasurer, name: String, style: TextStyle, width: Float, k: Float): Float =
    measurer.measure(name, style, maxLines = 2, constraints = androidx.compose.ui.unit.Constraints(maxWidth = (width * k).toInt().coerceAtLeast(1))).size.height / k

private fun rowHeight(form: CloudWaysFit, stage: StageMetrics): Float =
    form.row(stage.textPx(WayStyle.LABEL) * 1.2f, stage.textPx(WayStyle.FIRST) * 1.25f, stage.textPx(WayStyle.SECOND) * 1.25f)

/** The card with the rows, and from its cover to them. */
private const val WAYS_CARD = 1180f
private const val WAYS_BESIDE = 44f

private const val BUTTON_SETTLES = 700L
