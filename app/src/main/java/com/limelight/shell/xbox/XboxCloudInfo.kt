package com.limelight.shell.xbox

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.limelight.R
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.LocalShell
import com.limelight.shell.data.DetailAgeRating
import com.limelight.shell.covered
import com.limelight.shell.data.LastStreamed
import com.limelight.shell.platform.BackHandler
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.pluralStringResource
import com.limelight.shell.platform.stringResource
import com.limelight.shell.screens.*
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.*
import com.limelight.xbox.CloudDetails
import com.limelight.xbox.CloudFacts
import com.limelight.xbox.CloudGame
import com.limelight.xbox.CloudPicture
import com.limelight.xbox.CloudPlayers
import com.limelight.xbox.XboxLibrary
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * A cloud game's own page, built from Game info's parts ([GameOverview]): the cover flies from where it was pressed into the header beside the
 * name, the tags in the cover's hues, the ratings, the start and the times; About with its facts, and the pictures and trailers with their
 * viewer. A value nobody gave leaves its place out.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun XboxCloudInfo(library: XboxLibrary, game: CloudGame, appearance: Appearance, onStart: (CloudGame) -> Unit, onClosed: () -> Unit) {
    val shell = LocalShell.current
    val tracker = LocalFocusTracker.current
    val feedback = LocalFeedback.current
    val stage = LocalStage.current
    val res = textResources()
    val scope = rememberCoroutineScope()
    val still = LocalReducedMotion.current
    val tv = rememberTv()
    val k = stageUnit()
    val state = XboxCloudState.current ?: return
    val context = LocalContext.current
    val from = remember(game.id) { tracker.bounds() }
    val back = remember(game.id) { tracker.requester }
    val details by rememberCloudDetails(library, game.id)
    var known by remember(game.id) { mutableStateOf<CloudFacts?>(null) }
    // While the ratings and the time to beat are looked up their places are kept; the ratings come first
    var looking by remember(game.id) { mutableStateOf(true) }
    var rating by remember(game.id) { mutableStateOf(true) }
    LaunchedEffect(library, game.id) {
        known = library.facts(game.id) { known = it; rating = false }
        rating = false
        looking = false
    }

    val layout = remember(stage) { XboxCloudLayout(stage, false) }
    val fit = remember(stage) { cloudInfoFit(stage, layout) }
    val open = state.infoOpen
    var leaving by remember(game.id) { mutableStateOf(false) }
    val settled = { open.value == 1f && !leaving }
    LaunchedEffect(game.id) { open.snapTo(0f); open.animateTo(1f, if (still || tv) snap() else tween(OPENS, easing = EaseOut)) }
    val lends = from != null && from.width < from.height && !still && !tv
    DisposableEffect(game.id) {
        if (lends) state.lent = game.id
        onDispose { if (lends) state.lent = null }
    }
    val scroll = rememberScrollState()
    fun close() {
        if (leaving) return
        leaving = true
        feedback.play(Cue.BACK)
        scope.launch {
            if (scroll.value > 1) scroll.scrollTo(0)
            open.animateTo(0f, if (still || tv) snap() else tween(LEAVES, easing = Motion.Ease))
            // With the page, not after it: a frame with neither cover would blink
            state.lent = null
            onClosed()
            feedback.silenceNextFocus()
            // Opened from the options its row is gone: the page's own place takes the focus
            if (runCatching { back?.requestFocus() }.getOrNull() != true) runCatching { shell.restoreScreenFocus?.invoke() }
        }
    }

    val focus = remember(game.id) { OverviewFocus(scope) }
    val track = rememberLazyListState()
    val anchorRow = rememberRowAnchor(track)
    var viewer by remember { mutableStateOf<ViewerRequest?>(null) }
    val media = rememberCloudMedia(library, game, details, viewer?.index)
    val viewerInput = remember { OverviewViewerInput() }
    DisposableEffect(viewer != null) {
        shell.overviewViewerInput = if (viewer != null) viewerInput::onInput else null
        if (viewer == null) shell.overviewViewerControlsVisible = true
        onDispose {
            shell.overviewViewerInput = null
            shell.overviewViewerControlsVisible = true
        }
    }
    BackHandler(enabled = shell.layer == null) { if (viewer != null) viewer = viewer?.copy(closing = true) else close() }

    val parts = remember { HashMap<String, PartFocus>() }
    var hovered by remember { mutableStateOf(false) }
    var root by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val anchor = overviewSectionAnchor(stage.stageHeight, stage.safe.top, stage.safe.bottom)
    val area = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
    val onFocused: (String) -> Unit = { id ->
        val part = parts[id]
        val hover = hovered
        hovered = false
        focus.focus(id, glide = !still, k = k)
        val way = focus.targets[id]?.coordinates?.takeIf { part?.section == HEAD && it.isAttached }
        // Several ways may stand under each other on a small stage: only as far as the focused one needs with what stands under it
        if (way != null) focus.host?.takeIf { it.isAttached }?.let { host ->
            val low = host.localBoundingBoxOf(way, clipBounds = false).bottom / k + WAY_FACT - (area.top + area.height)
            val to = (low.coerceAtLeast(0f) * k).toInt().coerceAtMost(scroll.maxValue)
            if (!hover && ControllerGlyphs.kind != InputKind.POINTER && ControllerGlyphs.kind != InputKind.TOUCH && to != scroll.value)
                scope.launch { if (still || tv) scroll.scrollTo(to) else scroll.animateScrollTo(to, tween(620, easing = EaseOut)) }
        } else if (part != null && !hover && ControllerGlyphs.kind != InputKind.POINTER && ControllerGlyphs.kind != InputKind.TOUCH)
            scope.launch { revealPart(focus, id, part, scroll, k, still, anchor, area.height) }
    }
    val play = remember { FocusRequester() }
    LaunchedEffect(game.id) {
        for (i in 0 until 120) {
            feedback.silenceNextFocus()
            if (runCatching { play.requestFocus() }.getOrDefault(false)) break
            withFrameNanos { }
        }
        focus.alpha.animateTo(1f, if (still) snap() else tween(Motion.FOCUS_RING_IN, easing = EaseOut))
    }
    val ratings = remember(game.id) { Animatable(0f) }
    LaunchedEffect(rating) {
        if (rating) return@LaunchedEffect
        val total = if (still || tv) Motion.FADE else MAKES_WAY + OverviewMotion.RATINGS_TOTAL
        ratings.animateTo(total.toFloat(), tween(total, easing = LinearEasing))
    }
    val ringColors = LocalDelosColors.current
    // Where Play is on the page: ratings that come later push it down, and the ring is drawn again
    var playAt by remember { mutableFloatStateOf(0f) }
    val now = library.state.collectAsStateWithLifecycle()
    val verdict by remember(game) { derivedStateOf { CloudStart.of(game, now.value, null) } }
    // Asked again when the player comes back from a stream: what the queue was before the game is out of date
    var asks by remember(game.id) { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, game.id) {
        var again = false
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { if (again) asks++; again = true }
    }
    val answer by rememberCloudAnswer(state, game, asks)

    val account by rememberXbox().account.collectAsStateWithLifecycle()
    val hours by remember(now) { derivedStateOf { now.value.time } }
    val current = CloudStart.of(game, now.value, answer)
    val ways = rememberCloudWays(game, current)
    val memory = remember { CloudWayMemory(context) }
    val begins = remember(game.id, ways == null) { ways?.let { CloudWay.first(it) { way -> memory.last(game, way) }.id } }
    fun part(way: CloudWay) = if (way.id == begins) "play" else "way ${way.id}"
    // The way the page begins on, or the next that is open once an answer closed that one
    val lead = ways?.let { all -> (all.firstOrNull { it.id == begins && it.open } ?: all.firstOrNull { it.goes } ?: all.first { it.open }).let(::part) } ?: "play"
    val leads by rememberUpdatedState(lead)
    DisposableEffect(state, focus) {
        // The part that had it, else where the page begins
        val back = { (focus.targets[focus.focused] ?: focus.targets[leads])?.requester?.requestFocus() == true }
        state.infoFocus = back
        onDispose { if (state.infoFocus === back) state.infoFocus = null }
    }
    // An answer can close the focused button, or lay the buttons out anew (the hours left after a stream take another room): it is gone from the page
    // then, and its successor registers with the frame that draws it
    val lost = focus.focused == null
    val begun = remember(game.id) { booleanArrayOf(false) }
    LaunchedEffect(lost) {
        if (!lost) begun[0] = true
        if (!lost || !begun[0]) return@LaunchedEffect
        snapshotFlow { viewer == null && !shell.covered }.first { it }
        repeat(LOST_FRAMES) {
            if (leaving) return@LaunchedEffect
            feedback.silenceNextFocus()
            if (runCatching { focus.targets[leads]?.requester?.requestFocus() }.getOrNull() == true) return@LaunchedEffect
            withFrameNanos { }
        }
    }
    fun go(way: CloudWay) {
        if (way.console != null) {
            memory.use(game, way)
            XboxHandOver.startOnConsole(shell, context, feedback, way.console, game)
        } else if (current == CloudStart.NOW || current == CloudStart.WAIT) {
            memory.use(game, way)
            XboxHandOver.start(shell, context, feedback, game)
        } else onStart(game) // What speaks against it, or is not known yet, is said and asked on the start card
    }
    val focusedWay = ways?.firstOrNull { part(it) == focus.focused }
    val starts = if (ways != null) focusedWay != null else focus.focused == "play" && verdict.starts
    SideEffect {
        val viewed = viewer != null
        XboxCloudBar.note = null
        if (!viewed) XboxCloudBar.hints = listOf(
            Hint(Glyph.A, res.getString(if (focusedWay?.download == true) R.string.xbox_way_hint_get else if (starts) R.string.shell_hint_start else R.string.shell_hint_select)), Hint(Glyph.B, res.getString(R.string.shell_hint_back)))
    }

    val ownHaze = remember { HazeState() }
    val haze = LocalBackdropHaze.current ?: ownHaze
    Box(Modifier.fillMaxSize().onGloballyPositioned { root = it }.onPreviewKeyEvent { event ->
        if (viewer != null) return@onPreviewKeyEvent false
        val direction = when (event.key) {
            Key.DirectionUp -> NavDirection.UP
            Key.DirectionDown -> NavDirection.DOWN
            Key.DirectionLeft -> NavDirection.LEFT
            Key.DirectionRight -> NavDirection.RIGHT
            else -> return@onPreviewKeyEvent false
        }
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
        val at = focus.focused
        val place = root
        val part = at?.let { parts[it] }
        val next = when {
            at == null || place == null || at !in focus.targets -> lead
            !direction.vertical && part?.track != null -> "shot${part.index + if (direction == NavDirection.RIGHT) 1 else -1}"
            else -> focus.navigator.move(at, direction, focus.navTargets(place))
        }
        val target = next?.let { focus.targets[it] }
        if (target != null) runCatching { target.requester.requestFocus() }
        else if (part?.track != null && !direction.vertical) {
            val index = part.index + if (direction == NavDirection.RIGHT) 1 else -1
            if (index in media.indices) scope.launch {
                part.track.anchor(index, still)
                withFrameNanos { }
                runCatching { focus.targets["shot$index"]?.requester?.requestFocus() }
            }
        }
        true
    }) {
        Box(Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.hazeSource(haze, zIndex = 1f))) {
            // The library's own background stays under the page. The dark theme's bright ribbons step back behind its texts as it opens; the light one's never need to
            Box(Modifier.fillMaxSize().drawBehind { if (ringColors.dark && open.value > 0f) drawRect(ringColors.bg, alpha = DEEP_DIM * open.value.coerceAtMost(1f)) })
            CompositionLocalProvider(LocalOverviewFocus provides focus, LocalBackdropHaze provides null, LocalBringIntoViewSpec provides OverviewNoAutoScroll, LocalOverviewLayout provides fit) {
                val fades by remember { derivedStateOf { open.value == 1f || scroll.value > 0 } }
                Box(Modifier.fillMaxSize()
                    .graphicsLayer { compositingStrategy = if (fades && !tv) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
                    .then(if (!fades) Modifier else if (tv) Modifier.pageEdgeFade(stage, pageFade(stage)) else Modifier.edgeFade(stage, vertical = true, pageFade(stage), dissolve = false))
                    .smoothWheelScrolling(scroll).verticalScroll(scroll)) {
                    Column(Modifier.fillMaxWidth().onGloballyPositioned { focus.host = it }) {
                        val head = LocalDelosColors.current
                        CompositionLocalProvider(LocalDelosColors provides head.copy(text2 = head.text, text3 = head.text)) {
                            Header(library, state, game, details, known, looking, rating, fit, layout, area.top, { open.value }, from, play, verdict, answer, ratings::value, still || tv, media.isNotEmpty(),
                                active = !leaving && viewer == null && shell.layer == null, settled = settled(), onPlaced = { playAt = it }, register = { parts[it] = PartFocus(HEAD) }, onFocused, { hovered = true },
                                buttons = ways?.let { all -> { WayButtons(all, all.map { wayText(it, account, current, answer, hours) }, account, ::part, lead, play, fit.column, { playAt = it }, { parts[it] = PartFocus(HEAD) }, onFocused, { hovered = true },
                                    active = !leaving && viewer == null && shell.layer == null, settled = settled(), onWay = ::go) } }) { onStart(game) }
                        }
                        Column(Modifier.graphicsLayer { alpha = ((open.value - .5f) * 2f).coerceIn(0f, 1f); compositingStrategy = CompositingStrategy.ModulateAlpha }) {
                            if (fit.compact) Glance(game, details, known, looking, rating, ratings::value, still || tv, fit)
                            if (!fit.compact) Spacer(Modifier.height(SECTION_GAP.px))
                            About(game, details, layout, fit, parts, onFocused) { hovered = true }
                            if (media.isNotEmpty()) {
                                Spacer(Modifier.height(SECTION_GAP.px))
                                MediaSection(media, anchorRow, parts, onFocused, { hovered = true }) { index, rect -> viewer = ViewerRequest(index, rect) }
                            }
                            Spacer(Modifier.height((area.bottom + END_ROOM).px))
                        }
                    }
                    focus.wave = com.limelight.shell.ui.rememberFocusWave()
                    Spacer(Modifier.matchParentSize().graphicsLayer().drawBehind {
                        track.firstVisibleItemScrollOffset
                        playAt
                        with(focus) { drawRing(ringColors, k, shown = if (leaving) 0f else 1f) }
                    })
                }
            }
        }
        viewer?.let { request ->
            OverviewViewer(media, request, haze, still, thumbRect = { index -> thumbRect(focus, "shot$index", root) },
                onIndex = { index ->
                    viewer = viewer?.copy(index = index)
                    scope.launch { anchorRow.anchor(index, still) }
                },
                onClosed = {
                    val index = viewer?.index ?: request.index
                    viewer = null
                    runCatching { (focus.targets["shot$index"] ?: focus.targets["shot0"])?.requester?.requestFocus() }
                },
                onCloseRequest = { viewer = viewer?.copy(closing = true) }, input = viewerInput, onControlsVisibilityChanged = { shell.overviewViewerControlsVisible = it })
        }
    }
}

