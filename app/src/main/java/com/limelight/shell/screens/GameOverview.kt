package com.limelight.shell.screens

import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.boundsInWindow
import com.limelight.shell.ui.GlassRole
import com.limelight.shell.ui.inEffectFrames
import com.limelight.shell.ui.breathingItem
import com.limelight.shell.ui.hintLift
import com.limelight.shell.ui.Breathing
import com.limelight.shell.ui.BreathAnchor
import com.limelight.shell.platform.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.limelight.shell.ui.animateFocusScale
import com.limelight.shell.ui.FocusColumn
import com.limelight.shell.ui.FocusRow
import com.limelight.shell.ui.rememberPressPulse
import com.limelight.shell.ui.pressInput
import com.limelight.shell.ui.PointerLook
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.pluralStringResource
import com.limelight.shell.platform.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.ReadOnlyComposable
import com.limelight.shell.ui.compactScale
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.em
import com.limelight.R
import com.limelight.shell.LocalShell
import com.limelight.shell.data.App
import com.limelight.shell.data.GameDetails
import com.limelight.shell.data.IgdbImageSize
import com.limelight.shell.data.IgdbImageUrls
import com.limelight.shell.data.LastStreamed
import com.limelight.shell.data.LocalGameMetadata
import com.limelight.shell.data.NativeHdr
import com.limelight.shell.data.Pc
import com.limelight.shell.data.Playtime
import com.limelight.shell.data.PlaytimeFormat
import com.limelight.shell.data.matchKey
import com.limelight.shell.data.rememberIgdbImage
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.EaseOut
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.GameArt
import com.limelight.shell.ui.HeroArea
import com.limelight.shell.ui.HeroBitmaps
import com.limelight.shell.ui.HeroShade
import com.limelight.shell.ui.InputKind
import com.limelight.shell.ui.LocalBackdropHaze
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.FadeSpec
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.edgeFade
import com.limelight.shell.ui.pageEdgeFade
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.glassHalo
import com.limelight.shell.ui.PlaceholderArt
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.focusEffects
import com.limelight.shell.ui.genreIcon
import com.limelight.shell.ui.genreName
import com.limelight.shell.ui.hsl
import com.limelight.shell.ui.px
import com.limelight.shell.ui.smallBaked
import com.limelight.shell.ui.compact
import com.limelight.shell.ui.stageUnit
import com.limelight.shell.ui.textResources
import com.limelight.shell.ui.themeIcon
import com.limelight.shell.ui.themeName
import com.limelight.shell.ui.topGenres
import com.limelight.shell.ui.topThemes
import com.limelight.shell.ui.tpx
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.limelight.shell.data.ArtKind
import com.limelight.shell.data.LocalArtwork
import com.limelight.shell.data.rememberAnimatedArtwork
import com.limelight.shell.data.rememberArtworkResult
import com.limelight.shell.ui.AnimatedArtLayer
import com.limelight.shell.ui.LocalBackdropMirror
import com.limelight.shell.ui.drawBackdropMirror
import com.limelight.shell.ui.RowAnchor
import com.limelight.shell.ui.rememberRowAnchor
import com.limelight.shell.ui.anchorRowFade
import com.limelight.shell.ui.overdraw
import com.limelight.shell.ui.smoothWheelScrolling
import androidx.compose.ui.unit.dp
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.contentArea

/** Room under the page's last line beyond the content area's bottom limit (220 from the bottom edge at interface scale 1). */
internal const val END_ROOM = 80f
private const val TITLE_SIZE = 68f

/**
 * The header's layout ([overviewHeaderFit], audit P1 #9): the page's sides (`.a-page`: 150 px, 72 on a compact layout), the cover's size
 * and the compact sections. The header starts at the content area's top.
 */
internal val LocalOverviewLayout = compositionLocalOf { OverviewHeaderFit.Today }

/** The page's sides (stage px). */
@Composable
@ReadOnlyComposable
private fun side(): Float = LocalOverviewLayout.current.side + LocalStage.current.frame.left

/** The carousels' pictures (screenshots, similar covers) scale with the stage on a compact layout (L7). */
@Composable
@ReadOnlyComposable
private fun pictureScale(): Float = if (LocalOverviewLayout.current.compact) LocalStage.current.compactScale else 1f

/** The header's logo box: as tall as two lines of the title, and of the dashboard's logo box proportions (900 × 180), so it flies at one scale. */
private const val LOGO_H = 140f
private const val LOGO_W = 700f
internal const val SECTION_GAP = 70f

/** The cue's room under the header: 24 above its 19 px line, the 18 under it and 24 more. */
private const val CUE_ROOM = 24f + 19f * 1.2f + 18f + 24f

/** Section ids of [OverviewFocus] (the header and the [OverviewModel.Section]s). */
internal const val HEAD = "head"

/** Lazy rows of the overview do not scroll by themselves when the focus moves: the overview reveals the focused item itself. */
@OptIn(ExperimentalFoundationApi::class)
internal object OverviewNoAutoScroll : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

/** What a part does when it takes the focus: [header], its page section and whether it sits in a carousel. */
internal class PartFocus(val section: String, val track: RowAnchor? = null, val index: Int = 0)

/**
 * Debug screen previews only (`preview_screen overview`): the [section] whose first part takes the focus once the overview has settled
 * (the page scrolls to it as for a pad), and whether About's story starts open ([storyOpen]).
 */
internal object OverviewPreview {
    var section: OverviewModel.Section? = null
    var storyOpen = false
}

