package com.limelight.shell.screens

import com.limelight.shell.data.rememberBoxArtResult
import androidx.compose.ui.unit.IntSize
import androidx.compose.animation.core.spring
import com.limelight.shell.ui.GlassRole
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.platform.LocalDensity
import com.limelight.shell.platform.ShellText
import androidx.annotation.StringRes
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.stringResource
import com.limelight.R
import com.limelight.shell.ui.inEffectFrames
import com.limelight.shell.ui.textResources
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.keyframes
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import com.limelight.shell.ui.AnchorRow
import com.limelight.shell.ui.rememberRowAnchor
import com.limelight.shell.ui.hintLift
import com.limelight.shell.ui.LocalAnchoredRow
import com.limelight.shell.ui.anchorRowFade
import com.limelight.shell.ui.FadeThrough
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.limelight.shell.platform.SharedPreferences
import androidx.compose.runtime.collectAsState
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.GameSettingsStore
import com.limelight.shell.ui.accent3OnDark
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import com.limelight.shell.ContextMenu
import com.limelight.shell.GameActions
import com.limelight.shell.companion.PublishCompanionGame
import com.limelight.shell.Layer
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.LocalGameActions
import com.limelight.shell.LocalShell
import com.limelight.shell.HeaderTint
import com.limelight.shell.MenuHeader
import com.limelight.shell.MenuItem
import com.limelight.shell.data.App
import com.limelight.shell.data.Library
import com.limelight.shell.Screen
import com.limelight.shell.data.ArtKind
import com.limelight.shell.ui.Spinner
import com.limelight.shell.ui.HeroBitmaps
import com.limelight.shell.ui.StageMetrics
import androidx.compose.ui.graphics.luminance
import com.limelight.shell.data.LocalArtwork
import com.limelight.shell.data.LocalBoxArt
import com.limelight.shell.data.rememberAnimatedArtwork
import com.limelight.shell.data.rememberArtwork
import com.limelight.shell.data.rememberArtworkResult
import com.limelight.shell.data.Pc
import com.limelight.shell.data.Playtime
import com.limelight.shell.data.PcRepository
import com.limelight.shell.data.TileArtSource
import com.limelight.shell.data.rememberBoxArt
import com.limelight.shell.data.rememberLookupResolved
import com.limelight.shell.data.tileArtSource
import com.limelight.shell.data.LocalGameMetadata
import com.limelight.shell.data.NativeHdr
import com.limelight.shell.data.BundledArtwork
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.EntranceStagger
import com.limelight.shell.ui.LocalEntranceStagger
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.staggerEntrance
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.GameArt
import com.limelight.shell.ui.menuDimCoverFilter
import com.limelight.shell.ui.CoverImage
import com.limelight.shell.ui.AnimatedArtLayer
import com.limelight.shell.ui.rememberAnimationTicker
import kotlin.math.roundToInt
import com.limelight.shell.ui.DelosColors
import com.limelight.shell.ui.Legibility
import com.limelight.shell.ui.overBackground
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.contentAreaPadding
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.compact
import com.limelight.shell.ui.CoverTitle
import com.limelight.shell.ui.HeldBar
import com.limelight.shell.ui.PlaceholderArt
import com.limelight.shell.ui.heldBlocks
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.fadeMask
import com.limelight.shell.ui.focusEffects
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.hsl
import com.limelight.shell.ui.gameHeaderTint
import com.limelight.shell.ui.px
import com.limelight.shell.ui.topGenres
import com.limelight.shell.ui.topThemes
import com.limelight.shell.ui.tpx
import com.limelight.shell.ui.PointerFocus
import com.limelight.shell.ui.wheelScrollsRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.detectTapGestures
import com.limelight.shell.ui.detectTouchVerticalDrag
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.Job
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.Glyph
import com.limelight.shell.ui.GlyphButton
import com.limelight.shell.ui.InputCap
import com.limelight.shell.ui.InputKind
import com.limelight.shell.ui.EaseOut
import kotlin.math.abs
import androidx.compose.runtime.staticCompositionLocalOf
import com.limelight.shell.ui.smoothWheelScrolling
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlin.math.max

/** Hues and icon of an app's placeholder art, derived from its name. */
fun appArt(pc: Pc, app: App, image: androidx.compose.ui.graphics.ImageBitmap? = null, animated: java.io.File? = null): GameArt {
    val hue = com.limelight.shell.ui.placeholderHue(app.name)
    val icon = when (BundledArtwork.kind(app)) {
        BundledArtwork.Kind.DESKTOP -> Symbols.DESKTOP_APP
        BundledArtwork.Kind.REMOTE_INPUT -> Symbols.REMOTE_INPUT
        BundledArtwork.Kind.REMOTE_MONITOR -> Symbols.REMOTE_MONITOR
        BundledArtwork.Kind.STEAM_BIG_PICTURE -> Symbols.STEAM
        BundledArtwork.Kind.VIRTUAL_DISPLAY -> Symbols.VIRTUAL_DISPLAY_APP
        BundledArtwork.Kind.TERMINATE -> Symbols.TERMINATE_APP
        BundledArtwork.Kind.RESUME -> Symbols.RESUME_APP
        BundledArtwork.Kind.DISCONNECT -> Symbols.DISCONNECT_APP
        BundledArtwork.Kind.PLAYNITE, BundledArtwork.Kind.XBOX -> Symbols.LAUNCHER_APP
        null -> Symbols.SPORTS_ESPORTS
    }
    return GameArt("${pc.uuid}/${app.id}", hue, (hue + 35f) % 360f, icon, image, animated)
}

fun homeKey(pc: Pc, app: App) = "${pc.uuid}/${app.id}"

/** Lazy containers must not scroll on their own when the focus moves: the home screen anchors the focused tile itself. */
@OptIn(ExperimentalFoundationApi::class)
internal object NoAutoScroll : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

/**
 * The home screen (step 6.4): the games of the active PC with their covers, the focused game's info and
 * background, in one scrolling row.
 */