/** The header's measures: Game info's own, on a compact stage its variant C (the ratings and the times under the cover). */
internal fun cloudInfoFit(stage: StageMetrics, layout: XboxCloudLayout): OverviewHeaderFit {
    val compact = layout.compact && !layout.flat
    val cover = if (compact) if (layout.narrow) 250f else 270f else if (layout.flat) 290f else 340f
    return OverviewHeaderFit(if (compact) OverviewHeaderLayout.C else OverviewHeaderLayout.TODAY, if (compact) OverviewSize.COMPACT_SIDE else OverviewSize.SIDE, cover, cover * 1.5f,
        stage.stageWidth - 2 * (if (compact) OverviewSize.COMPACT_SIDE else OverviewSize.SIDE) - cover - if (compact) OverviewSize.COMPACT_COVER_GAP else OverviewSize.COVER_GAP, roundSettings = false)
}

/**
 * The trailers, then the pictures, as the media row and the viewer take them: each as soon as it and those before it are here. The large
 * ones come only for the picture the viewer shows ([viewed]) and its neighbours.
 */
@Composable
private fun rememberCloudMedia(library: XboxLibrary, game: CloudGame, details: CloudDetails?, viewed: Int?): List<OverviewModel.Media> {
    val items = remember(details) { details?.run { trailers.map { it.poster to it } + screenshots.map { it to null } }.orEmpty() }
    val small by produceState(emptyList<java.io.File?>(), library, items) {
        value = emptyList()
        coroutineScope {
            val coming = items.map { (address, _) -> async { address?.let { library.picture(it, CloudPicture.SHOT) } } }
            // Inside the scope, which ends only with its slowest picture
            coming.forEach { value = value + it.await() }
        }
    }
    val large = remember(library, items) { mutableStateMapOf<String, java.io.File>() }
    val media = small.zip(items).mapIndexedNotNull { i, (file, item) ->
        val (address, trailer) = item
        if (file == null && trailer == null) return@mapIndexedNotNull null
        val thumb = file?.let { "file:${it.path}" }.orEmpty()
        OverviewModel.Media(if (trailer != null) OverviewModel.MediaKind.VIDEO else OverviewModel.MediaKind.SCREENSHOT, "${game.id}-$i", trailer?.title, thumb,
            large[address]?.let { "file:${it.path}" } ?: thumb, i, trailer?.stream)
    }
    val wanted = if (viewed == null) emptyList() else listOf(viewed, viewed + 1, viewed - 1).mapNotNull { media.getOrNull(it)?.number }.mapNotNull { items[it].first }
    LaunchedEffect(library, wanted) {
        for (address in wanted) if (address !in large) launch { library.picture(address, CloudPicture.SHOT_LARGE)?.let { large[address] = it } }
    }
    return media
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(
    library: XboxLibrary, state: XboxCloudState, game: CloudGame, details: CloudDetails?, known: CloudFacts?, looking: Boolean, rating: Boolean, fit: OverviewHeaderFit, layout: XboxCloudLayout, top: Float,
    open: () -> Float, from: androidx.compose.ui.geometry.Rect?, play: FocusRequester, verdict: CloudStart, answer: CloudAnswer?, ratings: () -> Float, reduced: Boolean, media: Boolean, active: Boolean,
    settled: Boolean, onPlaced: (Float) -> Unit, register: (String) -> Unit, onFocused: (String) -> Unit, onHover: () -> Unit, /** The ways to play where there is a choice. */ buttons: (@Composable () -> Unit)?, onStart: () -> Unit,
) {
    val stage = LocalStage.current
    val colors = LocalDelosColors.current
    val res = textResources()
    val shape = RoundedCornerShape(30.px)
    val focus = LocalOverviewFocus.current
    Box(Modifier.fillMaxWidth().then(if (fit.compact) Modifier else Modifier.heightIn(min = (stage.stageHeight - OverviewSize.HEADER_ROOM).px)).overviewSection(HEAD)) {
        Row(Modifier.padding(start = (fit.side + stage.frame.left).px, end = (fit.side + stage.frame.right).px, top = top.px, bottom = 70.px)) {
            Box(Modifier.cloudFlight(from.takeUnless { reduced }, open).size(fit.cover.px, fit.coverHeight.px).clip(shape)) {
                CloudCoverArt(library, game, fit.cover, Modifier.fillMaxSize())
                Box(Modifier.matchParentSize().border(1.px, Color.White.copy(alpha = .08f), shape))
            }
            Column(Modifier.padding(start = (if (fit.compact) OverviewSize.COMPACT_COVER_GAP else OverviewSize.COVER_GAP).px, top = 4.px).weight(1f)
                .graphicsLayer { alpha = open().coerceIn(0f, 1f); compositingStrategy = CompositingStrategy.ModulateAlpha },
                verticalArrangement = Arrangement.spacedBy((if (layout.flat) 17 else 24).px)) {
                val year = (details?.released ?: game.released)?.year?.toString()
                val maker = details?.developer ?: details?.publisher ?: game.publisher
                val eyebrow = listOfNotNull(year, maker).reduceOrNull { a, b -> res.getString(R.string.home_meta_join, a, b) }
                if (eyebrow != null) OverviewEyebrow(eyebrow, colors.accentText, Modifier.staggerEntrance(0), size = 22)
                BasicText(game.name, Modifier.staggerEntrance(1), maxLines = 3, overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = titleSize(game.name, fit).tpx, lineHeight = 1.12.em, letterSpacing = (-.01).em))
                Tags(game, details, Modifier.staggerEntrance(2))
                Column {
                    if (!fit.compact) Awaited(rating, RATINGS_ROW + 24f, early = true) { Ratings(details, known, rating, ratings, reduced, Modifier.padding(bottom = 24.px)) }
                    if (buttons != null) Box(Modifier.staggerEntrance(4)) { buttons() }
                    else Row(Modifier.onGloballyPositioned { row -> focus?.host?.takeIf { it.isAttached }?.let { onPlaced(it.localPositionOf(row).y) } }.padding(vertical = 14.px).staggerEntrance(4), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(46.px)) {
                        OverviewButton("play", if (verdict.starts) Symbols.PLAY_ARROW else Symbols.INFO, stringResource(if (verdict.starts) R.string.xbox_cloud_start else R.string.xbox_cloud_why_not), primary = true, play, onStart,
                            register, onFocused, onHover, effectActive = active, effectRunning = settled)
                        val wait = answer?.wait
                        val line = when {
                            verdict == CloudStart.OUTSIDE -> stringResource(R.string.xbox_cloud_not_in_plan)
                            !verdict.starts -> null
                            wait == null -> null
                            wait == 0 -> stringResource(R.string.xbox_cloud_no_wait)
                            else -> stringResource(R.string.xbox_cloud_queue, wait)
                        }
                        if (line != null) Row(Modifier.weight(1f, fill = false), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.px)) {
                            Symbol(if (verdict == CloudStart.OUTSIDE) Symbols.PLAN else if (wait == 0) Symbols.CHECK else Symbols.HOURGLASS_TOP, 26.tpx, colors.accentText)
                            BasicText(line, maxLines = 2, style = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = 24.tpx))
                        }
                    }
                }
                if (!fit.compact) Times(game, known, looking, Modifier.staggerEntrance(5))
            }
        }
        if (!fit.compact) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 18.px).staggerEntrance(6), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
            Bob(down = true, active = active) { Symbol(Symbols.EXPAND_MORE, 24.tpx, colors.accentText, filled = true) }
            BasicText(listOfNotNull(stringResource(R.string.overview_section_about), if (media) stringResource(R.string.overview_cue_media) else null).reduce { a, b -> res.getString(R.string.home_meta_join, a, b) },
                style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx))
        }
    }
}

