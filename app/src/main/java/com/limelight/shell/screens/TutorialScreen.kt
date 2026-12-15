package com.limelight.shell.screens

import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.KeyEvent as AndroidKey
import com.limelight.shell.platform.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.limelight.R
import com.limelight.shell.*
import com.limelight.shell.ps.PsModeSwitch
import com.limelight.shell.ui.*
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.rememberBackGameBarValue
import com.limelight.shell.settings.TutorialStore
import com.limelight.shell.settings.StreamMenuSettings
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.limelight.shell.ui.contentAreaPadding

/** The tutorial's three chapters (owner, 2026-11-24): getting around, playing, the PlayStation's own buttons. */
internal enum class Chapter(val title: Int, val note: Int) {
    NAVIGATE(R.string.tutorial_chapter_navigate, R.string.tutorial_chapter_navigate_note),
    PLAY(R.string.tutorial_chapter_play, R.string.tutorial_chapter_play_note),
    PLAYSTATION(R.string.tutorial_chapter_ps, R.string.tutorial_chapter_ps_note),
}

/** What a lesson puts on its stage. */
internal enum class Scene { ROW, COVER, SIDE, SWITCH, NAV, STREAM, HOLD, WINDOWS_BACK, LEAVE, TRACKPAD, OSC, PS_BUTTONS, PS_TOUCH }

/**
 * One thing to learn: its chapter, texts, the button(s) or gesture it asks for, and the scene. Controller lessons name pad glyphs,
 * touch lessons a ghost finger path.
 */
internal enum class Lesson(
    val chapter: Chapter, val title: Int, val body: Int, val action: Int, val scene: Scene,
    val glyphs: List<Glyph> = listOf(Glyph.TAP), val ghost: GhostPath? = null,
) {
    MOVE(Chapter.NAVIGATE, R.string.tutorial_move_title, R.string.tutorial_move_body, R.string.tutorial_move_try, Scene.ROW, listOf(Glyph.DPAD_HORIZONTAL)),
    CHOOSE(Chapter.NAVIGATE, R.string.tutorial_choose_title, R.string.tutorial_choose_body, R.string.tutorial_choose_try, Scene.COVER, listOf(Glyph.A)),
    BACK(Chapter.NAVIGATE, R.string.tutorial_back_title, R.string.tutorial_back_body, R.string.tutorial_back_try, Scene.COVER, listOf(Glyph.B)),
    INFO(Chapter.NAVIGATE, R.string.tutorial_info_title, R.string.tutorial_info_body, R.string.tutorial_info_try, Scene.COVER, listOf(Glyph.DPAD_DOWN)),
    OPTIONS(Chapter.NAVIGATE, R.string.tutorial_options_title, R.string.tutorial_options_body, R.string.tutorial_options_try, Scene.COVER, listOf(Glyph.MENU_RIGHT)),
    SIDE(Chapter.NAVIGATE, R.string.tutorial_side_title, R.string.tutorial_side_body, R.string.tutorial_side_try, Scene.SIDE, listOf(Glyph.MENU_LEFT)),
    SWITCH(Chapter.NAVIGATE, R.string.tutorial_switch_title, R.string.tutorial_switch_body, R.string.tutorial_switch_try, Scene.SWITCH, listOf(Glyph.R1)),
    STREAM(Chapter.PLAY, R.string.tutorial_stream_title, R.string.tutorial_stream_body, R.string.tutorial_stream_try, Scene.STREAM, listOf(BACK_BUTTON, GUIDE)),
    HOLD_GUIDE(Chapter.PLAY, R.string.tutorial_hold_title, R.string.tutorial_hold_body, R.string.tutorial_hold_try, Scene.HOLD, listOf(BACK_BUTTON, GUIDE)),
    WINDOWS_BACK(Chapter.PLAY, R.string.tutorial_windows_back_title, R.string.tutorial_windows_back_body, R.string.tutorial_windows_back_try, Scene.WINDOWS_BACK, listOf(Glyph.A)),
    LEAVE(Chapter.PLAY, R.string.tutorial_leave_title, R.string.tutorial_leave_body, R.string.tutorial_leave_try, Scene.LEAVE, listOf(Glyph.A)),
    PS_BUTTONS(Chapter.PLAYSTATION, R.string.tutorial_ps_buttons_title, R.string.tutorial_ps_buttons_body, R.string.tutorial_ps_buttons_try, Scene.PS_BUTTONS, listOf(Glyph.MENU_LEFT)),

    SWIPE(Chapter.NAVIGATE, R.string.tutorial_swipe_title, R.string.tutorial_swipe_body, R.string.tutorial_swipe_try, Scene.ROW, ghost = GhostPath.SWIPE_LEFT),
    TAP(Chapter.NAVIGATE, R.string.tutorial_choose_title, R.string.tutorial_tap_body, R.string.tutorial_tap_try, Scene.COVER, ghost = GhostPath.DOUBLE_TAP),
    PULL(Chapter.NAVIGATE, R.string.tutorial_info_title, R.string.tutorial_pull_body, R.string.tutorial_pull_try, Scene.COVER, ghost = GhostPath.PULL_UP),
    HOLD(Chapter.NAVIGATE, R.string.tutorial_options_title, R.string.tutorial_hold_touch_body, R.string.tutorial_hold_touch_try, Scene.COVER, ghost = GhostPath.HOLD),
    EDGE(Chapter.NAVIGATE, R.string.tutorial_side_title, R.string.tutorial_edge_body, R.string.tutorial_edge_try, Scene.SIDE, ghost = GhostPath.EDGE_RIGHT),
    NAV(Chapter.NAVIGATE, R.string.tutorial_nav_title, R.string.tutorial_nav_body, R.string.tutorial_nav_try, Scene.NAV, ghost = GhostPath.TAP),
    STREAM_TOUCH(Chapter.PLAY, R.string.tutorial_stream_title, R.string.tutorial_stream_touch_body, R.string.tutorial_stream_touch_try, Scene.STREAM, ghost = GhostPath.SWIPE_UP_BOTTOM),
    TRACKPAD(Chapter.PLAY, R.string.tutorial_trackpad_title, R.string.tutorial_trackpad_body, R.string.tutorial_trackpad_try, Scene.TRACKPAD),
    OSC(Chapter.PLAY, R.string.tutorial_osc_title, R.string.tutorial_osc_body, R.string.tutorial_osc_try, Scene.OSC),
    LEAVE_TOUCH(Chapter.PLAY, R.string.tutorial_leave_title, R.string.tutorial_leave_body, R.string.tutorial_leave_touch_try, Scene.LEAVE),
    PS_TOUCH(Chapter.PLAYSTATION, R.string.tutorial_ps_touch_title, R.string.tutorial_ps_touch_body, R.string.tutorial_ps_touch_try, Scene.PS_TOUCH, ghost = GhostPath.TAP),
}

/** The device's Back button (the Odin's lower right one) and Guide: a tap opens the stream menu, a hold is Guide (GuideTapHold). */
private val BACK_BUTTON = Glyph.Icon(Symbols.ARROW_BACK)
private val GUIDE = Glyph.Pad(GlyphRole.GUIDE)

private val PAD_LESSONS = listOf(Lesson.MOVE, Lesson.CHOOSE, Lesson.BACK, Lesson.INFO, Lesson.OPTIONS, Lesson.SIDE, Lesson.SWITCH,
    Lesson.STREAM, Lesson.HOLD_GUIDE, Lesson.WINDOWS_BACK, Lesson.LEAVE, Lesson.PS_BUTTONS)
private val TOUCH_LESSONS = listOf(Lesson.SWIPE, Lesson.TAP, Lesson.PULL, Lesson.HOLD, Lesson.EDGE, Lesson.NAV,
    Lesson.STREAM_TOUCH, Lesson.TRACKPAD, Lesson.OSC, Lesson.LEAVE_TOUCH, Lesson.PS_TOUCH)

internal sealed interface Page {
    data object Intro : Page
    data object Input : Page
    data class Opening(val chapter: Chapter) : Page
    data class Learn(val lesson: Lesson) : Page
    data object End : Page
}