@Composable
fun HomeScreen(library: Library, appearance: Appearance, repo: PcRepository, profileStore: ProfileStore, onMetadata: (Pc, App) -> Unit) {
    val shell = LocalShell.current
    val hasGames = library is Library.Ready && library.apps.isNotEmpty()
    // Without games there is no game background
    LaunchedEffect(hasGames) { if (!hasGames) shell.hero = null }
    // The companion screen's page for a library without a game to focus (offline PC, empty or still loading library, no PC)
    com.limelight.shell.companion.PublishCompanionLibraryState(library)
    when (library) {
        Library.Loading -> HomeMessage(Symbols.LOADING, stringResource(R.string.home_loading), null)
        Library.NoPc -> HomeMessage(Symbols.DEVICES, stringResource(R.string.home_no_pc_title), stringResource(R.string.home_no_pc_note))
        is Library.Offline -> HomeMessage(Symbols.WIFI_OFF, stringResource(R.string.home_offline_title, library.pc.name), stringResource(R.string.home_offline_note))
        is Library.Ready -> if (hasGames) {
            val metadata = LocalGameMetadata.current
            val apps = library.apps.filter { metadata.filters.matches(it, metadata.entry(library.pc, it).data) }
            if (apps.isEmpty()) FilteredLibraryEmpty() else GameLibrary(library, apps, appearance, repo, profileStore, onMetadata)
        } else {
            HomeMessage(Symbols.SPORTS_ESPORTS, stringResource(R.string.home_empty_title, library.pc.name), stringResource(R.string.home_empty_note))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GameLibrary(library: Library.Ready, apps: List<App>, appearance: Appearance, repo: PcRepository, profileStore: ProfileStore, onMetadata: (Pc, App) -> Unit) {
    val shell = LocalShell.current
    val res = textResources()
    // The remembered tile callbacks below outlive a language change
    val currentRes by rememberUpdatedState(res)
    val feedback = LocalFeedback.current
    val stage = LocalStage.current
    val boxArt = LocalBoxArt.current
    val pc = library.pc
    val tv = com.limelight.shell.platform.LocalContext.current.let { context -> remember(context) { com.limelight.shell.ui.isTvDevice(context) } }

    val focusedIndex = apps.indexOfFirst { homeKey(pc, it) == shell.homeGame }.takeIf { it >= 0 } ?: 0
    val focused = apps[focusedIndex]
    // The game the focus rests on: while a held direction runs through the row (HoldPace) the one it left, so nothing is looked up,
    // decoded or blurred for the games it passes
    val restedOn = remember(pc.uuid) { arrayOf(focused) }
    if (!com.limelight.shell.ui.HoldPace.holding || apps.none { it.id == restedOn[0].id }) restedOn[0] = focused
    val rested = restedOn[0]
    val metadata = LocalGameMetadata.current
    LaunchedEffect(metadata, pc.uuid, rested.id, rested.name) { metadata.ensure(pc, rested) }
    val artwork = LocalArtwork.current
    val heroImage by rememberArtwork(artwork, pc, rested, ArtKind.HERO)
    // The hero's file when it is an animated WebP: it plays as the game background (heroImage is its first frame)
    val heroAnimation by rememberAnimatedArtwork(artwork, pc, rested, ArtKind.HERO)
    // The game's colors come from its cover, which its tile hands to HeroBitmaps.analyzeCover
    val coverImage by rememberArtwork(artwork, pc, rested, ArtKind.COVER)
    // The local/built-in hero, else the cover, then the PC's artwork for ordinary games.
    val focusedResolved by rememberLookupResolved(artwork, pc, rested)
    val boxSource = tileArtSource(artwork.lookupExpected(rested), focusedResolved, coverImage != null) == TileArtSource.BOX_ART
    val boxImage by rememberBoxArt(boxArt, pc, rested, load = boxSource)
    val image = heroImage ?: coverImage ?: boxImage.takeIf { boxSource }
    // The game background follows the focus with a short delay, so it does not flicker while scrolling fast (a TV switches it without
    // a cross-fade, Backdrop). While the new game's picture is still decoding the previous background stays, so the bare theme color
    // does not flash in between; a game with no picture gets its placeholder once none has come
    LaunchedEffect(homeKey(pc, rested), image, heroAnimation) {
        val started = com.limelight.shell.platform.SystemClock.uptimeMillis()
        val art = appArt(pc, rested, image, heroAnimation.takeIf { heroImage != null })
        // A TV switches without a cross-fade: its blurred picture is made before the switch (during the delay, not after it), so the
        // bare theme color never shows between two games while it is being blurred
        val area = com.limelight.shell.ui.HeroArea.of(stage)
        if (tv) art.image?.let { tvHeroBlur(art.id, it, appearance.heroBlur, area) }
        val wait = if (image == null) 140L + HERO_PICTURE_WAIT_MS else 140L
        delay((wait - (com.limelight.shell.platform.SystemClock.uptimeMillis() - started)).coerceAtLeast(0L))
        shell.hero = art
        // The neighbours' backgrounds are decoded (and on a TV blurred) ahead, so the next move in either direction shows its
        // background at once instead of after its decode
        for (neighbour in listOf(focusedIndex + 1, focusedIndex - 1)) {
            val next = apps.getOrNull(neighbour) ?: continue
            val picture = artwork.loadResult(pc, next, ArtKind.HERO).image ?: artwork.loadResult(pc, next, ArtKind.COVER).image ?: continue
            if (tv) tvHeroBlur(appArt(pc, next).id, picture, appearance.heroBlur, area)
        }
    }

    val requesters = remember(pc.uuid) { HashMap<Int, FocusRequester>() }
    fun requester(app: App) = requesters.getOrPut(app.id) { FocusRequester() }
    val rowState = rememberLazyListState()
    val rowAnchor = rememberRowAnchor(rowState)
    val scope = rememberCoroutineScope()
    val windowInfo = LocalWindowInfo.current
    // Animated artwork (covers, the wide cover, the logo) plays only for the games on screen, and only while nothing covers
    // or stops it; one ticker draws every playing tile
    val artMotion = rememberArtworkMotion { it == Screen.Home }
    val visibleGames = remember {
        derivedStateOf { rowState.layoutInfo.visibleItemsInfo.map { it.key }.filterIsInstance<Int>().toSet() }
    }
    val ticker = rememberAnimationTicker(artMotion.value)
    val dashboardArt = remember(ticker, artMotion, visibleGames) { DashboardArt(ticker, artMotion, visibleGames) }

    // Initial focus when the library appears: jump to the focused game, focus it silently.
    // Not keyed on the focused game: moving the focus is animated by anchor() alone.
    LaunchedEffect(pc.uuid) {
        if (shell.homeGame != homeKey(pc, focused)) shell.homeGame = homeKey(pc, focused)
        rowState.scrollToItem(focusedIndex)
        snapshotFlow { windowInfo.isWindowFocused }.first { it }
        if (shell.layer == null) {
            feedback.silenceNextFocus()
            runCatching { requester(focused).requestFocus() }
        }
    }

    // The focused game disappeared (e.g. hidden): its neighbour takes the focus
    val gone = shell.homeGame != null && apps.none { homeKey(pc, it) == shell.homeGame }
    var lastIndex by remember { mutableIntStateOf(focusedIndex) }
    SideEffect { if (!gone) lastIndex = focusedIndex }
    LaunchedEffect(gone, apps) {
        if (!gone) return@LaunchedEffect
        val next = apps[lastIndex.coerceAtMost(apps.lastIndex)]
        shell.homeGame = homeKey(pc, next)
        withFrameNanos { }
        if (shell.layer == null) {
            feedback.silenceNextFocus()
            runCatching { requester(next).requestFocus() }
        }
    }


    // Tile callbacks are remembered, so moving the focus recomposes only the two tiles whose focus changed
    val reducedMotion by rememberUpdatedState(appearance.reducedMotion)
    val onTileFocused: (Int, App) -> Unit = remember(pc.uuid, scope, rowAnchor) {
        { index, app ->
            shell.homeGame = homeKey(pc, app)
            // Keep the focused tile at the left edge; a cover the pointer focused stays where it is (the wheel scrolls the row then)
            if (PointerFocus.followsFocus) scope.launch { rowAnchor.anchor(index, reducedMotion) }
        }
    }
    val running = library.apps.firstOrNull { it.running }
    // The companion screen of a dual-screen device shows the focused game and its buttons (a TV has none: its texts would be looked up for
    // nobody in the frame of every focus move)
    if (!tv) PublishCompanionGame(pc, focused, focusedIndex, image, running, profileStore)
    val onHide: (App, Boolean) -> Unit = remember(pc.uuid) {
        { app, hide ->
            repo.setHidden(pc.uuid, app.id, hide)
            if (hide) shell.showToast(currentRes.getString(R.string.home_hidden_toast, app.name), Symbols.VISIBILITY_OFF)
        }
    }

    // The games with their own settings (docs/GUI.md): read once per change of the library, profile or stored settings, not per tile
    val customGames = rememberCustomGames(profileStore, pc, library.apps)

    // The covers' sizes: the prototype's, or the compact stage's, which lays the whole screen out top-down (HomeCompact)
    val compact = stage.compact
    val home = remember(stage.stageWidth, stage.stageHeight, stage.shape, stage.safe) {
        if (stage.compact) HomeCompact.layout(stage.stageWidth, stage.stageHeight, stage.safe.top, stage.safe.bottom) else null
    }
    // A tablet's covers grow by the room share (HomeStandard.tablet, variant A)
    val standard = remember(stage) {
        HomeStandard.layout(stage.safe.top, stage.stageHeight, stage.safe.bottom, stage.stageWidth - stage.frame.left - stage.frame.right, stage.textPx(0f))
    }
    val tablet = if (compact) null else standard.tablet
    val covers = remember(home, tablet, stage.frame) {
        when {
            home != null -> CoverGeometry(home.coverScale, HomeCompact.rowStart(home.coverScale))
            tablet != null -> CoverGeometry(tablet.coverScale, HomeStandard.SIDE + stage.frame.left)
            stage.frame.left > 0f -> CoverGeometry(1f, HomeStandard.SIDE + stage.frame.left)
            else -> StandardCovers
        }
    }
    val resumes = rememberResumes()

    // The game overview below the dashboard (docs/gui/GAME_INFO.md, "Game overview"): Down, a swipe up on the cover or the hint opens it
    val overview = remember(pc.uuid) { OverviewController(scope) }
    // If the element that had the focus before a menu opened is gone, the open overview or the focused game takes it back. Keyed on this PC's
    // requesters: a restorer made for an earlier PC would ask that PC's map, whose requesters no cover of this row uses
    val currentFocused by rememberUpdatedState(focused)
    DisposableEffect(shell, requesters, overview) {
        shell.restoreScreenFocus = { runCatching { if (overview.app != null && !overview.leaving) overview.takeFocus?.invoke() == true else requester(currentFocused).requestFocus() }.getOrDefault(false) }
        onDispose { shell.restoreScreenFocus = null }
    }
    val actions = LocalGameActions.current
    val tracker = LocalFocusTracker.current
    val k = stage.dpPerPx * LocalDensity.current.density
    fun hasOverview(app: App) = BundledArtwork.kind(app) == null && metadata.entry(pc, app).data?.candidate != null
    val focusedHasOverview = hasOverview(focused)
    DisposableEffect(Unit) {
        onDispose {
            shell.overviewViewer = null
            shell.overviewViewerInput = null
            shell.overviewViewerControlsVisible = true
        }
    }
    // A game focused for a second loads its details, so its overview opens complete
    LaunchedEffect(homeKey(pc, focused), focusedHasOverview) {
        if (!focusedHasOverview) return@LaunchedEffect
        delay(1000)
        metadata.ensureDetails(pc, focused)
    }
    val tileCoordinates = remember(pc.uuid) { HashMap<Int, LayoutCoordinates>() }
    // The portrait picture each composed tile holds (its cover, else the PC's box art): the overview's header starts from it, so the
    // flight never crossfades the card into the placeholder while the header reloads a picture the memory cache has let go. State: an
    // overview composed before its tile (shown again after the app settings) takes the picture once the tile has it
    val tilePictures = remember(pc.uuid) { androidx.compose.runtime.mutableStateMapOf<Int, ImageBitmap>() }
    val titleProbe = remember { TitleProbe() }
    // The focused card as the row draws it (its image, its animation's current frame, its badge), recorded for the overview's flight
    val cardLayer = rememberGraphicsLayer()
    // The focused cover dragged up by a finger (its travel in stage pixels, negative: up; the cover follows on a rubber band,
    // OverviewMotion.drag), and the nudge of Down on a game without an overview
    var lift by remember { mutableStateOf(0f) }
    // Lifting the cover zooms its art; after a release the art settles back from where it was (inside the flight's copy of the card too)
    val artSettle = remember { Animatable(0f) }
    // How far the cover may lift: the row draws in an offscreen layer (its edge fades) that would cut it at its top edge
    val dragCap = OverviewMotion.dragCap(if (compact) COMPACT_ROW_PAD else HomeStandard.ROW_PAD, covers.height)
    // A finger that lets go without opening: the cover springs back from where it is
    val liftBack = remember { arrayOfNulls<Job>(1) }
    val settleLift = {
        liftBack[0]?.cancel()
        liftBack[0] = scope.launch {
            Animatable(lift).animateTo(0f, spring(OverviewMotion.SETTLE_DAMPING, OverviewMotion.stiffness(OverviewMotion.SETTLE_RESPONSE))) { lift = value }
        }
    }
    // How far the focused cover's art zooms and drifts (0…1), read while drawing
    val artLift = remember(dragCap) { { max(OverviewMotion.drag(lift, dragCap).progress, artSettle.value) } }
    val nudge = remember { Animatable(0f) }
    val touchDemo = remember { Animatable(0f) }
    val touchKind = ControllerGlyphs.kind
    val demoPreferences = remember(profileStore) { profileStore.settings() }
    // The first touch-mode visit lifts the focused cover once (build/play-effect-proto/swipe-cue.html): up 24 at 42 %, back, 900 ms.
    // The overview is watched inside the effect: as a key, its opening and closing would recompose the whole dashboard
    LaunchedEffect(touchKind, focusedHasOverview) {
        if (touchKind != InputKind.TOUCH || !focusedHasOverview) return@LaunchedEffect
        snapshotFlow { overview.app == null }.collectLatest { closed ->
            if (!closed || demoPreferences.getBoolean("overview_touch_lift_shown", false)) return@collectLatest
            delay(500)
            demoPreferences.edit().putBoolean("overview_touch_lift_shown", true).apply()
            if (reducedMotion) return@collectLatest
            try {
                touchDemo.animateTo(0f, keyframes {
                    durationMillis = 900
                    0f at 0 using CubicBezierEasing(.16f, 1f, .3f, 1f)
                    -24f at 378 using CubicBezierEasing(.16f, 1f, .3f, 1f)
                })
            } finally {
                withContext(kotlinx.coroutines.NonCancellable) { touchDemo.snapTo(0f) }
            }
        }
    }
    // [velocityY]: a finger let go of the cover moving this fast (screen pixels per second, positive: down)
    fun openOverview(app: App, velocityY: Float = 0f) {
        if (overview.app == null && shell.layer == null) {
            val drag = OverviewMotion.drag(lift, dragCap)
            val position = apps.indexOf(app)
            // The card as it is drawn, with its focus scale and a finger's lift
            val from = tileCoordinates[app.id]?.takeIf { it.isAttached }?.let {
                OverviewMotion.card(it.rootRect(), 0f, position == 0, TILE_FOCUS_SCALE, drag.scale, drag.lift * k)
            }
            // The closing lands on the card at rest, without the lift, where the row lays it once it has stopped: asked in every frame
            // of the flight back, so a glide that runs on (its last step not laid out yet when Down came) or a row that moved meanwhile
            // still has the cover land exactly on the card
            val rest = {
                tileCoordinates[app.id]?.takeIf { it.isAttached }?.let {
                    OverviewMotion.card(it.rootRect(), rowAnchor.restShift(app.id, it), position == 0, TILE_FOCUS_SCALE)
                }
            }
            val title = titleProbe.coordinates?.takeIf { it.isAttached }?.let { c -> TitleSource(c.rootRect(), titleProbe.fontSize) }
            val index = position.coerceAtLeast(0)
            val reduced = appearance.reducedMotion
            feedback.play(Cue.OPEN)
            shell.overviewGame = homeKey(pc, app)
            val distance = rowState.layoutInfo.visibleItemsInfo.maxOfOrNull { abs(it.index - index) } ?: 0
            overview.open(app, from, title, OverviewMotion.homeTotal(distance, reduced), reduced, rest = rest, velocityY = velocityY, fromAlpha = drag.alpha)
            if (lift < 0f) scope.launch {
                // The lifted card stays where the flight leaves it until the overview's cover has taken its place, then rests hidden;
                // its art settles back on the way
                artSettle.snapTo(drag.progress)
                launch { artSettle.animateTo(0f, spring(OverviewMotion.SETTLE_DAMPING, OverviewMotion.stiffness(OverviewMotion.SETTLE_RESPONSE))) }
                snapshotFlow { overview.coverPlaced || overview.app == null }.first { it }
                lift = 0f
            }
        }
    }
    // Back from the app settings: the overview is there again, without the flight
    LaunchedEffect(pc.uuid) {
        val key = shell.overviewGame ?: return@LaunchedEffect
        val app = apps.firstOrNull { homeKey(pc, it) == key }
        if (app == null || !hasOverview(app)) shell.overviewGame = null
        else overview.open(app, null, null, OverviewMotion.homeTotal(0, appearance.reducedMotion), appearance.reducedMotion, instant = true)
    }
    // As the overview's closing motion begins, the card takes the focus back (hidden, its focus look settles before the cover lands)
    // and the hint bar returns to the dashboard's: nothing but the overview itself is left to change when the card lands
    val overviewLeaving: () -> Unit = {
        shell.overviewGame = null
        shell.overviewViewer = null
        feedback.silenceNextFocus()
        runCatching { requester(currentFocused).requestFocus() }
    }
    // A similar game the user owns: its card takes the focus, then its overview opens
    val jumpTo: (App) -> Unit = { target ->
        scope.launch {
            val index = apps.indexOf(target)
            if (index < 0) return@launch
            if (overview.app != null) {
                overview.close { overviewLeaving() }
                snapshotFlow { overview.app == null }.first { it }
            }
            shell.homeGame = homeKey(pc, target)
            rowState.scrollToItem(index)
            withFrameNanos { }
            runCatching { requester(target).requestFocus() }
            delay(if (appearance.reducedMotion) 50 else 520)
            if (hasOverview(target)) openOverview(target)
        }
    }

    // Home's first-use hint (owner, 2026-12-16): beside the focused cover, which is lifted above its scrim (Modifier.hintLift below);
    // Game info or the game's options end it
    // Every focus move hands the lift to another cover: read as the one thing it says here, or each move recomposed the whole library again
    val hintLifts = com.limelight.shell.ui.LocalHintLifts.current
    val coverLifted by remember(hintLifts) { derivedStateOf { hintLifts?.has(com.limelight.shell.ui.HintKind.HOME) == true } }
    val firstUse = com.limelight.shell.rememberFirstUseHint(com.limelight.shell.ui.HintKind.HOME,
        ready = coverLifted,
        content = com.limelight.shell.homeHint(),
        place = if (overview.app != null || shell.layer != null || shell.launch != null) null else com.limelight.shell.ui.HintPlace.AboveEnd)
    LaunchedEffect(overview.app, shell.layer) { if (overview.app != null || shell.layer is Layer.Context) firstUse.finish() }

    // The row reads the focused index through this state, per tile (derivedStateOf below): a move then recomposes the two covers whose
    // focus changed, not every cover on screen (docs/gui/PERFORMANCE.md)
    val focusedIndexState = rememberUpdatedState(focusedIndex)
    val tile: @Composable (Int, App, Boolean) -> Unit = { index, app, isFocused ->
        GameTile(
            pc, app, index = index,
            flight = cardLayer.takeIf { isFocused },
            lift = artLift.takeIf { isFocused },
            pictures = tilePictures,
            custom = app.id in customGames,
            badge = when {
                app.running -> TileBadge.RUNNING
                index == 0 && library.lastPlayed == app.id -> TileBadge.LAST_PLAYED
                else -> null
            },
            hidden = app.id in library.hidden,
            running = running,
            matchGameColors = appearance.matchGameColors && !appearance.materialYou,
            requester = requester(app),
            geometry = covers,
            onFocused = onTileFocused, onHide = onHide,
            onMetadata = onMetadata,
        )
    }

    // The covers of the first screenful enter one after the other (docs/GUI.md, "Motion"); the ones a scroll brings in later are just there
    val intro = remember(pc.uuid) { EntranceStagger(enabled = true, cap = Motion.STAGGER_CAP, lateAfterMs = Motion.STAGGER_WINDOW) }
    // The info block above them enters in step with the first covers (its own places, so the covers keep theirs): the info row, then a
    // tablet's description and its details column (M1)
    val infoIntro = remember(pc.uuid) { EntranceStagger(enabled = true, cap = Motion.STAGGER_CAP, lateAfterMs = Motion.STAGGER_WINDOW) }
    CompositionLocalProvider(LocalDashboardArt provides dashboardArt) { Box(Modifier.fillMaxSize()) {
        // Behind an open context menu the info block dims to 40 %
        val infoDim by animateFloatAsState(if (shell.layer is Layer.Context) .4f else 1f, tween(Motion.FADE, easing = Motion.Ease), label = "infoDim")
        // A compact stage lays the block out between the status bar and the covers (HomeCompact)
        val infoStart = if (compact) Compact.SIDE else HomeStandard.SIDE + stage.frame.left
        val infoTop = home?.titleTop ?: standard.titleTop
        CompositionLocalProvider(LocalEntranceStagger provides infoIntro) {
            FocusedGameInfo(pc, focused, apps, profileStore, home, standard, resumes,
                // The block (logo, GAME INFO label and pill row) sits high enough that the pills clear the focused cover
                modifier = Modifier.graphicsLayer { alpha = infoDim }.padding(start = infoStart.px, top = infoTop.px), reducedMotion = appearance.reducedMotion,
                heroOpacity = if (appearance.heroBackground) appearance.heroOpacity / 100f else 0f,
                // The same condition as the animated background's: the genre takes the game's colors only while it does
                matchGameColors = appearance.matchGameColors && !appearance.materialYou,
                overview = overview, titleProbe = titleProbe)
        }
        // A long-pressed cover opens its menu where the row's glide lays it to rest (focusEffects)
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoAutoScroll, LocalEntranceStagger provides intro, LocalAnchoredRow provides rowAnchor) {
            val density = LocalDensity.current.density
            // Faded out for a moment while a long wrap jumps close to the other end
            val rowAlpha = remember { Animatable(1f) }
            // The spring at the end of a wrap: the row overshoots the end a little and settles back
            val rowBounce = remember { Animatable(0f) }
            val rowWrap = remember { RowWrap() }
            LazyRow(
                state = rowState,
                modifier = Modifier
                    .fillMaxSize()
                    // A mouse's plain wheel scrolls the row too (a trackpad's sideways swipe already does): on the desktop on the wheel's
                    // spring, on Android with a glide
                    .smoothWheelScrolling(rowState, vertical = false)
                    .wheelScrollsRow(rowState)
                    // The scroll area reaches down to the stage's bottom edge: the focused cover's glow (about 110 px under a 450 px cover) is never cut
                    .padding(top = (if (home != null) home.coverTop - COMPACT_ROW_PAD else HomeStandard.rowTop(stage.stageHeight, stage.safe.bottom, covers.scale)).px)
                    .graphicsLayer {
                        alpha = rowAlpha.value
                        translationX = rowBounce.value
                    }
                    .anchorRowFade(stage, rowState, endSolid = if (compact) HomeCompact.FADE_SOLID else AnchorRow.END_SOLID, endClear = if (compact) HomeCompact.FADE_CLEAR else AnchorRow.END_CLEAR)
                    // Left on the first game goes round to the last one, right on the last one back to the first
                    .onPreviewKeyEvent { event ->
                        val direction = when (event.key) { Key.DirectionLeft -> -1; Key.DirectionRight -> 1; else -> 0 }
                        val index = apps.indexOfFirst { homeKey(pc, it) == shell.homeGame }
                        // Asked first, so it also sees a key let go while the overview takes the others
                        val round = if (direction == 0 || overview.app != null && event.type == KeyEventType.KeyDown) RowWrap.Step.PASS
                            else rowWrap.onKey(direction, event.type == KeyEventType.KeyDown, index, apps.lastIndex)
                        // While the overview is up or on its way back, the row (which has the focus again as it closes) takes no keys
                        if (overview.app != null) return@onPreviewKeyEvent true
                        // Down goes deeper into the focused game: its overview, or a nudge when it has none
                        if (event.key == Key.DirectionDown) {
                            if (event.type == KeyEventType.KeyDown) {
                                if (hasOverview(focused)) openOverview(focused)
                                else if (!reducedMotion) scope.launch {
                                    nudge.snapTo(0f)
                                    nudge.animateTo(1f, tween(320, easing = EaseOut))
                                    nudge.snapTo(0f)
                                }
                            }
                            return@onPreviewKeyEvent true
                        }
                        if (round != RowWrap.Step.ROUND) {
                            if (round == RowWrap.Step.END) com.limelight.shell.ui.HoldPace.end()
                            return@onPreviewKeyEvent round != RowWrap.Step.PASS
                        }
                        val target = if (direction < 0) apps.lastIndex else 0
                        scope.launch { try {
                            val k = stage.dpPerPx * density
                            fun now() = covers.itemStart(rowState.firstVisibleItemIndex) * k + rowState.firstVisibleItemScrollOffset
                            // Far away: fade out, jump a few covers short of the other end and fade in again, so the
                            // glide does not have to load every cover on the way
                            if (!reducedMotion && kotlin.math.abs(target - rowState.firstVisibleItemIndex) > WRAP_GLIDE_ITEMS) {
                                rowAlpha.animateTo(0f, tween(110))
                                rowState.scrollToItem(if (target == 0) WRAP_GLIDE_ITEMS else (target - WRAP_GLIDE_ITEMS).coerceAtLeast(0))
                                launch { rowAlpha.animateTo(1f, tween(260)) }
                            }
                            // Glide there without slowing down (the row stops at its ends by itself), overshoot the end on
                            // a spring and settle back, then move the focus
                            // Toward the end the row stops before the target reaches the left: aim exactly at that end, so
                            // the glide does not run on for nothing
                            val end = (covers.start + covers.itemStart(apps.lastIndex) + (if (apps.size == 1) covers.wide else covers.tile) + covers.endPadding) * k -
                                rowState.layoutInfo.viewportSize.width
                            val delta = minOf(covers.itemStart(target) * k, end.coerceAtLeast(0f)) - now()
                            if (reducedMotion) rowState.scrollBy(delta) else {
                                rowState.animateScrollBy(delta, tween(360, easing = CubicBezierEasing(.45f, .05f, .8f, .65f)))
                                rowAlpha.snapTo(1f)
                                // Arriving at the last cover the content moves left, at the first one right
                                val speed = (kotlin.math.abs(delta) * 1.75f / .36f).coerceAtMost(4200f * k)
                                launch {
                                    rowBounce.animateTo(
                                        0f, spring(dampingRatio = .36f, stiffness = 340f),
                                        initialVelocity = if (target == 0) speed else -speed,
                                    )
                                }
                            }
                            rowAlpha.snapTo(1f)
                            withFrameNanos { }
                            runCatching { requester(apps[target]).requestFocus() }
                        } finally { rowWrap.finished() } }
                        true
                    },
                // At the end the last cover (focused) is as far from the right edge as the first game (focused) is
                // from the left one
                contentPadding = PaddingValues(
                    start = covers.start.px, end = covers.endPadding.px, top = (if (compact) COMPACT_ROW_PAD else HomeStandard.ROW_PAD).px,
                    bottom = (if (home != null) stage.stageHeight - home.coverBottom else STANDARD_ROW_BOTTOM * covers.scale).px,
                ),
                horizontalArrangement = Arrangement.spacedBy(covers.gap.px),
            ) {
                itemsIndexed(apps, key = { _, app -> app.id }) { i, app ->
                    val isFocused by remember(i) { derivedStateOf { focusedIndexState.value == i } }
                    DisposableEffect(app.id) {
                        onDispose { tileCoordinates.remove(app.id) }
                    }
                    Box(
                        Modifier
                            // The focused cover is what Home's first-use hint lifts above its scrim (outermost: its own layers are in the copy);
                            // the hint's caret aims at where the cover comes to rest, grown by its focus scale once
                            .then(if (isFocused) Modifier.hintLift(com.limelight.shell.ui.HintKind.HOME) { laid, c ->
                                homeHintAim(laid, rowAnchor.restShift(app.id, c), i == 0)
                            } else Modifier)
                            .onGloballyPositioned { tileCoordinates[app.id] = it }
                            .graphicsLayer {
                                // The other covers lift away one after another as the overview opens; the focused one is the cover that flies
                                if (overview.app != null && !isFocused) {
                                    val distance = abs(i - focusedIndexState.value)
                                    val (dy, scale, a) = OverviewMotion.homeCover(overview.homeAway(distance), distance, reducedMotion)
                                    translationY = dy * k
                                    scaleX = scale
                                    scaleY = scale
                                    alpha = a
                                } else if (isFocused) {
                                    // A finger lifting the cover (a rubber band under the row's edge, fading near its cap), or Down's nudge
                                    // on a game without an overview. Opening, the card stays where the finger left it until the overview's
                                    // cover has taken its place (OverviewController.coverPlaced), then hides until the closing hands it back
                                    // (OverviewController.handedBack: it shows under the flying cover, which fades out over it)
                                    val drag = OverviewMotion.drag(lift, dragCap)
                                    val n = nudge.value
                                    translationY = (drag.lift + touchDemo.value) * k + Motion.CHEVRON_BUMP * k * (if (n < .5f) n * 2f else (1f - n) * 2f)
                                    scaleX = drag.scale / TILE_FOCUS_SCALE
                                    scaleY = drag.scale / TILE_FOCUS_SCALE
                                    alpha = if (overview.app != null && overview.coverPlaced && !overview.handedBack) 0f else drag.alpha
                                    // Each draw call fades by itself: an offscreen layer would cut the cover's focus growth, ring and glow at
                                    // the item's bounds
                                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                                }
                            }
                            .then(
                                if (isFocused && hasOverview(app)) Modifier.pointerInput(app.id, dragCap) {
                                    // Swiping the focused cover up opens its overview: it follows the finger on a rubber band, then flies on
                                    // from there at the speed it had. A finger's alone: a mouse, a trackpad and their scrolling never open it
                                    var travel = 0f
                                    val tracker = VelocityTracker()
                                    detectTouchVerticalDrag(
                                        onDragStart = {
                                            travel = 0f
                                            tracker.resetTracking()
                                            liftBack[0]?.cancel()
                                        },
                                        onDragEnd = {
                                            if (lift <= -OverviewMotion.DRAG_OPENS) {
                                                openOverview(app, tracker.calculateVelocity().y * OverviewMotion.dragSlope(lift, dragCap))
                                            }
                                            if (overview.app == null) settleLift()
                                        },
                                        onDragCancel = { settleLift() },
                                    ) { change, amount ->
                                        travel += amount
                                        tracker.addPosition(change.uptimeMillis, Offset(0f, travel))
                                        if (travel < 0f || lift < 0f) {
                                            change.consume()
                                            lift = travel.coerceAtMost(0f) / k
                                        }
                                    }
                                } else Modifier
                            ),
                    ) {
                        // The cover's picture is the blur source of the glass on it: its badges and the "Game info" chip. None on a TV:
                        // the glass is its tint there (a blur per cover cost the TV's GPU every frame of a move, docs/gui/PERFORMANCE.md)
                        // The focused cover's placeholder title rises clear of its "Game info" chip (CoverChipClear)
                        // (the focused cover grows about its centre, the first, wide one about its right edge's middle: GameTile's origin)
                        val chip = if (isFocused) remember(i == 0) { com.limelight.shell.ui.CoverChip(GAME_INFO_CHIP_BOTTOM, TILE_FOCUS_SCALE, if (i == 0) 1f else .5f) } else null
                        CompositionLocalProvider(LocalCoverArt provides (if (tv) null else remember { HazeState() }), com.limelight.shell.ui.LocalCoverChip provides chip) {
                            tile(i, app, isFocused)
                            // "Game info" on the focused cover's lower edge: it never covers the hint bar's library note below the row
                            if (isFocused) GameInfoHint(
                                visible = hasOverview(app) && overview.app == null && !com.limelight.shell.ui.HoldPace.holding,
                                progress = { (-lift / OverviewMotion.DRAG_OPENS).coerceIn(0f, 1f) },
                                onOpen = { openOverview(app) },
                                // Above the cover, which a focus look lifts to z 1 (focusEffects)
                                modifier = Modifier.align(Alignment.BottomCenter).zIndex(2f),
                                chip = chip,
                            )
                        }
                    }
                }
            }
        }
        OverviewLayer(overview) { shown ->
            val cover = rememberCardImage(pc, shown) ?: tilePictures[shown.id]
            GameOverview(
                overview, pc, shown, library.apps, cover, appArt(pc, shown), cardLayer,
                playtime = rememberPlaytime(profileStore, pc.uuid, shown.id, resumes), resumes = resumes, reducedMotion = appearance.reducedMotion,
                dashboardBlur = appearance.heroBlur, heroOpacity = if (appearance.heroBackground) appearance.heroOpacity / 100f else 0f,
                onPlay = {
                    // As A on the card: another game running on the PC offers the choices (quit it, go back to it) first
                    if (running != null && running.id != shown.id) {
                        feedback.play(Cue.MENU_OPEN)
                        val key = homeKey(pc, shown)
                        val art = appArt(pc, shown)
                        val matching = appearance.matchGameColors && !appearance.materialYou
                        val menu = gameMenu(
                            res, pc, shown, shown.id in library.hidden, running, cover, actions, onHide,
                            lastPlayed = apps.indexOf(shown) == 0 && library.lastPlayed == shown.id, custom = shown.id in customGames,
                            tint = { gameHeaderTint(matching, true, HeroBitmaps.coverKnown(key), HeroBitmaps.coverHues(key), art.hue) },
                            onArtwork = { shell.navigate(Screen.Artwork(pc, shown)) },
                            onSettings = { shell.navigate(Screen.GameSettings(pc, shown)) },
                            onMetadata = { onMetadata(pc, shown) },
                        )
                        shell.openLayer(Layer.Context(menu, tracker.bounds()), tracker)
                    } else actions.start(pc, shown, cover)
                },
                onSettings = { shell.navigate(Screen.GameSettings(pc, shown)) },
                onJump = jumpTo,
                onLeaving = overviewLeaving,
                coverArt = { app, modifier -> CardArt(pc, app, modifier) },
            )
        }
    } }
}

/** The overview over the dashboard while one is open; reading [OverviewController.app] here, its opening and closing recompose only this. */
@Composable
private fun OverviewLayer(overview: OverviewController, content: @Composable (App) -> Unit) {
    overview.app?.let { content(it) }
}

/** How long the previous game background stays while the focused game's picture is still decoding (HeroBitmaps, ArtDecode.hero). */
private const val HERO_PICTURE_WAIT_MS = 600L

/** A TV's blurred game background for [id], made on the hero thread unless it is cached already (HeroBitmaps); a sharp one ([blur] 0) needs none. */
private suspend fun tvHeroBlur(id: String, picture: androidx.compose.ui.graphics.ImageBitmap, blur: Int, area: com.limelight.shell.ui.HeroArea) {
    if (com.limelight.shell.ui.HeroBitmaps.cached(id, picture, blur, area) != null) return
    kotlinx.coroutines.withContext(com.limelight.shell.data.ArtDecode.hero) { com.limelight.shell.ui.HeroBitmaps.render(id, picture, blur, area) }
}

/** A compact stage: the room above the row's covers for the focus scale, the ring, the pulse and the glow (the scroll area would cut them). */
private const val COMPACT_ROW_PAD = Compact.MARGIN

/**
 * The size of the covers and where the row starts, stage pixels: a cover is [scale] times the prototype's 300 x 450 (the wide first one
 * [HomeCompact.WIDE], so it keeps its ratio too), its gap and corner scale with it, and [start] is the first cover's left edge.
 * Everywhere but on a compact stage the scale is 1 and the start 150, which are the prototype's numbers.
 */
internal class CoverGeometry(val scale: Float, val start: Float) {
    val tile = HomeCompact.TILE * scale
    val height = HomeCompact.COVER_HEIGHT * scale
    /** Between two covers: [HomeCompact.COVER]'s 46 scaled, at least the focus rule's for covers that size ([HomeCompact.coverGap]). */
    val gap = HomeCompact.coverGap(scale)
    val wide = HomeCompact.WIDE * scale
    val corner = 26f * scale

    /**
     * The right margin at the end of the row, mirroring the start: the focused wide first cover grows only to
     * the left (so it never covers its neighbour), which brings its left edge closer to the screen's edge,
     * while the other covers grow evenly. So the last cover, focused, is as far from the right edge as the
     * first game, focused, is from the left one (about 97 px at the prototype's size). Reads [HomeCompact.FOCUS_SCALE] itself: this
     * file's [TILE_FOCUS_SCALE] is declared after [StandardCovers] and still 0 while that is built (it made the end 988 px wide).
     */
    val endPadding = start - wide * (HomeCompact.FOCUS_SCALE - 1f) + tile * (HomeCompact.FOCUS_SCALE - 1f) / 2f

    /** Where item [index] starts in the row, from the start of its content (stage pixels). */
    fun itemStart(index: Int): Float = if (index == 0) 0f else wide + gap + (index - 1) * (tile + gap)
}

/** The prototype's covers: a compact stage has its own ([HomeCompact]). */
internal val StandardCovers = CoverGeometry(1f, 150f)

/** The room under the standard row's covers: the focused cover's glow (about 110 px under a 450 px cover) is never cut. */
private const val STANDARD_ROW_BOTTOM = 110f

/** A wrap round the row glides over the last this many covers (the rest is a quick jump). */
private const val WRAP_GLIDE_ITEMS = 12

/** How much a cover grows when focused (focusEffects' default, [HomeCompact.COVER]'s look). */
private val TILE_FOCUS_SCALE = HomeCompact.FOCUS_SCALE

/**
 * Where Home's first-use hint aims: the focused cover laid out at [laid] (its item's box, none of its own layers applied, as
 * [com.limelight.shell.ui.hintLift] reports it) where it comes to rest ([shift]: what the row still glides) and grown by the focus scale
 * once ([first]: the wide first cover grows about its right edge). Never a box that already holds the scale: grown twice, the aim lands
 * left of the cover (DELOS for Apple's light band left of the cover, 2026-12-18).
 */
internal fun homeHintAim(laid: androidx.compose.ui.geometry.Rect, shift: Float, first: Boolean): androidx.compose.ui.geometry.Rect =
    OverviewMotion.card(laid, shift, first, TILE_FOCUS_SCALE)

/**
 * The ids of [apps] with custom per-game settings in the current profile ([GameSettingsStore.customAppIds]), recomputed when the
 * profile switches or any of the profile's stored settings change (the per-game screen writing or resetting an override).
 */
@Composable
private fun rememberCustomGames(profileStore: ProfileStore, pc: Pc, apps: List<App>): Set<Int> {
    val profiles by profileStore.profiles.collectAsState()
    var version by remember(pc.uuid, profiles.currentId) { mutableIntStateOf(0) }
    DisposableEffect(pc.uuid, profiles.currentId) {
        val base = profileStore.settings()
        val listener = com.limelight.shell.platform.OnSharedPreferenceChangeListener { _, _ -> version++ }
        base.registerOnSharedPreferenceChangeListener(listener)
        onDispose { base.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return remember(pc.uuid, profiles.currentId, apps, version) {
        GameSettingsStore.customAppIds(profileStore.settings().all, pc.uuid, apps.map { it.id })
    }
}

/** The badge on a cover's top-left corner. */
enum class TileBadge(val icon: String, @StringRes val label: Int) {
    RUNNING(Symbols.RUNNING, R.string.home_badge_running),
    LAST_PLAYED(Symbols.HISTORY, R.string.home_badge_last_played),
}

/**
 * The context menu of a game, depending on what runs on the PC: this game (resume / quit), another
 * game (quit that one and start this one, or go back to it) or nothing (start). No confirmation
 * dialogs: choosing "Quit" in this menu is the confirmation.
 */
private fun gameMenu(
    res: ShellText,
    pc: Pc, app: App, hidden: Boolean, running: App?, image: ImageBitmap?, actions: GameActions, onHide: (App, Boolean) -> Unit,
    /** The facts the header states under the game's name. */
    lastPlayed: Boolean,
    custom: Boolean,
    /** The icon color of the header: the game's main color. */
    tint: () -> HeaderTint,
    /** Opens the artwork screen. */
    onArtwork: () -> Unit,
    onSettings: () -> Unit,
    onMetadata: () -> Unit,
) =
    ContextMenu(
        app.name,
        header = gameMenuHeader(res, app, hidden, running, tint, lastPlayed, custom),
        items = buildList {
            when {
                app.running -> {
                    add(MenuItem(Symbols.RESUME, res.getString(R.string.home_menu_resume)) { actions.start(pc, app, image) })
                    add(MenuItem(Symbols.POWER_SETTINGS_NEW, res.getString(R.string.home_menu_quit), danger = true) { actions.quit(pc, app) })
                }
                running != null -> {
                    add(MenuItem(Symbols.SWAP_GAME, res.getString(R.string.home_menu_quit_and_start, running.name), danger = true) { actions.quitAndStart(pc, running, app, image) })
                    add(MenuItem(Symbols.RESUME, res.getString(R.string.home_menu_resume_other, running.name)) { actions.start(pc, running, null) })
                }
                else -> add(MenuItem(Symbols.PLAY_ARROW, res.getString(R.string.home_menu_start)) { actions.start(pc, app, image) })
            }
            if (BundledArtwork.kind(app) == null) {
                add(MenuItem(Symbols.PHOTO_LIBRARY, res.getString(R.string.home_menu_artwork), action = onArtwork))
                add(MenuItem(Symbols.METADATA, res.getString(R.string.home_menu_metadata), action = onMetadata))
            }
            add(MenuItem(Symbols.SETTINGS, res.getString(R.string.home_menu_settings), action = onSettings))
            add(
                if (hidden) MenuItem(Symbols.VISIBILITY, res.getString(R.string.home_menu_show)) { onHide(app, false) }
                else MenuItem(Symbols.VISIBILITY_OFF, res.getString(R.string.home_menu_hide)) { onHide(app, true) }
            )
        },
    )

/** The game menu's header: an icon in the game's main color, whether it runs, and what else is worth a line (last played, custom settings, another game running, hidden). */
private fun gameMenuHeader(res: ShellText, app: App, hidden: Boolean, running: App?, tint: () -> HeaderTint, lastPlayed: Boolean, custom: Boolean): MenuHeader {
    val other = running?.takeIf { it.id != app.id }
    return MenuHeader(
        status = res.getString(if (app.running) R.string.home_header_running else R.string.home_header_game),
        tint = tint,
        running = app.running,
        meta = listOfNotNull(
            res.getString(R.string.home_header_last_played).takeIf { lastPlayed },
            other?.let { res.getString(R.string.home_header_other_running, it.name) },
            res.getString(R.string.home_header_custom).takeIf { custom },
            res.getString(R.string.home_header_hidden).takeIf { hidden },
        ).reduceOrNull { facts, next -> res.getString(R.string.home_meta_join, facts, next) },
    )
}

/**
 * The [focused] game's info block ([GameInfo]: title, pills, streaming time) one frame behind the focus: a move's first frame then
 * recomposes only the two covers and starts the row's glide, and the block's text and pills are laid out in the next; a TV's run of
 * fast steps lays it out once it pauses ([Motion.infoHold]). While a held direction runs through the row ([HoldPace.holding]) quiet bars
 * stand in its place and nothing of the games passed is laid out; the released one enters. In a composable of its own, so its change does
 * not recompose the library (docs/gui/PERFORMANCE.md).
 */
@Composable
private fun FocusedGameInfo(
    pc: Pc, focused: App, apps: List<App>, profileStore: ProfileStore, home: HomeCompactLayout?, standard: StandardInfo, resumes: Int,
    modifier: Modifier, reducedMotion: Boolean, matchGameColors: Boolean, overview: OverviewController, titleProbe: TitleProbe, heroOpacity: Float,
) {
    val tv = com.limelight.shell.ui.rememberTv()
    var shown by remember(pc.uuid) { mutableStateOf(focused) }
    val lastStep = remember { longArrayOf(Long.MIN_VALUE / 2) }
    val running = com.limelight.shell.ui.HoldPace.holding
    var passing by remember(pc.uuid) { mutableStateOf(false) }
    LaunchedEffect(focused, running) {
        if (running) {
            if (shown != focused) passing = true
            return@LaunchedEffect
        }
        if (passing) {
            shown = focused
            passing = false
            return@LaunchedEffect
        }
        val now = com.limelight.shell.platform.SystemClock.uptimeMillis()
        val hold = Motion.infoHold(now - lastStep[0], tv)
        lastStep[0] = now
        if (shown == focused) return@LaunchedEffect
        if (hold > 0L) delay(hold) else withFrameNanos { }
        shown = focused
    }
    // The game's streaming time (docs/GUI.md): the stat block is always there, an app never streamed shows 0 hours and Never
    GameInfo(pc, shown, remember(apps, shown) { apps.indexOf(shown) }, home, standard, rememberPlaytime(profileStore, pc.uuid, shown.id, resumes), resumes,
        modifier, reducedMotion, matchGameColors, overview, titleProbe, heroOpacity, passing)
}

/** Home's info block while the focus runs past the games ([com.limelight.shell.ui.heldBlocks]): the title, the info row, the description and a tablet's right column. */
private object HeldInfo {
    val TITLE = listOf(HeldBar(0f, 0f, 420f, 72f, 20f))
    val INFO = listOf(HeldBar(0f, 0f, 330f, 36f, 14f), HeldBar(370f, 0f, 110f, 36f), HeldBar(494f, 0f, 190f, 36f), HeldBar(698f, 0f, 260f, 36f))
    val ABOUT = listOf(HeldBar(0f, -30f, 1100f, 22f), HeldBar(0f, 12f, 1020f, 22f), HeldBar(0f, 54f, 640f, 22f))
    val DETAILS = listOf(HeldBar(0f, -110f, 90f, 90f), HeldBar(120f, -110f, 90f, 90f), HeldBar(0f, 80f, 560f, 220f, 28f))
}

@Composable
private fun GameInfo(
    pc: Pc, app: App, index: Int, home: HomeCompactLayout?, standard: StandardInfo, playtime: Playtime, resumes: Int,
    modifier: Modifier, reducedMotion: Boolean, matchGameColors: Boolean, overview: OverviewController, titleProbe: TitleProbe,
    heroOpacity: Float = 0f, passing: Boolean = false,
) {
    val k = LocalStage.current.dpPerPx * LocalDensity.current.density
    // Which way the title and the info row slide as the game changes ([index]: its cover's place in the row): along the focus's move,
    // not with reduced motion or on a TV (Motion.infoTravel)
    val tv = com.limelight.shell.ui.rememberTv()
    val lastIndex = remember { intArrayOf(index) }
    val travel = remember(homeKey(pc, app)) {
        Motion.infoTravel(lastIndex[0], index, slides = !reducedMotion && !tv).also { lastIndex[0] = index }
    }
    // While the game overview is open the title is the one in its header and the info row has gone away. A text title flies there
    // (the overview's Title); a logo fades out here while the header's fades in at its own place, and back (OverviewMotion.logoLeaving)
    val titleShown = Modifier.graphicsLayer { alpha = if (overview.app != null) 0f else 1f }
    val logoShown = Modifier.graphicsLayer {
        alpha = when {
            overview.app == null -> 1f
            overview.reduced -> 0f
            overview.opening -> OverviewMotion.logoLeaving(overview.clock.value, opening = true)
            // From where an interrupted opening left it
            overview.closing -> max(
                OverviewMotion.logoArriving(overview.clock.value, opening = false),
                OverviewMotion.logoLeaving(overview.interruptedAt, opening = true),
            )
            else -> 0f
        }
    }
    val infoRise = Modifier.graphicsLayer {
        if (overview.app != null) {
            val (dy, a) = OverviewMotion.homeInfo(overview.homeAway(0), reducedMotion)
            translationY = dy * k
            alpha = a
            // Without an offscreen layer, which would cut the capitals and shadows that reach past the row
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }
    }
    val colors = LocalDelosColors.current
    // A compact stage shows the title smaller in a shorter box ([home] says how tall); the title box is centred between the status bar and the info row
    val stage = LocalStage.current
    val compact = home != null
    val titleBox = home?.titleBox ?: standard.titleBox
    // The logo keeps 10 px of air above and below in its box, 4 in a box that is only as tall as the title
    val logoPad = if (home != null && home.titleBox < 100f) 4f else HomeStandard.LOGO_PAD
    val titleGap = home?.titleGap ?: standard.titleGap
    val logoHeight = titleBox - 2f * logoPad
    val logoWidth = if (compact) minOf(HomeStandard.TITLE_MAX_BESIDE, stage.stageWidth - 2f * Compact.SIDE) else HomeStandard.TITLE_MAX_BESIDE
    // B+ (owner, 2026-12-15; HomeStandard): the title and, beside it, the info row's two-line form; U2 centres the title's ink on a box
    // that is only as tall as the full-size title needs
    val beside = !compact && standard.beside
    val inkCentred = !compact && standard.inkCentred
    // One face of one game's title (the logo, the name or the kept space); [leaving]: one on its way out ([leave] its look), which no
    // longer feeds the overview's title flight
    val titleFaceOf: @Composable (shown: App, face: TitleFaceShown, leaving: Boolean, leave: Modifier) -> Unit = { shown, face, leaving, leave ->
        val logoImage = face.image
        // The SteamGridDB logo stands in for the icon and the name
        if (logoImage != null) Box(leave.height(titleBox.px).then(logoShown).padding(vertical = logoPad.px), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.gameTitleEntrance(homeKey(pc, shown), logoImage, reducedMotion, travel)) {
                Image(
                    logoImage, contentDescription = shown.name, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
                    modifier = Modifier.height(logoHeight.px).widthIn(max = logoWidth.px).onGloballyPositioned {
                        // The overview's header logo takes over from here (crossfading) only when it is a logo too
                        if (!leaving) {
                            titleProbe.coordinates = it
                            titleProbe.fontSize = null
                        }
                    },
                )
                // The chosen animated logo plays over its first frame, fitted into the same box (start-aligned like the still)
                val artwork = LocalArtwork.current
                val animatedArt = LocalDashboardArt.current
                val animation by rememberAnimatedArtwork(artwork, pc, shown, ArtKind.LOGO)
                if (animatedArt != null && animation != null) {
                    val k = LocalStage.current.dpPerPx * LocalDensity.current.density
                    AnimatedArtLayer(
                        animation, animatedArt.motionOn, animatedArt.ticker, (logoWidth * k).roundToInt(), (logoHeight * k).roundToInt(),
                        Modifier.matchParentSize(), fit = true, alignX = 0f, stamp = artwork.version.intValue,
                    )
                }
            }
        // The title is centred in its box like a logo
        } else if (face.face == TitleFace.NAME) Row(leave.height(titleBox.px).then(titleShown), verticalAlignment = Alignment.CenterVertically) {
            val size = HomeStandard.titleSize(shown.name, compact)
            // The line is taller than the ink: lifted by this, the ink is centred on the box
            val inkLift = Modifier.wrapContentHeight(unbounded = true).offset(y = (-HomeStandard.TITLE_INK_SHIFT * size).px)
            BasicText(
                shown.name,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    // The color of the game background (its main hue once rendered), else the game's own
                    brush = Brush.verticalGradient(.25f to colors.text, 1f to hsl(HeroBitmaps.hue(homeKey(pc, shown)) ?: appArt(pc, shown).hue2, 70f, 58f)),
                    fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = size.tpx, letterSpacing = (-.01).em,
                ),
                // A compact stage's box may be lower than the line of the title: the line is centred on it, not cut to it. Beside the info
                // row (B+) and in a box only as tall as the title needs (U2) the title's ink is centred on the box; beside, the title is at
                // most a logo's width
                modifier = Modifier
                    .then(
                        when {
                            beside -> Modifier.widthIn(max = logoWidth.px).then(inkLift)
                            compact -> Modifier.padding(end = Compact.SIDE.px).wrapContentHeight(unbounded = true)
                            inkCentred -> Modifier.padding(end = (HomeStandard.SIDE + stage.frame.right).px).then(inkLift)
                            else -> Modifier.padding(end = (HomeStandard.SIDE + stage.frame.right).px)
                        }
                    )
                    .onGloballyPositioned {
                        if (!leaving) {
                            titleProbe.coordinates = it
                            titleProbe.fontSize = size.toFloat()
                        }
                    }
                    .gameTitleEntrance(homeKey(pc, shown), null, reducedMotion, travel),
            )
        } else Box(leave.height(titleBox.px)) // Keep the title space while the logo lookup is pending.
    }
    // One game's title; [leaving]: the previous game's, on its way out. Its face changes with a crossfade (M1; Apple `TitleFace`): the old
    // face fades out over FADE on Ease, taking no room, while the new one makes its entrance; a renewed logo keeps the face and is
    // swapped in place
    val titleOf: @Composable (shown: App, leaving: Boolean) -> Unit = { shown, leaving ->
        val logo by rememberArtworkResult(LocalArtwork.current, pc, shown, ArtKind.LOGO)
        LeavingContent(TitleFaceShown(TitleFace.of(logo.image != null, logo.resolved), logo.image), { it.face }, Motion.FADE, 0) { face, out, _ ->
            val faceLeave = if (out == null) Modifier else Modifier.noRoom().graphicsLayer {
                alpha = Motion.faceLeave(out())
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            titleFaceOf(shown, face, leaving || out != null, faceLeave)
        }
    }
    // On a TV the next game takes the old one's place: the title and the info row are swapped in the same nodes and fade in, without the old
    // content composed, laid out and drawn beside them on its way out (docs/gui/PERFORMANCE.md)
    val arrival = if (tv) remember(homeKey(pc, app)) { Animatable(0f) } else null
    if (arrival != null) LaunchedEffect(arrival) { arrival.animateTo(1f, tween(Motion.FADE, easing = Motion.Ease)) }
    // Another game (M1): the old title leaves the way the info row's old content does (Motion.infoLeave: out over INFO_OUT, sliding
    // INFO_SLIDE against the move it left with), over the place of the new one, which enters (gameTitleEntrance); it takes no room, so
    // nothing beside or under it moves. Its composition moves into the leaving place, so it keeps its logo to the end, and quick moves
    // let every old title fade to its end
    val title: @Composable () -> Unit = {
        // The name's or logo's own width does not cut the bar
        Box(Modifier.widthIn(min = minOf(420f, logoWidth).px).heldBlocks(passing, HeldInfo.TITLE, reducedMotion)) {
        if (tv) key(homeKey(pc, app)) { titleOf(app, false) } else LeavingContent(app, { homeKey(pc, it) }, Motion.INFO_OUT, travel) { shown, out, leftWith ->
            Box(
                if (out == null) Modifier
                else Modifier.noRoom().graphicsLayer {
                    val look = Motion.infoLeave(out(), leftWith)
                    alpha = look.alpha
                    translationX = look.dx * k
                    // Drawn without a layer of its own: the logo and the text's gradient are not cut to the zero-size box
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                },
            ) { titleOf(shown, out != null) }
        }
        }
    }
    // The info row of one game; [badgesX] / [drives]: InfoBar
    val infoOf: @Composable (app: App, playtime: Playtime, above: Boolean, badgesX: InfoGlide, drives: Boolean) -> Unit = { app, playtime, above, badgesX, drives ->
        val metadata = LocalGameMetadata.current.entry(pc, app).data
        // Metadata that arrives while the game is shown: its badges fade in like the info change's arriving half (M1); a game shown with
        // its metadata already there has them at once
        val late = remember(homeKey(pc, app)) { if (metadata == null) Animatable(0f) else null }
        if (late != null && metadata != null) LaunchedEffect(late) { late.animateTo(1f, tween(Motion.FADE, Motion.INFO_IN_DELAY, Motion.Ease)) }
        val badgesAlpha: (() -> Float)? = if (late != null && metadata != null) ({ late.value }) else null
        // Up to two genres and two themes: Steam's user tags when the game has them, else IGDB's lists (the filter
        // still offers every IGDB genre and theme); the facts come first
        val genres = remember(metadata) {
            topGenres(metadata?.candidate?.genres.orEmpty().filter { it.name.isNotBlank() }, metadata?.steamTags.orEmpty())
        }
        val themes = remember(metadata) {
            topThemes(metadata?.candidate?.themes.orEmpty().filter { it.name.isNotBlank() }, metadata?.steamTags.orEmpty())
        }
        // The colors of the animated background: the cover's, the game background's while those are unknown
        val gameColors = if (matchGameColors) HeroBitmaps.gameColors(homeKey(pc, app)) else null
        val hdrKind = hdrBadgeKind(metadata)
        val completion = metadata?.completion?.takeIf { it.seconds > 0 }
        val virtualDisplay = BundledArtwork.kind(app) == BundledArtwork.Kind.DESKTOP && pc.details.vDisplaySupported
        val hasTags = genres.isNotEmpty() || themes.isNotEmpty()
        val hasFacts = app.running || hdrKind != null || completion != null || virtualDisplay
        // The info row (docs/GUI.md, "Streaming time"): the badges, scrolling when they do not fit, and the stat block at its right end
        CompositionLocalProvider(LocalDelosColors provides legibleHeader(colors, heroOpacity)) { InfoBar(
            homeKey(pc, app), playtime, resumes,
            above = above,
            hasFacts = hasFacts,
            hasTags = hasTags,
            tags = {
                if (genres.isNotEmpty()) GenrePill(genres, gameColors)
                if (themes.isNotEmpty()) ThemePill(themes, gameColors)
            },
            badgesX = badgesX,
            drives = drives,
            badgesAlpha = badgesAlpha,
        ) {
            if (app.running) Chip(Symbols.RUNNING, stringResource(R.string.home_chip_running_on, pc.name))
            when (hdrKind) {
                NativeHdr.HDR -> NativeHdrChip()
                NativeHdr.SDR -> Chip(Symbols.SDR, "SDR")
                NativeHdr.UNKNOWN -> Chip(Symbols.HDR_UNKNOWN, stringResource(R.string.metadata_hdr_unverified))
                null -> Unit
            }
            if (completion != null) Chip(Symbols.COMPLETION_TIME, stringResource(R.string.home_chip_hltb, completionText(textResources(), completion.seconds)))
            if (virtualDisplay) Chip(Symbols.SCREEN_SHARE, stringResource(R.string.home_chip_virtual_display))
        } }
    }
    // Another game (owner, 2026-12-15; prototype build/home-info-proto): the streaming time and the badges fade through (Motion.INFO_OUT,
    // INFO_IN_DELAY, FADE) and slide Motion.INFO_SLIDE along the move ([travel]): the old row out the way the covers go, the new one in
    // from the other side in step with the title (its curve and time, Motion.TitleEase, TITLE_IN); the badges glide to their new x on the
    // geometry spring; with reduced motion they only fade, on a TV they fade in on their place ([arrival])
    val badgesX = rememberInfoGlide(animate = !reducedMotion && !tv)
    val info: @Composable (above: Boolean, infoModifier: Modifier) -> Unit = { above, place ->
        val infoModifier = place.heldBlocks(passing, HeldInfo.INFO, reducedMotion)
        if (arrival != null) Box(infoRise.then(infoModifier).staggerEntrance().graphicsLayer {
            alpha = arrival.value
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }) { infoOf(app, playtime, above, badgesX, true) } else FadeThrough(
            targetState = ShownInfo(app, playtime),
            // Home's entrance (M1): it rises in with the first covers
            modifier = infoRise.then(infoModifier).staggerEntrance(),
            travel = { _, _ -> travel },
            contentKey = { homeKey(pc, it.app) },
            label = "homeInfo",
        ) { shown ->
            infoOf(shown.app, shown.playtime, above, badgesX, transition.targetState == EnterExitState.Visible)
        }
    }
    // B+: the title box's width glides with the game, carrying the info row beside it (not with reduced motion or on a TV)
    val titleWidth = rememberInfoGlide(animate = beside && !reducedMotion && !tv)
    val tablet = if (compact) null else standard.tablet
    if (tablet != null) {
        // A tablet (variant A, HomeStandard.tablet): the title, the info row and the description in the left column, the ratings and the facts
        // in the right one, both centred on the band above the grown covers. Both enter with Home (M1) and fade through with the game along
        // the move; details that arrive while the game is shown fade in (the fade alone), as does a box a game has and the last did not
        val details = LocalGameMetadata.current.entry(pc, app).data?.details
        val shownDetails = TabletDetails(app, details)
        // The columns' heights glide to the new content on the geometry spring, so the band's centring never jumps (not with reduced motion)
        val detailsSize = if (reducedMotion) null else SizeTransform(clip = false) { _, _ ->
            spring(Motion.GEO_DAMPING, Motion.GEO_STIFFNESS, IntSize.VisibilityThreshold)
        }
        val detailsTravel: (TabletDetails, TabletDetails) -> Int = { from, to -> if (homeKey(pc, from.app) == homeKey(pc, to.app)) 0 else travel }
        val detailsKey: (TabletDetails) -> Any = { homeKey(pc, it.app) to (it.details != null) }
        val settled = if (tv) rememberSettledDetails(shownDetails, detailsKey) else null
        Row(modifier.padding(end = (HomeStandard.SIDE + stage.frame.right).px).height(tablet.band.px), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(tablet.column.px)) {
                title()
                Spacer(Modifier.height(titleGap.px))
                info(false, Modifier.fillMaxWidth())
                @Composable
                fun about(shown: TabletDetails) {
                    val summary = shown.details?.summary
                    if (summary != null) BasicText(
                        summary, Modifier.padding(top = HomeStandard.TABLET_GAP.px), maxLines = tablet.lines, overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = HomeStandard.ABOUT_SIZE.tpx, lineHeight = 1.5.em,
                            shadow = if (colors.dark) com.limelight.shell.ui.textShadow(.55f, 2f, 8f, k) else null),
                    )
                }
                // On a TV the description's place is always as high as its lines, so the title and the info row stand still
                if (settled != null) Box(infoRise.height((HomeStandard.TABLET_GAP + tablet.lines * HomeStandard.ABOUT_LINE).px).fillMaxWidth().staggerEntrance()
                    .heldBlocks(passing, HeldInfo.ABOUT, reducedMotion).graphicsLayer { alpha = settled.alpha(detailsKey(shownDetails)) }) { about(settled.about) }
                else FadeThrough(
                    targetState = shownDetails, modifier = infoRise.staggerEntrance().heldBlocks(passing, HeldInfo.ABOUT, reducedMotion), travel = detailsTravel, size = detailsSize,
                    contentKey = detailsKey, label = "homeAbout",
                ) { about(it) }
            }
            Spacer(Modifier.weight(1f))
            @Composable
            fun right(shown: TabletDetails) {
                // The ratings' and the facts' grey labels stay legible over the game background under them (Legibility)
                val legible = legibleOverHero(colors, stage, tablet, heroOpacity)
                shown.details?.let { CompositionLocalProvider(LocalDelosColors provides legible) { HomeTabletDetails(it, tablet.band, reducedMotion || tv) } }
            }
            if (settled != null) Box(infoRise.width(tablet.details.px).staggerEntrance().heldBlocks(passing, HeldInfo.DETAILS, reducedMotion)
                .graphicsLayer { alpha = settled.alpha(detailsKey(shownDetails)) }) { right(settled.right) }
            else FadeThrough(
                targetState = shownDetails, modifier = infoRise.width(tablet.details.px).staggerEntrance().heldBlocks(passing, HeldInfo.DETAILS, reducedMotion), travel = detailsTravel, size = detailsSize,
                contentKey = detailsKey, label = "homeDetails",
            ) { right(it) }
        }
    } else if (beside) {
        // The badges take the room up to the covers' end margin (they scroll where they do not fit, BadgesFit)
        Row(modifier.padding(end = (HomeStandard.SIDE + stage.frame.right).px), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.glideWidth(titleWidth)) { title() }
            Spacer(Modifier.width(HomeStandard.BESIDE_GAP.px))
            info(true, Modifier.weight(1f, fill = false))
        }
    } else Column(modifier) {
        title()
        Spacer(Modifier.height(titleGap.px))
        info(home?.blockAbove ?: false, Modifier.widthIn(max = (if (compact) stage.stageWidth - 2f * Compact.SIDE else 1620f).px))
    }
}