/**
 * The ways to play as buttons with what is to know under each (docs/DESIGN_SYSTEM.md, "Cloud or console"). A button says
 * what it does, the line under it on which console. The form is chosen for every answer a console can give, so nothing moves when it comes.
 */
@Composable
private fun WayButtons(
    ways: List<CloudWay>, texts: List<WayText>, account: com.limelight.xbox.XboxAccountState, id: (CloudWay) -> String, lead: String, play: FocusRequester, column: Float, onPlaced: (Float) -> Unit,
    register: (String) -> Unit, onFocused: (String) -> Unit, onHover: () -> Unit, active: Boolean, settled: Boolean, onWay: (CloudWay) -> Unit,
) {
    val focus = LocalOverviewFocus.current
    val measure = WayStyle.measure()
    val most = ways.mapIndexed { i, way ->
        val other = if (way.console == null) WayText(texts[i].title, stringResource(R.string.xbox_cloud_queue, 120), texts[i].second) else wayText(way.copy(download = !way.download), account, CloudStart.UNKNOWN, null, null)
        val both = listOf(texts[i], other)
        both.maxOf { measure(it.title, WayStyle.label.copy(fontWeight = FontWeight.Bold), WAY_BUTTON) } + 2 * 54f + 32f + 14f to both.maxOf { measure(it.line, WayStyle.second, WayStyle.SECOND) }
    }
    val form = WaysForm.of(most.map { it.first }, most.map { it.second }, column)
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requester(name: String) = if (name == "play") play else requesters.getOrPut(name) { FocusRequester() }
    val button = @Composable { i: Int ->
        val way = ways[i]
        val name = id(way)
        val icon = if (way.console == null) Symbols.CLOUD else Symbols.XBOX_MARK
        if (way.open) OverviewButton(name, icon, texts[i].title, primary = name == lead, requester(name), { onWay(way) }, register, onFocused, onHover, effectActive = active, effectRunning = settled)
        else ClosedWay(icon, texts[i].title)
    }
    val colors = LocalDelosColors.current
    val note = @Composable { i: Int, modifier: Modifier ->
        BasicText(texts[i].line, modifier, maxLines = if (form == WaysForm.UNDER) 2 else 1, overflow = TextOverflow.Ellipsis,
            style = WayStyle.second.copy(color = if (texts[i].warn) StatusColors.warnText(colors.dark) else colors.text2, fontSize = WayStyle.SECOND.tpx))
    }
    val placed = Modifier.onGloballyPositioned { row -> focus?.host?.takeIf { it.isAttached }?.let { onPlaced(it.localPositionOf(row).y) } }
        // The facts belong to their buttons: what follows stands clearly further from them
        .padding(top = 14.px, bottom = (if (form == WaysForm.BESIDE) 14 else 44).px)
    val each = @Composable { i: Int ->
        // The focused button's ring reaches 11 past it, the fact keeps the focus air from that
        if (form == WaysForm.BESIDE) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(WaysForm.FACT_BESIDE.px)) { button(i); note(i, Modifier) }
        else Column(verticalArrangement = Arrangement.spacedBy(38.px)) { button(i); note(i, Modifier.padding(start = WaysForm.FACT_INSET.px)) }
    }
    if (form == WaysForm.ROW) Row(placed, horizontalArrangement = Arrangement.spacedBy(WaysForm.WAYS_GAP.px)) { ways.indices.forEach { i -> key(ways[i].id) { each(i) } } }
    else Column(placed, verticalArrangement = Arrangement.spacedBy((if (form == WaysForm.UNDER) 44 else 37).px)) { ways.indices.forEach { i -> key(ways[i].id) { each(i) } } }
}