/**
 * The game overview, variant A · Descent (docs/gui/GAME_INFO.md, "Game overview"; issue #107): one vertical page that continues
 * the dashboard below it. The card's cover rises into the header beside the title, the year and developer, the tags, the critics'
 * and players' rings, Play and App settings and the streaming stats; About, Screenshots and videos, Details, Your streaming, Links and
 * Similar games follow. The hero behind it is the dashboard's, deepening its blur as the page scrolls.
 *
 * [controller] runs the motion; [cover] is exactly the library card's image (the user's SteamGridDB choice,
 * else the default card art); [card] is the focused card as the row draws it, which the flying cover crossfades with; [library] is
 * every app of the PC, for similar games the user owns. [onLeaving] runs as the closing motion begins; the overview leaves composition
 * once the card is back in its row.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun GameOverview(
    controller: OverviewController,
    pc: Pc,
    app: App,
    library: List<App>,
    cover: ImageBitmap?,
    art: GameArt,
    card: GraphicsLayer?,
    playtime: Playtime,
    resumes: Int,
    reducedMotion: Boolean,
    /** The dashboard hero's blur (Appearance): the overview's deepening starts there and never ends sharper. */
    dashboardBlur: Int,
    /** The game background's opacity (Appearance), 0 while it is off: the light theme's header text follows what lies under it ([legibleHeader]). */
    heroOpacity: Float,
    onPlay: () -> Unit,
    onSettings: () -> Unit,
    onJump: (App) -> Unit,
    onLeaving: () -> Unit,
    coverArt: @Composable (App, Modifier) -> Unit,
) {
    val shell = LocalShell.current
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val res = textResources()
    val feedback = LocalFeedback.current
    val metadataStore = LocalGameMetadata.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val k = stageUnit()
    val entry = metadataStore.entry(pc, app)
    val data = entry.data
    val details = data?.details
    val candidate = data?.candidate
    LaunchedEffect(pc.uuid, app.id) { metadataStore.ensureDetails(pc, app) }

    val focus = remember(app.id) { OverviewFocus(scope) }
    val scroll = rememberScrollState()
    val track = rememberLazyListState()
    val similarRow = rememberLazyListState()
    val trackAnchor = rememberRowAnchor(track)
    val similarAnchor = rememberRowAnchor(similarRow)
    // The shell's background haze: this page is a source over the background in it (z 1), so the top bar and the screenshot viewer,
    // which float over the page, blur what lies under them now (the background, the page as it scrolls and moves), not a picture
    // of the dashboard
    val ownHaze = remember { HazeState() }
    val viewerHaze = LocalBackdropHaze.current ?: ownHaze
    var viewer by remember { mutableStateOf<ViewerRequest?>(null) }
    // The viewer was opened from a tablet's launch trailer in the band: it closes back onto that tile, the carousel stays where it is
    var viewerFromBand by remember { mutableStateOf(false) }
    val viewerInput = remember { OverviewViewerInput() }
    DisposableEffect(viewer != null) {
        shell.overviewViewerInput = if (viewer != null) viewerInput::onInput else null
        if (viewer == null) shell.overviewViewerControlsVisible = true
        onDispose {
            shell.overviewViewerInput = null
            shell.overviewViewerControlsVisible = true
        }
    }
    var storyOpen by remember(app.id) { mutableStateOf(OverviewPreview.storyOpen) }
    var hovered by remember { mutableStateOf(false) }
    var root by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val kind = ControllerGlyphs.kind
    val reduced by rememberUpdatedState(reducedMotion)
    // A TV draws the page without its offscreen mask, big blurred shadows, blur sources and the backdrop's scroll depth: each cost
    // its GPU a full-screen pass on every frame of a scroll (docs/gui/PERFORMANCE.md)
    val tv = com.limelight.shell.ui.rememberTv()

    val screenshotSize = if (stage.stageHeight > 1200f) IgdbImageSize.HD_1080 else IgdbImageSize.SCREENSHOT_HUGE
    // Videos are Steam's trailers only, played natively in the app
    val media = remember(details, screenshotSize) { details?.let { OverviewModel.media(it, screenshotSize) }.orEmpty() }
    // Every Steam trailer's still starts as the overview opens (three at a time), not only once its tile scrolls into view
    val images = com.limelight.shell.data.LocalIgdbImages.current
    LaunchedEffect(media) {
        images.stills.prefetch(media.mapNotNull { m -> m.stream?.takeIf { m.kind == OverviewModel.MediaKind.VIDEO && ".m3u8" in it }?.let { m.id to it } })
    }
    val links = remember(details, candidate) { details?.let { OverviewModel.links(it, candidate?.steamAppIds.orEmpty()) }.orEmpty() }
    val sections = remember(details, links, media) { OverviewModel.sections(details, links, media) }
    // The header's layout (C / C2 on a compact stage: the ratings and stats open the page as the glance strip)
    val headerFit = rememberOverviewHeaderFit(pc, app, details, candidate, data?.hdr?.support)
    // A tablet shows About and the launch trailer in its band under the header (OverviewBand): the page lists every other section,
    // Screenshots and videos included (owner, 2026-12-19)
    val band = headerFit.band
    val trailer = remember(media) { OverviewModel.launchTrailer(media) }
    val pageSections = remember(sections, band) { OverviewModel.pageSections(sections, banded = band != null, compact = false) }
    val shownSections = OverviewModel.pageSections(sections, banded = band != null, compact = headerFit.compact)
    // A section comes to rest at the content area's top, never in the gap under the status bar
    val anchor = overviewSectionAnchor(stage.stageHeight, stage.safe.top, stage.safe.bottom)
    // A section that fits the content area rests at its anchor and ends clear of the bottom fade; a taller one scrolls by its element
    val room = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).height

    // The sections below the header compose once the opening has landed (until then only the top of the first one would peek in at
    // the bottom edge), so the flight's frames carry only the header; an overview shown again at once has them from its first frame.
    // They fade in.
    var sectionsReady by remember(app.id) { mutableStateOf(!controller.opening) }
    val sectionsIn = remember(app.id) { Animatable(if (sectionsReady) 1f else 0f) }
    LaunchedEffect(app.id) {
        if (sectionsReady) return@LaunchedEffect
        snapshotFlow { controller.settled }.first { it }
        sectionsReady = true
        sectionsIn.animateTo(1f, tween(Motion.FADE, easing = Motion.Ease))
    }

    // How far a finger has pulled the page down at its top (screen pixels)
    var pull by remember { mutableStateOf(0f) }
    // Closing: the page scrolls back to its top first, then every motion reverses. The card takes the focus back as the motion
    // begins: its focus look (scale, ring) settles while it is still hidden, so it is in place when the cover lands on it. A finger
    // that pulled the page down hands its speed ([velocityY], screen pixels per second of the cover) to the flight
    val close: (Float) -> Unit = { velocityY ->
        if (!controller.leaving) {
            feedback.play(Cue.BACK)
            focus.alpha.let { a -> scope.launch { a.animateTo(0f, tween(200)) } }
            controller.close(velocityY, slotShift = pull * OverviewMotion.PULL_FOLLOW) {
                onLeaving()
                if (scroll.value > 1) scroll.animateScrollTo(0, tween(if (reduced) 0 else 420, easing = OverviewMotion.InOut))
            }
        }
    }
    val currentClose by rememberUpdatedState(close)
    // Back while the overview is already leaving is swallowed: it must not reach the dashboard (and leave the app)
    BackHandler(enabled = controller.app != null && (controller.leaving || shell.layer == null && shell.picker == null)) {
        if (viewer != null) viewer = viewer?.copy(closing = true) else currentClose(0f)
    }
    // The viewer keeps the items it opened with, so its indices hold while a video drops out of the carousel; these map them back
    val viewerMedia = remember(viewer != null) { media }
    fun carouselIndex(index: Int): Int = viewerMedia.getOrNull(index)?.let { media.indexOf(it) } ?: -1

    // The ring is on Play from the overview's first frame, for a finger too (a first tap only focuses: focus first). It fades in with
    // the breathing gaps around the buttons (Breathing.OPEN), so Play's edge keeps the focus air in every frame; while the overview
    // opens it shows with the buttons as they rise in ([OverviewMotion.buttonsRing]), never waiting for the opening to settle
    LaunchedEffect(Unit) {
        focus.alpha.animateTo(1f, if (reduced) snap() else tween(Motion.FOCUS_RING_IN, easing = EaseOut))
    }

    // The rings fill on their springs and count up 285 ms after the opening began (or as soon as the details arrive later): this is
    // their clock in milliseconds, read while drawing ([OverviewMotion.ring])
    val ratings = remember(app.id) { Animatable(0f) }
    LaunchedEffect(details != null) {
        if (details == null || ratings.value > 0f) return@LaunchedEffect
        snapshotFlow { controller.openMillis() >= OverviewMotion.RATINGS_DELAY }.first { it }
        val total = if (reduced) Motion.FADE else OverviewMotion.RATINGS_TOTAL
        ratings.animateTo(total.toFloat(), tween(total, easing = LinearEasing))
    }
    // Your streaming counts up when its card is first focused
    val streaming = remember(app.id) { Animatable(if (reducedMotion) 1f else 0f) }

    // The parts take the focus: the page scrolls to the section, a carousel to its item, the backdrop follows the screenshots
    val parts = remember { HashMap<String, PartFocus>() }
    val onPartFocused: (String) -> Unit = { id ->
        val part = parts[id]
        val hover = hovered
        hovered = false
        focus.focus(id, glide = !reduced, k = k)
        if (part != null && !hover && ControllerGlyphs.kind != InputKind.POINTER && ControllerGlyphs.kind != InputKind.TOUCH) {
            // The band's parts (About and the trailer's tile) count as About's
            val banded = band != null && part.section == OverviewModel.Section.ABOUT.name
            scope.launch { revealPart(focus, id, part, scroll, k, reduced, anchor, room, banded) }
        }
        if (part?.section == OverviewModel.Section.STREAMING.name && streaming.value < 1f) {
            scope.launch { delay(200); streaming.animateTo(1f, tween(OverviewMotion.COUNT_UP, easing = LinearEasing)) }
        }
    }

    // Play takes the focus in the overview's first frame: its requester is attached once this composition is applied
    val playRequester = remember { FocusRequester() }
    LaunchedEffect(app.id) {
        feedback.silenceNextFocus()
        runCatching { playRequester.requestFocus() }
    }
    DisposableEffect(controller, focus) {
        val take = { (focus.targets[focus.focused]?.requester ?: playRequester).requestFocus() }
        controller.takeFocus = take
        onDispose { if (controller.takeFocus === take) controller.takeFocus = null }
    }
    // A debug screen preview focuses a section's first part (in page order) once the sections are there
    LaunchedEffect(app.id) {
        val wanted = OverviewPreview.section?.name ?: return@LaunchedEffect
        snapshotFlow { sectionsReady && controller.settled }.first { it }
        repeat(120) {
            withFrameNanos { }
            val target = focus.targets.values.firstOrNull { it.section == wanted }
            if (target != null) {
                runCatching { target.requester.requestFocus() }
                return@LaunchedEffect
            }
        }
    }

    // Pulling the page down at its top ([pull], declared above) follows the finger; far enough closes, the cover flying on from where the finger left it
    val pullConnection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (pull > 0f && available.y < 0f) {
                    val used = max(available.y, -pull)
                    pull += used
                    return Offset(0f, used)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f && scroll.value == 0) {
                    pull += available.y
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull <= 0f) return Velocity.Zero
                if (pull / k > OverviewMotion.PULL_CLOSES) currentClose(available.y * OverviewMotion.PULL_FOLLOW)
                else Animatable(pull).animateTo(0f, tween(500, easing = com.limelight.shell.ui.EaseSpring)) { pull = value }
                if (!controller.leaving) pull = 0f
                return available
            }
        }
    }

    val pageMotion: () -> Pair<Float, Float> = {
        if (controller.closing) OverviewMotion.page(
            controller.clock.value, opening = false, reduced = controller.reduced,
            from = OverviewMotion.PAGE_RISE * (1f - OverviewMotion.settle(controller.interruptedAt)),
        )
        else if (controller.opening) OverviewMotion.page(controller.clock.value, opening = true, reduced = controller.reduced)
        else 0f to 1f
    }
    val playVisible by remember {
        derivedStateOf {
            scroll.value // Re-evaluate the measured visual bounds as the page scrolls.
            val r = root?.takeIf { it.isAttached }
            val c = focus.targets["play"]?.coordinates?.takeIf { it.isAttached }
            if (r == null || c == null) false else {
                val bounds = r.localBoundingBoxOf(c, clipBounds = false)
                bounds.bottom > 140f * k && bounds.top < r.size.height - 60f * k
            }
        }
    }
    val cueVisible by remember { derivedStateOf { scroll.value < 160f * k } }
    // Game info's first-use hint (owner, 2026-12-16): over the cue once the page has opened; scrolling down is what it teaches
    // The cue is lifted above the hint's scrim (Modifier.hintLift in Header); the hint waits until it is on screen
    val firstUse = com.limelight.shell.rememberFirstUseHint(com.limelight.shell.ui.HintKind.GAME_INFO,
        ready = controller.settled && com.limelight.shell.ui.LocalHintLifts.current?.has(com.limelight.shell.ui.HintKind.GAME_INFO) == true,
        content = com.limelight.shell.gameInfoHint(),
        // Centred over the cue it points at, its caret down at it; its text says "below" (owner, 2026-12-18: anchored, it moves off nothing)
        // A tablet's cue lies under its band, below the screen: then it points at the band's About heading, lifted as the alternate anchor
        place = if (!cueVisible || viewer != null || shell.layer != null || controller.leaving) null
        else com.limelight.shell.ui.HintPlace.Above)
    LaunchedEffect(cueVisible) { if (!cueVisible) firstUse.finish() }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { root = it }
            .onPreviewKeyEvent { event ->
                if (viewer != null) return@onPreviewKeyEvent false
                val direction = when (event.key) {
                    Key.DirectionUp -> NavDirection.UP
                    Key.DirectionDown -> NavDirection.DOWN
                    Key.DirectionLeft -> NavDirection.LEFT
                    Key.DirectionRight -> NavDirection.RIGHT
                    else -> return@onPreviewKeyEvent false
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
                val from = focus.focused ?: run {
                    playRequester.requestFocus()
                    return@onPreviewKeyEvent true
                }
                val r = root ?: return@onPreviewKeyEvent true
                val part = parts[from]
                val row = part?.track
                if (!direction.vertical && row != null) {
                    val nextIndex = part.index + if (direction == NavDirection.RIGHT) 1 else -1
                    val count = if (row === trackAnchor) media.size else details?.similarGames?.size ?: 0
                    if (nextIndex in 0 until count) {
                        val nextId = if (row === trackAnchor) "shot$nextIndex" else "similar$nextIndex"
                        val destination = focus.targets[nextId]
                        if (destination != null) runCatching { destination.requester.requestFocus() }
                        else scope.launch {
                            row.anchor(nextIndex, reduced)
                            withFrameNanos { }
                            runCatching { focus.targets[nextId]?.requester?.requestFocus() }
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                val next = focus.navigator.move(from, direction, focus.navTargets(r))
                if (next != null) runCatching { focus.targets[next]?.requester?.requestFocus() }
                // Up from the header goes back to the dashboard, the natural reverse of Down
                else if (direction == NavDirection.UP && parts[from]?.section == HEAD) currentClose(0f)
                true
            },
    ) {
        Box(Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.hazeSource(viewerHaze, zIndex = 1f))) {
            OverviewBackdrop({
                when {
                    controller.closing -> OverviewMotion.backdrop(controller.clock.value, opening = false, reduced = controller.reduced)
                    controller.opening -> OverviewMotion.backdrop(controller.clock.value, opening = true, reduced = controller.reduced)
                    else -> 1f
                }
            }, { controller.settled }, shell.hero, scroll::value, reducedMotion || tv, maxOf(DEEP_BLUR, dashboardBlur))
            // The page's glass is tinted, not blurred: its backdrop is blurred already, and a blur of it per pill, chip and card
            // rendered the playing hero again for each of them every frame (#113). The top bar, over the sharp contour lines, keeps
            // its blur (the shell's own source, outside this provider).
            CompositionLocalProvider(LocalOverviewFocus provides focus, LocalBackdropHaze provides null, LocalBringIntoViewSpec provides OverviewNoAutoScroll,
                LocalOverviewLayout provides headerFit) {
                Box(
                    Modifier
                        .fillMaxSize()
                        // The page fades in under the status bar (`.a-view` mask: clear to 70 px, solid from 140 px, clear again at the
                        // bottom). The mask needs an offscreen copy of the page: while the sections are not there yet (the opening),
                        // nothing of the page reaches the masked bands (the header starts 150 px down), so the flight draws without it
                        // A whole-screen scroll: a plain fade, no edge dissolve (EdgeDissolve; owner, 2026-12-15). The bottom fades out
                        // between the content area's bottom and the hint glyphs' top, so nothing runs behind the hint labels (L1)
                        .graphicsLayer { compositingStrategy = if (sectionsReady && !tv) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
                        // A TV has no room for that copy: it fades the two strips alone, the same look (pageEdgeFade)
                        .then(when {
                            !sectionsReady -> Modifier
                            tv -> Modifier.pageEdgeFade(stage, pageFade(stage))
                            else -> Modifier.edgeFade(stage, vertical = true, pageFade(stage), dissolve = false)
                        })
                        .nestedScroll(pullConnection)
                        .smoothWheelScrolling(scroll)
                        .verticalScroll(scroll),
                ) {
                    // The ring draws in a layer of its own over the page: its glide and the carousels scrolling under it redraw
                    // only that layer, never re-record the whole page
                    Box(Modifier.fillMaxWidth().graphicsLayer { translationY = pull * OverviewMotion.PULL_FOLLOW }) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { focus.host = it },
                    ) {
                        CompositionLocalProvider(LocalDelosColors provides legibleHeader(LocalDelosColors.current, heroOpacity)) { Header(
                            controller, pc, app, details, data?.hdr?.support, data?.completion?.seconds, candidate,
                            art, cover, card, playtime, resumes, pageSections, ratings::value, pageMotion, playRequester,
                            onPlay, onSettings, coverArt, pull = { pull },
                            register = { id -> parts[id] = PartFocus(HEAD) }, onFocused = onPartFocused, onHover = { hovered = true },
                            playEffectActive = !controller.leaving && playVisible && viewer == null && shell.layer == null &&
                                shell.picker == null && shell.portal == null && shell.launch == null && shell.result == null,
                            cueActive = cueVisible && viewer == null && shell.layer == null,
                            // The band composes with the sections, once the opening has landed, and fades in with them
                            band = if (band == null || !sectionsReady) null else { {
                                Row(Modifier.graphicsLayer {
                                    val (dy, a) = pageMotion()
                                    translationY = dy * k
                                    alpha = a * sectionsIn.value
                                    compositingStrategy = CompositingStrategy.ModulateAlpha
                                }) {
                                    Box(Modifier.width(band.about.px)) {
                                        if (details != null && OverviewModel.Section.ABOUT in sections) {
                                            AboutSection(details, storyOpen, { storyOpen = it }, parts, onPartFocused, { hovered = true }, inBand = true,
                                                headingLift = true)
                                        }
                                    }
                                    Spacer(Modifier.width(OverviewSize.BAND_COLUMNS_GAP.px))
                                    if (trailer >= 0) BandTrailer(media, trailer, band, parts, onPartFocused, { hovered = true }) { index, rect ->
                                        viewerFromBand = true
                                        viewer = ViewerRequest(index, rect)
                                    }
                                }
                            } },
                        ) }
                        // Fading out while it closes: its alpha applies to each of its parts as they draw (no offscreen copy of the page)
                        if (sectionsReady) Column(
                            Modifier.graphicsLayer {
                                val (dy, a) = pageMotion()
                                translationY = dy * k
                                alpha = a * sectionsIn.value
                                compositingStrategy = CompositingStrategy.ModulateAlpha
                            },
                        ) {
                            if (details == null) {
                                DetailsStatus(entry.detailsLoading || data?.detailsUpdatedAt == 0L && data.detailsFailedAt == 0L)
                            }
                            for (section in shownSections) {
                                Spacer(Modifier.height(SECTION_GAP.px))
                                when (section) {
                                    OverviewModel.Section.GLANCE -> GlanceSection(
                                        pc, app, details, candidate, data?.hdr?.support, data?.completion?.seconds, playtime, resumes,
                                        ratings::value, controller.reduced, parts, onPartFocused, { hovered = true },
                                    )
                                    OverviewModel.Section.ABOUT -> AboutSection(details!!, storyOpen, { storyOpen = it }, parts, onPartFocused, { hovered = true })
                                    OverviewModel.Section.MEDIA -> MediaSection(media, trackAnchor, parts, onPartFocused, { hovered = true }) { index, rect ->
                                        viewerFromBand = false
                                        viewer = ViewerRequest(index, rect)
                                    }
                                    OverviewModel.Section.DETAILS -> DetailsSection(details!!, candidate, parts, onPartFocused, { hovered = true })
                                    OverviewModel.Section.STREAMING -> StreamingSection(app, pc, playtime, resumes, data?.completion?.seconds, streaming::value, parts, onPartFocused, { hovered = true })
                                    OverviewModel.Section.LINKS -> LinksSection(links, parts, onPartFocused, { hovered = true }) { url ->
                                        runCatching { openUrl(context, url, newTask = true) }
                                    }
                                    OverviewModel.Section.SIMILAR -> SimilarSection(details!!, pc, library, similarAnchor, parts, onPartFocused, { hovered = true }, coverArt) { owned, name ->
                                        if (owned != null) {
                                            currentClose(0f)
                                            onJump(owned)
                                        }
                                        else shell.showToast(res.getString(R.string.overview_not_in_library, name), Symbols.INFO)
                                    }
                                }
                            }
                            Row(
                                Modifier.padding(start = side().px, top = 80.px, end = side().px),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.px),
                            ) {
                                Symbol(Symbols.INFO, 18.tpx, colors.text3)
                                BasicText(stringResource(R.string.overview_credit), style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 18.tpx))
                            }
                            // The last line scrolls up into the content area, clear of the hint bar ([END_ROOM] more than the area's bottom)
                            Spacer(Modifier.height((stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).bottom + END_ROOM + OverviewScroll.END_PAD).px))
                        }
                    }
                    focus.wave = com.limelight.shell.ui.rememberFocusWave()
                    Spacer(Modifier.matchParentSize().graphicsLayer().drawBehind {
                        // The carousels scroll under the ring: reading their state redraws it with them
                        track.firstVisibleItemScrollOffset; similarRow.firstVisibleItemScrollOffset
                        with(focus) { drawRing(colors, k, OverviewMotion.buttonsRing(controller.clock.value, controller.opening, controller.reduced)) }
                    })
                    }
                }
            }
        }
        viewer?.let { request ->
            OverviewViewer(
                viewerMedia, request, viewerHaze, reducedMotion,
                thumbRect = { index ->
                    carouselIndex(index).takeIf { it >= 0 }?.let { i ->
                        if (!viewerFromBand) thumbRect(focus, "shot$i", root) else if (i == trailer) thumbRect(focus, BAND_TRAILER, root) else null
                    }
                },
                onIndex = { index ->
                    viewer = viewer?.copy(index = index)
                    // The carousel follows the viewer it opened
                    if (!viewerFromBand) carouselIndex(index).takeIf { it >= 0 }?.let { scope.launch { trackAnchor.anchor(it, reducedMotion) } }
                },
                onClosed = {
                    val index = carouselIndex(viewer?.index ?: request.index).coerceAtLeast(0)
                    viewer = null
                    // The tile of the picture it closed on; opened from a tablet's band, its trailer tile
                    val back = if (viewerFromBand) focus.targets[BAND_TRAILER] else focus.targets["shot$index"] ?: focus.targets["shot0"]
                    back?.requester?.let { runCatching { it.requestFocus() } }
                },
                onCloseRequest = { viewer = viewer?.copy(closing = true) },
                input = viewerInput,
                onControlsVisibilityChanged = { shell.overviewViewerControlsVisible = it },
            )
        }
    }
}

/** The media tile [id] on screen (root pixels), or null while it is scrolled away (only a carousel's visible tiles are composed). */
internal fun thumbRect(focus: OverviewFocus, id: String, root: LayoutCoordinates?): Rect? {
    val r = root?.takeIf { it.isAttached } ?: return null
    val c = focus.targets[id]?.coordinates?.takeIf { it.isAttached } ?: return null
    return r.localBoundingBoxOf(c, clipBounds = false)
}

