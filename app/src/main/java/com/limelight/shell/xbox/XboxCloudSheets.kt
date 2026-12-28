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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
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
import com.limelight.shell.ui.*
import com.limelight.xbox.CloudGame
import com.limelight.xbox.CloudPlayers
import com.limelight.xbox.CloudReset
import com.limelight.xbox.CloudRunning
import com.limelight.xbox.XboxFailure
import kotlinx.coroutines.launch

/** The layers over the cloud's page: the filter from the right, the start card in the middle. The shell draws the scrim under them. */
@Composable
internal fun XboxCloudLayer(sheet: XboxCloudSheet?, onDismiss: () -> Unit) {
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
            FilterSheet(state, sheet == XboxCloudSheet.Filter)
        }
    }
    Box(Modifier.fillMaxSize().contentAreaPadding(), contentAlignment = Alignment.Center) {
        AnimatedVisibility(sheet is XboxCloudSheet.Start, enter = fadeIn(tween(if (tv) 0 else 300, easing = Motion.Ease)), exit = fadeOut(tween(if (tv) 0 else Motion.EXIT, easing = Motion.Ease))) {
            val start = shown as? XboxCloudSheet.Start ?: return@AnimatedVisibility
            val open = sheet is XboxCloudSheet.Start
            val flight = transition.animateFloat(transitionSpec = {
                if (reduced || tv) tween(0) else if (targetState == androidx.compose.animation.EnterExitState.Visible) tween(460, easing = Motion.Glide) else tween(230, easing = Motion.Ease)
            }, label = "cloudFlight") { if (it == androidx.compose.animation.EnterExitState.Visible) 1f else 0f }
            StartCard(state, start, open, flight, stage, onDismiss)
        }
    }
}

/**
 * Draws what follows on its way between [from] (root pixels, a cover or a wide card) and its own place, [progress] 0 there and 1 here. A wide
 * card shows another picture: the cover grows out of its middle and fades in, never stretched.
 */