/** A way that does not go now: its button stays in its place, quiet and without the focus. */
@Composable
private fun ClosedWay(icon: String, label: String) {
    val colors = LocalDelosColors.current
    Row(Modifier.height(com.limelight.shell.screens.OverviewGaps.BUTTON_H.px).graphicsLayer { alpha = .5f }.clip(androidx.compose.foundation.shape.CircleShape).glass(GlassRole.CONTROL, colors.surface, androidx.compose.foundation.shape.CircleShape)
        .border(1.px, colors.line, androidx.compose.foundation.shape.CircleShape).padding(horizontal = 54.px), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px)) {
        Symbol(icon, 32.tpx, colors.text)
        BasicText(label, maxLines = 1, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 26.tpx))
    }
}

/** The title's size: a long name, or one with a long word, is set smaller instead of being cut. */
private fun titleSize(name: String, fit: OverviewHeaderFit): Int {
    val most = if (fit.compact) 52 else 68
    val word = name.split(' ', '-').maxOf { it.length }
    // Unbounded is about .74 of its size wide a letter; two lines hold the name
    return minOf(most.toFloat(), fit.column / (word * .78f), 2 * fit.column / (name.length * .74f)).toInt().coerceAtLeast(34)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tags(game: CloudGame, details: CloudDetails?, modifier: Modifier) {
    val hues = HeroBitmaps.coverHues(cloudKey(game.id))
    val players = details?.players ?: game.players
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(10.px), verticalArrangement = Arrangement.spacedBy(10.px)) {
        // Each genre in its own of the cover's hues
        game.categories.take(3).forEachIndexed { i, genre -> OverviewTag(Symbols.GENRE_UNKNOWN, genre, TagLook.GENRE, hues?.hues?.get(i) ?: 112f) }
        when {
            players == null -> Unit
            CloudPlayers.LOCAL in players -> OverviewTag(Symbols.SWITCH_ACCOUNT, stringResource(R.string.xbox_cloud_players_local))
            CloudPlayers.ONLINE in players -> OverviewTag(Symbols.SWITCH_ACCOUNT, stringResource(R.string.xbox_cloud_players_online))
            CloudPlayers.SOLO in players -> OverviewTag(Symbols.PERSON, stringResource(R.string.xbox_cloud_players_solo))
        }
        if (game.touch) OverviewTag(Symbols.TOUCH_APP, stringResource(R.string.xbox_cloud_touch_tag))
        if (!game.playable) OverviewTag(Symbols.PLAN, stringResource(R.string.xbox_cloud_not_in_plan))
    }
}