/** The PlayStation's lessons: the PC | PlayStation switch and the PlayStation chapter, left out where the platform has no PlayStation. */
private val PS_LESSONS = setOf(Lesson.SWITCH, Lesson.PS_BUTTONS, Lesson.PS_TOUCH)

internal fun pages(touch: Boolean, replay: Boolean, tv: Boolean, menuButtons: Set<Int>, playStation: Boolean): List<Page> = buildList {
    if (replay) add(Page.Intro)
    add(Page.Input)
    var chapter: Chapter? = null
    (if (touch) TOUCH_LESSONS else PAD_LESSONS).forEach { lesson ->
        if (tv && (lesson == Lesson.HOLD_GUIDE || (lesson == Lesson.STREAM && menuButtons.isEmpty()))) return@forEach
        if (!playStation && lesson in PS_LESSONS) return@forEach
        if (lesson.chapter != chapter) { chapter = lesson.chapter; add(Page.Opening(lesson.chapter)) }
        add(Page.Learn(lesson))
    }
    add(Page.End)
}

/** A page's name for the debug screen previews: intro, input, chapter_<chapter>, lesson_<lesson>, end (lower case). */
internal fun Page.previewKey(): String = when (this) {
    Page.Intro -> "intro"
    Page.Input -> "input"
    is Page.Opening -> "chapter_" + chapter.name.lowercase()
    is Page.Learn -> "lesson_" + lesson.name.lowercase()
    Page.End -> "end"
}

/**
 * Debug screen previews only (`preview_screen tutorial`): the [page] ([previewKey]) to open on, which then stays (a chapter card does not
 * move on by itself), the touch lessons instead of the pad's ([touch]) and whether the end page names the device benchmark ([benchmarkNext]).
 */
internal object TutorialPreview {
    var page: String? = null
    var touch: Boolean? = null
    var benchmarkNext: Boolean? = null
}

/** How long a Back or Guide press must last to be Guide (GuideTapHold.HOLD_MS). */
private const val HOLD_MS = 500L

/**
 * The tutorial (issue #129, owner 2026-11-24): after the intro and the profile, "How do you play?", then one lesson per page with the
 * app's real elements, each waiting for the real input, chapter cards between, and "Pair your first device" at the end. Everything it
 * changes is local except the explicitly labeled Windows Back preference. [onDone]: Let's start (first launch) or Done (replay).
 */
@Composable
fun TutorialScreen(screen: Screen.Tutorial, keys: GlobalKeys, onDone: () -> Unit) {
    val shell = LocalShell.current
    val feedback = LocalFeedback.current
    val res = textResources()
    val reduced = LocalReducedMotion.current
    val context = LocalContext.current
    val tutorialStore = remember(context) { TutorialStore(context) }
    // The first launch goes on to the device benchmark (Shell: deviceBenchmarkDue); the end page says so
    val benchmarkNext = remember(context) { TutorialPreview.benchmarkNext ?: (!screen.replay && com.limelight.shell.deviceBenchmarkDue(context)) }
    val profileSettings = remember(context) { ProfileStore.currentSettings(context) }
    val windowsBack = rememberBackGameBarValue(profileSettings).on
    val tv = isTvDevice(context)
    val menuButtons = StreamMenuSettings.buttons(profileSettings, tv)
    var touch by rememberSaveable { mutableStateOf(TutorialPreview.touch ?: (ControllerGlyphs.kind == InputKind.TOUCH || ControllerGlyphs.kind == InputKind.POINTER)) }
    val list = remember(touch, screen.replay, tv, menuButtons) {
        pages(touch, screen.replay, tv, menuButtons, com.limelight.shell.ps.PLAYSTATION_SUPPORTED)
    }
    var index by rememberSaveable { mutableIntStateOf(TutorialPreview.page?.let { key -> list.indexOfFirst { it.previewKey() == key } }?.coerceAtLeast(0) ?: 0) }
    var forward by remember { mutableStateOf(true) }
    val page = list[index.coerceIn(list.indices)]
    LaunchedEffect(page) { if (page is Page.End) tutorialStore.markSeen() }
    val go: (Int) -> Unit = { to -> forward = to > index; index = to.coerceIn(list.indices) }
    val next = { go(index + 1) }
    // Per page: whether the lesson is done, and the bits of state its scene shows
    var success by remember(index, touch) { mutableStateOf(false) }
    val lesson = (page as? Page.Learn)?.lesson
    val complete: () -> Unit = { if (!success) { feedback.play(Cue.COMPLETE); success = true } }
    LaunchedEffect(index, touch, success) { if (success) { delay(1600); next() } }
    // A chapter card stays for a moment, then the first lesson follows
    LaunchedEffect(index, touch) { if (page is Page.Opening && TutorialPreview.page == null) { delay(2600); if (list[index] == page) next() } }

    val scene = remember(index, touch) { SceneState(lesson?.scene == Scene.COVER && lesson == Lesson.BACK) }
    val streamShortcut = remember(scene, tv, menuButtons) {
        if (tv) ButtonShortcut(menuButtons) { scene.stream = true; complete() } else null
    }
    val skip: () -> Unit = {
        feedback.play(Cue.BACK)
        if (page is Page.Input) {
            tutorialStore.markSeen()
            go(list.lastIndex)
        } else next()
    }

    // The pad's global buttons are the tutorial's while it runs: Home's side menu, options and filters must not open behind it
    val handle by rememberUpdatedState<(AndroidKey) -> Boolean>({ event -> handleKey(event, page, lesson, scene, success, complete, skip, next, windowsBack, streamShortcut, menuButtons) })
    DisposableEffect(keys, shell) {
        val listener = keys.listener
        val capture = keys.capture
        val mapped = keys.captureMapped
        val shoulder = shell.onShoulder
        keys.capture = { handle(it) }
        keys.captureMapped = true   // a TV remote's colour keys and OK hold reach the lessons as the pad buttons they stand for
        keys.listener = { }
        shell.onShoulder = null
        onDispose { keys.listener = listener; keys.capture = capture; keys.captureMapped = mapped; shell.onShoulder = shoulder }
    }
    BackHandler {
        when {
            shell.picker != null -> { feedback.play(Cue.MENU_CLOSE); shell.closePicker() }
            lesson == Lesson.BACK && scene.menu -> { scene.menu = false; feedback.play(Cue.BACK); complete() }
            lesson == Lesson.STREAM_TOUCH && !success -> { scene.stream = true; complete() }
            scene.menu -> scene.menu = false
            scene.side -> scene.side = false
            page is Page.Intro -> { tutorialStore.markSeen(); shell.navigate(screen.back ?: Screen.Settings) }
            index > (if (screen.replay) 1 else 0) -> { feedback.play(Cue.BACK); go(index - 1) }
            screen.replay -> { tutorialStore.markSeen(); shell.navigate(screen.back ?: Screen.Settings) }
        }
    }

    val haze = rememberHazeState()
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().hazeSource(haze)) {
            AnimatedContent(
                index to touch,
                transitionSpec = { pageSlide(forward, reduced) },
                label = "tutorialPage",
            ) { (at, _) ->
                val shown = list[at.coerceIn(list.indices)]
                // Every page holds the focus somewhere (its own element asks after this), or the window would drop the pad's keys
                val pageFocus = remember { FocusRequester() }
                InitialFocus(pageFocus)
                Box(Modifier.fillMaxSize().focusRequester(pageFocus).focusable()) {
                when (shown) {
                    Page.Intro -> WelcomeIntro(onBegin = next, onSkip = null)
                    Page.Input -> InputPage(touch) { pickTouch -> touch = pickTouch; forward = true; index = list.indexOfFirst { it is Page.Opening }.let { if (it < 0) 0 else it } }
                    is Page.Opening -> {
                        val count = list.count { it is Page.Learn && it.lesson.chapter == shown.chapter }
                        TapToContinue(next) {
                            TutorialChapterCard(at, shown.chapter.ordinal + 1, stringResource(R.string.tutorial_chapter_label, shown.chapter.ordinal + 1),
                                stringResource(shown.chapter.title), stringResource(shown.chapter.note), res.getQuantityString(R.plurals.tutorial_chapter_lessons, count, count))
                        }
                    }
                    is Page.Learn -> {
                        val siblings = list.filterIsInstance<Page.Learn>().filter { it.lesson.chapter == shown.lesson.chapter }
                        val position = siblings.indexOfFirst { it.lesson == shown.lesson }
                        val guideOnly = windowsBack && shown.lesson in listOf(Lesson.STREAM, Lesson.HOLD_GUIDE)
                        val tvStream = tv && shown.lesson == Lesson.STREAM
                        val shortcutLabel = StreamMenuSettings.label(res, menuButtons)
                        val body = if (guideOnly) {
                            if (shown.lesson == Lesson.STREAM) R.string.tutorial_stream_guide_only_body else R.string.tutorial_hold_guide_only_body
                        } else shown.lesson.body
                        val action = if (guideOnly) {
                            if (shown.lesson == Lesson.STREAM) R.string.tutorial_stream_guide_only_try else R.string.tutorial_hold_guide_only_try
                        } else shown.lesson.action
                        TutorialLessonPage(
                            at, stringResource(R.string.tutorial_step, stringResource(shown.lesson.chapter.title), position + 1, siblings.size),
                            stringResource(shown.lesson.title),
                            (if (tvStream) stringResource(R.string.tutorial_stream_tv_body, shortcutLabel) else stringResource(body)) +
                                // The stream lessons say how the menu opens: a desktop names its keyboard shortcut too
                                if (shown.lesson == Lesson.STREAM || shown.lesson == Lesson.STREAM_TOUCH) StreamMenuSettings.keyboardShortcutSentence(res) else "",
                            if (tvStream) stringResource(R.string.tutorial_stream_tv_try, shortcutLabel) else stringResource(action),
                            if (tvStream) emptyList() else if (guideOnly) listOf(GUIDE) else shown.lesson.glyphs,
                            at == index && success, stringResource(R.string.tutorial_success),
                            scene = sceneNeed(shown.lesson),
                            progress = { TutorialProgress(position, siblings.size) },
                        ) {
                            LessonScene(shown.lesson, scene, at == index && success, complete, profileSettings, windowsBack)
                            val ghost = shown.lesson.ghost
                            if (ghost != null && !(at == index && success)) GhostFinger(ghost, Modifier.matchParentSize())
                        }
                    }
                    Page.End -> EndPage(at, screen.replay, benchmarkNext, onDone)
                }
                }
            }
        }
        // The real layers of the shell, opened by the lessons
        val anchor = scene.anchor
        val menu = if (scene.menu) ContextMenu(res.getString(R.string.tutorial_game), listOf(
            MenuItem(Symbols.PLAY_ARROW, res.getString(R.string.shell_hint_start)) { scene.menu = false },
            MenuItem(Symbols.IMAGE, res.getString(R.string.tutorial_menu_artwork)) { scene.menu = false },
            MenuItem(Symbols.TUNE, res.getString(R.string.tutorial_menu_settings)) { scene.menu = false },
            MenuItem(Symbols.VISIBILITY_OFF, res.getString(R.string.tutorial_menu_hide)) { scene.menu = false },
        ), MenuHeader(res.getString(R.string.tutorial_menu_status))) else null
        Scrim(menu != null || scene.side || scene.sideDrag.engaged, light = menu != null, haze = haze,
            progress = if (scene.sideDrag.engaged) ({ scene.sideDrag.progress }) else null,
            onDismiss = { if (lesson != Lesson.BACK) scene.menu = false; scene.side = false })
        ContextMenuLayer(menu, anchor, emptyList(), {}, haze) { if (lesson != Lesson.BACK) scene.menu = false }
        SideMenuLayer(scene.side || scene.sideDrag.engaged, haze, drag = if (scene.sideDrag.engaged) ({ scene.sideDrag.progress }) else null,
            header = { Heading(stringResource(R.string.tutorial_side_title), null) }) { first ->
            SettingRow(Symbols.PALETTE, stringResource(R.string.tutorial_side_theme), RowValue.Action { scene.side = false }, Modifier.focusRequester(first), compact = true)
            SettingRow(Symbols.SPEAKER, stringResource(R.string.tutorial_side_sounds), RowValue.Action { scene.side = false }, compact = true)
        }
        TutorialHints(page, lesson, touch, skip, Modifier.align(Alignment.BottomCenter))
    }
}