internal fun Modifier.cloudFlight(from: Rect?, progress: () -> Float): Modifier = if (from == null) this else composed {
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    onGloballyPositioned { place[0] = it }.graphicsLayer {
        val p = progress()
        val to = place[0]?.takeIf { it.isAttached }?.boundsInRoot()
        if (p == 1f || to == null || to.height <= 0f) return@graphicsLayer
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

/** A panel over the scrim: there is nothing behind it for glass to blur, so it is its tint, dense enough to read on. */
@Composable
private fun Modifier.layerPanel(shape: RoundedCornerShape): Modifier {
    val colors = LocalDelosColors.current
    return clip(shape).background(colors.surface3.compositeOver(colors.bg)).border(1.px, colors.line, shape)
}

// ---- The filter ----

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun FilterSheet(state: XboxCloudState, open: Boolean) {
    val stage = LocalStage.current
    val colors = LocalDelosColors.current
    val shape = RoundedCornerShape(40.px)
    val first = remember { FocusRequester() }
    if (open) InitialFocus(first)
    val filter = state.filter
    val catalog = state.catalog
    val layout = remember(stage, state.columnsVersion) { XboxCloudLayout(stage, true, state.columns(XboxCloudLayout.kind(stage))) }
    val top = (if (stage.compact) 24f else 40f) + stage.safe.top
    val bottom = ScreenInsets.footerContent(ScreenFooter.HINT_BAR, stage.safe.bottom) + 20f
    Column(Modifier.padding(top = top.px, bottom = bottom.px, end = (28f + stage.safe.right).px)
        .width(minOf(if (layout.flat) 760f else 690f, stage.stageWidth - 60f).px).height((stage.stageHeight - top - bottom).px)
        .focusProperties { onExit = { if (open) cancelFocusChange() } }.focusTrap(open)
        .layerPanel(shape)
        .padding(start = 38.px, end = 38.px, top = 32.px, bottom = 26.px), verticalArrangement = Arrangement.spacedBy(14.px)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText(stringResource(R.string.shell_hint_filter), Modifier.weight(1f), style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 38.tpx))
            val count = state.page.games.size
            BasicText(pluralStringResource(R.plurals.xbox_cloud_games, count, groupedNumber(count)),
                style = TextStyle(color = if (filter.count > 0) colors.accentText else colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 24.tpx))
        }
        val scroll = rememberScrollState()
        val k = stageUnit()
        val intoView = rememberMarginBringIntoView(scroll, before = 90f * k, after = 76f * k, stagePx = k)
        RowGlideHost(FocusRing(ChipFocus.LOOK.band, ChipFocus.LOOK.outset), corner = 999f, focusScale = ChipFocus.LOOK.scale, fill = null, glow = null,
            modifier = Modifier.weight(1f).focusRoom(horizontal = 12.px).fadeEdges(stage, scroll, 46f, 46f)) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides intoView) {
                Column(Modifier.smoothWheelScrolling(scroll).verticalScroll(scroll).padding(horizontal = 12.px, vertical = 12.px), verticalArrangement = Arrangement.spacedBy(26.px)) {
                    @Composable fun Group(icon: String, title: Int, chips: @Composable () -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(14.px)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
                            Symbol(icon, 27.tpx, colors.accent2Text)
                            BasicText(stringResource(title), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 24.tpx))
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(CHIP_GAP.px), verticalArrangement = Arrangement.spacedBy(CHIP_GAP.px)) { chips() }
                    }
                    @Composable fun Chip(label: String, on: Boolean, change: (CloudFilter) -> CloudFilter, modifier: Modifier = Modifier, counted: Boolean = true, alone: CloudFilter = change(filter)) =
                        FilterChip(label, on, { state.filter(change = change) }, modifier, count = if (counted) remember(catalog, alone) { catalog.count(alone) } else null)
                    Group(Symbols.CLOUD, R.string.xbox_cloud_filter_scope) {
                        Chip(stringResource(R.string.xbox_cloud_scope_mine), !filter.everything, { it.copy(everything = false) }, if (!filter.everything) Modifier.focusRequester(first) else Modifier)
                        Chip(stringResource(R.string.xbox_cloud_scope_all), filter.everything, { it.copy(everything = true) }, if (filter.everything) Modifier.focusRequester(first) else Modifier)
                    }
                    if (catalog.shelves.size > 1) Group(Symbols.SPARKLE, R.string.xbox_cloud_filter_shelf) {
                        catalog.shelves.forEach { shelf ->
                            Chip(stringResource(shelf.label), shelf == filter.shelf, { it.copy(shelf = if (it.shelf == shelf) CloudShelf.ALL else shelf) }, alone = filter.copy(shelf = shelf))
                        }
                    }
                    val genres = remember(catalog, filter) { catalog.genres(filter) }
                    if (genres.isNotEmpty()) Group(Symbols.GENRE_UNKNOWN, R.string.xbox_cloud_filter_genre) {
                        genres.forEach { (genre, _) -> Chip(genre, genre in filter.genres, { it.copy(genres = it.genres.toggle(genre)) }, alone = filter.copy(genres = setOf(genre))) }
                    }
                    Group(Symbols.SWITCH_ACCOUNT, R.string.xbox_cloud_filter_players) {
                        CloudPlayers.entries.forEach { players -> Chip(stringResource(players.label), players in filter.players, { it.copy(players = it.players.toggle(players)) }, alone = filter.copy(players = setOf(players))) }
                    }
                    Group(Symbols.TOUCH_APP, R.string.xbox_cloud_filter_controls) { Chip(stringResource(R.string.xbox_cloud_touch), filter.touch, { it.copy(touch = !it.touch) }, alone = filter.copy(touch = true)) }
                    Group(Symbols.SORT, R.string.xbox_cloud_filter_sort) { CloudSort.entries.forEach { sort -> Chip(stringResource(sort.label), sort == filter.sort, { it.copy(sort = sort) }, counted = false) } }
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

private fun <T> Set<T>.toggle(value: T): Set<T> = if (value in this) this - value else this + value

internal val CloudPlayers.label: Int get() = when (this) {
    CloudPlayers.SOLO -> R.string.xbox_cloud_players_solo
    CloudPlayers.ONLINE -> R.string.xbox_cloud_players_online
    CloudPlayers.LOCAL -> R.string.xbox_cloud_players_local
}

private const val CHIP_GAP = 24f

// ---- The start ----

/** Why a game starts, or does not. The first that is true. */
internal enum class CloudStart(val icon: String, val starts: Boolean = false) {
    OUTSIDE(Symbols.PLAN), NO_HOURS(Symbols.TIMER), OFFLINE(Symbols.WIFI_OFF), OTHER(Symbols.WARNING, starts = true), WAIT(Symbols.HOURGLASS_TOP, starts = true), NOW(Symbols.CHECK, starts = true), UNKNOWN(Symbols.CLOUD, starts = true);

    companion object {
        fun of(game: CloudGame, library: com.limelight.xbox.CloudLibrary, running: CloudRunning?, wait: Int?): CloudStart = when {
            !game.playable -> OUTSIDE
            library.time?.let { !it.unlimited && it.leftMinutes <= 0 } == true -> NO_HOURS
            library.failure == XboxFailure.NO_NETWORK -> OFFLINE
            running != null && running.game?.id != game.id -> OTHER
            wait == null -> UNKNOWN
            wait > 0 -> WAIT
            else -> NOW
        }
    }
}

/** What the service says of a start now: the wait and what runs; null while it is asked. */
internal class CloudAnswer(val wait: Int?, val running: CloudRunning?)

@Composable
internal fun rememberCloudAnswer(state: XboxCloudState, game: CloudGame): State<CloudAnswer?> = produceState<CloudAnswer?>(null, state, game.id) {
    if (game.playable) value = CloudAnswer(state.library.wait(game.id), state.library.running())
}

/** The start card: the pressed cover flies into it; what the start means, and the buttons. */
@Composable
private fun StartCard(state: XboxCloudState, start: XboxCloudSheet.Start, open: Boolean, flight: State<Float>, stage: StageMetrics, onDismiss: () -> Unit) {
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
    val answer by rememberCloudAnswer(state, game)
    val verdict = CloudStart.of(game, library, answer?.running, answer?.wait)
    val cover = if (layout.narrow) 200f else if (layout.flat) 210f else 250f
    val shape = RoundedCornerShape(40.px)
    val first = remember { FocusRequester() }
    if (open) InitialFocus(first)
    var busy by remember { mutableStateOf(false) }
    val lends = start.from != null && start.from.width < start.from.height && !LocalReducedMotion.current && !rememberTv()
    DisposableEffect(game.id) {
        if (lends) state.lent = game.id
        onDispose { state.lent = null }
    }
    fun play() {
        if (busy) return
        scope.launch {
            busy = true
            if (verdict == CloudStart.OTHER && !state.library.endRunning()) {
                busy = false
                shell.showToast(res.getString(R.string.xbox_cloud_other_failed), Symbols.ERROR)
                return@launch
            }
            busy = false
            onDismiss()
            XboxHandOver.start(shell, context, feedback, game)
        }
    }
    Box(Modifier.width(minOf(if (layout.narrow) 900f else 1010f, stage.stageWidth - 80f).px).focusTrap(open)) {
        Box(Modifier.matchParentSize().layerPanel(shape))
        Row(Modifier.padding(if (layout.narrow) 30.px else 40.px), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((if (layout.narrow) 30 else 44).px)) {
            CloudCoverArt(state.library, game, cover, Modifier.cloudFlight(start.from, flight::value).size(cover.px, (cover * 1.5f).px).clip(RoundedCornerShape(24.px)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.px)) {
                BasicText(game.name, Modifier.staggerEntrance(0, Motion.MENU_DELAY), maxLines = 3, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = (if (game.name.length > 40 || layout.narrow) 32 else 42).tpx, lineHeight = 1.18.em))
                val warn = verdict < CloudStart.WAIT
                val title = when (verdict) {
                    CloudStart.OUTSIDE -> stringResource(R.string.xbox_cloud_outside_title)
                    CloudStart.NO_HOURS -> stringResource(R.string.xbox_problem_playtime_title)
                    CloudStart.OFFLINE -> stringResource(R.string.xbox_cloud_offline)
                    CloudStart.OTHER -> answer?.running?.game?.name?.let { stringResource(R.string.xbox_cloud_other, it) } ?: stringResource(R.string.xbox_cloud_other_unknown)
                    CloudStart.WAIT -> answer?.wait?.let { stringResource(R.string.xbox_cloud_queue, it) }
                    CloudStart.NOW -> stringResource(R.string.xbox_cloud_no_wait)
                    CloudStart.UNKNOWN -> null
                }
                // Its line stands there while the service is asked, so the buttons stay where they are
                Row(Modifier.heightIn(min = 40.px).staggerEntrance(1, Motion.MENU_DELAY), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
                    if (title == null) {
                        if (answer == null) Spinner(30f)
                    } else {
                        Symbol(verdict.icon, 34.tpx, if (warn) StatusColors.warnText(colors.dark) else colors.accentText)
                        BasicText(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 28.tpx))
                    }
                }
                val note = when (verdict) {
                    CloudStart.OUTSIDE -> stringResource(R.string.xbox_cloud_outside_text)
                    CloudStart.NO_HOURS -> stringResource(if (library.time?.resets == CloudReset.MONTHLY) R.string.xbox_cloud_none_text else R.string.xbox_cloud_none_text_unknown)
                    CloudStart.OFFLINE -> stringResource(R.string.xbox_cloud_offline_text)
                    CloudStart.OTHER -> stringResource(R.string.xbox_cloud_other_text)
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
                FocusRow(FocusSpacing.PILL, 20f, Modifier.staggerEntrance(4, Motion.MENU_DELAY), anchor = BreathAnchor.START) {
                    val lead = Modifier.focusRequester(first)
                    val small = layout.narrow
                    when (verdict) {
                        CloudStart.OUTSIDE -> if (game.categories.isNotEmpty()) PillButton(stringResource(R.string.xbox_cloud_similar_mine), Symbols.SPORTS_ESPORTS, {
                            onDismiss()
                            state.info = null
                            state.search(null)
                            state.filter { CloudFilter(sort = it.sort, genres = setOf(game.categories.first())) }
                        }, lead, primary = true, compact = small)
                        CloudStart.NO_HOURS -> PillButton(stringResource(R.string.xbox_problem_playtime_action), Symbols.CONSOLE_XBOX, {
                            onDismiss()
                            XboxHalves.cloud = false
                            shell.navigate(Screen.Start)
                        }, lead, primary = true, compact = small)
                        CloudStart.OFFLINE -> Unit
                        else -> PillButton(stringResource(if (verdict == CloudStart.OTHER) R.string.xbox_cloud_other_go else R.string.xbox_cloud_start), Symbols.PLAY_ARROW, ::play, lead, primary = true, compact = small, clickCue = null,
                            trailing = if (busy) ({ Spinner(28f, color = colors.onFill) }) else null)
                    }
                    val alone = verdict == CloudStart.OFFLINE || verdict == CloudStart.OUTSIDE && game.categories.isEmpty()
                    PillButton(stringResource(R.string.shell_hint_back), Symbols.ARROW_BACK, onDismiss, if (alone) lead else Modifier, primary = alone, compact = small, clickCue = Cue.BACK)
                }
            }
        }
    }
}

/** A wait longer than this many minutes is said to come from many players. */
private const val BUSY_FROM = 9