/**
 * [colors] with the dim text ([DelosColors.text3]) as legible as [Legibility] asks over the game background where a tablet home's right
 * column lies; [colors] itself before the background is measured or without one.
 */
@Composable
private fun legibleOverHero(colors: DelosColors, stage: StageMetrics, tablet: HomeTablet, heroOpacity: Float): DelosColors {
    val right = stage.stageWidth - HomeStandard.SIDE - stage.frame.right
    val background = heroLuminance(colors, stage, heroOpacity, right - tablet.details, tablet.bandTop, right, tablet.bandTop + tablet.band) ?: return colors
    return colors.copy(text3 = Legibility.toward(colors.text3, colors.text, background))
}

/**
 * [colors] for the light theme's small texts over the game background at the left of a screen's upper half (Home's info row, Game info's
 * header): the greys and the accent text move towards the text color as far as the background there needs. The dark theme keeps its colors:
 * its texts have a dark shadow there ([headerShadow]), which would only smudge dark text.
 */
@Composable
internal fun legibleHeader(colors: DelosColors, heroOpacity: Float): DelosColors {
    if (colors.dark) return colors
    val stage = LocalStage.current
    if (LocalShell.current.hero == null || heroOpacity <= 0f) return colors
    val background = heroLuminance(colors, stage, heroOpacity, 0f, stage.stageHeight * .1f, stage.stageWidth * .6f, stage.stageHeight * .55f)
        ?: (heroOpacity * UNMEASURED_HERO + (1f - heroOpacity) * colors.bg.luminance())
    return colors.overBackground(background)
}