/** Scrolls the page (and a carousel) to a part that took the focus ([OverviewScroll]). */
internal suspend fun revealPart(
    focus: OverviewFocus, id: String, part: PartFocus, scroll: androidx.compose.foundation.ScrollState, k: Float, reduced: Boolean, anchor: Float,
    /** The content area's height ([OverviewScroll.page]). */
    room: Float,
    /** The part is in a tablet's band under the header: the page scrolls only as far as it must to show it, keeping the header. */
    banded: Boolean = false,
) {
    val host = focus.host ?: return
    val target = focus.targets[id]?.coordinates ?: return
    val section = focus.sections[part.section]
    if (!host.isAttached || !target.isAttached) return
    val view = (scroll.viewportSize.takeIf { it > 0 } ?: return) / k
    val element = host.localBoundingBoxOf(target, clipBounds = false)
    val sectionRect = section?.takeIf { it.isAttached }?.let { host.localBoundingBoxOf(it, clipBounds = false) } ?: element
    val to = if (banded) {
        OverviewScroll.reveal(scroll.value / k, element.top / k, element.bottom / k, view, OverviewScroll.ELEMENT_MARGIN).coerceIn(0f, max(0f, scroll.maxValue / k))
    } else OverviewScroll.page(
        scroll.value / k, part.section == HEAD, element.top / k, element.bottom / k, sectionRect.top / k, sectionRect.bottom / k,
        view, scroll.maxValue / k, anchor, room,
    )
    // A carousel scrolls like the dashboard's cover row: the focused item glides to the row's start
    part.track?.anchor(part.index, reduced)
    val pixels = (to * k).toInt()
    if (abs(pixels - scroll.value) > 1) {
        if (reduced) scroll.scrollTo(pixels) else scroll.animateScrollTo(pixels, tween(620, easing = EaseOut))
    }
}

/** While the IGDB details load (a spinner line) or when they could not be loaded (a muted line). */
@Composable
private fun DetailsStatus(loading: Boolean) {
    val colors = LocalDelosColors.current
    Row(Modifier.padding(start = side().px, top = SECTION_GAP.px), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px)) {
        if (loading) com.limelight.shell.ui.Spinner(28f) else Symbol(Symbols.INFO, 26.tpx, colors.text3)
        BasicText(
            stringResource(if (loading) R.string.overview_loading else R.string.overview_unavailable),
                style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 23.tpx),
        )
    }
}

/**
 * The header (`.a-head`, one screen minus 160 px high): the cover, then the year and developer, the title, the tags and HDR, the
 * rings and the age rating, Play and App settings, the streaming stats; the cue at its bottom names the sections below.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(
    controller: OverviewController, pc: Pc, app: App, details: GameDetails?, hdr: NativeHdr?, hltbSeconds: Long?,
    candidate: com.limelight.shell.data.MetadataCandidate?, art: GameArt, cover: ImageBitmap?, card: GraphicsLayer?, playtime: Playtime, resumes: Int,
    sections: List<OverviewModel.Section>, ratings: () -> Float, pageMotion: () -> Pair<Float, Float>, playRequester: FocusRequester,
    onPlay: () -> Unit, onSettings: () -> Unit, coverArt: @Composable (App, Modifier) -> Unit, pull: () -> Float,
    register: (String) -> Unit, onFocused: (String) -> Unit, onHover: () -> Unit, playEffectActive: Boolean, cueActive: Boolean,
    /** A tablet's band under the header (About and the launch trailer, [OverviewBand]): the first page grows to hold it, the cue under it. */
    band: (@Composable () -> Unit)? = null,
) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val res = textResources()
    val k = stageUnit()
    val metadata = LocalGameMetadata.current.entry(pc, app).data
    val key = homeKey(pc, app)
    val hue = HeroBitmaps.hue(key) ?: art.hue2
    // A staggered part of the header (`.st`): it rises in after the page has begun to move, and fades out first when it closes. Its alpha
    // applies to each of its parts as they draw: an offscreen copy would be cut to the part's box (Play's halo reaches beyond it)
    fun Modifier.st(index: Int, delay: Int = OverviewMotion.HEADER_DELAY): Modifier = graphicsLayer {
        val (pageDy, pageAlpha) = pageMotion()
        val (dy, a) = when {
            controller.closing -> OverviewMotion.leave(
                controller.clock.value, controller.reduced,
                from = OverviewMotion.rise(controller.interruptedAt, delay, index, controller.reduced).second,
            )
            controller.opening -> OverviewMotion.rise(controller.clock.value, delay, index, controller.reduced)
            else -> 0f to 1f
        }
        translationY = (dy + pageDy) * k
        alpha = a * pageAlpha
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
    // A chip popping in ([OverviewMotion.chip]) [start] ms into the opening
    fun Modifier.pop(start: Int): Modifier = graphicsLayer {
        val s = OverviewMotion.chip(controller.openMillis() - start, controller.reduced)
        scaleX = s
        scaleY = s
    }
    val fit = LocalOverviewLayout.current
    val firstPage = (stage.stageHeight - OverviewSize.HEADER_ROOM).px
    Box(Modifier.fillMaxWidth().then(if (band != null) Modifier.heightIn(min = firstPage) else Modifier.height(firstPage)).overviewSection(HEAD)) {
      // The header starts at the content area's top, clear of the status bar by the rule's gap (L1); a tablet's band follows it, the cue's
      // room kept under it
      Column(Modifier.padding(top = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).top.px,
          bottom = (if (band != null) CUE_ROOM else 0f).px)) {
        Row(Modifier.padding(start = side().px, end = side().px)) {
            // The cover: a frame flying from the card's place and shape into the slot and back ([OverviewMotion.cover]). The picture
            // in it keeps its proportions (one scale, cropped to the frame), and the card as the row drew it ([card]: its own art,
            // a wide card's too, the current frame of its animation) crossfades into it on the way
            val pose = remember { CoverPose() }
            val wave = com.limelight.shell.ui.rememberFocusWave()
            androidx.compose.runtime.DisposableEffect(wave) { onDispose { wave?.land() } }
            Box(
                Modifier
                    .size(fit.cover.px, fit.coverHeight.px)
                    // Where the slot is on screen with the page at rest: it does not move while the cover flies (the page is at its top,
                    // nothing lays out). A finger's pull moves it by the page's translation, which the closing adds itself. Known, the
                    // flight takes over from the dashboard's card
                    .onGloballyPositioned {
                        if (pull() != 0f) return@onGloballyPositioned
                        val slot = it.rootRect()
                        pose.slot = slot
                        controller.placeCover(slot, OverviewMotion.ARC * k)
                    }
                    // The flying ring redraws every frame: in a layer of its own, so the header around it is not recorded again
                    .graphicsLayer()
                    .drawWithCache {
                        // The card's own ring (FocusRing, drawFocusRing) at its focus scale: its accent band outside a gap in the background
                        // colour, so where the flight meets the card the ring stands exactly where the card's stands (it jumped out by
                        // the gap and the card's glow popped in when the card took over)
                        val look = com.limelight.shell.ui.FocusRing()
                        val unit = k * HomeCompact.FOCUS_SCALE
                        val gap = look.gap * unit
                        val band = look.width * unit
                        val ring = FlightRing(k, band)
                        val gapStroke = androidx.compose.ui.graphics.drawscope.Stroke(gap)
                        onDrawWithContent {
                            drawContent()
                            // The card's focus ring flies with it and fades out on the way (a finger sees the card's ring too)
                            if (!controller.opening && !controller.closing) wave?.land()
                            else {
                                val p = pose.update(controller, size.width, size.height, pull(), k)
                                if (p.alpha <= 0f) return@onDrawWithContent
                                val amount = (1f - controller.flight.value).coerceIn(0f, 1f)
                                if (amount <= 0f) return@onDrawWithContent
                                val left = p.x + p.frameLeft * p.scale
                                val top = p.y + p.frameTop * p.scale
                                val right = left + p.frameWidth * p.scale
                                val bottom = top + p.frameHeight * p.scale
                                val corner = Motion.lerp(OverviewMotion.TO_CORNER, OverviewMotion.FROM_CORNER, amount) * k
                                val g = gap / 2f
                                drawRoundRect(colors.bg.copy(alpha = amount * p.alpha), Offset(left - g, top - g), Size(right - left + gap, bottom - top + gap),
                                    CornerRadius(corner + g), style = gapStroke)
                                val o = gap + band / 2f
                                ring.draw(this, left - o, top - o, right + o, bottom + o, corner + o,
                                    if (wave != null) Color.Transparent else colors.accent.copy(alpha = amount * p.alpha),
                                    colors.glow.copy(alpha = colors.glow.alpha * amount * p.alpha))
                                // The card's drops fly along and are handed back where they are then
                                wave?.fly()
                                wave?.draw(this, left - o, top - o, right - left + 2f * o, bottom - top + 2f * o, corner + o, look.width, unit,
                                    look.drops / HomeCompact.FOCUS_SCALE, amount * p.alpha, colors.accent)
                            }
                        }
                    }
                    .graphicsLayer {
                        val p = pose.update(controller, size.width, size.height, pull(), k)
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = p.scale
                        scaleY = p.scale
                        translationX = p.x
                        translationY = p.y
                        alpha = p.alpha
                        shape = p.shape
                        clip = true
                    }
                    .then(if (com.limelight.shell.ui.rememberTv()) Modifier else Modifier.dropShadow(RoundedCornerShape(OverviewMotion.TO_CORNER.px)) {
                        radius = 120f * k
                        spread = -20f * k
                        offset = Offset(0f, 50f * k)
                        color = Color.Black
                        alpha = .7f
                    })
                    .background(colors.surface2),
            ) {
                val box = IntSize((fit.cover * k).roundToInt(), (fit.coverHeight * k).roundToInt())
                if (cover != null) Image(rememberCardImage(pc, app, box) ?: cover, app.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else coverArt(app, Modifier.fillMaxSize())
                // The chosen animated cover plays over its still first frame, as on the card (and stops with the overview)
                val artwork = LocalArtwork.current
                val animatedArt = LocalDashboardArt.current
                val animation by rememberAnimatedArtwork(artwork, pc, app, ArtKind.COVER)
                if (animatedArt != null && animation != null && cover != null) {
                    AnimatedArtLayer(
                        animation, animatedArt.motionOn, animatedArt.ticker, (fit.cover * k).roundToInt(), (fit.coverHeight * k).roundToInt(),
                        Modifier.fillMaxSize(), stamp = artwork.version.intValue,
                    )
                }
                if (card != null) Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = pose.update(controller, size.width, size.height, pull(), k).card }
                        .drawBehind {
                            val p = pose.update(controller, size.width, size.height, pull(), k)
                            val cw = card.size.width.toFloat()
                            val ch = card.size.height.toFloat()
                            if (p.card > 0f && cw > 0f && ch > 0f) {
                                // The card fills the frame at one scale, as the cover does
                                val u = OverviewMotion.fillScale(p.frameWidth, p.frameHeight, cw, ch)
                                translate(p.frameLeft + (p.frameWidth - cw * u) / 2f, p.frameTop + (p.frameHeight - ch * u) / 2f) {
                                    scale(u, u, pivot = Offset.Zero) { drawLayer(card) }
                                }
                            }
                        },
                )
                // The rim of the cover at rest (the frame in flight has the card's corner)
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = if (controller.opening || controller.closing) 0f else 1f }
                        .border(1.px, Color.White.copy(alpha = .08f), RoundedCornerShape(OverviewMotion.TO_CORNER.px)),
                )
            }
            Spacer(Modifier.width((if (fit.compact) OverviewSize.COMPACT_COVER_GAP else OverviewSize.COVER_GAP).px))
            // A compact header (C, C2) keeps the eyebrow, the title, the tags (C), the ratings where they fit (C) and the buttons; the rest opens the page
            // as the glance strip ([GlanceSection])
            // A breathing column (Patterns): the gaps above and below Play and App settings open while either has the focus, so the
            // ratings, tags or title above and the stats below keep the focus air from them; its top stays
            FocusColumn(OverviewGaps.HEADER_GAP, Modifier.zIndex(1f).padding(top = 4.px).then(if (fit.compact) Modifier.width(fit.column.px) else Modifier),
                horizontalAlignment = Alignment.Start) {
                val year = details?.firstReleaseDate?.let(OverviewModel::year) ?: candidate?.year
                val developers = details?.let(OverviewModel::developers).orEmpty()
                val eyebrow = listOfNotNull(year?.toString(), developers.joinToString(", ").takeIf { it.isNotEmpty() })
                    .reduceOrNull { a, b -> res.getString(R.string.home_meta_join, a, b) }
                OverviewEyebrow(eyebrow ?: "\u00a0", colors.accentText, Modifier.st(0))
                Title(controller, pc, app, hue, pageMotion)
                // Up to two genres and two themes (as on the dashboard), then HDR; each chip pops in as its row rises, one after another
                val tagsStart = OverviewMotion.HEADER_DELAY + OverviewMotion.HEADER_STAGGER
                if (fit.layout != OverviewHeaderLayout.C2) HeaderTags(pc, app, candidate, hdr, hue, Modifier.st(1)) { chip ->
                    Modifier.pop(tagsStart + chip * OverviewMotion.HEADER_STAGGER)
                }
                if (fit.ratings) HeaderRatings(details, ratings, controller.reduced, Modifier.st(2))
                // The gap grows with the wider button, so Play's sweep band never reaches App settings (FocusSpacing)
                FocusRow(OverviewGaps.BUTTONS, OverviewGaps.BUTTONS_GAP,
                    Modifier.st(OverviewMotion.BUTTONS_PART), anchor = BreathAnchor.START) {
                    // Play's sweep turns once the opening has settled; its halo and band show with its focus at once
                    OverviewButton("play", Symbols.PLAY_ARROW, stringResource(R.string.overview_play), primary = true, playRequester, onPlay, register, onFocused, onHover,
                        playEffectActive, effectRunning = controller.settled)
                    OverviewButton("settings", Symbols.SETTINGS, stringResource(R.string.home_menu_settings), primary = false, remember { FocusRequester() }, onSettings, register, onFocused, onHover,
                        round = fit.roundSettings)
                }
                if (!fit.compact) HeaderStats(playtime, resumes, hltbSeconds, Modifier.st(4))
            }
        }
        band?.let { Box(Modifier.padding(start = side().px, top = OverviewSize.BAND_GAP.px, end = side().px)) { it() } }
      }
        // The cue: the sections below, with a bobbing caret (none on the shortest stages, C2)
        val cue = OverviewModel.cue(sections)
        // The shortest stages (C2) draw no cue; Game info's first-use hint still shows: an empty lift (nothing in sight to point at) puts it
        // at the content area's bottom, pointing down, over the buttons (owner, 2026-12-20: as low as the content area allows)
        if (cue.isNotEmpty() && fit.layout == OverviewHeaderLayout.C2) {
            Box(Modifier.align(Alignment.BottomCenter).size(0.px).hintLift(com.limelight.shell.ui.HintKind.GAME_INFO))
        }
        if (cue.isNotEmpty() && fit.layout != OverviewHeaderLayout.C2) {
            val names = cue.map {
                stringResource(
                    when (it) {
                        OverviewModel.Section.ABOUT -> R.string.overview_section_about
                        OverviewModel.Section.MEDIA -> R.string.overview_cue_media
                        OverviewModel.Section.DETAILS -> R.string.overview_section_details
                        else -> R.string.overview_section_similar
                    },
                )
            }
            Row(
                // Game info's first-use hint lifts the cue above its scrim (before its stagger, so the copy has it too)
                Modifier.align(Alignment.BottomCenter).padding(bottom = 18.px).hintLift(com.limelight.shell.ui.HintKind.GAME_INFO).st(5, OverviewMotion.CUE_DELAY),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.px),
            ) {
                Bob(down = true, active = cueActive) { Symbol(Symbols.EXPAND_MORE, 24.tpx, colors.accentText, filled = true) }
                BasicText(
                    names.reduce { a, b -> res.getString(R.string.home_meta_join, a, b) },
                    style = TextStyle(color = colors.text3, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 20.tpx, letterSpacing = .04.em),
                )
            }
        }
    }
}