/** What the scenes of one page share with the layers above them and with the keys. */
@Stable
private class SceneState(menuOpen: Boolean) {
    var menu by mutableStateOf(menuOpen)
    var side by mutableStateOf(false)
    var stream by mutableStateOf(false)
    var anchor by mutableStateOf<Rect?>(null)
    val sideDrag = SideMenuDrag()
    /** Back or Guide held since (uptime ms), and how far towards Guide (0 to 1). */
    var holdSince by mutableLongStateOf(0L)
    var hold by mutableFloatStateOf(0f)
    var guideSent by mutableStateOf(false)
    var selectTapped by mutableStateOf(false)
}

/** The tutorial's own key handling (keys.capture): true consumes the event. */
private fun handleKey(event: AndroidKey, page: Page, lesson: Lesson?, scene: SceneState, success: Boolean, complete: () -> Unit, skip: () -> Unit, next: () -> Unit, windowsBack: Boolean, streamShortcut: ButtonShortcut?, menuButtons: Set<Int>): Boolean {
    val up = event.action == AndroidKey.ACTION_UP && event.repeatCount == 0 && !event.isCanceled
    val down = event.action == AndroidKey.ACTION_DOWN && event.repeatCount == 0
    // Capture every shortcut member before the ordinary lesson bindings (including Y for a custom chord).
    if (lesson == Lesson.STREAM && streamShortcut != null) {
        if (event.keyCode in menuButtons) {
            if (!success && !event.isCanceled) streamShortcut.onKey(event.keyCode, event.action, event.repeatCount)
            return true
        }
        if (event.keyCode == ShellKeys.KEYCODE_BACK || event.keyCode == ShellKeys.KEYCODE_BUTTON_MODE) return true
    }
    when (event.keyCode) {
        ShellKeys.KEYCODE_BUTTON_Y -> { if (up && page !is Page.Intro && page !is Page.End) skip(); return true }
        ShellKeys.KEYCODE_BUTTON_SELECT -> {
            if (up && !success) when (lesson) {
                Lesson.SIDE -> { scene.side = true; complete() }
                Lesson.PS_BUTTONS -> { scene.selectTapped = true; complete() }
                else -> Unit
            }
            return true
        }
        ShellKeys.KEYCODE_BUTTON_START, ShellKeys.KEYCODE_BUTTON_X -> {
            if (up && lesson == Lesson.OPTIONS && !success) { scene.menu = true; complete() }
            return true
        }
        ShellKeys.KEYCODE_BUTTON_L1, ShellKeys.KEYCODE_BUTTON_R1 -> {
            if (up && lesson == Lesson.SWITCH && !success && event.keyCode == ShellKeys.KEYCODE_BUTTON_R1) complete()
            return true
        }
        ShellKeys.KEYCODE_BACK, ShellKeys.KEYCODE_BUTTON_MODE -> {
            // The stream lessons take Back and Guide as the stream does: a tap opens the menu, a hold is Guide
            if (lesson != Lesson.STREAM && lesson != Lesson.HOLD_GUIDE) return false
            if (windowsBack && event.keyCode == ShellKeys.KEYCODE_BACK) return true
            if (down) scene.holdSince = event.downTime
            if (up) {
                val held = event.eventTime - event.downTime
                scene.holdSince = 0L
                scene.hold = 0f
                if (held < HOLD_MS && lesson == Lesson.STREAM && !success) { scene.stream = true; complete() }
            }
            return true
        }
        ShellKeys.KEYCODE_BUTTON_A, ShellKeys.KEYCODE_ENTER, ShellKeys.KEYCODE_DPAD_CENTER -> {
            if (up && page is Page.Opening) { next(); return true }
        }
    }
    return false
}

/** A page that goes on with A or a tap anywhere (the chapter cards). */
@Composable
private fun TapToContinue(onNext: () -> Unit, content: @Composable () -> Unit) {
    val focus = remember { FocusRequester() }
    InitialFocus(focus)
    Box(Modifier.fillMaxSize().focusRequester(focus).focusable().pointerInput(Unit) { detectTapGestures { onNext() } }) { content() }
}