/** The luminance taken for a game background that is not measured (yet): the colored placeholder of an app without artwork, a mid tone. */
private const val UNMEASURED_HERO = .2f

/** How bright the game background is in a rectangle of the stage, stage pixels ([HeroLuma] of the shown one, at [heroOpacity] over the theme color); null before it is measured or without one. */
@Composable
private fun heroLuminance(colors: DelosColors, stage: StageMetrics, heroOpacity: Float, left: Float, top: Float, right: Float, bottom: Float): Float? {
    val key = LocalShell.current.hero?.id ?: return null
    val luma = HeroBitmaps.luma(key) ?: return null
    if (heroOpacity <= 0f) return null
    val area = com.limelight.shell.ui.HeroArea.of(stage)
    // The hero area is the stage with a margin round it, centred on it
    val dx = (area.width - stage.stageWidth) / 2f
    val dy = (area.height - stage.stageHeight) / 2f
    return luma.over(
        (left + dx) / area.width, (top + dy) / area.height, (right + dx) / area.width, (bottom + dy) / area.height,
        under = colors.bg.luminance(), opacity = heroOpacity,
    )
}

/**
 * A tablet home's right column (variant A, [HomeTablet]): the critics' and players' rings and the age rating as Game info's header shows
 * them, their rings filling as the game comes in, and under them About's facts card with the rows that fit the [band] (stage px).
 */