/** The header's tags: up to two genres and two themes (as on the dashboard), then HDR. [chip] gives each chip's modifier by its index. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeaderTags(pc: Pc, app: App, candidate: com.limelight.shell.data.MetadataCandidate?, hdr: NativeHdr?, hue: Float, modifier: Modifier,
                       chip: (Int) -> Modifier = { Modifier }) {
    val res = textResources()
    val metadata = LocalGameMetadata.current.entry(pc, app).data
    val genres = remember(metadata) { topGenres(candidate?.genres.orEmpty(), metadata?.steamTags.orEmpty()) }
    val themes = remember(metadata) { topThemes(candidate?.themes.orEmpty(), metadata?.steamTags.orEmpty()) }
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(OverviewGaps.TAG_GAP.px), verticalArrangement = Arrangement.spacedBy(OverviewGaps.TAG_GAP.px)) {
        var index = 0
        fun next() = chip(index++)
        genres.forEach { Box(next()) { OverviewTag(genreIcon(it.id), genreName(res, it), TagLook.GENRE, hue, onHero = true) } }
        themes.forEach { Box(next()) { OverviewTag(themeIcon(it.id), themeName(res, it), onHero = true) } }
        when (hdr) {
            NativeHdr.HDR -> Box(next()) { NativeHdrChip() }
            NativeHdr.SDR -> Box(next()) { Chip(Symbols.SDR, "SDR") }
            NativeHdr.UNKNOWN -> Box(next()) { Chip(Symbols.HDR_UNKNOWN, stringResource(R.string.metadata_hdr_unverified)) }
            null -> Unit
        }
    }
}

/** The critics' and players' rings and the age rating, each at its own width: what does not fit beside the others goes on the next line. */
@Composable
internal fun HeaderRatings(details: GameDetails?, ratings: () -> Float, reduced: Boolean, modifier: Modifier) {
    val colors = LocalDelosColors.current
    val res = textResources()
    RatingsFlow(modifier) {
        val locale = PlaytimeFormat.localeOf(res)
        val count = NumberFormat.getIntegerInstance(locale)
        RatingRing(
            details?.criticRating, stringResource(R.string.overview_critics),
            if (details?.criticRating == null) stringResource(R.string.overview_no_critics)
            else pluralStringResource(R.plurals.overview_reviews, details.criticRatingCount, count.format(details.criticRatingCount)),
            colors.accent, ratings, index = 0, reduced = reduced,
        )
        RatingRing(
            details?.rating, stringResource(R.string.overview_players),
            when {
                details?.rating == null -> stringResource(R.string.overview_not_rated_yet)
                details.ratingCount < OverviewModel.FEW_RATINGS -> pluralStringResource(R.plurals.overview_ratings_few, details.ratingCount, count.format(details.ratingCount))
                else -> pluralStringResource(R.plurals.overview_ratings, details.ratingCount, count.format(details.ratingCount))
            },
            colors.accent2, ratings, index = 1, reduced = reduced,
        )
        if (details != null) {
            val country = com.limelight.shell.platform.LocalConfiguration.current.locales[0].country
            AgeRatingView(
                OverviewModel.ageRatings(details.ageRatings, country).firstOrNull(),
                stringResource(R.string.overview_not_rated), stringResource(R.string.overview_no_age_rating), stringResource(R.string.overview_no_descriptors),
                // Its badge pops in after the two rings, on their clock
                badgeScale = { OverviewMotion.chip(ratings() - 2 * OverviewMotion.RING_STAGGER, reduced) },
            )
        }
    }
}