/**
 * "How do you play?": the kicker, heading and note over the two choice cards, centred in the content area and fitted to it by
 * [TutorialInputFit]: side by side, the cards and their icons scale (text and gaps stay); on a compact stage the cards stack, each
 * icon beside its text ([TutorialInputFit.stack]).
 */
@Composable
private fun InputPage(touch: Boolean, onPick: (Boolean) -> Unit) {
    val stage = LocalStage.current
    val colors = LocalDelosColors.current
    val entrance = rememberEntrance("input")
    val pad = remember { FocusRequester() }
    val finger = remember { FocusRequester() }
    InitialFocus(if (touch) finger else pad)
    val padConnected = ControllerGlyphs.kind == InputKind.CONTROLLER
    val controllerIcon = ControllerGlyphs.remote?.deviceIcon ?: Symbols.SPORTS_ESPORTS
    val controllerTitle = stringResource(R.string.tutorial_controller)
    val controllerNote = stringResource(R.string.tutorial_controller_note)
    val touchTitle = stringResource(R.string.tutorial_touch)
    val touchNote = stringResource(R.string.tutorial_touch_note)
    val kicker: @Composable () -> Unit = { TutorialKicker(stringResource(R.string.tutorial_input_kicker), Modifier.graphicsLayer { stagger(entrance(), 0f) }) }
    val heading: @Composable () -> Unit = {
        BasicText(stringResource(R.string.tutorial_input), Modifier.graphicsLayer { stagger(entrance(), 80f, 40f) },
            style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = (if (stage.compact) 60 else 82).tpx))
    }
    val note: @Composable () -> Unit = {
        BasicText(stringResource(R.string.tutorial_input_note), Modifier.widthIn(max = 1100.px).graphicsLayer { stagger(entrance(), 160f) },
            style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 30.tpx, textAlign = androidx.compose.ui.text.style.TextAlign.Center))
    }
    val badge = if (padConnected) stringResource(R.string.tutorial_controller_connected) else null
    // The cards at [scale] side by side with their icons at [iconShare], or stacked as [stack] lays them out
    val cards: @Composable (Float, Float, List<TutorialInputFit.StackCard>?) -> Unit = { scale, iconShare, stack ->
        Box(Modifier.graphicsLayer { stagger(entrance(), 260f, 60f) }) {
            TutorialChoiceCard(controllerTitle, controllerNote, controllerIcon, badge, Modifier, pad, scale, stack?.get(0), iconShare) { onPick(false) }
        }
        Box(Modifier.graphicsLayer { stagger(entrance(), 360f, 60f) }) {
            TutorialChoiceCard(touchTitle, touchNote, Symbols.TOUCH_APP, null, Modifier, finger, scale, stack?.get(1), iconShare) { onPick(true) }
        }
    }
    val measurer = rememberTextMeasurer()
    val titleStyle = choiceTitleStyle()
    val noteStyle = choiceNoteStyle()
    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        val unit = stage.dpPerPx * density
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val parts = listOf(subcompose("kicker", kicker), subcompose("heading", heading), subcompose("note", note)).map { it.first().measure(loose) }
        val (kick, head, line) = parts
        val text = parts.sumOf { it.height } / unit
        fun limit(width: Float) = Constraints(maxWidth = (width * unit).toInt().coerceAtLeast(1))
        // The content area (L1–L2): no status bar here, the page's own hint bar (TutorialHints) below
        val area = stage.contentArea(ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR)
        val areaHeight = constraints.maxHeight / unit - area.top - area.bottom
        val fit: TutorialInputFit.Fit
        val gapCards: Float
        val row = if (stage.compact) {
            // The icon is a glyph: it grows with the interface size like text
            val icon = TutorialInputFit.STACK_ICON * stage.textScale
            val badgeSize = badge?.let { subcompose("badge") { TutorialChoiceBadge(it) }.first().measure(loose) }
            fun stackText(title: String, note: String, badged: Boolean, width: Float): TutorialInputFit.StackText {
                val t = measurer.measure(title, titleStyle, constraints = limit(width)).size
                val n = measurer.measure(note, noteStyle, constraints = limit(width)).size
                val b = if (badged) badgeSize else null
                return TutorialInputFit.StackText(t.width / unit, t.height / unit, n.height / unit, (b?.width ?: 0) / unit, (b?.height ?: 0) / unit)
            }
            val stack = TutorialInputFit.stackFit(area.top, areaHeight, text, TutorialInputFit.stackWidth(constraints.maxWidth / unit, stage.safe.left + stage.safe.right), icon) {
                listOf(stackText(controllerTitle, controllerNote, true, it), stackText(touchTitle, touchNote, false, it))
            }
            fit = stack.fit
            gapCards = TutorialInputFit.STACK_GAP_CARDS
            subcompose("cards") {
                Column(verticalArrangement = Arrangement.spacedBy(stack.gap.px)) { cards(stack.fit.card, 1f, stack.cards) }
            }.first().measure(loose)
        } else {
            // The tallest card text (title, 12, note) at a text width in stage pixels: it wraps as the card narrows
            fun cardText(width: Float): Float = listOf(controllerTitle to controllerNote, touchTitle to touchNote).maxOf { (t, n) ->
                (measurer.measure(t, titleStyle, constraints = limit(width)).size.height + measurer.measure(n, noteStyle, constraints = limit(width)).size.height) / unit +
                    TutorialInputFit.TEXT_GAP
            }
            // The icon is a glyph: it grows with the interface size like text
            fit = TutorialInputFit.fit(area.top, areaHeight, text, TutorialInputFit.CARD_ICON * stage.textScale, ::cardText)
            gapCards = TutorialInputFit.GAP_CARDS
            subcompose("cards") {
                Row(horizontalArrangement = Arrangement.spacedBy(64.px)) { cards(fit.card, fit.icon, null) }
            }.first().measure(loose)
        }
        val offsets = listOf(0f, kick.height / unit + TutorialInputFit.GAP_TITLE, (kick.height + head.height) / unit + TutorialInputFit.GAP_TITLE + TutorialInputFit.GAP_NOTE,
            (kick.height + head.height + line.height) / unit + TutorialInputFit.GAP_TITLE + TutorialInputFit.GAP_NOTE + gapCards)
        layout(constraints.maxWidth, constraints.maxHeight) {
            (parts + row).forEachIndexed { i, p ->
                val y = ((fit.top + offsets[i] * fit.block) * unit).toInt()
                if (fit.block < 1f) p.placeWithLayer((constraints.maxWidth - p.width) / 2, y) {
                    scaleX = fit.block; scaleY = fit.block; transformOrigin = TransformOrigin(.5f, 0f)
                } else p.place((constraints.maxWidth - p.width) / 2, y)
            }
        }
    }
}

/** What the lesson's element needs on a compact lit stage ([lessonFit]); null: the shell's own element, today's page. */
@Composable
private fun sceneNeed(lesson: Lesson): SceneNeed? = when (lesson.scene) {
    Scene.ROW, Scene.COVER -> LessonSize.COVERS
    Scene.STREAM, Scene.LEAVE -> LessonSize.GAME
    Scene.HOLD -> LessonSize.HOLD
    Scene.PS_TOUCH -> LessonSize.TOUCHPAD
    Scene.PS_BUTTONS -> psButtonsNeed()
    else -> null
}

/** The PlayStation rows' heights as Compose measures their labels: one column 780 wide, or two columns at their least width. */
@Composable
private fun psButtonsNeed(): SceneNeed {
    val stage = LocalStage.current
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val k = stage.dpPerPx * LocalDensity.current.density
    val style = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 27.tpx)
    val labels = listOf(R.string.tutorial_ps_select_tap, R.string.tutorial_ps_select_hold, R.string.tutorial_ps_back_hold).map { stringResource(it) }
    return remember(labels, k, stage.textScale) {
        val icons = (30f + 54f) * stage.textScale
        fun row(width: Float, padX: Float, padY: Float, gap: Float): List<Float> = labels.map {
            val text = width - 2 * padX - PS_GLYPH - 3 * gap - icons
            val h = measurer.measure(it, style, constraints = Constraints(maxWidth = (text * k).toInt().coerceAtLeast(1))).size.height / k
            maxOf(PS_GLYPH, 54f * stage.textScale, h) + 2 * padY
        }
        val one = row(PS_ROW_WIDTH, 30f, 22f, 22f)
        val grid = row(LessonSize.PS_COLUMN_MIN, PS_GRID_PAD_X, PS_GRID_PAD_Y, PS_GRID_ROW_GAP)
        LessonSize.psRows(one.sum() + 2 * PS_ROW_GAP, maxOf(grid[0], grid[1]) + LessonSize.PS_GRID_GAP + grid[2])
    }
}