@Composable
private fun HomeTabletDetails(details: com.limelight.shell.data.GameDetails, band: Float, reduced: Boolean) {
    val clock = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        val total = if (reduced) Motion.FADE else OverviewMotion.RATINGS_TOTAL
        clock.animateTo(total.toFloat(), tween(total, easing = androidx.compose.animation.core.LinearEasing))
    }
    val density = LocalDensity.current
    val gap = with(density) { HomeStandard.DETAILS_GAP.px.roundToPx() }
    val room = with(density) { band.px.roundToPx() }
    val least = with(density) { HomeStandard.FACTS_MIN.px.roundToPx() }
    androidx.compose.ui.layout.Layout(
        content = {
            HeaderRatings(details, clock::value, reduced, Modifier)
            FactsCard(details, Modifier)
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity)
        val ratings = measurables[0].measure(loose)
        val left = room - ratings.height - gap
        val facts = if (left < least) null else measurables.getOrNull(1)?.measure(loose.copy(minWidth = constraints.maxWidth, maxHeight = left))
        layout(constraints.maxWidth, if (facts == null) ratings.height else ratings.height + gap + facts.height) {
            ratings.place(0, 0)
            facts?.place(0, ratings.height + gap)
        }
    }
}

/** What Home's info row shows: one game and its streaming time (the row fades through when the game changes, not when the time does). */
private data class ShownInfo(val app: App, val playtime: Playtime)