/** The streaming stats (as the home's info row) and HowLongToBeat. */
@Composable
private fun HeaderStats(playtime: Playtime, resumes: Int, hltbSeconds: Long?, modifier: Modifier) {
    val colors = LocalDelosColors.current
    val res = textResources()
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(36.px)) {
        val texts = rememberPlaytimeTexts(playtime, resumes)
        // As tall as the home's info row
        StatRow(texts, PlaytimeFit.FULL, HomeCompact.blockHeight.px)
        if (hltbSeconds != null && hltbSeconds > 0) {
            Box(Modifier.width(2.px).height(38.px).background(Color(133, 146, 168).copy(alpha = .4f)))
            Column(Modifier.height(HomeCompact.blockHeight.px), verticalArrangement = Arrangement.Center) {
                Eyebrow(stringResource(R.string.overview_hltb).uppercase(PlaytimeFormat.localeOf(res)), colors.text3)
                Box(Modifier.height(StatLines.value.px), contentAlignment = Alignment.CenterStart) {
                    BasicText(completionText(res, hltbSeconds), style = valueStyle(colors.text2, 24, FontWeight.SemiBold), maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

/**
 * The glance strip under a compact header (C, C2; audit P1 #9): the stat row, the ratings where the header has no room for them, the tags too on the shortest stages (C2).
 * Its first row is its focus stop, so the D-pad passes through it on the way from Play to About.
 */
@Composable
private fun GlanceSection(
    pc: Pc, app: App, details: GameDetails?, candidate: com.limelight.shell.data.MetadataCandidate?, hdr: NativeHdr?, hltbSeconds: Long?,
    playtime: Playtime, resumes: Int, ratings: () -> Float, reduced: Boolean,
    parts: HashMap<String, PartFocus>, onFocused: (String) -> Unit, onHover: () -> Unit,
) {
    val colors = LocalDelosColors.current
    val section = OverviewModel.Section.GLANCE
    Column(Modifier.padding(horizontal = side().px).overviewSection(section.name), verticalArrangement = Arrangement.spacedBy(24.px)) {
        if (LocalOverviewLayout.current.layout == OverviewHeaderLayout.C2) HeaderTags(pc, app, candidate, hdr, colors.accentHue, Modifier)
        val stop = Modifier.part("glance", section, parts, onFocused, onHover, onClick = {}, ring = RingStyle(14f, 18f), corner = 18f)
        val inHeader = LocalOverviewLayout.current.ratings
        if (!inHeader) HeaderRatings(details, ratings, reduced, stop)
        HeaderStats(playtime, resumes, hltbSeconds, if (inHeader) stop else Modifier)
    }
}

/**
 * The header's layout for this stage ([overviewHeaderFit]) from its rows as Compose measures their texts: the buttons (54 px padding, a
 * 32 px icon, 14, the label), the rings' and the age rating's texts, the title's longest word, the eyebrow, the title and the tags
 * (40 px chips: 16 px padding, a 22 px icon, 8, the label) wrapped at a column width.
 */
@Composable
private fun rememberOverviewHeaderFit(
    pc: Pc, app: App, details: GameDetails?, candidate: com.limelight.shell.data.MetadataCandidate?, hdr: NativeHdr?,
): OverviewHeaderFit {
    val stage = LocalStage.current
    val res = textResources()
    val k = stageUnit()
    val measurer = rememberTextMeasurer()
    val metadata = LocalGameMetadata.current.entry(pc, app).data
    val play = stringResource(R.string.overview_play)
    val settings = stringResource(R.string.home_menu_settings)
    val country = com.limelight.shell.platform.LocalConfiguration.current.locales[0].country
    val count = NumberFormat.getIntegerInstance(PlaytimeFormat.localeOf(res))
    val ringTexts = listOf(
        stringResource(R.string.overview_critics) to if (details?.criticRating == null) stringResource(R.string.overview_no_critics)
            else pluralStringResource(R.plurals.overview_reviews, details.criticRatingCount, count.format(details.criticRatingCount)),
        stringResource(R.string.overview_players) to if (details?.rating == null) stringResource(R.string.overview_not_rated_yet)
            else pluralStringResource(R.plurals.overview_ratings, details.ratingCount, count.format(details.ratingCount)),
    )
    val age = details?.let { OverviewModel.ageRatings(it.ageRatings, country).firstOrNull() }
    val ageTexts = if (details == null) null else age?.let { "${it.organization} ${it.rating}" to it.descriptors.joinToString(", ").ifEmpty { stringResource(R.string.overview_no_descriptors) } }
        ?: (stringResource(R.string.overview_not_rated) to stringResource(R.string.overview_no_age_rating))
    val tags = remember(metadata, candidate) {
        topGenres(candidate?.genres.orEmpty(), metadata?.steamTags.orEmpty()).map { genreName(res, it) } +
            topThemes(candidate?.themes.orEmpty(), metadata?.steamTags.orEmpty()).map { themeName(res, it) }
    }
    val year = details?.firstReleaseDate?.let(OverviewModel::year) ?: candidate?.year
    val area = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
    val buttonStyle = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 26.tpx)
    val titleStyle = TextStyle(fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = TITLE_SIZE.tpx, lineHeight = 1.06.em, letterSpacing = (-.01).em)
    val label = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 24.tpx)
    val sub = TextStyle(fontFamily = Figtree, fontSize = 20.tpx)
    val descriptors = TextStyle(fontFamily = Figtree, fontSize = 17.tpx)
    val tagStyle = TextStyle(fontFamily = Figtree, fontSize = 20.tpx)
    return remember(stage, k, play, settings, app.name, ringTexts, ageTexts, tags, hdr, year) {
        fun width(text: String, style: TextStyle) = measurer.measure(text, style, maxLines = 1).size.width / k
        fun height(text: String, style: TextStyle, w: Float) =
            measurer.measure(text, style, constraints = Constraints(maxWidth = (w * k).toInt().coerceAtLeast(1))).size.height / k
        fun button(label: String) = 2 * 54f + 32f + 14f + width(label, buttonStyle)
        val playWidth = button(play)
        val settingsWidth = button(settings)
        // Play and App settings breathe apart: at rest the focus air
        val gap = Breathing.rest(OverviewGaps.BUTTONS_GAP)
        val rings = ringTexts.sumOf { (l, d) -> (104f + 18f + maxOf(width(l, label), width(d, sub))).toDouble() }.toFloat()
        val ageWidth = ageTexts?.let { (l, d) -> 54f + 12f + maxOf(width(l, label), minOf(520f, width(d, descriptors))) }
        val ratings = rings + OverviewRatingsFit.GAP + (ageWidth?.let { it + OverviewRatingsFit.GAP } ?: 0f)
        val eyebrow = 15f * 1.2f
        val chips = tags.map { 2 * 16f + 23f + 8f + width(it, tagStyle) } + listOfNotNull(hdr?.let { 124f })
        fun tagsHeight(column: Float): Float {
            if (chips.isEmpty()) return 0f
            var rows = 1
            var x = 0f
            chips.forEach { w -> if (x > 0f && x + OverviewGaps.TAG_GAP + w > column) { rows++; x = w } else x += (if (x > 0f) OverviewGaps.TAG_GAP else 0f) + w }
            return rows * 40f + (rows - 1) * OverviewGaps.TAG_GAP + 24f
        }
        fun title(column: Float) = height(app.name, titleStyle, column)
        overviewHeaderFit(stage.stageWidth - stage.frame.left - stage.frame.right, area.height, OverviewHeaderNeed(
            buttons = playWidth + gap + settingsWidth,
            ratings = ratings,
            titleWord = app.name.split(' ').maxOf { width(it, titleStyle) },
            header = { 4f + eyebrow + 24f + title(it) + tagsHeight(it) + 24f + 104f + 24f + 86f + 24f + HomeCompact.blockHeight },
            columnC = { 4f + eyebrow + 24f + title(it) + tagsHeight(it) + 24f + 86f },
            columnC2 = { 4f + eyebrow + 24f + title(it) + 24f + 86f },
            buttonsRoundSettings = playWidth + gap + OverviewSize.ROUND_SETTINGS,
            cue = CUE_ROOM,
        ), compact = stage.compact)
    }
}

/**
 * The page's fade under the status bar and at the bottom: clear to the status bar's lowest visible pixel (zoomed, below a top cutout),
 * solid from the content area's top, so scrolled content never shows behind the bar at any interface size and the page at rest is whole;
 * at the bottom solid until the content area's bottom, clear at the hint glyphs' top, so nothing runs behind the hint labels on any layout
 * (L1; owner, 2026-12-18: the Steam Deck's hint bar stood over the streaming card's text).
 */
internal fun pageFade(stage: com.limelight.shell.ui.StageMetrics): FadeSpec.Fixed {
    val area = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
    val clear = com.limelight.shell.ui.ScreenInsets.headerContent(ScreenHeader.STATUS_BAR, stage.safe.top)
    val solid = area.top
    val bottom = area.bottom
    return FadeSpec.Fixed(clear, solid, bottom, com.limelight.shell.ui.ScreenInsets.footerContent(ScreenFooter.HINT_BAR, stage.safe.bottom))
}

/**
 * The title: the game's logo when it has one, exactly the dashboard's (the user's SteamGridDB choice, else the default logo, its
 * animation playing over it), else its name in 68 px Unbounded in the game's colors; while the logo lookup is pending, the logo's room.
 * The name flies from the dashboard's name ([OverviewController.title]); a logo crossfades with the dashboard's logo, each at its own
 * place ([OverviewMotion.logoArriving]); otherwise it rises like the header's parts.
 */
@Composable
private fun Title(controller: OverviewController, pc: Pc, app: App, hue: Float, pageMotion: () -> Pair<Float, Float>) {
    val colors = LocalDelosColors.current
    val k = stageUnit()
    val artwork = LocalArtwork.current
    val logo by rememberArtworkResult(artwork, pc, app, ArtKind.LOGO)
    val logoImage = logo.image
    val isLogo = logoImage != null
    var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val flight = Modifier
        .onGloballyPositioned { coordinates = it }
        .graphicsLayer {
            transformOrigin = TransformOrigin(0f, 0f)
            // The name's shadow reaches past its lines: an offscreen layer would cut it while it fades. An animated logo's two pictures lie
            // over each other and fade as one
            if (!isLogo) compositingStrategy = CompositingStrategy.ModulateAlpha
            val source = controller.title?.takeIf { (it.fontSize == null) == isLogo }
            val moving = controller.opening || controller.closing
            val c = coordinates
            val interrupted = controller.interruptedAt
            if (source != null && moving && !controller.reduced && source.fontSize == null) {
                // A logo does not move: it fades in here while the dashboard's fades out where it is, and the other way round
                alpha = if (controller.closing) {
                    OverviewMotion.logoLeaving(controller.clock.value, opening = false) * OverviewMotion.logoArriving(interrupted, opening = true)
                } else OverviewMotion.logoArriving(controller.clock.value, opening = true)
            } else if (source?.fontSize != null && moving && c != null && c.isAttached && !controller.reduced) {
                val to = c.rootRect()
                val p = if (controller.closing) OverviewMotion.title(controller.clock.value, opening = false, from = OverviewMotion.title(interrupted, opening = true))
                else OverviewMotion.title(controller.clock.value, opening = true)
                // The dashboard's name at its font size, centred on its box, grows into this one
                val scale = source.fontSize / TITLE_SIZE
                val dx = source.rect.left - to.left
                val dy = source.rect.top - to.top + (source.rect.height - to.height * scale) / 2f
                translationX = dx * (1f - p)
                translationY = dy * (1f - p)
                val s = Motion.lerp(scale, 1f, p)
                scaleX = s
                scaleY = s
            } else {
                // Nothing of its kind on the dashboard (or reduced motion): the title enters and leaves like the header's parts
                val (pageDy, pageAlpha) = pageMotion()
                val (dy, a) = when {
                    controller.closing -> OverviewMotion.leave(
                        controller.clock.value, controller.reduced,
                        from = if (source == null) OverviewMotion.rise(interrupted, OverviewMotion.HEADER_DELAY, 0, controller.reduced).second
                        else Motion.progress(interrupted, 0, Motion.FADE, Motion.Ease),
                    )
                    controller.opening && source == null -> OverviewMotion.rise(controller.clock.value, OverviewMotion.HEADER_DELAY, 0, controller.reduced)
                    controller.opening -> 0f to Motion.progress(controller.clock.value, 0, Motion.FADE, Motion.Ease)
                    else -> 0f to 1f
                }
                translationY = (dy + pageDy) * k
                alpha = a * pageAlpha
            }
        }
    if (logoImage != null) Box(flight) {
        Image(
            logoImage, contentDescription = app.name, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
            modifier = Modifier.height(LOGO_H.px).widthIn(max = LOGO_W.px),
        )
        val animatedArt = LocalDashboardArt.current
        val animation by rememberAnimatedArtwork(artwork, pc, app, ArtKind.LOGO)
        if (animatedArt != null && animation != null) {
            AnimatedArtLayer(
                animation, animatedArt.motionOn, animatedArt.ticker, (LOGO_W * k).roundToInt(), (LOGO_H * k).roundToInt(),
                Modifier.matchParentSize(), fit = true, alignX = 0f, stamp = artwork.version.intValue,
            )
        }
    } else if (logo.resolved) BasicText(
        app.name,
        modifier = flight.widthIn(max = 1150.px),
        style = TextStyle(
            brush = Brush.verticalGradient(.3f to colors.text, 1f to hsl(hue, 70f, 68f)),
            fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = TITLE_SIZE.tpx, lineHeight = 1.06.em, letterSpacing = (-.01).em,
            lineBreak = LineBreak.Heading,
            shadow = if (colors.dark) com.limelight.shell.ui.textShadow(.4f, 6f, 28f, k) else null,
        ),
    ) else Spacer(Modifier.height(LOGO_H.px))
}

/** Bobs its content by a few pixels (2.2 s, `@keyframes bob`), down or up; still with reduced motion. */
@Composable
internal fun Bob(down: Boolean, active: Boolean, content: @Composable () -> Unit) {
    val reduced = !com.limelight.shell.ui.LocalAmbientMotion.current
    val k = stageUnit()
    val phase = remember { Animatable(0f) }
    LaunchedEffect(reduced, active) {
        phase.snapTo(0f)
        if (reduced || !active) return@LaunchedEffect
        inEffectFrames { while (true) {
            phase.snapTo(0f)
            phase.animateTo(1f, tween(2200, easing = LinearEasing))
        } }
    }
    Box(Modifier.graphicsLayer {
        val t = phase.value
        // CSS `ease` keyframes 0 → 50 % → 100 %: there and back, eased each way
        val half = if (t < .5f) Motion.Ease.transform(t / .5f) else 1f - Motion.Ease.transform((t - .5f) / .5f)
        translationY = (if (down) 5f else -6f) * half * k
    }) { content() }
}

/** A header button (`.btn`): 86 px pill with 54 px at its sides, Play in the accent. */
@Composable
internal fun OverviewButton(
    id: String, icon: String, label: String, primary: Boolean, requester: FocusRequester, onClick: () -> Unit,
    register: (String) -> Unit, onFocused: (String) -> Unit, onHover: () -> Unit, effectActive: Boolean = false, effectRunning: Boolean = true,
    round: Boolean = false,
) {
    val colors = LocalDelosColors.current
    LaunchedEffect(id) { register(id) }
    var focused by remember { mutableStateOf(false) }
    val pulse = rememberPressPulse()
    val scale = animateFocusScale(focused, pulse.pressed, OverviewGaps.BUTTONS.scale)
    val reduced = com.limelight.shell.ui.LocalReducedMotion.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val window = LocalWindowInfo.current
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ -> foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val effectShown = primary && focused && effectActive
    Box(
        Modifier
            // Its own growth and the shared ring are drawn below, not by focusEffects: the breathing row takes its look from here
            .breathingItem(OverviewGaps.BUTTONS)
            .hoverFocus(requester, onHover)
            .focusEffects(
                // The growth and the shared ring are drawn below, for every input (a finger's first tap only focuses: focus first)
                onClick = onClick, corner = 999f, focusScale = 1f, press = false, pressPulse = pulse,
                ring = null, glow = null, focusRequester = requester,
                onFocusChange = { focused = it; if (it) onFocused(id) }, onTouchTap = { it },
            )
            // One focus/press transform for the body, the effect and the measured ring bounds
            .pressInput(pulse)
            .graphicsLayer {
                val s = scale.value * PointerLook.scale(0f, pulse.amount)
                scaleX = s
                scaleY = s
            }
            // The shared ring's 4 px band sits 3..7 px outside the pill, inside Play's sweep, with the capsule's own radius
            .overviewTarget(id, requester, HEAD, group = "buttons", locked = true, ring = RingStyle.BUTTON,
                visualMotion = { scale.value + pulse.amount }),
    ) {
        if (primary) PlayEffect(effectShown, effectShown && effectRunning && foreground && window.isWindowFocused, reduced)
        // [round]: the icon alone in an 86 px circle, its label read out (C2 where Play and App settings do not fit side by side)
        Row(
            Modifier
                .height(OverviewGaps.BUTTON_H.px)
                .then(if (round) Modifier.width(OverviewSize.ROUND_SETTINGS.px).semantics { contentDescription = label } else Modifier)
                .then(if (primary) Modifier else Modifier.glassHalo(CircleShape))
                .clip(CircleShape)
                .then(if (primary) Modifier.background(colors.fill) else Modifier.glass(GlassRole.CONTROL, colors.surface, CircleShape))
                .then(if (primary) Modifier else Modifier.border(1.px, colors.line, CircleShape))
                .then(if (round) Modifier else Modifier.padding(horizontal = 54.px)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px, Alignment.CenterHorizontally),
        ) {
            val ink = if (primary) colors.onFill else colors.text
            Symbol(icon, 32.tpx, ink, filled = focused)
            if (!round) BasicText(label, maxLines = 1, style = TextStyle(color = ink, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 26.tpx))
        }
    }
}

/**
 * Play's signature "living gold sweep" (build/play-effect-proto/b.html): a static gold halo under the pill
 * (`box-shadow: 0 0 26px 3px #f6b73c44, 0 0 56px 4px #f6b73c1c` at -12 px) and, outside the shared focus ring, a 4 px band
 * at -11..-7 px whose conic highlight turns once every [PLAY_SWEEP_MS]. Only the band's own layer redraws per frame
 * (a cached shader whose matrix turns); the pill, its text and the ring never rotate. Reduced motion keeps only the halo.
 * [corner]: around a card with these corners (stage px) instead of a capsule; there reduced motion keeps only the ring.
 */
@Composable
internal fun BoxScope.PlayEffect(shown: Boolean, running: Boolean, reduced: Boolean, corner: Float? = null) {
    val k = stageUnit()
    val accent = LocalDelosColors.current.accent
    val fade by animateFloatAsState(if (shown) 1f else 0f, if (reduced) snap() else tween(280, easing = Motion.Ease), label = "playFx")
    if (fade <= 0f && !shown) return
    val phase = remember { Animatable(0f) }
    // The sweep runs on a TV too (owner, 2026-11-30): it covers only the Play pill, a small area, and moves [PLAY_SWEEP_TV_STEP_MS] apart
    // instead of in every frame of its display (docs/gui/PERFORMANCE.md)
    val tv = com.limelight.shell.ui.TvLook.on
    val looping = com.limelight.shell.ui.LocalAmbientMotion.current || (tv && !reduced)
    LaunchedEffect(running, looping) {
        if (!running || !looping) return@LaunchedEffect
        if (tv) {
            val start = com.limelight.shell.platform.SystemClock.uptimeMillis() - (phase.value * PLAY_SWEEP_MS).toLong()
            while (true) {
                phase.snapTo((com.limelight.shell.platform.SystemClock.uptimeMillis() - start) % PLAY_SWEEP_MS / PLAY_SWEEP_MS.toFloat())
                delay(PLAY_SWEEP_TV_STEP_MS)
            }
        }
        inEffectFrames { while (true) {
            phase.animateTo(1f, tween(PLAY_SWEEP_MS, easing = LinearEasing))
            phase.snapTo(0f)
        } }
    }
    // The halo: recorded once, faded by its layer's alpha. The alpha modulates the paint (ModulateAlpha): an offscreen layer would be cut
    // to the pill's rectangle, and the halo, which reaches out beyond it, showed square corners until it had faded in
    Box(Modifier.matchParentSize().graphicsLayer { alpha = fade; compositingStrategy = CompositingStrategy.ModulateAlpha }.drawWithCache {
        class Halo(val spread: Float, val blur: Float, val color: Color) { val shape = BlurredRoundRect() }
        fun halo(spread: Float, blur: Float, alpha: Float) = Halo(spread, blur, accent.copy(alpha = alpha))
        val layers = listOf(halo((12f + 3f) * k, 13f * k, .27f), halo((12f + 4f) * k, 28f * k, .11f))
        onDrawBehind {
            // A TV draws no blurred halo (docs/gui/PERFORMANCE.md)
            if (com.limelight.shell.ui.TvLook.on || reduced && corner != null) return@onDrawBehind
            for (layer in layers) {
                val spread = layer.spread
                val r = (corner?.times(k) ?: (size.height / 2f)) + spread
                layer.shape.draw(this, -spread, -spread, size.width + spread, size.height + spread, r, layer.color, layer.blur)
            }
        }
    })
    if (reduced) return
    Box(Modifier.matchParentSize().graphicsLayer { alpha = fade; compositingStrategy = CompositingStrategy.ModulateAlpha }.drawWithCache {
        val band = 4f * k
        val inset = 9f * k // the band's centre line, between -11 and -7
        val cx = size.width / 2f
        val cy = size.height / 2f
        // conic-gradient(transparent 0–120°, accent/.27 190°, pale gold 235°, accent/.67 257°, transparent 290°)
        val sweep = PlaySweep(
            cx, cy,
            intArrayOf(0, 0, accent.copy(alpha = .27f).toArgb(), androidx.compose.ui.graphics.lerp(accent, Color.White, .65f).toArgb(),
                accent.copy(alpha = .67f).toArgb(), 0, 0),
            floatArrayOf(0f, 120f / 360f, 190f / 360f, 235f / 360f, 257f / 360f, 290f / 360f, 1f),
            band,
        )
        val r = (corner?.times(k) ?: (size.height / 2f)) + inset
        onDrawBehind {
            // CSS conic 0° is up, Android's sweep starts at 3 o'clock
            sweep.draw(this, phase.value * 360f - 90f, -inset, -inset, size.width + inset, size.height + inset, r)
        }
    })
}

private const val PLAY_SWEEP_MS = 5800

/** The sweep's steps on a TV, ms: 30 a second (about 3 stage px of the band each), whatever its display runs at. */
private const val PLAY_SWEEP_TV_STEP_MS = 33L

/**
 * A focusable part of a section: registers, scales on focus and reports it. The part draws its own focus lift and squeeze (like
 * [OverviewButton]) so the shared ring observes that clock: without it the ring is only redrawn while something else moves (a
 * carousel's anchor scroll), and a part the pointer focuses in place keeps a ring of a half-grown frame.
 */
@Composable
internal fun Modifier.part(
    id: String, section: OverviewModel.Section, parts: HashMap<String, PartFocus>, onFocused: (String) -> Unit, onHover: () -> Unit,
    onClick: () -> Unit, ring: RingStyle, corner: Float, focusScale: Float = 1f, group: String? = null, locked: Boolean = false,
    track: RowAnchor? = null, index: Int = 0, onFocusChange: (Boolean) -> Unit = {},
): Modifier {
    val requester = remember(id) { FocusRequester() }
    LaunchedEffect(id, track, index) { parts[id] = PartFocus(section.name, track, index) }
    var look by remember { mutableStateOf(false) }
    val pulse = rememberPressPulse()
    val scale = animateFocusScale(look, pulse.pressed, focusScale)
    return this
        .hoverFocus(requester, onHover)
        .focusEffects(
            onClick = onClick, corner = corner, focusScale = 1f, press = false, pressPulse = pulse, ring = null, glow = null,
            focusRequester = requester, onFocusChange = { onFocusChange(it); if (it) onFocused(id) }, onLookChange = { look = it },
            onTouchTap = { it },
        )
        .pressInput(pulse)
        .graphicsLayer {
            val s = scale.value * PointerLook.scale(0f, pulse.amount)
            scaleX = s
            scaleY = s
        }
        .overviewTarget(id, requester, section.name, group, locked, ring, visualMotion = { scale.value + pulse.amount })
}

/** About: the summary, the storyline expanding in place, the facts card. */
@Composable
private fun AboutSection(
    details: GameDetails, storyOpen: Boolean, onStory: (Boolean) -> Unit,
    parts: HashMap<String, PartFocus>, onFocused: (String) -> Unit, onHover: () -> Unit,
    /** In a tablet's band beside the launch trailer ([OverviewBand.about] wide): no sides of its own, the facts under the summary. */
    inBand: Boolean = false,
    /** In a tablet's band: its heading is the first-use hint's alternate anchor, lifted while the cue is below the screen. */
    headingLift: Boolean = false,
) {
    val colors = LocalDelosColors.current
    val res = textResources()
    val reduced = com.limelight.shell.ui.LocalReducedMotion.current
    val section = OverviewModel.Section.ABOUT
    val scope = rememberCoroutineScope()
    val k = stageUnit()
    Column(Modifier.padding(horizontal = (if (inBand) 0f else side()).px).overviewSection(section.name)) {
        SectionHeading(Symbols.OVERVIEW_ABOUT, stringResource(R.string.overview_section_about),
            modifier = if (headingLift) Modifier.hintLift(com.limelight.shell.ui.HintKind.GAME_INFO, alternate = true) else Modifier)
        // On a compact layout the facts card goes under the summary where the summary would be narrower than 640 beside it
        val stage = LocalStage.current
        val stacked = inBand || LocalOverviewLayout.current.compact && overviewAboutStacked(stage.stageWidth - 2 * side())
        AboutRow(stacked) {
            Column {
              // The summary and the opened storyline are one text: the focus ring takes both in (owner, 2026-12-14: it framed the
              // summary alone)
              Column(if (details.summary != null)
                  Modifier.part("summary", section, parts, onFocused, onHover, onClick = {}, ring = RingStyle(14f, 18f), corner = 18f) else Modifier) {
                details.summary?.let { summary ->
                    BasicText(
                        summary,
                        style = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = 28.tpx, lineHeight = 1.5.em),
                    )
                }
                details.storyline?.let { story ->
                    // While the storyline opens or closes, the edge that cuts it (its bottom: the text continues below) fades out
                    // over up to STORY_FADE instead of a hard cut; the mask needs an offscreen copy only while it is cut
                    val storyFull = remember { IntArray(1) }
                    val storyHeight = remember { IntArray(1) }
                    var storyCut by remember { mutableStateOf(false) }
                    Column(
                        Modifier
                            .onSizeChanged {
                                storyHeight[0] = it.height
                                storyCut = it.height > 0 && storyFull[0] - it.height > 1
                            }
                            .graphicsLayer { compositingStrategy = if (storyCut) CompositingStrategy.Offscreen else CompositingStrategy.Auto }
                            // A box inside the page: its edge dissolves (EdgeDissolve)
                            .edgeFade(LocalStage.current, vertical = true, FadeSpec.Live(0f, STORY_FADE, { 0f }) { full ->
                                val hidden = (storyFull[0] - storyHeight[0]).toFloat()
                                if (storyCut && hidden > 1f) min(hidden, full) else 0f
                            }),
                    ) {
                        // The text fades in as it opens (owner, 2026-12-14: the cut edge's fade alone ended in a jump to full opacity)
                        AnimatedVisibility(
                            storyOpen,
                            enter = if (reduced) fadeIn(tween(Motion.FADE))
                            else expandVertically(tween(600, easing = EaseOut), expandFrom = Alignment.Top) + fadeIn(tween(600, easing = EaseOut)),
                            exit = if (reduced) fadeOut(tween(Motion.FADE))
                            else shrinkVertically(tween(600, easing = EaseOut), shrinkTowards = Alignment.Top) + fadeOut(tween(420, easing = EaseOut)),
                        ) {
                            BasicText(
                                story, Modifier.onSizeChanged { storyFull[0] = it.height }.padding(top = 22.px),
                                style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 27.tpx, lineHeight = 1.5.em),
                            )
                        }
                    }
                }
              }
                details.storyline?.let {
                    val turn by animateFloatAsState(if (storyOpen) 180f else 0f, tween(500, easing = com.limelight.shell.ui.EaseSpring), label = "storyCaret")
                    var focused by remember { mutableStateOf(false) }
                    Row(
                        Modifier
                            .padding(top = OverviewGaps.ABOUT.gap.px)
                            .part("story", section, parts, onFocused, onHover, onClick = {
                                onStory(!storyOpen)
                                // The page settles on the button again once the text has opened or closed
                                scope.launch { delay(620); if (focused) onFocused("story") }
                            }, ring = RingStyle(), corner = 999f, focusScale = 1.06f, onFocusChange = { focused = it })
                            .height(52.px).glassHalo(CircleShape).clip(CircleShape).glass(GlassRole.CONTROL, Color.White.copy(alpha = .06f), CircleShape).border(1.px, colors.line, CircleShape)
                            .padding(horizontal = 22.px),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.px),
                    ) {
                        Box(Modifier.graphicsLayer { rotationZ = turn }) { Symbol(Symbols.EXPAND_MORE, 23.tpx, colors.text, filled = focused) }
                        BasicText(
                            stringResource(if (storyOpen) R.string.overview_show_less else R.string.overview_read_story),
                            style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 21.tpx),
                        )
                    }
                }
            }
            if (remember(details) { OverviewModel.facts(details).isNotEmpty() }) {
                FactsCard(details, Modifier.part("facts", section, parts, onFocused, onHover, onClick = {}, ring = RingStyle(8f, 34f), corner = 34f))
            }
        }
    }
}