/** The lesson's element on its stage, wired to the real input. */
@Composable
private fun BoxScope.LessonScene(lesson: Lesson, scene: SceneState, success: Boolean, complete: () -> Unit, prefs: com.limelight.shell.platform.SharedPreferences, windowsBack: Boolean) {
    val stage = LocalStage.current
    val density = LocalDensity.current
    val k = stage.dpPerPx * density.density
    val scope = rememberCoroutineScope()
    val res = textResources()
    when (lesson.scene) {
        Scene.WINDOWS_BACK -> {
            val focus = remember { FocusRequester() }
            InitialFocus(focus)
            val toggle = rememberBackGameBarValue(prefs, complete)
            Column(Modifier.align(Alignment.Center).fillMaxWidth(.90f).widthIn(max = 1100.px),
                verticalArrangement = Arrangement.spacedBy(24.px)) {
                SettingRow(Symbols.DESKTOP_WINDOWS, stringResource(R.string.settings_back_game_bar_title),
                    toggle, Modifier.focusRequester(focus), description = stringResource(R.string.settings_back_game_bar_description))
                SettingRow(Symbols.CHECK_CIRCLE, stringResource(R.string.tutorial_windows_back_continue), RowValue.Action(complete))
            }
        }
        Scene.ROW, Scene.COVER -> CoverRow(lesson, scene, success, complete)
        Scene.SIDE -> {
            // A strip of covers, as on Home; the side menu itself is the shell's (above the page)
            Box(Modifier.fillMaxSize().then(if (lesson == Lesson.EDGE) Modifier.edgeSwipe(scene, complete, k) else Modifier), contentAlignment = Alignment.Center) {
                CoverStrip(dim = scene.side)
            }
        }
        Scene.SWITCH -> {
            var playStation by remember { mutableStateOf(false) }
            LaunchedEffect(success) { if (success) playStation = true }
            Box(Modifier.fillMaxWidth().height(140.px)) { PsModeSwitch(playStation, { if (it && !success) complete() }, 20f) }
        }
        Scene.NAV -> TopNav(listOf(
            NavButton(Symbols.SETTINGS, stringResource(R.string.shell_nav_settings), success) { complete() },
            NavButton(Symbols.ACCOUNT_CIRCLE, stringResource(R.string.shell_nav_profile), false) { complete() },
            NavButton(Symbols.DEVICES, stringResource(R.string.shell_nav_devices), false) { complete() },
        ), Modifier.graphicsLayer { scaleX = 1.7f; scaleY = 1.7f })
        Scene.STREAM -> TutorialGameScreen(Modifier.fillMaxWidth(.94f).aspectRatio(16f / 9f)
            .then(if (lesson == Lesson.STREAM_TOUCH) Modifier.bottomSwipe { scene.stream = true; complete() } else Modifier),
            if (scene.stream || success) "" else stringResource(R.string.tutorial_game)) {
            DockIn(scene.stream || success, Modifier.align(Alignment.BottomCenter))
        }
        Scene.HOLD -> androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            // Where the game frame would be lower than its least on a compact stage, the ring stands alone (the frame is only scenery)
            val frame = minOf(maxWidth.value * .94f, maxHeight.value * 16f / 9f) * 9f / 16f / stage.dpPerPx
            val ringAlone = LocalLessonFit.current.layout != LessonLayout.TODAY && frame < LessonSize.GAME_MIN_HEIGHT
            val content: @Composable BoxScope.() -> Unit = {
            // The press fills a ring; at half a second Guide reaches the PC
            LaunchedEffect(scene.holdSince) {
                val since = scene.holdSince
                if (since == 0L) return@LaunchedEffect
                while (scene.holdSince == since) {
                    val held = com.limelight.shell.platform.SystemClock.uptimeMillis() - since
                    scene.hold = (held / HOLD_MS.toFloat()).coerceIn(0f, 1f)
                    if (held >= HOLD_MS && !success) { scene.guideSent = true; complete() }
                    withFrameNanos { }
                }
            }
            HoldRing({ scene.hold }, Modifier.align(Alignment.Center), windowsBack)
            androidx.compose.animation.AnimatedVisibility(scene.guideSent || success, Modifier.align(Alignment.TopCenter).padding(top = if (ringAlone) 0.px else 40.px),
                enter = fadeIn() + slideInVertically { -it }) {
                TutorialChip(Symbols.CHECK_CIRCLE, stringResource(R.string.tutorial_guide_sent), TutorialGreen)
            }
            }
            if (ringAlone) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center, content = content)
            else TutorialGameScreen(Modifier.fillMaxWidth(.94f).aspectRatio(16f / 9f), stringResource(R.string.tutorial_game), content)
        }
        Scene.LEAVE -> TutorialGameScreen(Modifier.fillMaxWidth(.94f).aspectRatio(16f / 9f), "") {
            var picked by remember { mutableStateOf<BarItem?>(null) }
            LeaveDock(Modifier.align(Alignment.BottomCenter)) { item ->
                picked = item
                if (item == BarItem.DISCONNECT) complete()
            }
            androidx.compose.animation.AnimatedVisibility(picked != null, Modifier.align(Alignment.TopCenter).padding(top = 34.px), enter = fadeIn() + slideInVertically { -it }) {
                if (picked == BarItem.QUIT) TutorialChip(Symbols.POWER_SETTINGS_NEW, stringResource(R.string.tutorial_leave_quit), LocalDelosColors.current.text)
                else TutorialChip(Symbols.CHECK_CIRCLE, stringResource(R.string.tutorial_leave_disconnect), TutorialGreen)
            }
        }
        Scene.TRACKPAD -> {
            val first = remember { FocusRequester() }
            InitialFocus(first)
            val choices = remember { res.getStringArray(R.array.mouse_mode_names).toList() }
            var mode by remember { mutableIntStateOf(0) }
            val choose: (Int) -> Unit = { mode = it; if (it == 2 || it == 3) complete() }
            Panel {
                MenuRow(Symbols.TOUCH_APP, stringResource(R.string.stream_menu_row_touchscreen_mode),
                    RowValue.Choice(choices[mode], { choose((mode + it + choices.size) % choices.size) }, options = choices, selected = mode, onPick = choose),
                    Modifier.fillMaxWidth().focusRequester(first))
            }
        }
        Scene.OSC -> {
            val first = remember { FocusRequester() }
            InitialFocus(first)
            var on by remember { mutableStateOf(false) }
            Panel {
                MenuRow(Symbols.SPORTS_ESPORTS, stringResource(R.string.stream_menu_row_onscreen_controls), RowValue.Toggle(on) { on = it; if (it) complete() },
                    Modifier.fillMaxWidth().focusRequester(first))
            }
        }
        Scene.PS_BUTTONS -> PsButtons(scene.selectTapped || success)
        Scene.PS_TOUCH -> PsTouchpad(complete)
    }
}

