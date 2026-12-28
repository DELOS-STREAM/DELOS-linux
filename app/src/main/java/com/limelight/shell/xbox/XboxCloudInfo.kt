package com.limelight.shell.xbox

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.R
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.LocalShell
import com.limelight.shell.data.DetailAgeRating
import com.limelight.shell.data.LastStreamed
import com.limelight.shell.platform.BackHandler
import com.limelight.shell.platform.LocalConfiguration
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
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
    val from = remember(game.id) { tracker.bounds() }
    val back = remember(game.id) { tracker.requester }
    val details by rememberCloudDetails(library, game.id)
    val facts by produceState<CloudFacts?>(null, library, game.id) { value = library.facts(game.id) }
    val known = facts

    val layout = remember(stage) { XboxCloudLayout(stage, false) }
    val fit = remember(stage) { cloudInfoFit(stage, layout) }
    val open = remember(game.id) { Animatable(0f) }
    var leaving by remember(game.id) { mutableStateOf(false) }
    val settled = { open.value == 1f && !leaving }
    LaunchedEffect(game.id) { open.animateTo(1f, if (still || tv) snap() else tween(OPENS, easing = EaseOut)) }
    val lends = from != null && from.width < from.height && !still && !tv
    DisposableEffect(game.id) {
        if (lends) state.lent = game.id
        onDispose { state.lent = null }
    }
    val scroll = rememberScrollState()
    fun close() {
        if (leaving) return
        leaving = true
        feedback.play(Cue.BACK)
        scope.launch {
            if (scroll.value > 1) scroll.scrollTo(0)
            open.animateTo(0f, if (still || tv) snap() else tween(LEAVES, easing = Motion.Ease))
            onClosed()
            feedback.silenceNextFocus()
            runCatching { back?.requestFocus() }
        }
    }

    val media = rememberCloudMedia(library, game, details)
    val focus = remember(game.id) { OverviewFocus(scope) }
    val track = rememberLazyListState()
    val anchorRow = rememberRowAnchor(track)
    var viewer by remember { mutableStateOf<ViewerRequest?>(null) }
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
        if (part != null && !hover && ControllerGlyphs.kind != InputKind.POINTER && ControllerGlyphs.kind != InputKind.TOUCH)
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
    LaunchedEffect(known != null) {
        // The age rating of a game without ratings does not wait for them for long
        if (known == null) {
            snapshotFlow { details }.first { it != null }
            delay(RATINGS_WAIT)
        }
        val total = if (still || tv) Motion.FADE else OverviewMotion.RATINGS_TOTAL
        ratings.animateTo(total.toFloat(), tween(total, easing = LinearEasing))
    }
    val ringColors = LocalDelosColors.current
    val now = library.state.collectAsStateWithLifecycle()
    val verdict by remember(game) { derivedStateOf { CloudStart.of(game, now.value, null, null) } }
    val answer by rememberCloudAnswer(state, game)

    val starts = focus.focused == "play" && verdict.starts
    SideEffect {
        val viewed = viewer != null
        XboxCloudBar.note = null
        if (!viewed) XboxCloudBar.hints = listOf(
            Hint(Glyph.A, res.getString(if (starts) R.string.shell_hint_start else R.string.shell_hint_select)), Hint(Glyph.B, res.getString(R.string.shell_hint_back)))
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
            at == null || place == null -> "play"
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
            OverviewBackdrop({ open.value }, settled, shell.hero, scroll::value, still || tv, maxOf(DEEP_BLUR, appearance.heroBlur))
            CompositionLocalProvider(LocalOverviewFocus provides focus, LocalBackdropHaze provides null, LocalBringIntoViewSpec provides OverviewNoAutoScroll, LocalOverviewLayout provides fit) {
                val fades by remember { derivedStateOf { open.value == 1f || scroll.value > 0 } }
                Box(Modifier.fillMaxSize()
                    .graphicsLayer { compositingStrategy = if (fades && !tv) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
                    .then(if (!fades) Modifier else if (tv) Modifier.pageEdgeFade(stage, pageFade(stage)) else Modifier.edgeFade(stage, vertical = true, pageFade(stage), dissolve = false))
                    .smoothWheelScrolling(scroll).verticalScroll(scroll)) {
                    Column(Modifier.fillMaxWidth().onGloballyPositioned { focus.host = it }) {
                        // Over a bright picture the quiet greys would not read
                        val head = legibleHeader(LocalDelosColors.current, if (appearance.heroBackground) appearance.heroOpacity / 100f else 0f)
                        CompositionLocalProvider(LocalDelosColors provides head.copy(text2 = head.text, text3 = head.text2)) {
                            Header(library, state, game, details, known, fit, layout, area.top, { open.value }, from, play, verdict, answer, ratings::value, still || tv, media.isNotEmpty(),
                                active = !leaving && viewer == null && shell.layer == null, settled = settled(), register = { parts[it] = PartFocus(HEAD) }, onFocused, { hovered = true }) { onStart(game) }
                        }
                        Column(Modifier.graphicsLayer { alpha = ((open.value - .5f) * 2f).coerceIn(0f, 1f); compositingStrategy = CompositingStrategy.ModulateAlpha }) {
                            if (fit.compact) Glance(game, details, known, ratings::value, still || tv, fit)
                            if (!fit.compact) Spacer(Modifier.height(SECTION_GAP.px))
                            About(game, details, layout, fit, parts, onFocused) { hovered = true }
                            if (media.isNotEmpty()) {
                                Spacer(Modifier.height(SECTION_GAP.px))
                                MediaSection(media, anchorRow, parts, onFocused, { hovered = true }) { index, rect -> viewer = ViewerRequest(index, rect) }
                            }
                            Spacer(Modifier.height((area.bottom + END_ROOM).px))
                        }
                    }
                    Spacer(Modifier.matchParentSize().graphicsLayer().drawBehind {
                        track.firstVisibleItemScrollOffset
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

/** The trailers, then the pictures, as the media row and the viewer take them; their large pictures come after the small ones. */
@Composable
private fun rememberCloudMedia(library: XboxLibrary, game: CloudGame, details: CloudDetails?): List<OverviewModel.Media> {
    val media by produceState(emptyList<OverviewModel.Media>(), library, details) {
        val record = details ?: return@produceState
        val trailers = record.trailers.map { trailer -> Triple(OverviewModel.MediaKind.VIDEO, trailer.poster, trailer) }
        val shots = record.screenshots.map { Triple(OverviewModel.MediaKind.SCREENSHOT, it, null) }
        suspend fun files(kind: CloudPicture) = coroutineScope { (trailers + shots).map { (_, address, _) -> async { address?.let { library.picture(it, kind) } } }.awaitAll() }
        suspend fun show(small: List<java.io.File?>, large: List<java.io.File?>) {
            value = (trailers + shots).mapIndexedNotNull { i, (kind, _, trailer) ->
                val thumb = small[i]?.let { "file:${it.path}" } ?: if (trailer == null) return@mapIndexedNotNull null else ""
                OverviewModel.Media(kind, "${game.id}-$i", trailer?.title, thumb, large.getOrNull(i)?.let { "file:${it.path}" } ?: thumb, i, trailer?.stream)
            }
        }
        val small = files(CloudPicture.SHOT)
        show(small, emptyList())
        show(small, files(CloudPicture.SHOT_LARGE))
    }
    return media
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(
    library: XboxLibrary, state: XboxCloudState, game: CloudGame, details: CloudDetails?, known: CloudFacts?, fit: OverviewHeaderFit, layout: XboxCloudLayout, top: Float,
    open: () -> Float, from: androidx.compose.ui.geometry.Rect?, play: FocusRequester, verdict: CloudStart, answer: CloudAnswer?, ratings: () -> Float, reduced: Boolean, media: Boolean, active: Boolean,
    settled: Boolean, register: (String) -> Unit, onFocused: (String) -> Unit, onHover: () -> Unit, onStart: () -> Unit,
) {
    val stage = LocalStage.current
    val colors = LocalDelosColors.current
    val res = textResources()
    val shape = RoundedCornerShape(30.px)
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
                if (!fit.compact) Ratings(details, known, ratings, reduced, Modifier.staggerEntrance(3))
                Row(Modifier.padding(vertical = 14.px).staggerEntrance(4), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(46.px)) {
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
                if (!fit.compact) Times(game, known, Modifier.staggerEntrance(5))
            }
        }
        if (!fit.compact) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 18.px).staggerEntrance(6), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px)) {
            Bob(down = true, active = active) { Symbol(Symbols.EXPAND_MORE, 24.tpx, colors.accentText, filled = true) }
            BasicText(listOfNotNull(stringResource(R.string.overview_section_about), if (media) stringResource(R.string.overview_cue_media) else null).reduce { a, b -> res.getString(R.string.home_meta_join, a, b) },
                style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx))
        }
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

/** The critics' and the players' rings from DELOS's metadata and the age rating from the catalogue; only what is known. */
@Composable
private fun Ratings(details: CloudDetails?, known: CloudFacts?, millis: () -> Float, reduced: Boolean, modifier: Modifier) {
    val colors = LocalDelosColors.current
    val critics = known?.critics
    val players = known?.players
    val age = details?.rating
    if (critics == null && players == null && age == null) return
    RatingsFlow(modifier) {
        if (critics != null) critics.count.let { n -> RatingRing(critics.percent.toDouble(), stringResource(R.string.overview_critics), pluralStringResource(R.plurals.overview_reviews, n, groupedNumber(n)), colors.accent, millis, 0, reduced) }
        if (players != null) players.count.let { n -> RatingRing(players.percent.toDouble(), stringResource(R.string.overview_players), pluralStringResource(R.plurals.overview_ratings, n, groupedNumber(n)), colors.accent2, millis, 1, reduced) }
        if (age != null) AgeRatingView(DetailAgeRating(age.name.substringBefore(' '), age.name.substringAfter(' '), age.reasons), "", "", age.description.orEmpty(),
            badgeScale = { OverviewMotion.chip(millis() - 2 * OverviewMotion.RING_STAGGER, reduced) })
    }
}

/** How long it was streamed here, when it was played last and how long it takes; nothing where neither is known. */
@Composable
private fun Times(game: CloudGame, known: CloudFacts?, modifier: Modifier) {
    val colors = LocalDelosColors.current
    val res = textResources()
    val state = XboxCloudState.current ?: return
    val time = rememberPlayed(state.library, game.id)
    val played = state.lastPlayed(game.id, time)?.let { LastStreamed.format(res, it) }
    val beat = known?.beatMinutes?.let { completionText(res, it * 60L) }
    if (time == null && played == null && beat == null) return
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(48.px), verticalArrangement = Arrangement.spacedBy(16.px)) {
        @Composable fun Time(label: String, value: String) = Column(verticalArrangement = Arrangement.spacedBy(2.px)) {
            OverviewEyebrow(label, colors.text2, size = 22)
            BasicText(value, maxLines = 1, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 28.tpx, fontFeatureSettings = "tnum"))
        }
        if (time != null) Time(stringResource(R.string.playtime_eyebrow_time), playedText(res, time))
        if (played != null) Time(stringResource(R.string.xbox_cloud_last_played), played)
        if (beat != null) Time(stringResource(R.string.overview_hltb), beat)
    }
}

@Composable
private fun Glance(game: CloudGame, details: CloudDetails?, known: CloudFacts?, ratings: () -> Float, reduced: Boolean, fit: OverviewHeaderFit) {
    Column(Modifier.padding(start = fit.side.px, end = fit.side.px, bottom = 34.px), verticalArrangement = Arrangement.spacedBy(24.px)) {
        Ratings(details, known, ratings, reduced, Modifier)
        Times(game, known, Modifier)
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
    Column(Modifier.padding(horizontal = fit.side.px).overviewSection(section.name)) {
        SectionHeading(Symbols.OVERVIEW_ABOUT, stringResource(R.string.overview_section_about))
        AboutRow(stacked = layout.narrow || layout.upright) {
            if (text != null) BasicText(text, Modifier.part("summary", section, parts, onFocused, onHover, onClick = {}, ring = RingStyle(14f, 18f), corner = 18f), maxLines = 10, overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = 28.tpx, lineHeight = 1.5.em))
            WholeRows(Modifier.part("facts", section, parts, onFocused, onHover, onClick = {}, ring = RingStyle(8f, 34f), corner = 34f).overviewGlass(null, 34f).padding(FactTile.CARD_PAD.px), FactTile.GAP) {
                facts.chunked(2).forEach { pair ->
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
private const val RATINGS_WAIT = 1_500L