/** The facts card's measures (stage px, prototype `build/facts-proto` variant B `.fb`). */
internal object FactTile {
    const val CARD_PAD = 24f
    const val GAP = 14f
    const val PAD_V = 18f
    const val PAD_H = 20f
    const val RADIUS = 22f
    const val DISC = 48f
    const val ICON = 24f
    const val ICON_GAP = 16f
    const val LABEL = 14
    const val VALUE = 21
    const val VALUE_TOP = 5f

    /** Figtree's line, per pixel of its size, with its rounding to whole pixels. */
    const val LINE = 1.25f
}

/**
 * About's facts card (developer, publisher, released, ported, engine, series) in the overview's glass; nothing where the game has none.
 * Two columns of quiet tiles (white 4 %, hairline 6 %), each with its icon in a 48 px second-accent disc and the label over the value;
 * the tiles of a row share its height, an odd last tile takes the whole row, and values wrap instead of being cut. Where the card's
 * height is limited (Home's right column) the rows that do not fit whole are left out ([WholeRows]).
 */
@Composable
internal fun FactsCard(details: GameDetails, modifier: Modifier) {
    val res = textResources()
    val facts = remember(details) { OverviewModel.facts(details) }
    if (facts.isEmpty()) return
    val locale = PlaytimeFormat.localeOf(res)
    WholeRows(modifier.overviewGlass(LocalBackdropHaze.current, 34f).padding(FactTile.CARD_PAD.px), FactTile.GAP) {
        facts.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(FactTile.GAP.px)) {
                pair.forEach { row ->
                    val value = row.date?.let { seconds ->
                        DateFormat.getDateInstance(DateFormat.LONG, locale).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(seconds * 1000))
                    } ?: row.value
                    val text = if (row.selfPublished) res.getString(R.string.home_meta_join, value, res.getString(R.string.overview_self_published)) else value
                    FactTileView(row.fact, text, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

/** Rows under each other, [gap] (stage px) apart, down to the last one that fits the given height whole. */
@Composable
internal fun WholeRows(modifier: Modifier, gap: Float, content: @Composable () -> Unit) {
    val space = with(androidx.compose.ui.platform.LocalDensity.current) { gap.px.roundToPx() }
    androidx.compose.ui.layout.Layout(content, modifier) { rows, constraints ->
        val loose = constraints.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity)
        val placed = ArrayList<androidx.compose.ui.layout.Placeable>(rows.size)
        var height = 0
        for (row in rows) {
            val measured = row.measure(loose)
            val next = height + (if (placed.isEmpty()) 0 else space) + measured.height
            if (next > constraints.maxHeight) break
            height = next
            placed += measured
        }
        layout(constraints.maxWidth, height) {
            var y = 0
            for (row in placed) {
                row.place(0, y)
                y += row.height + space
            }
        }
    }
}

@Composable
private fun FactTileView(fact: OverviewModel.Fact, value: String, modifier: Modifier) {
    val (icon, label) = when (fact) {
        OverviewModel.Fact.DEVELOPER -> Symbols.FACT_DEVELOPER to R.string.overview_fact_developer
        OverviewModel.Fact.PUBLISHER -> Symbols.FACT_PUBLISHER to R.string.overview_fact_publisher
        OverviewModel.Fact.RELEASED -> Symbols.FACT_RELEASED to R.string.overview_fact_released
        OverviewModel.Fact.PORTED -> Symbols.FACT_PORTED to R.string.overview_fact_ported
        OverviewModel.Fact.ENGINE -> Symbols.FACT_ENGINE to R.string.overview_fact_engine
        OverviewModel.Fact.SERIES -> Symbols.FACT_SERIES to R.string.overview_fact_series
    }
    FactTileView(icon, stringResource(label), value, modifier)
}

@Composable
internal fun FactTileView(icon: String, label: String, value: String, modifier: Modifier) {
    val colors = LocalDelosColors.current
    val shape = RoundedCornerShape(FactTile.RADIUS.px)
    Row(
        modifier.clip(shape).background(Color.White.copy(alpha = .04f)).border(1.px, Color.White.copy(alpha = .06f), shape)
            .padding(horizontal = FactTile.PAD_H.px, vertical = FactTile.PAD_V.px),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FactTile.ICON_GAP.px),
    ) {
        Box(Modifier.size(FactTile.DISC.px).clip(CircleShape).background(colors.accent2.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
            Symbol(icon, FactTile.ICON.tpx, colors.accent2Text.copy(alpha = .85f))
        }
        Column(Modifier.weight(1f)) {
            OverviewEyebrow(label, colors.text3, size = FactTile.LABEL, wrap = true)
            BasicText(
                value, Modifier.padding(top = FactTile.VALUE_TOP.px),
                style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = FactTile.VALUE.tpx, lineHeight = 1.25.em),
            )
        }
    }
}

/** Screenshots and videos: the carousel, full width, its pictures moving a little against it. */
@Composable
internal fun MediaSection(
    media: List<OverviewModel.Media>, track: RowAnchor, parts: HashMap<String, PartFocus>,
    onFocused: (String) -> Unit, onHover: () -> Unit, onOpen: (Int, Rect?) -> Unit,
) {
    val colors = LocalDelosColors.current
    val section = OverviewModel.Section.MEDIA
    val k = stageUnit()
    // The pictures scale with the stage on a compact layout (L7); the gaps keep their size
    val mediaW = OverviewGaps.MEDIA_W * pictureScale()
    val mediaH = OverviewGaps.MEDIA_H * pictureScale()
    Column(Modifier.overviewSection(section.name)) {
        Box(Modifier.padding(horizontal = side().px)) { SectionHeading(Symbols.OVERVIEW_MEDIA, stringResource(R.string.overview_section_media), media.size) }
        LazyRow(
            state = track.state,
            // Room above and below inside the edge fade's layer for the focus growth and ring
            modifier = Modifier.fillMaxWidth().padding(top = 24.px, bottom = 30.px).overdraw(0.dp, TRACK_ROOM.px).anchorRowFade(LocalStage.current, track.state)
                .smoothWheelScrolling(track.state, vertical = false),
            contentPadding = PaddingValues(start = side().px, end = side().px, top = TRACK_ROOM.px, bottom = TRACK_ROOM.px),
            horizontalArrangement = Arrangement.spacedBy(OverviewGaps.MEDIA.gap.px),
        ) {
            itemsIndexed(media, key = { _, item -> item.kind.name + item.id }) { index, item ->
                val tileHaze = remember { HazeState() }
                Box(
                    Modifier
                        .part(
                            "shot$index", section, parts, onFocused, onHover,
                            onClick = { onOpen(index, null) },
                            ring = RingStyle(OverviewGaps.MEDIA_PAD, 28f - OverviewGaps.MEDIA_PAD), corner = 22f, focusScale = OverviewGaps.MEDIA_SCALE,
                            group = "track", locked = true, track = track, index = index,
                        )
                        .size(mediaW.px, mediaH.px)
                        .clip(RoundedCornerShape(22.px))
                        .background(colors.surface2),
                ) {
                    MediaPicture(item, index, mediaW, mediaH, OverviewGaps.MEDIA_OVERSCAN, tileHaze, Modifier.graphicsLayer {
                        // Parallax: the picture lags behind the carousel by 10 % of its distance from the middle, at most its rim
                        val info = track.state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                        val width = track.state.layoutInfo.viewportSize.width
                        if (info != null && width > 0) {
                            val c = info.offset + info.size / 2f - width / 2f
                            val rim = size.width * (1f - 1f / OverviewGaps.MEDIA_OVERSCAN) / 2f
                            translationX = (-c * .10f).coerceIn(-rim, rim)
                        }
                    })
                }
            }
        }
    }
}

/**
 * A media tile's picture ([index] of the media, [width] × [height] stage px): the screenshot, or a Steam trailer's own still (a frame a
 * sixth of the way in; while it is being made a spinner and no picture, and only a still that cannot be made falls back to the shared
 * poster) with its play badge and its name. [overscan]: the picture is enlarged evenly by it for a parallax (the picture's [modifier]
 * moves it), so nothing is cut from it but a thin rim. Inside a clipped box of the tile's size.
 */
@Composable
private fun BoxScope.MediaPicture(
    item: OverviewModel.Media, index: Int, width: Float, height: Float, overscan: Float, tileHaze: HazeState, modifier: Modifier = Modifier,
) {
    val k = stageUnit()
    val pixels = (width * OverviewGaps.MEDIA_SCALE * k * overscan).toInt()
    val poster by rememberIgdbImage(item.thumb, pixels)
    val still by com.limelight.shell.data.rememberTrailerStill(item.id, item.stream.takeIf { item.kind == OverviewModel.MediaKind.VIDEO }, pixels)
    (if (still.loading) null else still.picture ?: poster)?.let { bitmap ->
        Image(
            bitmap, null, contentScale = ContentScale.Crop,
            modifier = Modifier
                .requiredSize((width * overscan).px, (height * overscan).px)
                .then(if (com.limelight.shell.ui.rememberTv()) Modifier else Modifier.hazeSource(tileHaze))
                .then(modifier),
        )
    }
    Box(Modifier.fillMaxSize().border(1.px, Color.White.copy(alpha = .1f), RoundedCornerShape(22.px)))
    if (item.kind == OverviewModel.MediaKind.VIDEO) {
        Box(Modifier.align(Alignment.Center)) {
            if (still.loading) com.limelight.shell.ui.Spinner(48f)
            else TrailerPlayBadge(tileHaze, LocalOverviewFocus.current?.focused == "shot$index")
        }
        com.limelight.shell.ui.MarqueeContent(
            key = item.name, bounce = true, active = LocalOverviewFocus.current?.focused == "shot$index",
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 16.px, end = 16.px, bottom = 14.px),
        ) {
            BasicText(item.name ?: stringResource(R.string.overview_video), maxLines = 1, softWrap = false,
                style = TextStyle(color = Color.White, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 19.tpx, shadow = com.limelight.shell.ui.textShadow(.7f, 2f, 10f, k)))
        }
    }
}

/** The focus id of a tablet's launch trailer tile in the band ([BandTrailer]). */
private const val BAND_TRAILER = "bandTrailer"