/** Covers at Home's look (placeholder art, the real focus ring, glow, scale and sweep), wired per lesson. */
@Composable
private fun CoverRow(lesson: Lesson, scene: SceneState, success: Boolean, complete: () -> Unit) {
    val stage = LocalStage.current
    val k = stage.dpPerPx * LocalDensity.current.density
    val scope = rememberCoroutineScope()
    // On a compact stage the covers scale to the lit stage with their focus reach around them (LessonFit, L7)
    val fit = LocalLessonFit.current
    val scale = TutorialCovers.ROW * fit.elementScale
    val tile = HomeCompact.TILE * scale
    val height = HomeCompact.COVER_HEIGHT * scale
    val row = rememberLazyListState()
    val focus = remember { List(COVERS.size) { FocusRequester() } }
    val start = if (lesson.scene == Scene.ROW) 0 else 1
    InitialFocus(focus[start])
    var selected by remember { mutableIntStateOf(start) }
    var launching by remember { mutableStateOf(false) }
    if (lesson == Lesson.SWIPE) LaunchedEffect(row) {
        snapshotFlow { row.firstVisibleItemIndex > 0 || row.firstVisibleItemScrollOffset > 90f * k }.first { it }
        complete()
    }
    val menu = ContextMenu("", emptyList())
    CompositionLocalProvider(LocalContextMenuOpener provides { _, _ -> if (lesson == Lesson.HOLD || lesson == Lesson.OPTIONS) { scene.menu = true; complete() } }) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            // A lesson about one game shows three, centred; the row lessons scroll through all of them
            val gap = HomeCompact.coverGap(scale)
            val three = 3f * tile + 2f * gap + 2f * 46f
            LazyRow(
                state = row, userScrollEnabled = lesson.scene == Scene.ROW,
                contentPadding = PaddingValues(horizontal = (if (lesson.scene == Scene.ROW) 70 else 46).px,
                    vertical = (if (fit.layout == LessonLayout.TODAY) 90f else LessonSize.REACH).px),
                horizontalArrangement = Arrangement.spacedBy(gap.px),
                modifier = if (lesson.scene == Scene.ROW) Modifier.fillMaxWidth().smoothWheelScrolling(row, vertical = false) else Modifier.width(three.px),
            ) {
                itemsIndexed(COVERS) { i, hue ->
                    var drag by remember { mutableFloatStateOf(0f) }
                    var focused by remember { mutableStateOf(false) }
                    val motion = OverviewMotion.drag(drag, OverviewMotion.dragCap(90f, height))
                    val opens = lesson == Lesson.INFO || lesson == Lesson.PULL
                    Box(
                        Modifier.size(tile.px, height.px)
                            .onGloballyPositioned { if (i == selected) scene.anchor = it.boundsInRoot() }
                            .graphicsLayer {
                                translationY = motion.lift * k
                                if (launching && i == selected) { val s = 1.08f; scaleX = s; scaleY = s }
                            }
                            .focusRequester(focus[i])
                            .focusEffects(
                                onClick = {
                                    when (lesson) {
                                        Lesson.CHOOSE -> if (i == selected) { launching = true; complete() }
                                        Lesson.TAP -> if (i == selected) { launching = true; complete() }
                                        else -> Unit
                                    }
                                },
                                corner = 26f * scale, focusScale = HomeCompact.FOCUS_SCALE, sweep = true,
                                contextMenu = if (lesson == Lesson.HOLD || lesson == Lesson.OPTIONS) menu else null,
                                onFocusChange = {
                                    if (it) {
                                        selected = i
                                        if (lesson == Lesson.MOVE && i > 0) complete()
                                        scope.launch { row.animateScrollToItem(maxOf(0, i - 1)) }
                                    }
                                },
                                onLookChange = { focused = it },
                                // A finger: the first tap selects, a tap on the selected game starts it
                                onTouchTap = {
                                    if (lesson == Lesson.TAP) { if (i == selected) { launching = true; complete() } else selected = i; true } else false
                                },
                            )
                            .onPreviewKeyEvent { event ->
                                if (opens && event.type == KeyEventType.KeyUp && event.key == Key.DirectionDown) { if (!success) complete(); true }
                                else if (opens && event.key == Key.DirectionDown) true else false
                            }
                            .pointerInput(lesson) {
                                if (lesson == Lesson.PULL) detectVerticalDragGestures(
                                    onDragEnd = { if (drag <= -OverviewMotion.DRAG_OPENS && !success) complete(); drag = 0f },
                                    onDragCancel = { drag = 0f },
                                    onVerticalDrag = { change, amount -> change.consume(); drag = (drag + amount / k).coerceAtMost(0f) },
                                )
                            }
                            .clip(RoundedCornerShape((26f * scale).px)),
                    ) {
                        TutorialCover(hue, scale)
                        if (focused && opens && !success) GameInfoHint(true, { (-drag / OverviewMotion.DRAG_OPENS).coerceIn(0f, 1f) }, { complete() }, Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
            // Game info: the overview's opening lines rise over the row
            if (lesson == Lesson.INFO || lesson == Lesson.PULL) androidx.compose.animation.AnimatedVisibility(success,
                enter = fadeIn(tween(300)) + slideInVertically(tween(520, easing = EaseOut)) { it / 3 }) { InfoCard() }
            if (launching) androidx.compose.animation.AnimatedVisibility(true, Modifier.align(Alignment.TopCenter).padding(top = 20.px), enter = fadeIn()) {
                TutorialChip(Symbols.PLAY_ARROW, stringResource(R.string.tutorial_starting), LocalDelosColors.current.accent)
            }
        }
    }
}

private val COVERS = listOf(205f, 265f, 320f, 20f, 150f)

/** The demo covers' sizes: [ROW] the lessons' cover row, [STRIP] the small strip behind the menus; fractions of Home's full-size cover. */
internal object TutorialCovers {
    const val ROW = .78f
    const val STRIP = .62f
}

/** A demo cover's placeholder art, its title set as Home's covers set theirs at [scale] ([CoverTitle]): it breaks only between words. */
@Composable
private fun TutorialCover(hue: Float, scale: Float) {
    val title = CoverTitle.of(scale)
    PlaceholderArt(hue, hue + 40f, Symbols.SPORTS_ESPORTS, Modifier.fillMaxSize(), title = stringResource(R.string.tutorial_game),
        titleSize = title.size, titleInset = title.inset, titleBottom = title.bottom, titleFit = title.fit)
}

@Composable
private fun CoverStrip(dim: Boolean) {
    val scale = TutorialCovers.STRIP
    Row(Modifier.graphicsLayer { alpha = if (dim) .5f else 1f }, horizontalArrangement = Arrangement.spacedBy(30.px)) {
        COVERS.take(4).forEach { hue ->
            Box(Modifier.size((HomeCompact.TILE * scale).px, (HomeCompact.COVER_HEIGHT * scale).px).clip(RoundedCornerShape(18.px))) {
                TutorialCover(hue, scale)
            }
        }
    }
}

/** The overview's head in small: eyebrow, the title, playtime and two tags. */
@Composable
private fun InfoCard() {
    val colors = LocalDelosColors.current
    val shape = RoundedCornerShape(30.px)
    Column(Modifier.width(640.px).clip(shape).glass(colors.surface2).border(1.px, colors.line, shape).padding(36.px), verticalArrangement = Arrangement.spacedBy(18.px)) {
        OverviewEyebrow(stringResource(R.string.tutorial_info_title).uppercase(), colors.accent)
        BasicText(stringResource(R.string.tutorial_game), style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = 44.tpx))
        BasicText(stringResource(R.string.tutorial_info_played), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 26.tpx))
        Row(horizontalArrangement = Arrangement.spacedBy(12.px)) {
            OverviewTag(Symbols.SPORTS_ESPORTS, stringResource(R.string.tutorial_info_tag_adventure))
            OverviewTag(Symbols.IMAGE, stringResource(R.string.tutorial_info_tag_media))
        }
    }
}

@Composable
internal fun TutorialChip(icon: String, text: String, tint: Color) {
    val colors = LocalDelosColors.current
    val shape = RoundedCornerShape(40.px)
    Row(Modifier.clip(shape).glass(colors.surface2).border(1.px, tint.copy(alpha = .5f), shape).padding(horizontal = 26.px, vertical = 14.px),
        horizontalArrangement = Arrangement.spacedBy(12.px), verticalAlignment = Alignment.CenterVertically) {
        Symbol(icon, 32.tpx, tint, filled = true)
        BasicText(text, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 24.tpx))
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalDelosColors.current
    val shape = RoundedCornerShape(30.px)
    Column(Modifier.width(820.px).clip(shape).glass(colors.surface2).border(1.px, colors.line, shape).padding(24.px), content = content)
}