/** What a tablet home's description and details column show: one game and its details once they are there (they fade in when they arrive). */
private data class TabletDetails(val app: App, val details: com.limelight.shell.data.GameDetails?)

/** What a TV's [about] and [right] columns show, in the same nodes for every game, and their fade ([rememberSettledDetails]). */
private class SettledDetails(first: TabletDetails, private val keyOf: (TabletDetails) -> Any) {
    var about by mutableStateOf(first)
    var right by mutableStateOf(first)
    val fade = Animatable(1f)

    /** Nothing while they still hold another game than [key]'s. */
    fun alpha(key: Any): Float = if (keyOf(about) == key && keyOf(right) == key) fade.value else 0f
}

/**
 * A TV's description and right column wait until the row has glided to the game ([TV_DETAILS_MS]), then take it one after the other in a
 * frame each and fade in: laid out while the row moved, beside the old game's on their way out, they made every tenth frame late
 * (docs/gui/PERFORMANCE.md, rule 20).
 */
@Composable
private fun rememberSettledDetails(shown: TabletDetails, keyOf: (TabletDetails) -> Any): SettledDetails {
    val settled = remember { SettledDetails(shown, keyOf) }
    LaunchedEffect(shown) {
        val other = keyOf(settled.right) != keyOf(shown) || keyOf(settled.about) != keyOf(shown)
        if (other) {
            settled.fade.snapTo(0f)
            delay(TV_DETAILS_MS)
        }
        settled.about = shown
        androidx.compose.runtime.withFrameNanos { }
        settled.right = shown
        androidx.compose.runtime.withFrameNanos { }
        settled.fade.animateTo(1f, tween(Motion.FADE))
    }
    return settled
}

private const val TV_DETAILS_MS = 260L

/** The dashboard's title where it was last laid out, text or logo, and the text's font size (null for a logo), for the overview's title flight. */
internal class TitleProbe {
    var coordinates: LayoutCoordinates? = null
    var fontSize: Float? = null
}

/** These coordinates' box in the window (the top-level layout's coordinates), with every layer's transform and no clipping. */
internal fun LayoutCoordinates.rootRect(): Rect {
    var top = this
    while (true) top = top.parentLayoutCoordinates ?: break
    return top.localBoundingBoxOf(this, clipBounds = false)
}

/**
 * The library card's image of [app], exactly as its cover in the row shows it: the user's SteamGridDB choice, else the default card art
 * (the automatic match, else the PC's box art); null while there is none (the placeholder art stands in). It is made for the [box] it is
 * drawn in, pixels ([com.limelight.shell.data.SmallPictures]); [titled]: a built-in cover with its title.
 */
@Composable
internal fun rememberCardImage(pc: Pc, app: App, box: IntSize, titled: Boolean = true): ImageBitmap? {
    val artwork = LocalArtwork.current
    val cover by rememberArtwork(artwork, pc, app, ArtKind.COVER, box, titled)
    val lookupResolved by rememberLookupResolved(artwork, pc, app)
    val source = tileArtSource(artwork.lookupExpected(app), lookupResolved, cover != null)
    val art by rememberBoxArtResult(LocalBoxArt.current, pc, app, box, whole = false, load = source == TileArtSource.BOX_ART)
    return cover ?: art.takeIf { source == TileArtSource.BOX_ART }?.run { drawn ?: image }
}

/** The same image whole, for what is drawn large or handed on. */
@Composable
internal fun rememberCardImage(pc: Pc, app: App): ImageBitmap? {
    val artwork = LocalArtwork.current
    val cover by rememberArtwork(artwork, pc, app, ArtKind.COVER)
    val lookupResolved by rememberLookupResolved(artwork, pc, app)
    val source = tileArtSource(artwork.lookupExpected(app), lookupResolved, cover != null)
    val box by rememberBoxArt(LocalBoxArt.current, pc, app, load = source == TileArtSource.BOX_ART)
    return cover ?: box.takeIf { source == TileArtSource.BOX_ART }
}