/**
 * A tablet's launch trailer beside About ([OverviewBand], [OverviewModel.launchTrailer]; owner 2026-12-19): one 16:9 tile, no pictures
 * under it, focusable as the carousel's tiles are and opening the viewer, which pages through every picture and video. It belongs to
 * the band (About's part): the Screenshots and videos section on the page keeps every item, this one too.
 */
@Composable
private fun BandTrailer(
    media: List<OverviewModel.Media>, index: Int, band: OverviewBand, parts: HashMap<String, PartFocus>,
    onFocused: (String) -> Unit, onHover: () -> Unit, onOpen: (Int, Rect?) -> Unit,
) {
    val colors = LocalDelosColors.current
    val tileHaze = remember { HazeState() }
    Box(Modifier.width(band.trailer.px), contentAlignment = Alignment.TopEnd) {
        Box(
            Modifier
                .part(
                    BAND_TRAILER, OverviewModel.Section.ABOUT, parts, onFocused, onHover, onClick = { onOpen(index, null) },
                    ring = RingStyle(OverviewGaps.MEDIA_PAD, 28f - OverviewGaps.MEDIA_PAD), corner = 22f, focusScale = OverviewGaps.MEDIA_SCALE,
                )
                .size(band.still.px, band.stillHeight.px)
                .clip(RoundedCornerShape(22.px))
                .background(colors.surface2),
        ) { MediaPicture(media[index], index, band.still, band.stillHeight, 1f, tileHaze) }
    }
}

/** Details: genres, themes, modes, perspective, platforms, age ratings, multiplayer, languages and keywords in a glass card. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailsSection(
    details: GameDetails, candidate: com.limelight.shell.data.MetadataCandidate?,
    parts: HashMap<String, PartFocus>, onFocused: (String) -> Unit, onHover: () -> Unit,
) {
    val colors = LocalDelosColors.current
    val res = textResources()
    val section = OverviewModel.Section.DETAILS
    val hue = colors.accentHue
    val items = buildList<Pair<Int, @Composable () -> Unit>> {
        val genres = candidate?.genres.orEmpty()
        if (genres.isNotEmpty()) add(R.string.overview_detail_genres to { genres.forEach { OverviewTag(genreIcon(it.id), genreName(res, it), TagLook.GENRE, hue) } })
        else if (details.genres.isNotEmpty()) add(R.string.overview_detail_genres to { details.genres.forEach { OverviewTag(null, it, TagLook.GENRE, hue) } })
        val themes = candidate?.themes.orEmpty()
        if (themes.isNotEmpty()) add(R.string.overview_detail_themes to { themes.forEach { OverviewTag(themeIcon(it.id), themeName(res, it)) } })
        else if (details.themes.isNotEmpty()) add(R.string.overview_detail_themes to { details.themes.forEach { OverviewTag(null, it) } })
        if (details.modes.isNotEmpty()) add(R.string.overview_detail_modes to {
            details.modes.forEach { OverviewTag(if (it.startsWith("Single", ignoreCase = true)) Symbols.MODE_SINGLE else Symbols.MODE_MULTI, it) } // l10n-ignore
        })
        if (details.perspectives.isNotEmpty()) add(R.string.overview_detail_perspective to { details.perspectives.forEach { OverviewTag(Symbols.PERSPECTIVE, it) } })
        if (details.platforms.isNotEmpty()) add(R.string.overview_detail_platforms to {
            details.platforms.forEach { platform ->
                val name = platform.abbreviation ?: platform.name
                val icon = when {
                    name.equals("PC", true) || platform.name.contains("Windows") || name.equals("Linux", true) -> Symbols.DESKTOP_WINDOWS // l10n-ignore
                    name.equals("Mac", true) || platform.name.contains("Mac") -> Symbols.PLATFORM_MAC // l10n-ignore
                    else -> Symbols.PLATFORM_CONSOLE
                }
                OverviewTag(icon, name)
            }
        })
        val country = com.limelight.shell.platform.LocalConfiguration.current.locales[0].country
        add(R.string.overview_detail_age to {
            val ratings = OverviewModel.ageRatings(details.ageRatings, country)
            if (ratings.isEmpty()) AgeRatingView(null, stringResource(R.string.overview_not_rated), stringResource(R.string.overview_no_age_rating), stringResource(R.string.overview_no_descriptors))
            ratings.forEach { AgeRatingView(it, "", "", stringResource(R.string.overview_no_descriptors)) }
        })
        OverviewModel.coop(details.multiplayer)?.let { coop ->
            // One tag per fact, so a long list wraps instead of being cut
            val facts = listOfNotNull(
                coop.onlineCoopMax.takeIf { it > 0 }?.let { res.getString(R.string.overview_online_coop, it) },
                coop.onlineMax.takeIf { it > 0 }?.let { res.getString(R.string.overview_online_max, it) },
                coop.offlineCoopMax.takeIf { it > 0 }?.let { res.getString(R.string.overview_couch_coop, it) },
                res.getString(R.string.overview_lan_coop).takeIf { coop.lanCoop },
                res.getString(R.string.overview_split_screen).takeIf { coop.splitscreen },
            )
            add(R.string.overview_detail_multiplayer to { facts.forEach { OverviewTag(Symbols.GROUP, it) } })
        }
        if (details.languages.isNotEmpty()) add(R.string.overview_detail_languages to {
            OverviewTag(Symbols.LANGUAGE, res.getQuantityString(R.plurals.overview_languages, details.languages.size, details.languages.size))
        })
        if (details.keywords.isNotEmpty()) add(R.string.overview_detail_keywords to { details.keywords.take(OverviewModel.KEYWORDS).forEach { OverviewTag(null, it) } })
    }
    Column(Modifier.padding(horizontal = side().px).overviewSection(section.name)) {
        SectionHeading(Symbols.OVERVIEW_DETAILS, stringResource(R.string.overview_section_details))
        Column(
            Modifier
                .fillMaxWidth()
                .part("details", section, parts, onFocused, onHover, onClick = {}, ring = RingStyle(8f, 34f), corner = 34f)
                .overviewGlass(LocalBackdropHaze.current, 34f)
                .padding(horizontal = 40.px, vertical = 36.px),
            verticalArrangement = Arrangement.spacedBy(30.px),
        ) {
            // Two columns while each keeps 380 inside the card (a compact layout), else one
            val stage = LocalStage.current
            val columns = if (LocalOverviewLayout.current.compact) overviewDetailsColumns(stage.stageWidth - 2 * side()) else 2
            items.chunked(columns).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(OverviewSize.DETAILS_GAP.px)) {
                    pair.forEach { (label, content) ->
                        Column(Modifier.weight(1f)) {
                            OverviewEyebrow(stringResource(label), colors.text3, Modifier.padding(bottom = 12.px))
                            val gap = if (label == R.string.overview_detail_age) OverviewGaps.BADGE_GAP else OverviewGaps.TAG_GAP
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(gap.px), verticalArrangement = Arrangement.spacedBy(gap.px)) { content() }
                        }
                    }
                    if (pair.size < columns) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** Your streaming: the time counting up, last streamed, HowLongToBeat with the share streamed. */
@Composable
private fun StreamingSection(
    app: App, pc: Pc, playtime: Playtime, resumes: Int, hltbSeconds: Long?, progress: () -> Float,
    parts: HashMap<String, PartFocus>, onFocused: (String) -> Unit, onHover: () -> Unit,
) {
    val colors = LocalDelosColors.current
    val res = textResources()
    val k = stageUnit()
    val section = OverviewModel.Section.STREAMING
    val texts = rememberPlaytimeTexts(playtime, resumes)
    val bigStyle = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = 54.tpx)
    val noteStyle = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 21.tpx)
    Column(Modifier.padding(horizontal = side().px).overviewSection(section.name)) {
        SectionHeading(Symbols.OVERVIEW_STREAMING, stringResource(R.string.overview_section_streaming))
        // On a compact layout the three parts stack where one would be narrower than 420
        val stage = LocalStage.current
        val stacked = LocalOverviewLayout.current.compact && overviewStreamingStacked(stage.stageWidth - 2 * side())
        StreamingParts(
            stacked,
            Modifier
                .fillMaxWidth()
                .part("streaming", section, parts, onFocused, onHover, onClick = {}, ring = RingStyle(8f, 34f), corner = 34f)
                .overviewGlass(LocalBackdropHaze.current, 34f)
                .padding(horizontal = 40.px, vertical = 36.px),
        ) {
            Column {
                OverviewEyebrow(texts.eyebrowTime, colors.accentText)
                Row(verticalAlignment = Alignment.Bottom) {
                    val amount = PlaytimeFormat.amount(playtime.totalMillis)
                    val value = if (amount.unit == PlaytimeFormat.Amount.Unit.HOURS) amount.tenths / 10.0 else amount.tenths.toDouble()
                    CountText(texts.full.number, value, bigStyle, progress, Modifier.alignByBaseline())
                    BasicText(
                        texts.full.unit, Modifier.padding(start = 10.px).alignByBaseline(),
                        style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 25.tpx),
                    )
                }
                BasicText(stringResource(R.string.overview_streaming_note), Modifier.padding(top = 14.px), style = noteStyle)
            }
            Column {
                OverviewEyebrow(texts.eyebrowLast, colors.text3)
                // One line, an ellipsis where a localized "3 weeks ago" is wider than a third of the card (never cut after a word)
                BasicText(texts.last, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = bigStyle.copy(fontSize = 40.tpx))
                BasicText(if (app.running) stringResource(R.string.overview_running_on, pc.name) else "\u00a0", Modifier.padding(top = 14.px), style = noteStyle)
            }
            if (hltbSeconds != null && hltbSeconds > 0) Column {
                OverviewEyebrow(stringResource(R.string.overview_hltb_all), colors.text3)
                BasicText(completionText(res, hltbSeconds), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, style = bigStyle.copy(fontSize = 40.tpx))
                val share = OverviewModel.hltbShare(playtime.totalMillis, hltbSeconds) ?: 0
                val accent = colors.accent
                val end = colors.gradientEnd
                Box(
                    Modifier.padding(top = 18.px).fillMaxWidth().height(10.px).clip(RoundedCornerShape(5.px)).background(Color.White.copy(alpha = .1f))
                        .drawBehind {
                            val w = size.width * share / 100f * progress()
                            if (w > 0f) drawRoundRect(
                                Brush.horizontalGradient(listOf(accent, end), endX = size.width),
                                size = size.copy(width = w), cornerRadius = androidx.compose.ui.geometry.CornerRadius(5f * k),
                            )
                        },
                )
                BasicText(
                    stringResource(R.string.overview_hltb_share, "${texts.full.number} ${texts.full.unit}", share),
                    Modifier.padding(top = 14.px), style = noteStyle,
                )
            }
        }
    }
}