/** Keeps [reserve] free while the [content] is still looked up ([early]: a part of it may be there already); what does not come lets its place go softly, so nothing below jumps. */
@Composable
private fun Awaited(waiting: Boolean, reserve: Float, modifier: Modifier = Modifier, early: Boolean = false, content: @Composable () -> Unit) {
    val still = LocalReducedMotion.current || rememberTv()
    val kept by animateFloatAsState(if (waiting) 1f else 0f, if (still || waiting) snap() else tween(Motion.FADE, easing = Motion.Ease), label = "awaited")
    val k = stageUnit()
    Box(modifier.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        layout(placeable.width, maxOf(placeable.height, (reserve * k * kept).roundToInt())) { placeable.place(0, 0) }
    }) { if (!waiting || early) content() }
}

/**
 * The critics' and the players' rings from DELOS's metadata and the age rating from the catalogue; only what is known. The age rating is there with
 * the page's record; ratings that come after it push it aside.
 */
@Composable
private fun Ratings(details: CloudDetails?, known: CloudFacts?, rating: Boolean, millis: () -> Float, reduced: Boolean, modifier: Modifier) {
    val colors = LocalDelosColors.current
    val critics = known?.critics
    val players = known?.players
    val age = details?.rating
    if (critics == null && players == null && age == null) return
    var first by remember { mutableStateOf(false) }
    if (rating && age != null) SideEffect { first = true }
    val alone = remember { Animatable(0f) }
    LaunchedEffect(first) { if (first) OverviewMotion.RATINGS_TOTAL.let { alone.animateTo(it.toFloat(), tween(it, easing = LinearEasing)) } }
    val clock = { if (first) alone.value + 2 * OverviewMotion.RING_STAGGER else millis() }
    // The age rating makes way first, so that it passes over nothing
    val rings = { if (first && !reduced) (millis() - MAKES_WAY).coerceAtLeast(0f) else millis() }
    val ring = Modifier.graphicsLayer { alpha = (rings() / Motion.FADE).coerceIn(0f, 1f) }
    RatingsFlow(modifier) {
        if (critics != null) critics.count.let { n -> Box(ring) { RatingRing(critics.percent.toDouble(), stringResource(R.string.overview_critics), pluralStringResource(R.plurals.overview_reviews, n, groupedNumber(n)), colors.accent, rings, 0, reduced) } }
        if (players != null) players.count.let { n -> Box(ring) { RatingRing(players.percent.toDouble(), stringResource(R.string.overview_players), pluralStringResource(R.plurals.overview_ratings, n, groupedNumber(n)), colors.accent2, rings, 1, reduced) } }
        if (age != null) Box(Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) {
                val way = coordinates?.positionInParent() ?: Offset.Zero
                placeable.placeWithLayer(0, 0) {
                    alpha = (clock() / Motion.FADE).coerceIn(0f, 1f)
                    // From where it stood by itself to its place after the rings
                    val left = if (first && !reduced) 1f - Motion.Ease.transform((millis() / Motion.ROW_FOCUS).coerceIn(0f, 1f)) else 0f
                    translationX = -way.x * left
                    translationY = -way.y * left
                }
            }
        }) { AgeRatingView(DetailAgeRating(age.name.substringBefore(' '), age.name.substringAfter(' '), age.reasons), "", "", age.description.orEmpty(),
            badgeScale = { OverviewMotion.chip(clock() - 2 * OverviewMotion.RING_STAGGER, reduced) }) }
    }
}