/**
 * A library card's art at any size: its image ([rememberCardImage]) or its placeholder art with the title. With [animated] (the screen's
 * animated artwork: whether it may play and its ticker) a chosen animated cover plays over its still first frame as the Home row's tile
 * does, decoded no bigger than the card.
 */
@Composable
internal fun CardArt(pc: Pc, app: App, modifier: Modifier, animated: DashboardArt? = null) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val k = LocalStage.current.dpPerPx * LocalDensity.current.density
        val image = rememberCardImage(pc, app, IntSize(constraints.maxWidth, constraints.maxHeight), CoverTitle.shown(constraints.maxWidth / k))
        if (image != null) {
            CoverImage(image, app.name, Modifier.fillMaxSize()) { null }
            if (animated == null) return@BoxWithConstraints
            val artwork = LocalArtwork.current
            val animation by rememberAnimatedArtwork(artwork, pc, app, ArtKind.COVER)
            if (animation != null) {
                AnimatedArtLayer(animation, animated.motionOn, animated.ticker, constraints.maxWidth, constraints.maxHeight, Modifier.fillMaxSize(),
                    stamp = artwork.version.intValue)
            }
        } else {
            val art = appArt(pc, app)
            PlaceholderArt(art.hue, art.hue2, art.icon, Modifier.fillMaxSize(), glyphSize = 220f, title = app.name, titleSize = 22f, titleInset = 16f, titleBottom = 16f, titleFit = true)
        }
    }
}

/**
 * The "Game info" chip on the focused cover's lower edge (docs/gui/GAME_INFO.md, "Game overview"), in the dark glass of the cover's
 * badges so it reads over any art, drawn for the input in use: the D-pad's down cap for a controller, the ↓ key for a keyboard, a small
 * arrow up for a finger (swipe the cover up), a clickable arrow down for a mouse. A finger or a mouse can tap or click it. It fades
 * out while the overview is open and for a game without one. A finger lifting the cover fills the arrow's chevrons ([progress]: 1 where
 * letting go opens the overview).
 */
@Composable
internal fun GameInfoHint(visible: Boolean, progress: () -> Float, onOpen: () -> Unit, modifier: Modifier, chip: com.limelight.shell.ui.CoverChip? = null) {
    val kind = ControllerGlyphs.kind
    val k = LocalStage.current.dpPerPx * LocalDensity.current.density
    val shown by animateFloatAsState(if (visible) 1f else 0f, tween(Motion.FADE, easing = Motion.Ease), label = "gameInfoHint")
    // The cover's placeholder title reads the chip's size and fade, and clears it (CoverChipClear)
    chip?.shown = { shown }
    val slide by animateFloatAsState(if (visible) 1f else 0f, tween(500, easing = EaseOut), label = "gameInfoHintSlide")
    val pointer = kind == InputKind.TOUCH || kind == InputKind.POINTER
    var hovered by remember { mutableStateOf(false) }
    Row(
        modifier
            .padding(bottom = GAME_INFO_CHIP_BOTTOM.px)
            .then(if (chip != null) Modifier.onSizeChanged { chip.width = it.width; chip.height = it.height } else Modifier)
            .graphicsLayer {
                alpha = shown
                translationY = 8f * k * (1f - slide)
            }
            .clip(CircleShape)
            .coverGlass(if (hovered) Color(0xC7050A14) else Color(0x8C050A14), GlassRole.CONTROL)
            .then(
                if (pointer && visible) Modifier
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.type == PointerEventType.Enter) hovered = true
                                if (event.type == PointerEventType.Exit) hovered = false
                            }
                        }
                    }
                    .pointerInput(Unit) { detectTapGestures { onOpen() } }
                else Modifier
            )
            .padding(start = 12.px, end = 18.px, top = 6.px, bottom = 6.px),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.px),
    ) {
        when (kind) {
            InputKind.CONTROLLER -> Bob(down = true, active = visible) { GlyphButton(Glyph.DPAD_DOWN, 32) }
            InputKind.KEYBOARD -> Bob(down = true, active = visible) { GlyphButton(Glyph.Cap(InputCap.ARROW_DOWN), 32) }
            InputKind.TOUCH -> SwipeUpCue(visible, progress)
            InputKind.POINTER -> Bob(down = true, active = visible) { Symbol(Symbols.EXPAND_MORE, 24.tpx, Color.White, filled = true) }
        }
        BasicText(
            stringResource(if (kind == InputKind.TOUCH) R.string.overview_swipe_up_game_info else R.string.overview_game_info),
            style = TextStyle(color = Color.White, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 18.tpx),
        )
    }
}

/**
 * A finger under two stacked upward chevrons (build/play-effect-proto/swipe-cue.html): each chevron rises 5 → -7 px and fades
 * .25 → 1 → .25 over 1.8 s ease-in-out, the upper one .18 s later. Drawn in one canvas whose clock runs only while it shows;
 * reduced motion keeps it still (the upper chevron at .6). A finger lifting the cover fills them from the bottom ([progress]): each
 * rises to its top, lights fully and grows bolder, the lower one over the first half, the upper one over the second.
 */
@Composable
private fun SwipeUpCue(visible: Boolean, progress: () -> Float) {
    val reduced = !com.limelight.shell.ui.LocalAmbientMotion.current
    val k = LocalStage.current.dpPerPx * LocalDensity.current.density
    val accent = LocalDelosColors.current.accent
    val clock = remember { Animatable(0f) }
    LaunchedEffect(visible, reduced) {
        clock.snapTo(0f)
        if (!visible || reduced) return@LaunchedEffect
        inEffectFrames { while (true) {
            clock.animateTo(SWIPE_CUE_MS.toFloat(), tween(SWIPE_CUE_MS, easing = androidx.compose.animation.core.LinearEasing))
            clock.snapTo(0f)
        } }
    }
    val rise = remember { CubicBezierEasing(.42f, 0f, .58f, 1f) }
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy((-4).px)) {
        Spacer(Modifier.size(26.px, 30.px).drawBehind {
            val arm = 9f * k
            val lifted = progress()
            for (i in 0..1) {
                // 45 % of the cycle up, the rest back down (CSS keyframes 0 / 45 / 100 % with ease-in-out per segment)
                val t = ((clock.value - i * 180f) / SWIPE_CUE_MS).let { it - kotlin.math.floor(it) }
                val p = if (reduced) .5f else if (t < .45f) rise.transform(t / .45f) else 1f - rise.transform((t - .45f) / .55f)
                val fill = (lifted * 2f - i).coerceIn(0f, 1f)
                val alpha = Motion.lerp(if (reduced) (if (i == 1) .6f else 1f) else .25f + .75f * p, 1f, fill)
                val dy = Motion.lerp(if (reduced) 0f else Motion.lerp(5f, -7f, p), -7f, fill) * k
                val stroke = Motion.lerp(3f, 4.5f, fill) * k
                val cy = (if (i == 0) 20f else 8f) * k + dy
                val cx = size.width / 2f
                val color = accent.copy(alpha = alpha)
                val tip = Offset(cx, cy - arm / 2f)
                drawLine(color, Offset(cx - arm, cy + arm / 2f), tip, stroke, androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(color, tip, Offset(cx + arm, cy + arm / 2f), stroke, androidx.compose.ui.graphics.StrokeCap.Round)
            }
        })
        Symbol(Symbols.TOUCH_APP, 24.tpx, Color.White, filled = true)
    }
}

private const val SWIPE_CUE_MS = 1800

/** The "Game info" chip's distance from the focused cover's lower edge (stage px). */
private const val GAME_INFO_CHIP_BOTTOM = 22f

/**
 * What Home's title box shows for one game (Apple `TitleFace`): its logo, its name, or nothing while the logo is looked for. A change
 * of face crossfades ([LeavingContent]); a renewed logo keeps the face and is swapped in place.
 */
internal enum class TitleFace {
    LOGO, NAME, PENDING;

    companion object {
        fun of(logo: Boolean, resolved: Boolean): TitleFace = if (logo) LOGO else if (resolved) NAME else PENDING
    }
}

/** One face of the title and its logo when it is one. */
internal data class TitleFaceShown(val face: TitleFace, val image: ImageBitmap?)

/**
 * What a [LeavingContent] shows: the current item and those on their way out, each with its own place ([serial]: a composition that
 * moves from current to leaving keeps its state) and, once leaving, the [leftWith] it was given then (Home's title: the move's travel).
 */
internal class LeavingItems<T>(first: T, private val keyOf: (T) -> Any) {
    class Item<T>(val value: T, val serial: Int, val leftWith: Int = 0)

    var current = Item(first, 0)
        private set
    val leaving = mutableStateListOf<Item<T>>()
    private var serial = 0

    /**
     * [value] is shown now: another item (by its key) sends the current one away with [leftWith], to fade to its end however many
     * follow; the same one only takes the new value. An item that comes back while it is still leaving gets a new place, so it enters
     * afresh while its old self goes on fading.
     */
    fun show(value: T, leftWith: Int): Item<T> {
        if (keyOf(value) != keyOf(current.value)) {
            leaving.add(Item(current.value, current.serial, leftWith))
            current = Item(value, ++serial)
        } else if (value != current.value) current = Item(value, current.serial)
        return current
    }

    /** [item] has faded out. */
    fun gone(item: Item<T>) {
        leaving.remove(item)
    }
}

/**
 * [current] and what it replaced while that leaves (M1): items with another key (by [keyOf]) leave over [durationMs], drawn by
 * [content] with their elapsed time (`out`, ms; null for the current one) and the [leftWith] they left with, over the current one's place.
 * The content makes a leaving item take no room ([noRoom]); its composition is the one it had while current, so it keeps what it showed.
 */
@Composable
private fun <T> LeavingContent(
    current: T, keyOf: (T) -> Any, durationMs: Int, leftWith: Int,
    content: @Composable (value: T, out: (() -> Float)?, leftWith: Int) -> Unit,
) {
    val items = remember { LeavingItems(current, keyOf) }
    val shown = items.show(current, leftWith)
    Box {
        for (item in items.leaving + shown) key(item.serial) {
            val leaving = item !== shown
            val out = remember(leaving) { Animatable(0f) }
            if (leaving) LaunchedEffect(Unit) {
                out.animateTo(durationMs.toFloat(), tween(durationMs, easing = LinearEasing))
                items.gone(item)
            }
            content(item.value, if (leaving) ({ out.value }) else null, item.leftWith)
        }
    }
}

/** Measured as it is but taking no room: drawn from its parent's top start, over what is there (a leaving title, [LeavingContent]). */
private fun Modifier.noRoom(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(0, 0) { placeable.place(0, 0) }
}