/** Links: IGDB's websites (or the Steam page), each opening in the browser. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LinksSection(
    links: List<OverviewModel.Link>, parts: HashMap<String, PartFocus>, onFocused: (String) -> Unit, onHover: () -> Unit, onOpen: (String) -> Unit,
) {
    val colors = LocalDelosColors.current
    val section = OverviewModel.Section.LINKS
    Column(Modifier.padding(horizontal = side().px).overviewSection(section.name)) {
        SectionHeading(Symbols.OVERVIEW_LINKS, stringResource(R.string.overview_section_links))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(OverviewGaps.LINKS_ACROSS.gap.px),
            verticalArrangement = Arrangement.spacedBy(OverviewGaps.LINKS_DOWN.gap.px),
        ) {
            links.forEachIndexed { index, link ->
                var focused by remember { mutableStateOf(false) }
                Row(
                    Modifier
                        .part("link$index", section, parts, onFocused, onHover, onClick = { onOpen(link.url) }, ring = RingStyle(), corner = 999f,
                            focusScale = OverviewGaps.LINK_SCALE, group = "links", locked = true, onFocusChange = { focused = it })
                        .height(OverviewGaps.LINK_H.px).glassHalo(CircleShape).clip(CircleShape).glass(GlassRole.CONTROL, Color.White.copy(alpha = .06f), CircleShape).border(1.px, colors.line, CircleShape)
                        .padding(horizontal = 24.px),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.px),
                ) {
                    val icon = when (link.kind) {
                        OverviewModel.LinkKind.OFFICIAL -> Symbols.WEBSITE_OFFICIAL
                        OverviewModel.LinkKind.STEAM -> Symbols.STEAM
                        OverviewModel.LinkKind.STORE -> Symbols.WEBSITE_STORE
                        OverviewModel.LinkKind.WIKI -> Symbols.WEBSITE_WIKI
                        OverviewModel.LinkKind.VIDEO -> Symbols.WEBSITE_VIDEO
                        OverviewModel.LinkKind.OTHER -> Symbols.OVERVIEW_LINKS
                    }
                    Symbol(icon, 28.tpx, colors.accent2Text, filled = focused)
                    BasicText(link.name ?: stringResource(R.string.overview_official_site), maxLines = 1,
            style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 23.tpx))
        Symbol(Symbols.LINK_OPEN_EXTERNAL, 21.tpx, colors.text3)
                }
            }
        }
    }
}

/** Similar games: the library card for one the user owns (it opens its own overview), IGDB's cover for the others. */
@Composable
private fun SimilarSection(
    details: GameDetails, pc: Pc, library: List<App>, row: RowAnchor, parts: HashMap<String, PartFocus>,
    onFocused: (String) -> Unit, onHover: () -> Unit, coverArt: @Composable (App, Modifier) -> Unit, onOpen: (App?, String) -> Unit,
) {
    val colors = LocalDelosColors.current
    val metadata = LocalGameMetadata.current
    val section = OverviewModel.Section.SIMILAR
    val k = stageUnit()
    Column(Modifier.overviewSection(section.name)) {
        Box(Modifier.padding(horizontal = side().px)) { SectionHeading(Symbols.OVERVIEW_SIMILAR, stringResource(R.string.overview_section_similar)) }
        LazyRow(
            state = row.state,
            // The edge fade's layer reaches 8 px further up and down: room for the focus growth (6 %) and the ring of the 260 × 390 covers
            modifier = Modifier.fillMaxWidth().overdraw(0.dp, 8.px).anchorRowFade(LocalStage.current, row.state).smoothWheelScrolling(row.state, vertical = false),
            contentPadding = PaddingValues(start = side().px, end = side().px, top = 24.px, bottom = 38.px),
            horizontalArrangement = Arrangement.spacedBy(OverviewGaps.SIMILAR.gap.px),
        ) {
            itemsIndexed(details.similarGames, key = { _, game -> game.id }) { index, game ->
                val owned = remember(game, library) {
                    OverviewModel.owned(game, library, { metadata.entry(pc, it).data?.candidate?.id }, ::matchKey, { it.name })
                }
                Box(
                    Modifier
                        .part(
                            "similar$index", section, parts, onFocused, onHover, onClick = { onOpen(owned, game.name) },
                            ring = RingStyle(OverviewGaps.SIMILAR_PAD, SIMILAR_CORNER), corner = SIMILAR_CORNER, focusScale = OverviewGaps.SIMILAR_SCALE,
                            group = "similar", locked = true, track = row, index = index,
                        )
                        .size((OverviewGaps.SIMILAR_W * pictureScale()).px, (OverviewGaps.SIMILAR_H * pictureScale()).px)
                        .clip(RoundedCornerShape(SIMILAR_CORNER.px))
                        .background(colors.surface2),
                ) {
                    // The picture is the blur source of the "In library" badge over it
                    val art = remember { HazeState() }
                    Box(Modifier.matchParentSize().then(if (com.limelight.shell.ui.rememberTv()) Modifier else Modifier.hazeSource(art))) {
                        if (owned != null) coverArt(owned, Modifier.fillMaxSize())
                        else {
                            val image by rememberIgdbImage(game.coverImageId?.let { IgdbImageUrls.image(it, IgdbImageSize.COVER_BIG) }, (OverviewGaps.SIMILAR_W * pictureScale() * OverviewGaps.SIMILAR_SCALE * k).toInt())
                            val bitmap = image
                            if (bitmap != null) Image(bitmap, game.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            else {
                                val hue = ((game.name.hashCode() and 0x7fffffff) % 360).toFloat()
                                PlaceholderArt(hue, (hue + 35f) % 360f, Symbols.SPORTS_ESPORTS, Modifier.fillMaxSize(), glyphSize = 286f, title = game.name, titleSize = 26f, titleInset = 20f, titleBottom = 20f, titleFit = true)
                            }
                        }
                    }
                    if (owned != null) {
                        BasicText(
                            stringResource(R.string.overview_in_library),
                            Modifier.padding(12.px).glassHalo(CircleShape, art).clip(CircleShape).glass(GlassRole.BADGE, Color(5, 10, 20).copy(alpha = .6f), CircleShape, art).padding(horizontal = 10.px, vertical = 4.px),
                            style = TextStyle(color = colors.accentText, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 16.tpx),
                        )
                    }
                }
            }
        }
    }
}

/** A similar game's cover corner (its size: [OverviewGaps.SIMILAR_W] × [OverviewGaps.SIMILAR_H], 1.3 times the first design's 200 × 300). */
private const val SIMILAR_CORNER = 24f

/** Room above and below the carousel's pictures inside its edge fade's layer: their focus growth (6 %) and ring. */
private const val TRACK_ROOM = 24f

/**
 * The header cover this frame ([OverviewMotion.cover], [OverviewMotion.fillScale]): one scale and the translation of its top-left
 * (its own pixels), the frame it shows in its own unscaled pixels with the clip of that frame, its opacity (reduced motion fades it)
 * and how much of the row's card shows over it. Read while drawing; only a moving frame makes a new clip.
 */
private class CoverPose {
    var scale = 1f
        private set
    var x = 0f
        private set
    var y = 0f
        private set
    var alpha = 1f
        private set
    var card = 0f
        private set
    var frameLeft = 0f
        private set
    var frameTop = 0f
        private set
    var frameWidth = 0f
        private set
    var frameHeight = 0f
        private set
    var shape: Shape = RectangleShape
        private set
    private var rest: Shape? = null

    /**
     * The cover's slot on screen (root pixels), measured when it is placed. State: the layer that drew the overview's first frame before
     * the slot was known draws again with it.
     */
    var slot by mutableStateOf<Rect?>(null)

    /** The pose of a cover of [w] × [h] in its [slot], pulled down [pulled] pixels by a finger at the top of the page. */
    fun update(controller: OverviewController, w: Float, h: Float, pulled: Float, k: Float): CoverPose {
        scale = 1f
        x = 0f
        y = 0f
        alpha = 1f
        card = 0f
        frameLeft = 0f
        frameTop = 0f
        frameWidth = w
        frameHeight = h
        val from = controller.from
        // Closing, where a finger's pull left the slot (the page's translation)
        val to = if (controller.closing) slot?.translate(0f, pulled * OverviewMotion.PULL_FOLLOW) else slot
        val moving = controller.opening || controller.closing
        if (controller.reduced) {
            alpha = when {
                controller.closing -> 1f - Motion.progress(controller.clock.value, 0, Motion.FADE, Motion.Ease)
                controller.opening -> Motion.progress(controller.clock.value, 0, Motion.FADE, Motion.Ease)
                else -> 1f
            }
        } else if (moving && from != null && to != null && to.width > 0f && w > 0f) {
            val p = controller.flight.value
            // A closing leaves from the cover as a finger let it go (shrunk in its slot) and lands on the card at rest
            val f = if (controller.closing) OverviewMotion.cover(
                p, OverviewMotion.closingFrom(p, controller.closeStart, from, controller.rest() ?: from),
                OverviewMotion.releaseSlot(to, OverviewMotion.pulledScale(pulled / k)), OverviewMotion.ARC * k,
            ) else OverviewMotion.cover(p, from, to, OverviewMotion.ARC * k)
            // Screen pixels in the cover's own (1 unless something above the page scales it)
            val r = w / to.width
            val fw = f.rect.width * r
            val fh = f.rect.height * r
            val s = OverviewMotion.fillScale(fw, fh, w, h)
            scale = s
            x = f.rect.left * r + (fw - w * s) / 2f
            y = f.rect.top * r + (fh - h * s) / 2f
            frameLeft = (f.rect.left * r - x) / s
            frameTop = (f.rect.top * r - y) / s
            frameWidth = fw / s
            frameHeight = fh / s
            card = OverviewMotion.cardShown(p)
            // Closing, it fades out over the card in the hand back, the card shown again under it
            alpha = if (controller.closing) OverviewMotion.handBack(controller.clock.value) else OverviewMotion.flightAlpha(p, controller.fromAlpha)
            shape = FrameShape(frameLeft, frameTop, frameWidth, frameHeight, f.corner * k * r / s)
            return this
        } else if (moving && from != null) {
            // The slot is not known yet (the overview's first layout): the card on the dashboard stays until the flight can start from it
            alpha = 0f
        } else {
            // Pulled down by a finger at the top, the cover shrinks a little
            scale = OverviewMotion.pulledScale(pulled / k)
        }
        shape = rest ?: RoundedCornerShape(OverviewMotion.TO_CORNER * k).also { rest = it }
        return this
    }
}

/** A rounded frame at a place inside the cover (its own pixels): the clip of the cover in flight. */
private class FrameShape(private val left: Float, private val top: Float, private val width: Float, private val height: Float, private val corner: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(left, top, left + width, top + height, CornerRadius(corner)))
}

/**
 * The page's backdrop keeps the dashboard's hero ([BackdropMirror]), at the user's blur and playing when animated.
 * The scroll crossfades a deeply blurred layer of that hero over it (opacity only, no animated blur radius), drifting
 * slower than the page and zooming a little. Browsing media never changes this source.
 */
@Composable
internal fun OverviewBackdrop(enter: () -> Float, settled: () -> Boolean, hero: GameArt?, scroll: () -> Int, reduced: Boolean, deepBlur: Int) {
    val colors = LocalDelosColors.current
    val k = stageUnit()
    val stage = LocalStage.current
    val mirror = LocalBackdropMirror.current
    val anchor = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val area = remember(stage.stageWidth, stage.stageHeight) { HeroArea.of(stage) }
    val bg = colors.bg
    val tv = com.limelight.shell.ui.rememberTv()
    val shadeBottom = remember(bg) { Brush.verticalGradient(0f to Color.Transparent, HeroShade.BOTTOM to Color.Transparent, 1f to bg) }
    val depth = { BackdropDepth.at(scroll() / k, reduced) }
    // The signs over the picture are judged by what is behind them: from half way on the darkened layer
    if (!tv) {
        val shell = LocalShell.current
        LaunchedEffect(shell) { snapshotFlow { enter() > .5f && depth().deep > .5f }.collect { shell.heroDeep = it } }
        DisposableEffect(shell) { onDispose { shell.heroDeep = false } }
    }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { anchor[0] = it }
            // Its opacity applies to each layer as it draws: the background it fades over is the same picture, so no offscreen copy
            // of the whole screen is needed while it fades in and out
            .graphicsLayer { alpha = enter(); compositingStrategy = CompositingStrategy.ModulateAlpha }
            .then(if (mirror == null) Modifier.background(bg) else Modifier),
    ) {
        // A TV does not draw the dashboard's background a second time: without the scroll depth the copy is the same picture as the shell's
        // own below the page, which hides the dashboard already (a full-screen pass less), and it neither draws nor renders the deep layer
        // (docs/gui/PERFORMANCE.md)
        if (!tv || mirror == null) Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val d = depth()
                    translationY = d.offsetY * k
                    scaleX = d.zoom
                    scaleY = d.zoom
                }
                .drawBackdropMirror(mirror) { anchor[0] },
        ) {
            Crossfade(hero, animationSpec = tween(800, easing = Motion.Ease), label = "overviewBackdrop") { art ->
                val bitmap = art?.image
                if (bitmap != null) {
                    val key = remember(art?.id) { "overview/${art?.id}" }
                    val deep by produceState(HeroBitmaps.cached(key, bitmap, deepBlur, area), key, bitmap, deepBlur) {
                        if (value != null || tv) return@produceState
                        // Rendered once the opening has landed: the deep layer is clear at the page's top, and blurring the hero
                        // would take the processor from the flight's frames
                        snapshotFlow(settled).first { it }
                        value = withContext(Dispatchers.Default) { runCatching { HeroBitmaps.render(key, bitmap, deepBlur, area) }.getOrNull() }
                    }
                    Box(Modifier.fillMaxSize()) {
                        // Without the dashboard mirror, draw this same hero below its deep layer.
                        if (mirror == null) {
                            Box(Modifier.fillMaxSize().background(bg))
                            Image(
                                bitmap, null, contentScale = ContentScale.Crop,
                                modifier = Modifier.requiredSize(area.width.px, area.height.px).align(Alignment.Center).graphicsLayer { alpha = depth().sharp },
                            )
                        }
                        // A TV draws no deep layer: a second full-screen picture through a color matrix on every scroll frame (the
                        // shade still deepens as the page scrolls)
                        if (!tv) deep?.let {
                            Image(
                                it, null, contentScale = ContentScale.Crop, colorFilter = DeepFilter,
                                modifier = Modifier.requiredSize(area.width.px, area.height.px).align(Alignment.Center).graphicsLayer { alpha = depth().deep },
                            )
                        }
                    }
                }
            }
        }
        // The shades under the page's text: the bottom one, and the left one under the header, which only begins below the top bar
        // (the bar, the brand and the PC keep the backdrop as it is: no band and no vignette behind them, owner 2026-11-20)
        // A TV draws both shades from one small bitmap ([smallBaked]): their shaders per pixel cost its GPU most of a frame
        if (tv) Box(Modifier.fillMaxSize().smallBaked({ depth().shade * HeroShade.OVERVIEW }) {
            // Drawn at a quarter of the size: the stage offsets scale with it
            drawRect(shadeBottom)
            LeftShade(size.width, HeroShade.OVERVIEW_TOP * k / 4f, HeroShade.OVERVIEW_SOLID * k / 4f, bg).draw(this)
        })
        else Box(Modifier.fillMaxSize().drawWithCache {
            val shade = LeftShade(size.width, HeroShade.OVERVIEW_TOP * k, HeroShade.OVERVIEW_SOLID * k, bg)
            onDrawBehind {
                val a = depth().shade * HeroShade.OVERVIEW
                drawRect(shadeBottom, alpha = a)
                shade.draw(this, a)
            }
        })
    }
}


/** How far up the storyline's cut edge fades out while it opens or closes (stage pixels, about two of its lines). */
private const val STORY_FADE = 72f

/** The deepest blur further down the page: 60 % of the former 40 px maximum, never below the dashboard's own blur. */
internal const val DEEP_BLUR = 24
private val DeepFilter = ColorFilter.colorMatrix(ColorMatrix().apply {
    setToSaturation(1.35f)
    timesAssign(ColorMatrix().apply { setToScale(BackdropDepth.DARK, BackdropDepth.DARK, BackdropDepth.DARK, 1f) })
})

/** About's summary and facts card: side by side (the card 560 wide, 56 apart), or [stacked] (the card under it, at most 760 wide). */
@Composable
internal fun AboutRow(stacked: Boolean, content: @Composable () -> Unit) {
    val k = stageUnit()
    Layout(content) { measurables, constraints ->
        val width = constraints.maxWidth
        val summary = measurables[0]
        val facts = measurables.getOrNull(1)
        if (facts == null) {
            val p = summary.measure(Constraints.fixedWidth(width))
            return@Layout layout(width, p.height) { p.place(0, 0) }
        }
        if (stacked) {
            val gap = (OverviewGaps.ABOUT.gap * k).roundToInt()
            val s = summary.measure(Constraints.fixedWidth(width))
            val f = facts.measure(Constraints.fixedWidth(minOf(width, (OverviewSize.FACTS_STACKED_MAX * k).roundToInt())))
            layout(width, s.height + gap + f.height) {
                s.place(0, 0)
                f.place(0, s.height + gap)
            }
        } else {
            val factsWidth = (OverviewSize.FACTS_W * k).roundToInt()
            val s = summary.measure(Constraints.fixedWidth((width - factsWidth - (OverviewSize.ABOUT_GAP * k).roundToInt()).coerceAtLeast(0)))
            val f = facts.measure(Constraints.fixedWidth(factsWidth))
            layout(width, maxOf(s.height, f.height)) {
                s.place(0, 0)
                f.place(width - factsWidth, 0)
            }
        }
    }
}

/**
 * Your streaming's parts: side by side, equal widths 48 apart, aligned at the bottom; or [stacked] (a compact layout where one would be
 * narrower than [OverviewSize.STREAMING_PART_MIN]), full width, 30 apart.
 */
@Composable
private fun StreamingParts(stacked: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    val k = stageUnit()
    Layout(content, modifier) { measurables, constraints ->
        val width = constraints.maxWidth
        if (stacked) {
            val gap = (STREAMING_STACK_GAP * k).roundToInt()
            val placeables = measurables.map { it.measure(Constraints.fixedWidth(width)) }
            layout(width, placeables.sumOf { it.height } + gap * (placeables.size - 1).coerceAtLeast(0)) {
                var y = 0
                placeables.forEach { it.place(0, y); y += it.height + gap }
            }
        } else {
            val gap = (OverviewSize.STREAMING_GAP * k).roundToInt()
            val part = ((width - gap * (measurables.size - 1)) / measurables.size.coerceAtLeast(1)).coerceAtLeast(0)
            val placeables = measurables.map { it.measure(Constraints.fixedWidth(part)) }
            val height = placeables.maxOfOrNull { it.height } ?: 0
            layout(width, height) {
                placeables.forEachIndexed { i, p -> p.place(i * (part + gap), height - p.height) }
            }
        }
    }
}

/** Your streaming's stacked parts stand this far apart (stage px). */
private const val STREAMING_STACK_GAP = 30f