/** How long it was streamed here, when it was played last and how long it takes; nothing where neither is known. */
@Composable
private fun Times(game: CloudGame, known: CloudFacts?, looking: Boolean, modifier: Modifier) {
    val colors = LocalDelosColors.current
    val res = textResources()
    val state = XboxCloudState.current ?: return
    val time = rememberPlayed(state.library, game.id)
    val played = state.lastPlayed(game.id, time)?.let { LastStreamed.format(res, it) }
    val beat = known?.beatMinutes?.let { completionText(res, it * 60L) }
    // Only a game that was never played waits for its one time here; beside others it just joins them
    val nothing = time == null && played == null
    Awaited(looking && nothing, TIMES_ROW, modifier) { if (!nothing || beat != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(48.px), verticalArrangement = Arrangement.spacedBy(16.px)) {
        @Composable fun Time(label: String, value: String) = Column(verticalArrangement = Arrangement.spacedBy(2.px)) {
            OverviewEyebrow(label, colors.text2, size = 22)
            BasicText(value, maxLines = 1, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 28.tpx, fontFeatureSettings = "tnum"))
        }
        if (time != null) Time(stringResource(R.string.playtime_eyebrow_time), playedText(res, time))
        if (played != null) Time(stringResource(R.string.xbox_cloud_last_played), played)
        if (beat != null) Time(stringResource(R.string.overview_hltb), beat)
    } }
}