/** Both artwork logos and confirmed text fallbacks share the same selection entrance ([Motion.titleEntrance]). */
@Composable
private fun Modifier.gameTitleEntrance(game: String, image: ImageBitmap?, reducedMotion: Boolean, travel: Int): Modifier {
    val pixelsPerStagePixel = LocalStage.current.dpPerPx * LocalDensity.current.density
    val motion = Motion.titleEntrance(com.limelight.shell.ui.rememberTv())
    val entrance = remember(game, image, reducedMotion) { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(entrance) {
        entrance.animateTo(1f, tween(motion.ms, easing = motion.easing))
    }
    if (!motion.slides) return graphicsLayer { alpha = entrance.value }
    // From the side the focus moved to, like the info row ([travel]; Motion.infoTravel); from the right when it is not known (the
    // first title)
    val from = if (travel == 0) 1 else travel
    return graphicsLayer {
        val progress = entrance.value
        // Reveal the title before the movement ends, so its slow settling stays visible.
        alpha = (progress * 1.5f).coerceIn(0f, 1f)
        translationX = (1f - progress) * Motion.INFO_SLIDE * from * pixelsPerStagePixel
    }
}

/** An info pill (icon and label) in the glass style, shared by the dashboard and the game settings header. */
@Composable
internal fun Chip(icon: String, label: String, iconTint: Color? = null) {
    val colors = LocalDelosColors.current
    Pill(listOf(PillEntry(icon, label)), colors.text2, iconTint ?: colors.text2, Modifier.glass(GlassRole.BADGE, colors.surface, CircleShape), colors.line)
}

/**
 * The shape and size of every info pill; [fill] is what lies behind its content, [tint] the color in it over the glass, [border] its 1 px outline. The
 * [entries] (icon and label each) sit in one pill, set apart by a thin vertical bar in the text color.
 */
@Composable
internal fun Pill(entries: List<PillEntry>, words: Color, icons: Color, fill: Modifier, border: Color, tint: Color = Color.Transparent) {
    val (measured, textColor) = com.limelight.shell.ui.rememberTagInk(words, LocalDelosColors.current.surface, tint)
    // The icon keeps a color of its own while the words keep theirs
    val iconColor = if (icons == words || textColor != words) textColor else icons
    Row(
        Modifier
            .then(measured)
            .clip(CircleShape)
            .then(fill)
            .border(1.px, com.limelight.shell.ui.tagRim(border, textColor), CircleShape)
            .padding(horizontal = 16.px, vertical = 6.px),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        entries.forEachIndexed { index, entry ->
            if (index > 0) {
                Box(
                    Modifier.padding(horizontal = 12.px).width(1.5.px).height(18.px).clip(CircleShape)
                        .background(textColor.copy(alpha = .55f)),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.px)) {
                Symbol(entry.icon, 23.tpx, iconColor)
                BasicText(entry.label, style = TextStyle(color = textColor, fontFamily = Figtree, fontSize = 20.tpx))
            }
        }
    }
}

/** A game cover: the PC's box art, or procedural placeholder art with the title until it is loaded. */
@Composable
private fun GameTile(
    pc: Pc,
    app: App,
    index: Int,
    /** The focused cover records what it draws here (inside its corners, before its focus scale), the overview's flight draws it. */
    flight: GraphicsLayer?,
    /** The focused cover lifted by a finger: how far (0…1, read while drawing); its art zooms and drifts against the lift. */
    lift: (() -> Float)?,
    /** Where the tile leaves the portrait picture it holds, by app id, for the overview's header ([rememberCardImage] may miss it). */
    pictures: MutableMap<Int, ImageBitmap>,
    /** The game has custom per-game settings: a small icon in the top-right corner. */
    custom: Boolean,
    badge: TileBadge?,
    hidden: Boolean,
    running: App?,
    matchGameColors: Boolean,
    requester: FocusRequester,
    geometry: CoverGeometry,
    onFocused: (Int, App) -> Unit,
    onHide: (App, Boolean) -> Unit,
    onMetadata: (Pc, App) -> Unit,
) {
    val res = textResources()
    val locales = LocalConfiguration.current.locales
    val customDescription = stringResource(R.string.home_tile_custom_description)
    val hiddenDescription = stringResource(R.string.home_tile_hidden_description)
    val colors = LocalDelosColors.current
    val boxArt = LocalBoxArt.current
    val actions = LocalGameActions.current
    val shell = LocalShell.current
    val tracker = LocalFocusTracker.current
    val feedback = LocalFeedback.current
    val artwork = LocalArtwork.current
    val art = appArt(pc, app)
    val wide = index == 0
    // The tile at its focused size: what its animation is decoded at and, on a TV or a small phone (under half the image), its picture
    // (SmallPictures). The whole portrait cover comes from the same decode: the menu, the overview and the launch take it
    val tilePx = LocalStage.current.dpPerPx * LocalDensity.current.density * TILE_FOCUS_SCALE
    val tileBox = IntSize(((if (wide) geometry.wide else geometry.tile) * tilePx).roundToInt(), (geometry.height * tilePx).roundToInt())
    val coverArt by rememberArtworkResult(artwork, pc, app, ArtKind.COVER, tileBox.takeIf { !wide })
    val wideArt by rememberArtworkResult(artwork, pc, app, ArtKind.WIDE, tileBox.takeIf { wide })
    val cover = coverArt.image
    val wideCover = wideArt.image
    // While SteamGridDB's lookup of the game is pending the tile shows its placeholder, not the host's box art (which would be
    // replaced by the cover a moment later); box art is loaded only when no cover exists or no lookup is expected
    val lookupResolved by rememberLookupResolved(artwork, pc, app)
    val source = tileArtSource(artwork.lookupExpected(app), lookupResolved, (if (wide) wideCover else cover) != null)
    val boxResult by rememberBoxArtResult(boxArt, pc, app, tileBox, whole = true, load = source == TileArtSource.BOX_ART)
    val boxFound = boxResult.takeIf { source == TileArtSource.BOX_ART }
    val box = boxFound?.image
    val pending = source == TileArtSource.PLACEHOLDER
    // The launch scene shows the portrait cover; the wide first tile its own wide cover
    val image = cover ?: box
    val shown = if (wide) wideCover ?: box else image
    val shownSmall = (if (wide) wideArt else coverArt).run { if (this.image != null) drawn else boxFound?.drawn }
    DisposableEffect(app.id, image) {
        if (image != null) pictures[app.id] = image else pictures.remove(app.id)
        onDispose { if (pictures[app.id] === image) pictures.remove(app.id) }
    }
    val onArtwork = { shell.navigate(Screen.Artwork(pc, app)) }
    // The menu header's icon takes the game's main color: its cover's, worked out here as soon as the cover is decoded (not when
    // the game is focused or the menu opens), so it is there from the menu's first frame; the placeholder art's hue while the
    // game has no artwork. The animated background and the info block read the same colors
    val key = homeKey(pc, app)
    LaunchedEffect(key, image) {
        image?.let { withContext(com.limelight.shell.data.ArtDecode.dispatcher) { HeroBitmaps.analyzeCover(key, it) } }
    }
    val menu = remember(pc, app, hidden, running, image, pending, onMetadata, badge, custom, matchGameColors, locales) {
        gameMenu(
            res,
            pc, app, hidden, running, image, actions, onHide, lastPlayed = badge == TileBadge.LAST_PLAYED, custom = custom,
            tint = { gameHeaderTint(matchGameColors, image != null || pending, HeroBitmaps.coverKnown(key), HeroBitmaps.coverHues(key), art.hue) },
            onArtwork = onArtwork,
            onSettings = { shell.navigate(Screen.GameSettings(pc, app)) },
            onMetadata = { onMetadata(pc, app) },
        )
    }
    var focused by remember { mutableStateOf(false) }
    // The covers beside an open context menu dim (the prototype's `.menu-open`); the focused one keeps its colors
    val menuDim = animateFloatAsState(if (shell.layer is Layer.Context) 1f else 0f, tween(Motion.FADE, easing = Motion.Ease), label = "menuDim")
    // Read while drawing: the dimming animation redraws the cover, it does not recompose the tile
    val coverFilter = { if (focused) null else menuDimCoverFilter(menuDim.value) }
    // A starts (or resumes) the game; while another game runs on the PC it offers the choices instead
    val activate = {
        if (running != null && running.id != app.id) {
            feedback.play(Cue.MENU_OPEN)
            shell.openLayer(Layer.Context(menu, tracker.bounds()), tracker)
        } else {
            actions.start(pc, app, image)
        }
    }
    Box(
        Modifier
            .focusRequester(requester)
            .focusEffects(
                onClick = activate, corner = geometry.corner, sweep = true, contextMenu = menu,
                clickCue = if (running != null && running.id != app.id) null else Cue.SELECT,
                origin = if (wide) TransformOrigin(1f, .5f) else TransformOrigin.Center,
                onFocusChange = { if (it) onFocused(index, app) },
                // The cover stays lit (ring, scale, colors) while its context menu is open
                onLookChange = { focused = it },
                // Touch: a first tap on a cover only focuses it (its hero, info and chips follow), a tap on the focused cover starts it,
                // so a tap meant to look at a game never launches it (the Settings rows' rule, issue #92)
                onTouchTap = { wasFocused -> wasFocused },
            )
            .staggerEntrance()
            .size((if (wide) geometry.wide else geometry.tile).px, geometry.height.px)
            .clip(RoundedCornerShape(geometry.corner.px))
            .background(colors.surface2)
            .then(if (flight != null) Modifier.drawWithContent {
                flight.record { this@drawWithContent.drawContent() }
                drawLayer(flight)
            } else Modifier),
    ) {
        // The picture (still and animated) records itself for the glass on it, only while it carries some (a badge, a corner pill, the spinner,
        // the focused cover's Game info chip): a cover without glass is no extra layer
        val stage = LocalStage.current
        Box(
            Modifier.matchParentSize()
                .then(if (focused || badge != null || custom || hidden || artwork.isBusy(pc, app)) Modifier.coverArtSource() else Modifier)
                .then(if (lift != null) Modifier.graphicsLayer {
                    val l = lift()
                    val zoom = 1f + OverviewMotion.ART_ZOOM * l
                    scaleX = zoom
                    scaleY = zoom
                    translationY = OverviewMotion.ART_PARALLAX * l * stage.dpPerPx * density
                } else Modifier),
        ) {
            Crossfade(shown, animationSpec = tween(400), label = "cover") { img ->
                if (img != null) {
                    CoverImage(shownSmall.takeIf { img === shown } ?: img, app.name, Modifier.fillMaxSize(), coverFilter)
                } else {
                    // A compact stage's small covers set the placeholder's title smaller and fit it to its longest word (CoverTitle)
                    val coverTitle = CoverTitle.of(geometry.scale, wide)
                    PlaceholderArt(
                        art.hue, art.hue2, art.icon,
                        modifier = Modifier.fillMaxSize(),
                        glyphSize = (if (wide) 420f else 320f) * geometry.scale,
                        glyphRight = (if (wide) 40f else -36f) * geometry.scale,
                        glyphTop = if (wide) .04f else .24f,
                        title = app.name,
                        titleSize = coverTitle.size,
                        titleInset = coverTitle.inset,
                        titleBottom = coverTitle.bottom,
                        titleFit = coverTitle.fit,
                    )
                }
            }
            // The chosen animated cover plays over its still first frame, cropped and muted exactly like it (the idle filter), only while
            // the tile is on screen; decoded no bigger than the tile (its focused size) needs
            val animatedArt = LocalDashboardArt.current
            val animation by rememberAnimatedArtwork(artwork, pc, app, if (wide) ArtKind.WIDE else ArtKind.COVER)
            val playing by remember(animatedArt, app.id) { derivedStateOf { animatedArt?.plays(app.id) == true } }
            if (animatedArt != null && animation != null && (if (wide) wideCover else cover) != null) {
                AnimatedArtLayer(
                    animation, playing, animatedArt.ticker, tileBox.width, tileBox.height,
                    Modifier.fillMaxSize(), colorFilter = coverFilter, stamp = artwork.version.intValue,
                )
            }
        }
        if (artwork.isBusy(pc, app)) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(16.px).size(56.px).clip(CircleShape).coverGlass(Color(0x8C050A14)),
                contentAlignment = Alignment.Center,
            ) { Spinner(32f) }
        } else if (custom || hidden) {
            // Above the (idle-filtered) art; the busy spinner takes this corner while it shows
            // The same pill as the top-left badge (dark glass, white filled glyph), icon only so it never meets that badge on a narrow cover.
            // A hidden app is only in the row while "Show hidden apps" is on; its eye-slash pill stands left of the custom one.
            Row(Modifier.align(Alignment.TopEnd).padding(18.px), horizontalArrangement = Arrangement.spacedBy(8.px)) {
                if (hidden) CornerPill(Symbols.VISIBILITY_OFF, Color.White.copy(alpha = 0.85f), hiddenDescription)
                if (custom) CornerPill(Symbols.TUNE, Color.White, customDescription)
            }
        }
        if (badge != null) {
            Row(
                Modifier
                    .padding(18.px)
                    .clip(CircleShape)
                    .coverGlass(Color(0x8C050A14))
                    .padding(horizontal = 14.px, vertical = 6.px),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.px),
            ) {
                Symbol(badge.icon, 22.tpx, Color.White, filled = true)
                BasicText(stringResource(badge.label), style = TextStyle(color = Color.White, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 18.tpx))
            }
        }
    }
}

/** An icon-only status pill in a cover's top-right corner (custom settings, hidden). */
@Composable
private fun CornerPill(icon: String, tint: Color, description: String) {
    Box(
        Modifier.clip(CircleShape).coverGlass(Color(0x8C050A14))
            .padding(horizontal = 14.px, vertical = 6.px)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Symbol(icon, 22.tpx, tint, filled = true) }
}

/** The cover a tile draws, as the blur source of the glass on it ([coverArtSource], [coverGlass]); null outside the home row. */
private val LocalCoverArt = staticCompositionLocalOf<HazeState?> { null }

/** Records this cover's picture for the glass on it. */
@Composable
private fun Modifier.coverArtSource(): Modifier = LocalCoverArt.current?.let { hazeSource(it) } ?: this

/**
 * The dark round glass of a cover's badges (small, G1: [role] [GlassRole.BADGE], the Game info chip a [GlassRole.CONTROL]): clear glass
 * over the picture under it, under [tint] (just [tint] where no cover records itself).
 */
@Composable
private fun Modifier.coverGlass(tint: Color, role: GlassRole = GlassRole.BADGE): Modifier = glass(role, tint, CircleShape, LocalCoverArt.current)

/** A centered message for the empty, loading and offline states. */
@Composable
private fun HomeMessage(icon: String, title: String, text: String?) {
    val colors = LocalDelosColors.current
    // A compact stage keeps the message off the edges and sets its icon and headline smaller
    val compact = LocalStage.current.compact
    // Centred in the content area, clear of the status bar and the hint bar (docs/DESIGN_SYSTEM.md L1–L2)
    Box(Modifier.fillMaxSize().contentAreaPadding().then(if (compact) Modifier.padding(horizontal = Compact.MARGIN.px) else Modifier), contentAlignment = Alignment.Center) {
        Column(Modifier.staggerEntrance(0, Motion.MENU_DELAY), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(22.px)) {
            Symbol(icon, (if (compact) 84 else 110).tpx, colors.accentText, filled = true)
            BasicText(title, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = (if (compact) 42 else 52).tpx, textAlign = if (compact) TextAlign.Center else TextAlign.Unspecified))
            if (text != null) {
                BasicText(text, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 26.tpx, lineHeight = 1.45.em, textAlign = TextAlign.Center))
            }
        }
    }
}