/** The ring that fills while Back or Guide is held, around the button. */
@Composable
private fun HoldRing(hold: () -> Float, modifier: Modifier, guideOnly: Boolean) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    Box(modifier.size(170.px), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = stagePx(8f, stage)
            drawCircle(Color.Black.copy(alpha = .35f))
            drawCircle(Color.White.copy(alpha = .25f), style = Stroke(w), radius = size.minDimension / 2f - w)
            val p = hold()
            if (p > 0f) drawArc(colors.accent, -90f, 360f * p, false, topLeft = Offset(w, w), size = androidx.compose.ui.geometry.Size(size.width - 2 * w, size.height - 2 * w), style = Stroke(w))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.px), verticalAlignment = Alignment.CenterVertically) {
            if (!guideOnly) GlyphButton(BACK_BUTTON, 44)
            GlyphButton(GUIDE, 44)
        }
    }
}

/** The stream's dock rising from the bottom of the game, as a tap on Back or Guide brings it. */
@Composable
private fun DockIn(visible: Boolean, modifier: Modifier) {
    androidx.compose.animation.AnimatedVisibility(visible, modifier.fillMaxWidth().padding(bottom = 18.px),
        enter = fadeIn(tween(260)) + slideInVertically(tween(560, easing = EaseOut)) { it / 2 }) {
        ScaledDock(focus = false, onPick = {})
    }
}

/** The dock with Disconnect and Quit to choose from; the focus starts on Disconnect. */
@Composable
private fun LeaveDock(modifier: Modifier, onPick: (BarItem) -> Unit) {
    Box(modifier.fillMaxWidth().padding(bottom = 18.px)) { ScaledDock(focus = true, start = BarItem.DISCONNECT, onPick = onPick) }
}

/** The stream's real dock, as wide as its tiles, scaled to fill the game frame's width and standing on its bottom edge. */
@Composable
private fun ScaledDock(focus: Boolean, start: BarItem = BarItem.RESUME, onPick: (BarItem) -> Unit) {
    val stage = LocalStage.current
    val items = BarItem.entries
    val labels = items.map { stringResource(DockLabels.labelRes(it, playStation = false, supersampling = false)) }
    val labelLines = DockLabels.lines(rememberDockLabelFits(labels))
    val geometry = remember(stage, labelLines) {
        val tiles = DockGeometry(stage.stageWidth, 48f, false, stage.textScale, stage.stageHeight, items).tilesWidth
        DockGeometry(tiles + 2f * 56f, 48f, false, stage.textScale, stage.stageHeight, items, labelLines)
    }
    val requesters = remember { items.associateWith { FocusRequester() } }
    var focused by remember { mutableStateOf(start) }
    val icons = listOf(Symbols.RESUME, Symbols.KEYBOARD, Symbols.OVERLAY, Symbols.NETWORK_CHECK, Symbols.DELOS_PEARL, Symbols.DELOS_TIDE, Symbols.MORE_HORIZ,
        Symbols.LOGOUT, Symbols.POWER_SETTINGS_NEW)
    val circles = items.mapIndexed { i, item -> BarCircleSpec(item, icons[i], labels[i]) { onPick(item) } }
    if (focus) InitialFocus(requesters.getValue(start))
    CompositionLocalProvider(LocalDockGeometry provides geometry) {
        androidx.compose.ui.layout.Layout({
            StreamMenuDock(stringResource(R.string.tutorial_game), circles, requesters, if (focus) focused else null, BarItem.RESUME, false,
                circles.first { it.item == focused }.label, { 2000f }, { 0f }, { 0f },
                { item, has -> if (has) focused = item }, rememberScrollState(), false, {}, {})
        }, Modifier.fillMaxWidth()) { measurables, constraints ->
            // Measured at its own size, laid out scaled down to the frame's width
            val dock = measurables.first().measure(androidx.compose.ui.unit.Constraints())
            val s = (constraints.maxWidth.toFloat() / dock.width).coerceAtMost(1f)
            val h = (dock.height * s).toInt()
            layout(constraints.maxWidth, h) {
                // The dock's own box keeps room under its tiles for the stream's hints: drop it by that much, so the tiles sit low in the frame
                dock.placeWithLayer((constraints.maxWidth - dock.width) / 2, (h - dock.height) / 2 + (h * .22f).toInt()) { scaleX = s; scaleY = s }
            }
        }
    }
}

/** The PlayStation rows' sizes (stage px): one column of [PS_ROW_WIDTH], or two columns with tighter rows (compact, LessonFit). */
private const val PS_ROW_WIDTH = 780f
private const val PS_ROW_GAP = 26f
private const val PS_GLYPH = 46f
private const val PS_GRID_PAD_X = 22f
private const val PS_GRID_PAD_Y = 14f
private const val PS_GRID_ROW_GAP = 14f

/**
 * A handheld's buttons on a PlayStation stream: Select (tap: touchpad, hold: Create) and Back (hold: PS). On a compact stage the rows
 * narrow to the stage less its reach, or stand in two columns ([LessonFit.psColumns]).
 */
@Composable
private fun PsButtons(tapped: Boolean) {
    val stage = LocalStage.current
    val fit = LocalLessonFit.current
    androidx.compose.foundation.layout.BoxWithConstraints(contentAlignment = Alignment.Center) {
        val room = maxWidth.value / stage.dpPerPx - 2 * LessonSize.REACH
        val select = @Composable { width: Float, grid: Boolean ->
            PsButtonRow(Glyph.MENU_LEFT, stringResource(R.string.tutorial_ps_select_tap), Symbols.PAD_DUALSENSE_TOUCHPAD, tapped, width, grid)
        }
        val hold = @Composable { width: Float, grid: Boolean ->
            PsButtonRow(Glyph.MENU_LEFT, stringResource(R.string.tutorial_ps_select_hold), Symbols.PAD_DUALSENSE_CREATE, false, width, grid)
        }
        val back = @Composable { width: Float, grid: Boolean ->
            PsButtonRow(BACK_BUTTON, stringResource(R.string.tutorial_ps_back_hold), Symbols.PAD_DUALSENSE_PS, false, width, grid)
        }
        if (fit.psColumns == 2) {
            val column = (minOf(LessonSize.PS_GRID_MAX, room) - LessonSize.PS_GRID_GAP) / 2f
            Column(verticalArrangement = Arrangement.spacedBy(LessonSize.PS_GRID_GAP.px)) {
                Row(horizontalArrangement = Arrangement.spacedBy(LessonSize.PS_GRID_GAP.px)) { select(column, true); hold(column, true) }
                back(column, true)
            }
        } else {
            val width = if (fit.layout == LessonLayout.TODAY) PS_ROW_WIDTH else minOf(PS_ROW_WIDTH, room)
            Column(verticalArrangement = Arrangement.spacedBy(PS_ROW_GAP.px)) {
                select(width, false)
                hold(width, false)
                back(width, false)
            }
        }
    }
}

@Composable
private fun PsButtonRow(glyph: Glyph, text: String, result: String, lit: Boolean, width: Float, grid: Boolean) {
    val colors = LocalDelosColors.current
    val shape = RoundedCornerShape(26.px)
    val tint = if (lit) TutorialGreen else colors.line
    Row(Modifier.width(width.px).clip(shape).glass(colors.surface2).border(1.5.px, tint, shape)
        .padding(horizontal = (if (grid) PS_GRID_PAD_X else 30f).px, vertical = (if (grid) PS_GRID_PAD_Y else 22f).px),
        horizontalArrangement = Arrangement.spacedBy((if (grid) PS_GRID_ROW_GAP else 22f).px), verticalAlignment = Alignment.CenterVertically) {
        GlyphButton(glyph, PS_GLYPH.toInt())
        BasicText(text, Modifier.weight(1f), style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 27.tpx))
        Symbol(Symbols.ARROW_FORWARD, 30.tpx, colors.text3)
        Symbol(result, 54.tpx, if (lit) TutorialGreen else colors.accent)
    }
}