@Composable
private fun Glance(game: CloudGame, details: CloudDetails?, known: CloudFacts?, looking: Boolean, rating: Boolean, ratings: () -> Float, reduced: Boolean, fit: OverviewHeaderFit) {
    Column(Modifier.padding(start = fit.side.px, end = fit.side.px, bottom = 34.px), verticalArrangement = Arrangement.spacedBy(24.px)) {
        Column {
            Awaited(rating, RATINGS_ROW + 24f, early = true) { Ratings(details, known, rating, ratings, reduced, Modifier.padding(bottom = 24.px)) }
            Times(game, known, looking, Modifier)
        }
    }
}

/** What the game is, beside its facts. */
@Composable
private fun About(game: CloudGame, details: CloudDetails?, layout: XboxCloudLayout, fit: OverviewHeaderFit, parts: HashMap<String, PartFocus>, onFocused: (String) -> Unit, onHover: () -> Unit) {
    val colors = LocalDelosColors.current
    val section = OverviewModel.Section.ABOUT
    val text = cloudStory(details)
    val locale = LocalConfiguration.current.locales[0]
    val facts = listOfNotNull(
        details?.developer?.let { Triple(Symbols.FACT_DEVELOPER, stringResource(R.string.overview_fact_developer), it) },
        (details?.publisher ?: game.publisher)?.let { Triple(Symbols.FACT_PUBLISHER, stringResource(R.string.overview_fact_publisher), it) },
        (details?.released ?: game.released)?.let { Triple(Symbols.FACT_RELEASED, stringResource(R.string.overview_fact_released), DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale).format(it)) },
        Triple(Symbols.SPORTS_ESPORTS, stringResource(R.string.xbox_cloud_filter_controls), stringResource(if (game.touch) R.string.xbox_cloud_pad_touch else R.string.xbox_cloud_pad)),
    )
    val stacked = layout.narrow || layout.upright
    // No word breaks inside a tile: where the longest does not fit beside another tile, each has the card's whole width
    val measurer = rememberTextMeasurer()
    val k = stageUnit()
    val label = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = FactTile.LABEL.tpx, letterSpacing = .16.em)
    val value = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = FactTile.VALUE.tpx)
    val single = remember(facts, stacked, layout, fit, k, label, value) {
        fun wide(text: String, style: TextStyle) = text.split(' ').maxOf { measurer.measure(it, style).size.width } / k
        val card = if (stacked) minOf(layout.width, OverviewSize.FACTS_STACKED_MAX) else OverviewSize.FACTS_W
        val room = (card - 2 * FactTile.CARD_PAD - FactTile.GAP) / 2 - 2 * FactTile.PAD_H - FactTile.DISC - FactTile.ICON_GAP
        facts.any { (_, name, text) -> wide(name.uppercase(locale), label) > room || wide(text, value) > room }
    }
    Column(Modifier.padding(horizontal = fit.side.px).overviewSection(section.name)) {
        SectionHeading(Symbols.OVERVIEW_ABOUT, stringResource(R.string.overview_section_about))
        AboutRow(stacked = stacked) {
            if (text != null) BasicText(text, Modifier.part("summary", section, parts, onFocused, onHover, onClick = {}, ring = RingStyle(14f, 18f), corner = 18f), maxLines = 10, overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = 28.tpx, lineHeight = 1.5.em))
            WholeRows(Modifier.part("facts", section, parts, onFocused, onHover, onClick = {}, ring = RingStyle(8f, 34f), corner = 34f).overviewGlass(null, 34f).padding(FactTile.CARD_PAD.px), FactTile.GAP) {
                facts.chunked(if (single) 1 else 2).forEach { pair ->
                    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(FactTile.GAP.px)) {
                        pair.forEach { (icon, label, value) -> FactTileView(icon, label, value, Modifier.weight(1f).fillMaxHeight()) }
                    }
                }
            }
        }
    }
}

/** The short text, or the long one where the short one is only a line or repeats its beginning; null without any. */
internal fun cloudStory(details: CloudDetails?): String? {
    fun plain(text: String) = text.lowercase().filter { it.isLetterOrDigit() }
    val short = details?.summary?.trim().orEmpty()
    val long = details?.description?.trim().orEmpty()
    return when {
        short.length >= 300 || long.isEmpty() -> short
        short.length < 140 || plain(short).take(24) in plain(long) -> long
        else -> "$short\n\n$long"
    }.ifEmpty { null }
}

private const val OPENS = 610
private const val LEAVES = 240

/** After this the age rating is far enough aside for the rings to appear. */
private const val MAKES_WAY = 360

/** How many frames a button that was built anew may take to be there for the focus. */
private const val LOST_FRAMES = 120

/** How high the ratings and the times are: the places kept for them. */
private const val RATINGS_ROW = 104f
/** Under a way's button: the gap to its fact and two lines of it. */
private const val WAY_FACT = 100f

/** How far the background steps back: the small texts read at 4.5:1 also on the brightest line of the wave. */
private const val DEEP_DIM = .6f

private const val TIMES_ROW = 64f