/** The DualSense touchpad: the screen of a PlayStation stream; fingers leave glowing trails, a tap completes the lesson. */
@Composable
private fun PsTouchpad(complete: () -> Unit) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val trail = remember { mutableStateListOf<Offset>() }
    val shape = RoundedCornerShape(40.px)
    // On a compact stage the pad scales to the lit stage (LessonFit, L7)
    val scale = LocalLessonFit.current.elementScale
    Box(Modifier.width((LessonSize.TOUCHPAD.width * scale).px).height((LessonSize.TOUCHPAD.height * scale).px).clip(shape).glass(colors.surface2).border(2.px, colors.accent.copy(alpha = .4f), shape)
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                trail.clear(); trail.add(down.position)
                do {
                    val event = awaitPointerEvent()
                    event.changes.forEach { if (it.pressed) { trail.add(it.position); if (trail.size > 40) trail.removeAt(0) } }
                } while (event.changes.any { it.pressed })
                complete()
            }
        }) {
        Canvas(Modifier.fillMaxSize()) {
            trail.forEachIndexed { i, p ->
                val a = (i + 1f) / trail.size
                drawCircle(colors.accent.copy(alpha = .5f * a), radius = stagePx(10f + 18f * a, stage), center = p)
            }
        }
        Symbol(Symbols.PAD_DUALSENSE_TOUCHPAD, 120.tpx, colors.text.copy(alpha = .25f), modifier = Modifier.align(Alignment.Center))
    }
}

/** The left-edge swipe of Home (the shell's band and thresholds), opening the tutorial's side menu. */
private fun Modifier.edgeSwipe(scene: SceneState, complete: () -> Unit, k: Float): Modifier = this.sideMenuSwipe(
    canOpen = { true }, isOpen = { scene.side },
    onStart = { scene.sideDrag.engaged = true },
    onMove = { _, travel -> scene.sideDrag.progress = SideMenuSwipe.progress(0f, travel, 680f * k) },
    onEnd = { _, travel, _ ->
        val open = SideMenuSwipe.progress(0f, travel, 680f * k) > .4f
        if (open) { scene.side = true; complete() }
        scene.sideDrag.engaged = false
        scene.sideDrag.progress = 0f
    },
)

/** A swipe up from the bottom band of the frame, as the stream's own (StreamMenu: up more than sideways, from the bottom fifth). */
private fun Modifier.bottomSwipe(onOpen: () -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (down.position.y < size.height * .72f) return@awaitEachGesture
        var end = down.position
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            event.changes.firstOrNull { it.id == down.id }?.let { end = it.position }
        } while (event.changes.any { it.pressed })
        val dy = down.position.y - end.y
        if (dy > size.height * .12f && dy > kotlin.math.abs(end.x - down.position.x)) onOpen()
    }
}

/** The hint bar of a page: the lesson's own button and Skip (Y; a tap for a finger), both essential: a narrow bar keeps them. */
@Composable
private fun TutorialHints(page: Page, lesson: Lesson?, touch: Boolean, skip: () -> Unit, modifier: Modifier) {
    val hints = when (page) {
        Page.Intro, Page.End -> return
        Page.Input -> listOf(Hint(Glyph.A, stringResource(R.string.shell_hint_select)), Hint(Glyph.Y, stringResource(R.string.tutorial_skip_all), tappable = true, keep = HintKeep.ESSENTIAL))
        is Page.Opening -> listOf(Hint(Glyph.A, stringResource(R.string.tutorial_continue)), Hint(Glyph.Y, stringResource(R.string.tutorial_skip), tappable = true, keep = HintKeep.ESSENTIAL))
        is Page.Learn -> listOfNotNull(
            lesson?.takeIf { !touch }?.let { Hint(it.glyphs.first(), stringResource(it.action), keep = HintKeep.ESSENTIAL) },
            Hint(Glyph.Y, stringResource(R.string.tutorial_skip), tappable = true, keep = HintKeep.ESSENTIAL),
        )
    }.adaptedTo(ControllerGlyphs.kind)
    // Zoomed by the interface scale like the shell's hint bar, so ScreenFooter.PAGE_HINT_BAR holds its height
    ZoomedBar(LocalStage.current.textScale) { HintBar(hints, null, modifier.padding(ScreenInsets.PAGE_HINT_LIFT.px), onTap = { skip() }) }
}

/**
 * The end: a ring drawn round a check, sparks, "Pair your first device" and Let's start (a replay: "That's everything" and Done). When
 * the device benchmark follows ([benchmarkNext], owner 2026-12-14): "One last step", "Let's test your device" and Start the benchmark.
 */
@Composable
private fun EndPage(key: Any, replay: Boolean, benchmarkNext: Boolean, onDone: () -> Unit) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val entrance = rememberEntrance(key)
    val focus = remember { FocusRequester() }
    InitialFocus(focus)
    val kicker = stringResource(when { replay -> R.string.tutorial_end_replay_kicker; benchmarkNext -> R.string.tutorial_end_benchmark_kicker; else -> R.string.tutorial_end_kicker })
    val title = stringResource(when { replay -> R.string.tutorial_end_replay; benchmarkNext -> R.string.tutorial_end_benchmark; else -> R.string.tutorial_end })
    val note = stringResource(when { replay -> R.string.tutorial_end_replay_note; benchmarkNext -> R.string.tutorial_end_benchmark_note; else -> R.string.tutorial_end_note })
    val kickerStyle = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx, letterSpacing = .24.em)
    val titleStyle = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = (if (stage.compact) 60 else 84).tpx, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    val noteStyle = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 30.tpx, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    // The content area under and over the edges (audit P1 #22); on a compact stage the Start button's ring counted in place of its 44 px
    // room; the note no wider than the area
    val room = if (stage.compact) 0f else EndSize.BUTTON_ROOM
    val area = stage.contentArea(ScreenHeader.EDGE, ScreenFooter.EDGE, reach = if (stage.compact) EndSize.BUTTON_REACH else 0f)
    val side = if (stage.compact) Compact.MARGIN else 0f
    val width = stage.stageWidth - 2 * side - stage.safe.left - stage.safe.right
    val noteWidth = minOf(EndSize.NOTE_MAX, width)
    val measurer = rememberTextMeasurer()
    val k = stage.dpPerPx * LocalDensity.current.density
    val fit = remember(kicker, title, note, k, stage) {
        fun height(text: String, style: TextStyle, w: Float) =
            measurer.measure(text, style, constraints = Constraints(maxWidth = (w * k).toInt().coerceAtLeast(1))).size.height / k
        endPageFit(area.height, stage.compactScale, height(kicker.uppercase(), kickerStyle, width), height(title, titleStyle, width), height(note, noteStyle, noteWidth), room)
    }
    val f = fit.gapScale
    val small = fit.layout == EndLayout.C
    Column(Modifier.fillMaxSize().padding(top = area.top.px, bottom = area.bottom.px, start = (side + stage.safe.left).px, end = (side + stage.safe.right).px),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        val kickerText = @Composable { modifier: Modifier -> TutorialKicker(kicker, modifier.graphicsLayer { stagger(entrance(), 400f) }, TutorialGreen) }
        if (small) {
            // C: the check in the kicker's row
            Row(horizontalArrangement = Arrangement.spacedBy(EndSize.SMALL_ROW_GAP.px), verticalAlignment = Alignment.CenterVertically) {
                SuccessCheck(entrance, diameter = EndSize.CHECK_SMALL)
                kickerText(Modifier)
            }
        } else {
            SuccessCheck(entrance, diameter = fit.check)
            kickerText(Modifier.padding(top = (EndSize.KICKER_GAP * f).px))
        }
        BasicText(title, Modifier.padding(top = (EndSize.TITLE_GAP * f).px).graphicsLayer { stagger(entrance(), 480f, 40f) }, style = titleStyle)
        BasicText(note, Modifier.padding(top = (EndSize.NOTE_GAP * f).px).widthIn(max = noteWidth.px).graphicsLayer { stagger(entrance(), 560f) }, style = noteStyle)
        val buttonGap = if (small) EndSize.BUTTON_GAP_SMALL else maxOf(EndSize.BUTTON_GAP_MIN, EndSize.BUTTON_GAP * f)
        Box(Modifier.padding(top = buttonGap.px).graphicsLayer { stagger(entrance(), 680f, 30f) }) {
            TutorialStartButton(stringResource(when { replay -> R.string.shell_hint_done; benchmarkNext -> R.string.tutorial_start_benchmark; else -> R.string.tutorial_start }),
                when { replay -> Symbols.CHECK; benchmarkNext -> Symbols.SPEED; else -> Symbols.PLAY_ARROW }, onDone, focus, room)
        }
    }
}
