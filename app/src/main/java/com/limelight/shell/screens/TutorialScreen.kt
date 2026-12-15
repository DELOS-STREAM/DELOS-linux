package com.limelight.shell.screens

import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.KeyEvent as AndroidKey
import com.limelight.shell.platform.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.SubcomposeLayout
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.font.FontWeight
import com.limelight.R
import com.limelight.shell.*
import com.limelight.shell.ui.*
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.settings.FirstUseHintStore
import com.limelight.shell.settings.TutorialStore
import com.limelight.shell.settings.StreamMenuKeyboard
import com.limelight.shell.settings.StreamMenuSettings
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Debug screen previews only (`preview_screen tutorial`): the [page] ([previewKey]) to open on, the [input] the lessons are for
 * (controller, touch, keyboard, remote) and whether the end page names the device benchmark ([benchmarkNext]).
 */
internal object TutorialPreview {
    var page: String? = null
    var input: String? = null
    var benchmarkNext: Boolean? = null
}

/** What a lesson page shows and has been done on it: its step, success, wrong presses, Continue, and the scene's layers. */
@Stable
private class LessonState(menuOpen: Boolean) {
    var step by mutableIntStateOf(0)
    var success by mutableStateOf(false)
    var wrong by mutableIntStateOf(0)
    var continueShown by mutableStateOf(false)
    var menu by mutableStateOf(menuOpen)
    var anchor by mutableStateOf<Rect?>(null)
    var info by mutableStateOf(false)
    var launching by mutableStateOf(false)
    var stream by mutableStateOf(false)
    /** Guide held since (uptime ms; 0 while up) and whether a hold reached Guide (the "Guide sent" chip, never the lesson). */
    var guideSince by mutableLongStateOf(0L)
    var guideSent by mutableStateOf(false)
    var picked by mutableStateOf<BarItem?>(null)
}

/**
 * The tutorial (owner, 2026-12-16; prototype `build/tutorial-remaster-proto`, variant A): "How do you play?" with only the inputs the
 * device has, five short lessons for the input chosen (move and pick, go back, Game info and options, the stream menu, disconnect or
 * quit), each waiting for the real input with Continue after 6 s or two wrong presses, and today's end page; the rest is taught by
 * one-time hints where it is first met. Every page has a way out ([TutorialPlan.wayOut]); Back only goes back, except on the page that
 * teaches it. [paired]: a device is paired already (a returning player's end page names no pairing). [onDone]: the end page's button.
 */
@Composable
fun TutorialScreen(screen: Screen.Tutorial, keys: GlobalKeys, paired: Boolean, onDone: () -> Unit) {
    val shell = LocalShell.current
    val feedback = LocalFeedback.current
    val res = textResources()
    val context = LocalContext.current
    val tutorialStore = remember(context) { TutorialStore(context) }
    val hintStore = remember(context) { FirstUseHintStore(context) }
    val benchmarkNext = remember(context) { TutorialPreview.benchmarkNext ?: (!screen.replay && com.limelight.shell.deviceBenchmarkDue(context)) }
    val profileSettings = remember(context) { ProfileStore.currentSettings(context) }
    val device = rememberTutorialDevice(profileSettings)
    var input by rememberSaveable {
        mutableStateOf(TutorialPreview.input?.let { name -> TutorialInput.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } }
            ?: TutorialPlan.startInput(device, currentTutorialInput()))
    }
    val list = remember(input, device, screen.run) { TutorialPlan.pages(input, device, screen.run) }
    var index by rememberSaveable { mutableIntStateOf(TutorialPreview.page?.let { key -> list.indexOfFirst { it.previewKey() == key } }?.coerceAtLeast(0) ?: 0) }
    var forward by remember { mutableStateOf(true) }
    val page = list[index.coerceIn(list.indices)]
    LaunchedEffect(page) {
        if (page is Page.End) {
            tutorialStore.markSeen()
            // Watching it again shows the first-use hints again too
            if (screen.replay) hintStore.resetAll()
        }
    }
    val go: (Int) -> Unit = { to -> forward = to > index; index = to.coerceIn(list.indices) }
    val next = { go(index + 1) }
    val lessonId = (page as? Page.Learn)?.lesson
    val lesson = remember(lessonId, input, device) { lessonId?.let { TutorialPlan.lesson(it, input, device) } }
    val control = remember(input, device) { TutorialPlan.streamControl(input, device) }
    val state = remember(index, input) { LessonState(menuOpen = lessonId == LessonId.BACK) }
    val step = lesson?.steps?.getOrNull(state.step)
    val wayOut = TutorialPlan.wayOut(input)
    var skipFocus by remember { mutableStateOf(false) }
    var ySince by remember { mutableLongStateOf(0L) }
    var skipHold by remember { mutableFloatStateOf(0f) }

    val complete: () -> Unit = { if (!state.success) { feedback.play(Cue.COMPLETE); state.success = true } }
    // The next step of the lesson, or the next page
    val advance: () -> Unit = {
        val steps = lesson?.steps.orEmpty()
        if (state.step < steps.lastIndex) {
            state.step++
            state.success = false
            state.wrong = 0
            state.continueShown = false
            state.info = false
            state.launching = false
        } else next()
    }
    LaunchedEffect(index, input, state.step, state.success) { if (state.success) { delay(1600); advance() } }
    // Rule 1, no dead end: Continue after 6 s without the right input (a step that A itself does never needs it)
    LaunchedEffect(index, input, state.step) {
        if (step == null || step.selfConfirming) return@LaunchedEffect
        delay(TutorialPlan.CONTINUE_AFTER_MS)
        state.continueShown = true
    }
    val wrong: () -> Unit = {
        state.wrong++
        if (step != null && !step.selfConfirming && state.wrong >= TutorialPlan.CONTINUE_AFTER_WRONG) state.continueShown = true
    }
    val skipAll: () -> Unit = {
        feedback.play(Cue.BACK)
        tutorialStore.markSeen()
        skipFocus = false
        go(TutorialPlan.end(list))
    }
    val skipPage: () -> Unit = {
        feedback.play(Cue.BACK)
        if (page is Page.Input) skipAll() else next()
    }
    val openStream: () -> Unit = { state.stream = true; complete() }
    val leave: () -> Unit = { tutorialStore.markSeen(); shell.navigate(screen.back ?: Screen.Settings) }
    // Back on the first page points at the way out (a first run cannot be left by Back)
    val nudge: () -> Unit = {
        when (wayOut) {
            WayOut.SKIP_PILL -> skipFocus = true
            WayOut.TAP_PILLS -> feedback.play(Cue.ERROR)
            WayOut.HOLD_Y -> shell.showToast(res.getString(R.string.tutorial_hold_skip_all), Symbols.INFO)
        }
    }
    // Back: an open layer first, then the lesson where Back is what it teaches, then one page back
    val back: () -> Unit = {
        when {
            skipFocus -> skipFocus = false
            shell.picker != null -> { feedback.play(Cue.MENU_CLOSE); shell.closePicker() }
            lessonId == LessonId.BACK && state.menu -> { state.menu = false; feedback.play(Cue.BACK); complete() }
            state.menu -> state.menu = false
            page is Page.Intro -> leave()
            page is Page.End -> Unit
            else -> {
                val to = TutorialPlan.backTarget(index)
                when {
                    to != null && list[to] !is Page.Intro -> { feedback.play(Cue.BACK); go(to) }
                    screen.replay -> leave()
                    else -> nudge()
                }
            }
        }
    }
    var tryPill by remember(index, input) { mutableStateOf(false) }
    val chord = remember(control) { control?.chord?.takeIf { it.isNotEmpty() }?.let { ButtonShortcut(it) { if (lessonId == LessonId.STREAM) openStream() } } }
    val keyboardCombo = remember { StreamMenuKeyboard.Combo() }
    val handle by rememberUpdatedState<(AndroidKey) -> Boolean>({ event ->
        handleKey(event, KeyContext(page, lessonId, step, state, control, chord, keyboardCombo, wayOut, skipFocus, input, device),
            onSkipFocus = { skipFocus = it }, onY = { down, at -> if (down) { if (ySince == 0L) ySince = at } else { val held = ySince != 0L && at - ySince >= TutorialPlan.SKIP_HOLD_MS; val was = ySince; ySince = 0L; skipHold = 0f; if (was != 0L && !held) skipPage() } },
            skipAll = skipAll, complete = complete, openStream = openStream, wrong = wrong, advance = advance, back = back)
    })
    // A held Y (F) fills its ring; at the hold time the whole tutorial is skipped
    LaunchedEffect(ySince) {
        val since = ySince
        if (since == 0L) return@LaunchedEffect
        while (ySince == since) {
            val held = com.limelight.shell.platform.SystemClock.uptimeMillis() - since
            skipHold = (held / TutorialPlan.SKIP_HOLD_MS.toFloat()).coerceIn(0f, 1f)
            if (held >= TutorialPlan.SKIP_HOLD_MS) { ySince = 0L; skipHold = 0f; skipAll(); break }
            withFrameNanos { }
        }
    }
    // Guide held in the stream lesson: at the hold time the PC would get Guide (the chip), not the menu
    LaunchedEffect(state.guideSince) {
        val since = state.guideSince
        if (since == 0L) return@LaunchedEffect
        while (state.guideSince == since) {
            if (com.limelight.shell.platform.SystemClock.uptimeMillis() - since >= TUTORIAL_HOLD_MS) { state.guideSent = true; break }
            withFrameNanos { }
        }
    }
    // The pad's global buttons are the tutorial's while it runs: Home's side menu, options and filters must not open behind it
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
    BackHandler(onBack = back)

    val haze = rememberHazeState()
    val reduced = LocalReducedMotion.current
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().hazeSource(haze)) {
            AnimatedContent(index to input, transitionSpec = { pageSlide(forward, reduced) }, label = "tutorialPage") { (at, shownInput) ->
                val shown = list.getOrNull(at.coerceIn(list.indices)) ?: return@AnimatedContent
                // Every page holds the focus somewhere (its own element asks after this), or the window would drop the pad's keys
                // only when the page's own element has not taken it: asking the page box after its card pulls the focus up to the box,
                // where the D-pad finds nothing to move to. The input page lays its cards out again once it knows its variant, which drops
                // the focus they had; the box then catches it and hands it on to its first element (owner, 2026-12-15: no focus after a
                // cold start)
                val pageFocus = remember { FocusRequester() }
                var holdsFocus by remember { mutableStateOf(false) }
                var boxFocused by remember { mutableStateOf(false) }
                val windowInfo = androidx.compose.ui.platform.LocalWindowInfo.current
                val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
                // Only the page coming in keeps the focus: the leaving one asking it back while both are on screen tossed it between
                // them every frame of the slide, a buzz each time (owner, 2026-12-16)
                val incoming = at == index && shownInput == input
                // Within two frames of losing it, so the first card never shows without its focus (owner, 2026-12-15)
                LaunchedEffect(holdsFocus, incoming) {
                    if (holdsFocus || !incoming) return@LaunchedEffect
                    snapshotFlow { windowInfo.isWindowFocused }.first { it }
                    repeat(2) { withFrameNanos { } }
                    if (!holdsFocus) runCatching { pageFocus.requestFocus() }
                }
                LaunchedEffect(boxFocused, incoming) {
                    // the page's element may not be laid out yet: try each frame while the box still holds the focus
                    while (incoming && boxFocused && !focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Enter)) withFrameNanos { }
                }
                Box(Modifier.fillMaxSize().onFocusChanged { holdsFocus = it.hasFocus; boxFocused = it.isFocused }.focusRequester(pageFocus).focusable()) {
                    when (shown) {
                        Page.Intro -> WelcomeIntro(onBegin = next, onSkip = null)
                        Page.Input -> InputPage(TutorialPlan.inputCards(device), shownInput, device) { picked ->
                            forward = true
                            input = picked
                            index = TutorialPlan.firstLesson(TutorialPlan.pages(picked, device, screen.run))
                        }
                        is Page.Learn -> {
                            val text = TutorialPlan.lesson(shown.lesson, shownInput, device)
                            val current = at == index && shownInput == input
                            val s = if (current) state else remember { LessonState(shown.lesson == LessonId.BACK) }
                            val shownStep = text.steps[s.step.coerceIn(text.steps.indices)]
                            val chordLabel = control?.chord?.takeIf { it.isNotEmpty() }?.let { StreamMenuSettings.label(res, it) }
                            val arg = chordLabel ?: text.bodyArg
                            TutorialLessonPage(
                                at, stringResource(R.string.tutorial_step, stringResource(shown.lesson.group), shown.index + 1, shown.count),
                                stringResource(text.title),
                                (if (arg != null) res.getString(text.body, arg) else res.getString(text.body)) + (text.extra?.let { " " + res.getString(it) } ?: ""),
                                (chordLabel ?: shownStep.arg)?.let { res.getString(shownStep.action, it) } ?: res.getString(shownStep.action),
                                shownStep.glyphs, if (text.steps.size > 1) "${s.step + 1} / ${text.steps.size}" else null, // l10n-ignore: step count
                                current && s.success, stringResource(R.string.tutorial_success),
                                scene = sceneNeed(shown.lesson),
                                progress = { TutorialProgress(shown.index, shown.count) },
                                continueShown = current && s.continueShown,
                                onTryPill = { if (at == index && shownInput == input) tryPill = it },
                                fitActions = text.steps.mapIndexed { i, candidate ->
                                    Triple(candidate.glyphs, (chordLabel ?: candidate.arg)?.let { res.getString(candidate.action, it) } ?: res.getString(candidate.action),
                                        if (text.steps.size > 1) "${i + 1} / ${text.steps.size}" else null) // l10n-ignore: step count
                                },
                            ) {
                                LessonScene(shown.lesson, shownStep.goal, shownInput, s, complete, openStream, wrong)
                                val ghost = if (shownInput == TutorialInput.TOUCH) ghostFor(shownStep.goal) else null
                                if (ghost != null && !(current && s.success)) GhostFinger(ghost, Modifier.matchParentSize())
                            }
                        }
                        Page.End -> EndPage(at, endKind(screen.run, benchmarkNext, paired), onDone)
                    }
                }
            }
        }
        // The real layers of the shell, opened by the lessons. One menu object while it is open: the layer keys its card
        // on it, and a fresh object per recomposition (the cover's anchor arriving recomposes this screen) would rebuild
        // the card and restart its rows' entrance — an empty shell first, the content popping in afterwards.
        val menu = remember(state, lessonId, state.menu) {
            if (state.menu) ContextMenu(res.getString(R.string.tutorial_game), listOf(
                MenuItem(Symbols.PLAY_ARROW, res.getString(R.string.shell_hint_start)) { menuPick(lessonId, state, wrong) },
                MenuItem(Symbols.IMAGE, res.getString(R.string.tutorial_menu_artwork)) { menuPick(lessonId, state, wrong) },
                MenuItem(Symbols.TUNE, res.getString(R.string.tutorial_menu_settings)) { menuPick(lessonId, state, wrong) },
                MenuItem(Symbols.VISIBILITY_OFF, res.getString(R.string.tutorial_menu_hide)) { menuPick(lessonId, state, wrong) },
            ), MenuHeader(res.getString(R.string.tutorial_menu_status))) else null
        }
        // A tap beside the menu closes it, as on Home: the Back lesson's way for a finger
        Scrim(menu != null, light = true, haze = haze) {
            state.menu = false
            if (lessonId == LessonId.BACK) { feedback.play(Cue.BACK); complete() }
        }
        ContextMenuLayer(menu, state.anchor, emptyList(), {}, haze) { state.menu = false; if (lessonId == LessonId.BACK) complete() }
        TutorialHints(page, step, state, wayOut, skipFocus, tryPill, { skipHold }, skipPage, skipAll, advance, Modifier.align(Alignment.BottomCenter))
    }
}

/** A row of the tutorial's demo menu: the Back lesson teaches closing it, so a row there is a wrong press; elsewhere it closes. */
private fun menuPick(lesson: LessonId?, state: LessonState, wrong: () -> Unit) {
    if (lesson == LessonId.BACK) wrong() else state.menu = false
}

/** The end page's texts: the benchmark next, a replay's "That's everything", a returning player's with devices, or pairing. */
private enum class EndKind { BENCHMARK, DONE, PAIR }

private fun endKind(run: TutorialRun, benchmarkNext: Boolean, paired: Boolean): EndKind = when {
    benchmarkNext -> EndKind.BENCHMARK
    run == TutorialRun.REPLAY || (run == TutorialRun.RETURNING && paired) -> EndKind.DONE
    else -> EndKind.PAIR
}

/** The ghost finger's gesture for a touch step. */
private fun ghostFor(goal: StepGoal): GhostPath? = when (goal) {
    StepGoal.FOCUS_MOVE -> GhostPath.SWIPE_LEFT
    StepGoal.SELECT -> GhostPath.DOUBLE_TAP
    StepGoal.INFO -> GhostPath.PULL_UP
    StepGoal.OPTIONS -> GhostPath.HOLD
    StepGoal.STREAM_MENU -> GhostPath.SWIPE_UP_BOTTOM
    else -> null
}

/** What [handleKey] reads of the page. */
private class KeyContext(
    val page: Page, val lesson: LessonId?, val step: LessonStep?, val state: LessonState, val control: StreamControl?, val chord: ButtonShortcut?,
    val keyboard: StreamMenuKeyboard.Combo, val wayOut: WayOut, val skipFocus: Boolean, val input: TutorialInput, val device: TutorialDevice,
)

/**
 * The tutorial's own key handling (keys.capture, keys as the shell maps them): true consumes the event. The remote's Skip pill first,
 * then Y's skip (a held Y skips the tutorial), the stream lesson's controls, the options buttons; the other pad buttons count as wrong
 * presses. D-pad and A go to the focused element; Back goes to [back] through the BackHandler unless it is the stream lesson's control.
 */
private fun handleKey(
    event: AndroidKey, c: KeyContext, onSkipFocus: (Boolean) -> Unit, onY: (down: Boolean, at: Long) -> Unit, skipAll: () -> Unit,
    complete: () -> Unit, openStream: () -> Unit, wrong: () -> Unit, advance: () -> Unit, back: () -> Unit,
): Boolean {
    val up = event.action == AndroidKey.ACTION_UP && event.repeatCount == 0 && !event.isCanceled
    val down = event.action == AndroidKey.ACTION_DOWN && event.repeatCount == 0
    val learning = c.page is Page.Learn || c.page is Page.Input
    val confirm = event.keyCode == ShellKeys.KEYCODE_BUTTON_A || event.keyCode == ShellKeys.KEYCODE_ENTER || event.keyCode == ShellKeys.KEYCODE_DPAD_CENTER
    // The remote's Skip the tutorial pill, reached with Up: OK skips, Down or Back returns to the page
    if (c.skipFocus) {
        when {
            confirm -> if (up) skipAll()
            event.keyCode == ShellKeys.KEYCODE_DPAD_DOWN || event.keyCode == ShellKeys.KEYCODE_BACK || event.keyCode == ShellKeys.KEYCODE_BUTTON_B -> if (up) onSkipFocus(false)
        }
        return true
    }
    if (c.wayOut == WayOut.SKIP_PILL && learning && event.keyCode == ShellKeys.KEYCODE_DPAD_UP && !(c.lesson == LessonId.BACK && c.state.menu)) {
        if (down) onSkipFocus(true)
        return true
    }
    // The keyboard's stream menu shortcut: the keyboard's stream lesson, a wrong press anywhere else
    val combo = c.keyboard.onKey(event.keyCode, event.action, event.repeatCount, event.isCtrlPressed, event.isAltPressed, event.isShiftPressed, event.isMetaPressed)
    if (combo != StreamMenuKeyboard.Step.PASS) {
        if (combo == StreamMenuKeyboard.Step.OPEN) {
            if (c.lesson == LessonId.STREAM && c.input == TutorialInput.KEYBOARD && !c.state.success) openStream() else wrong()
        }
        return true
    }
    // A TV's stream menu buttons, held together and let go
    if (c.lesson == LessonId.STREAM && c.chord != null && event.keyCode in c.control!!.chord) {
        if (!c.state.success && !event.isCanceled) c.chord.onKey(event.keyCode, event.action, event.repeatCount)
        return true
    }
    when (event.keyCode) {
        ShellKeys.KEYCODE_BUTTON_Y -> {
            if (learning && c.wayOut != WayOut.SKIP_PILL) {
                if (down) onY(true, event.downTime)
                else if (event.action == AndroidKey.ACTION_UP) onY(false, event.eventTime)
            }
            return true
        }
        ShellKeys.KEYCODE_BUTTON_MODE -> {
            // Guide: a tap opens the stream menu where Guide is the lesson's control; a hold would be Guide on the PC (the chip)
            if (c.lesson == LessonId.STREAM && !c.device.tv && GUIDE in c.control?.glyphs.orEmpty().flatten()) {
                if (down) c.state.guideSince = event.downTime
                else if (event.action == AndroidKey.ACTION_UP) {
                    val held = event.eventTime - event.downTime
                    c.state.guideSince = 0L
                    if (held < TUTORIAL_HOLD_MS && !event.isCanceled && !c.state.success) openStream()
                }
            } else if (up) wrong()
            return true
        }
        ShellKeys.KEYCODE_BACK -> {
            // The system's Back (not B's): the stream lesson's control where it opens the menu (a remote, a handheld, a phone)
            if (event.flags and AndroidKey.FLAG_FALLBACK != 0) return false
            if (c.lesson == LessonId.STREAM && c.control?.backIsAction == true) {
                if (up && !c.state.success) openStream()
                return true
            }
            return false
        }
        ShellKeys.KEYCODE_BUTTON_START, ShellKeys.KEYCODE_BUTTON_X -> {
            if (up) {
                if (c.lesson == LessonId.INFO && c.step?.goal == StepGoal.OPTIONS && !c.state.success) { c.state.menu = true; complete() }
                else wrong()
            }
            return true
        }
        ShellKeys.KEYCODE_BUTTON_SELECT, ShellKeys.KEYCODE_BUTTON_L1, ShellKeys.KEYCODE_BUTTON_R1, ShellKeys.KEYCODE_BUTTON_L2, ShellKeys.KEYCODE_BUTTON_R2 -> {
            if (up) wrong()
            return true
        }
    }
    // A confirms Continue where the step offers it (a step A itself does goes on to its element)
    if (confirm && c.state.continueShown && c.step?.selfConfirming == false && !c.state.success && !c.state.menu) {
        if (up) advance()
        return true
    }
    return false
}

/**
 * "How do you play?": the kicker, heading and note over the choice cards ([cards]: only the inputs the device has), centred in the
 * content area and fitted to it by [TutorialInputFit]: side by side, the cards and their icons scale (text and gaps stay); where they do
 * not fit side by side (a compact stage, three cards on a narrow one) the cards stack, each icon beside its text ([TutorialInputFit.stack]).
 */
@Composable
private fun InputPage(cards: List<TutorialInput>, current: TutorialInput, device: TutorialDevice, onPick: (TutorialInput) -> Unit) {
    val stage = LocalStage.current
    val colors = LocalDelosColors.current
    val entrance = rememberEntrance("input")
    val requesters = remember(cards) { cards.associateWith { FocusRequester() } }
    // The first card (left or top) always starts with the focus (owner, 2026-12-15)
    InitialFocus(requesters.getValue(cards.first()))
    data class Card(val input: TutorialInput, val title: String, val note: String, val icon: String)
    val choices = cards.map { input ->
        when (input) {
            TutorialInput.CONTROLLER -> Card(input, stringResource(R.string.tutorial_controller), stringResource(when {
                device.tv -> R.string.tutorial_controller_tv_note
                device.pad == PadKind.DECK -> R.string.tutorial_controller_deck_note
                else -> R.string.tutorial_controller_note
            }), Symbols.SPORTS_ESPORTS)
            TutorialInput.TOUCH -> Card(input, stringResource(R.string.tutorial_touch), stringResource(R.string.tutorial_touch_note), Symbols.TOUCH_APP)
            TutorialInput.KEYBOARD -> Card(input, stringResource(R.string.tutorial_keyboard), stringResource(R.string.tutorial_keyboard_note), Symbols.KEYBOARD)
            TutorialInput.REMOTE -> Card(input, stringResource(R.string.tutorial_remote), stringResource(R.string.tutorial_remote_note), Symbols.REMOTE_TV)
        }
    }
    // Every input the device has now wears its badge at once (TutorialPlan.presence)
    val current = currentTutorialInput()
    val padConnected = com.limelight.shell.ui.ControllerGlyphs.padConnected
    val badges = cards.associateWith { input ->
        when (TutorialPlan.presence(input, device, padConnected, current)) {
            TutorialPlan.Presence.CONNECTED -> stringResource(if (input == TutorialInput.KEYBOARD) R.string.tutorial_keyboard_connected else R.string.tutorial_controller_connected)
            TutorialPlan.Presence.AVAILABLE -> stringResource(R.string.tutorial_touch_available)
            null -> null
        }
    }
    val kickerText = stringResource(R.string.tutorial_input_kicker)
    val upperKicker = kickerText.uppercase(com.limelight.shell.platform.LocalConfiguration.current.locales[0])
    val headingText = stringResource(R.string.tutorial_input)
    val introText = stringResource(R.string.tutorial_input_note)
    val kickerStyle = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx, letterSpacing = .24.em)
    val headingStyle = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.Bold,
        fontSize = (if (stage.compact) TutorialInputFit.COMPACT_HEADING else 82f).tpx)
    val introStyle = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 30.tpx)
    val kicker: @Composable () -> Unit = { TutorialKicker(kickerText, Modifier.graphicsLayer { stagger(entrance(), 0f) }) }
    val heading: @Composable () -> Unit = {
        BasicText(headingText, Modifier.graphicsLayer { stagger(entrance(), 80f, 40f) }, style = headingStyle)
    }
    val note: @Composable (Boolean) -> Unit = { start ->
        BasicText(introText, Modifier.widthIn(max = 1100.px).graphicsLayer { stagger(entrance(), 160f) },
            style = introStyle.copy(textAlign = if (start) androidx.compose.ui.text.style.TextAlign.Start else androidx.compose.ui.text.style.TextAlign.Center))
    }
    val cardViews: @Composable (Float, Float, List<TutorialInputFit.StackCard>?, Boolean) -> Unit = { scale, iconShare, stack, brief ->
        choices.forEachIndexed { i, card ->
            Box(Modifier.graphicsLayer { stagger(entrance(), 260f + 100f * i, 60f) }) {
                TutorialChoiceCard(card.title, card.note, card.icon, badges[card.input], Modifier, requesters.getValue(card.input),
                    scale, stack?.get(i), iconShare, brief) { onPick(card.input) }
            }
        }
    }
    val measurer = rememberTextMeasurer()
    val titleStyle = choiceTitleStyle()
    val noteStyle = choiceNoteStyle()
    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        val unit = stage.dpPerPx * density
        val headerWidth = if (stage.compact) constraints.maxWidth - ((2 * Compact.MARGIN + stage.safe.left + stage.safe.right) * unit).toInt() else constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0, maxWidth = headerWidth.coerceAtLeast(1))
        val parts = listOf(subcompose("kicker", kicker), subcompose("heading", heading), subcompose("note") { note(stage.compact) }).map { it.first().measure(loose) }
        val (kick, head, line) = parts
        val text = parts.sumOf { it.height } / unit
        fun limit(width: Float) = Constraints(maxWidth = (width * unit).toInt().coerceAtLeast(1))
        // The content area (L1–L2): no status bar here, the page's own hint bar (TutorialHints) below
        val area = stage.contentArea(ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR)
        val areaHeight = constraints.maxHeight / unit - area.top - area.bottom
        val areaWidth = constraints.maxWidth / unit - 2 * Compact.MARGIN - stage.safe.left - stage.safe.right
        val areaCenter = ((stage.safe.left - stage.safe.right) * unit / 2f).toInt()
        val preferStack = stage.compact && TutorialInputFit.preferStack(stage.stageWidth, stage.stageHeight)
        val headingWidth = measurer.measure(headingText, headingStyle, maxLines = 1).size.width / unit
        val kickerWidth = measurer.measure(upperKicker, kickerStyle, maxLines = 1).size.width / unit
        val introMeasure = measurer.measure(introText.take(TutorialInputFit.INTRO_MEASURE), introStyle, maxLines = 1).size.width / unit
        fun sideHeaderFits(width: Float): Boolean = !preferStack && TutorialInputFit.headerFits(width, headingWidth, kickerWidth, introMeasure)
        // The tallest card text (title, 12, note) at a text width in stage pixels: it wraps as the card narrows
        fun cardText(width: Float): Float = choices.maxOf { card ->
            (measurer.measure(card.title, titleStyle, constraints = limit(width)).size.height + measurer.measure(card.note, noteStyle, constraints = limit(width)).size.height) / unit +
                TutorialInputFit.TEXT_GAP
        }
        val rowFit = if (stage.compact) null else TutorialInputFit.fit(area.top, areaHeight, text, TutorialInputFit.CARD_ICON * stage.textScale, ::cardText).takeIf { it.block >= 1f }
        val fit: TutorialInputFit.Fit
        val gapCards: Float
        // A row card's text column must hold each title's widest word (a title never breaks inside a word, CoverTitle): where one
        // does not fit (Controller, Keyboard at 120 % on 16:9), the cards stack instead (L6)
        fun rowTitlesFit(fit: TutorialInputFit.Fit): Boolean {
            val textWidth = TutorialInputFit.CARD_WIDTH * fit.card - 2f * TutorialInputFit.CARD_PADDING * fit.card -
                TutorialInputFit.CARD_ICON * stage.textScale * fit.icon - TutorialInputFit.ICON_GAP
            return choices.all { card ->
                TutorialInputFit.titleFits(card.title, textWidth) { word -> measurer.measure(word, titleStyle, maxLines = 1).size.width / unit }
            }
        }
        val row = if (rowFit == null || !TutorialInputFit.rowFits(choices.size, rowFit.card, areaWidth) || !rowTitlesFit(rowFit)) {
            // The icon is a glyph: it grows with the interface size like text
            val icon = TutorialInputFit.STACK_ICON * stage.textScale
            val badgeSizes = choices.mapIndexed { i, card -> badges[card.input]?.let { subcompose("badge$i") { TutorialChoiceBadge(it) }.first().measure(loose) } }
            fun stackText(card: Card, width: Float, brief: Boolean = false): TutorialInputFit.StackText {
                val t = measurer.measure(card.title, titleStyle, constraints = limit(width)).size
                val n = measurer.measure(card.note, noteStyle, constraints = limit(width)).size
                val b = badgeSizes[choices.indexOf(card)]
                return TutorialInputFit.StackText(t.width / unit, t.height / unit, if (brief) 0f else n.height / unit, (b?.width ?: 0) / unit, (b?.height ?: 0) / unit, brief)
            }
            val stack = TutorialInputFit.stackFit(area.top, areaHeight, text, TutorialInputFit.stackWidth(constraints.maxWidth / unit, stage.safe.left + stage.safe.right), icon) { w ->
                choices.map { stackText(it, w) }
            }
            val wordWidths = HashMap<String, Float>()
            // A title stays on one line where it can and only ever wraps between words, never inside one (CoverTitle)
            fun titlesFit(width: Float): Boolean = choices.all { card ->
                val full = wordWidths.getOrPut(card.title) { measurer.measure(card.title, titleStyle, maxLines = 1).size.width / unit }
                if (full <= width) return@all true
                TutorialInputFit.titleFits(card.title, width) { word ->
                    wordWidths.getOrPut(word) { measurer.measure(word, titleStyle, maxLines = 1).size.width / unit }
                }
            }
            val stackFits = stack.fit.block >= 1f && titlesFit(stack.cards.first().let { it.text.right - it.text.left })
            val rowGap = TutorialInputFit.STACK_GAP
            val sideGap = TutorialInputFit.SIDE_GAP
            fun alternate(width: Float, available: Float, horizontal: Boolean, brief: Boolean = false): Pair<Float, List<TutorialInputFit.StackCard>>? {
                if (width < 240f) return null
                for (i in 0..10) {
                    val scale = 1f - .05f * i
                    val textWidth = TutorialInputFit.stackTextWidth(width, icon, scale)
                    if (!titlesFit(textWidth)) continue
                    val cells = TutorialInputFit.stack(width, icon, choices.map { stackText(it, textWidth, brief) }, scale, centered = !horizontal)
                    val height = cells.first().height
                    val reach = TutorialInputFit.LOOK.reach(height)
                    val block = if (horizontal) height + 2 * reach else cells.size * height + (cells.size - 1) * TutorialInputFit.stackGap(height) + 2 * reach
                    if (block <= available) return scale to cells
                }
                return null
            }
            val topText = text + TutorialInputFit.GAP_TITLE + TutorialInputFit.GAP_NOTE
            val shortWidth = minOf(TutorialInputFit.CARD_WIDTH, (areaWidth - (choices.size - 1) * rowGap) / (choices.size + .1f))
            val short = if (!preferStack && (!stage.compact || !stackFits)) alternate(shortWidth, areaHeight - topText - TutorialInputFit.STACK_GAP_CARDS, true) else null
            val side = if (short == null && !stackFits) listOf(.40f, .36f, .32f, .28f, .24f).firstNotNullOfOrNull { fraction ->
                val headingWidth = areaWidth * fraction
                if (!sideHeaderFits(headingWidth)) return@firstNotNullOfOrNull null
                val header = subcompose("side-head$fraction") { kicker(); heading(); note(true) }
                    .sumOf { it.measure(limit(headingWidth)).height } / unit + TutorialInputFit.GAP_TITLE + TutorialInputFit.GAP_NOTE
                if (header > areaHeight) null else alternate((areaWidth - headingWidth - sideGap) / 1.1f, areaHeight, false)
                    ?.let { Triple(headingWidth, it.first, it.second) }
            } else null
            if (short != null || side != null) {
                val variant = subcompose("alternative") {
                    val bounds = Modifier.fillMaxSize().padding(top = area.top.px, bottom = area.bottom.px,
                        start = (Compact.MARGIN + stage.safe.left).px, end = (Compact.MARGIN + stage.safe.right).px)
                    val labels: @Composable ColumnScope.(Boolean) -> Unit = { start ->
                        kicker()
                        Spacer(Modifier.height(TutorialInputFit.GAP_TITLE.px))
                        heading()
                        Spacer(Modifier.height(TutorialInputFit.GAP_NOTE.px))
                        note(start)
                    }
                    if (short != null) Column(bounds, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        labels(false)
                        Spacer(Modifier.height(TutorialInputFit.STACK_GAP_CARDS.px))
                        Row(horizontalArrangement = Arrangement.spacedBy(rowGap.px)) { cardViews(short.first, 1f, short.second, false) }
                    } else if (side != null) Row(bounds, horizontalArrangement = Arrangement.spacedBy(sideGap.px, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.width(side.first.px)) { labels(true) }
                        Column(verticalArrangement = Arrangement.spacedBy(TutorialInputFit.stackGap(side.third.first().height).px)) { cardViews(side.second, 1f, side.third, false) }
                    }
                }.single().measure(constraints)
                return@SubcomposeLayout layout(constraints.maxWidth, constraints.maxHeight) { variant.place(0, 0) }
            }
            fit = stack.fit
            gapCards = TutorialInputFit.STACK_GAP_CARDS
            if (!stackFits) {
                data class Brief(val trim: Int, val headingWidth: Float?,
                                 val scale: Float, val cards: List<TutorialInputFit.StackCard>)
                val briefWidth = stack.cards.first().width
                val labels: @Composable (Int, Boolean) -> Unit = { trim, start ->
                    if (trim == 0) { kicker(); Spacer(Modifier.height(TutorialInputFit.GAP_TITLE.px)) }
                    heading()
                    if (trim < 2) { Spacer(Modifier.height(TutorialInputFit.GAP_NOTE.px)); note(start) }
                }
                val brief = (if (preferStack) 0..0 else 0..2).firstNotNullOfOrNull { trim ->
                    fun candidate(headingWidth: Float?): Brief? {
                        if (headingWidth != null && !sideHeaderFits(headingWidth)) return null
                        val width = headingWidth?.let { (areaWidth - it - sideGap) / 1.1f } ?: briefWidth
                        val labelHeight = subcompose("brief-labels$trim:$headingWidth") { Column { labels(trim, headingWidth != null) } }.single()
                            .measure(limit(headingWidth ?: areaWidth)).height / unit
                        val available = areaHeight - if (headingWidth == null) labelHeight + gapCards else 0f
                        if (labelHeight > areaHeight) return null
                        return alternate(width, available, false, brief = true)
                            ?.let { Brief(trim, headingWidth, it.first, it.second) }
                    }
                    candidate(null) ?: listOf(.40f, .36f, .32f, .28f, .24f).firstNotNullOfOrNull { candidate(areaWidth * it) }
                }
                val layout = brief ?: Brief(if (preferStack) 0 else 2, null, TutorialInputFit.STACK_MIN_SCALE,
                    TutorialInputFit.stack(briefWidth, icon, choices.map {
                        stackText(it, TutorialInputFit.stackTextWidth(briefWidth, icon, TutorialInputFit.STACK_MIN_SCALE), brief = true)
                    }, TutorialInputFit.STACK_MIN_SCALE))
                val scroll = subcompose("brief") {
                    val bounds = Modifier.fillMaxSize().padding(top = area.top.px, bottom = area.bottom.px,
                        start = (Compact.MARGIN + stage.safe.left).px, end = (Compact.MARGIN + stage.safe.right).px)
                    val cards: @Composable ColumnScope.() -> Unit = {
                        val viewport = if (brief == null) Modifier.weight(1f)
                            .fadeEdges(stage, TutorialInputFit.SCROLL_FADE, TutorialInputFit.SCROLL_FADE)
                            .verticalScroll(rememberScrollState()) else Modifier
                        Column(viewport.padding(vertical = TutorialInputFit.LOOK.reach(layout.cards.first().height).px),
                            verticalArrangement = Arrangement.spacedBy(TutorialInputFit.stackGap(layout.cards.first().height).px)) {
                            cardViews(layout.scale, 1f, layout.cards, true)
                        }
                    }
                    val sideWidth = layout.headingWidth
                    if (sideWidth == null) Column(bounds, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Column(Modifier.fillMaxWidth()) { labels(layout.trim, stage.compact) }
                        Spacer(Modifier.height(gapCards.px))
                        cards()
                    } else Row(bounds, horizontalArrangement = Arrangement.spacedBy(sideGap.px, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.width(sideWidth.px)) { labels(layout.trim, true) }
                        Column(content = cards)
                    }
                }.single().measure(constraints)
                return@SubcomposeLayout layout(constraints.maxWidth, constraints.maxHeight) { scroll.place(0, 0) }
            }
            subcompose("cards") {
                Column(verticalArrangement = Arrangement.spacedBy(stack.gap.px)) { cardViews(stack.fit.card, 1f, stack.cards, false) }
            }.first().measure(loose)
        } else {
            fit = rowFit
            gapCards = TutorialInputFit.GAP_CARDS
            subcompose("cards") {
                Row(horizontalArrangement = Arrangement.spacedBy(TutorialInputFit.GAP_ROW.px)) { cardViews(fit.card, fit.icon, null, false) }
            }.first().measure(loose)
        }
        val offsets = listOf(0f, kick.height / unit + TutorialInputFit.GAP_TITLE, (kick.height + head.height) / unit + TutorialInputFit.GAP_TITLE + TutorialInputFit.GAP_NOTE,
            (kick.height + head.height + line.height) / unit + TutorialInputFit.GAP_TITLE + TutorialInputFit.GAP_NOTE + gapCards)
        layout(constraints.maxWidth, constraints.maxHeight) {
            (parts + row).forEachIndexed { i, p ->
                val y = ((fit.top + offsets[i]) * unit).toInt()
                val x = if (stage.compact && i < parts.size) ((Compact.MARGIN + stage.safe.left) * unit).toInt()
                    else (constraints.maxWidth - p.width) / 2 + areaCenter
                p.place(x, y)
            }
        }
    }
}

/** What the lesson's element needs on its lit stage ([lessonFit], [standardLessonFit]). */
internal fun sceneNeed(lesson: LessonId): SceneNeed = when (lesson) {
    LessonId.MOVE, LessonId.BACK, LessonId.INFO -> LessonSize.COVERS
    LessonId.STREAM, LessonId.LEAVE -> LessonSize.GAME
}

/** The lesson's element on its stage, wired to the real input. */
@Composable
private fun BoxScope.LessonScene(lesson: LessonId, goal: StepGoal, input: TutorialInput, state: LessonState, complete: () -> Unit, openStream: () -> Unit, wrong: () -> Unit) {
    when (lesson) {
        LessonId.MOVE, LessonId.BACK, LessonId.INFO -> CoverRow(lesson, goal, input, state, complete)
        LessonId.STREAM -> TutorialGameScreen(Modifier.fillMaxWidth(.94f).aspectRatio(16f / 9f)
            .then(if (input == TutorialInput.TOUCH) Modifier.bottomSwipe { if (!state.success) openStream() } else Modifier),
            if (state.stream || state.success) "" else stringResource(R.string.tutorial_game)) {
            DockIn(state.stream || state.success, Modifier.align(Alignment.BottomCenter))
            androidx.compose.animation.AnimatedVisibility(state.guideSent && !state.stream, Modifier.align(Alignment.TopCenter).padding(top = 34.px),
                enter = fadeIn() + slideInVertically { -it }) {
                TutorialChip(Symbols.CHECK_CIRCLE, stringResource(R.string.tutorial_guide_sent), LocalDelosColors.current.text)
            }
        }
        LessonId.LEAVE -> TutorialGameScreen(Modifier.fillMaxWidth(.94f).aspectRatio(16f / 9f), "") {
            LeaveDock(Modifier.align(Alignment.BottomCenter)) { item ->
                state.picked = item
                when (item) {
                    BarItem.DISCONNECT -> complete()
                    BarItem.QUIT -> Unit
                    else -> wrong()
                }
            }
            androidx.compose.animation.AnimatedVisibility(state.picked == BarItem.DISCONNECT || state.picked == BarItem.QUIT,
                Modifier.align(Alignment.TopCenter).padding(top = 34.px), enter = fadeIn() + slideInVertically { -it }) {
                if (state.picked == BarItem.QUIT) TutorialChip(Symbols.POWER_SETTINGS_NEW, stringResource(R.string.tutorial_leave_quit), LocalDelosColors.current.text)
                else TutorialChip(Symbols.CHECK_CIRCLE, stringResource(R.string.tutorial_leave_disconnect), TutorialGreen)
            }
        }
    }
}

/**
 * Covers at Home's look (placeholder art, the real focus ring, glow, scale and sweep), wired to the lesson's step: another cover focused
 * (Move; a swipe or a tap on another cover for a finger), the focused one started (Pick: A, Enter, a click, a second tap), the menu
 * closed (Back, in [TutorialScreen]), Game info (Down, a pull, the wheel) and the options (the menu buttons, a long press, a right click).
 */
@Composable
private fun CoverRow(lesson: LessonId, goal: StepGoal, input: TutorialInput, state: LessonState, complete: () -> Unit) {
    val stage = LocalStage.current
    val k = stage.dpPerPx * androidx.compose.ui.platform.LocalDensity.current.density
    val scope = rememberCoroutineScope()
    // The covers scale to the lit stage with their focus reach around them (LessonFit, L7)
    val fit = LocalLessonFit.current
    val scale = TutorialCovers.ROW * fit.elementScale
    val tile = HomeCompact.TILE * scale
    val height = HomeCompact.COVER_HEIGHT * scale
    val row = rememberLazyListState()
    val focus = remember { List(COVERS.size) { FocusRequester() } }
    val scrolling = lesson == LessonId.MOVE
    val start = if (scrolling) 0 else 1
    InitialFocus(focus[start])
    var selected by remember { mutableIntStateOf(start) }
    val goalNow by rememberUpdatedState(goal)
    // A finger scrolling the row moves on as a step to another cover does
    if (scrolling && input == TutorialInput.TOUCH) LaunchedEffect(row) {
        snapshotFlow { row.firstVisibleItemIndex > 0 || row.firstVisibleItemScrollOffset > 90f * k }.first { it }
        if (goalNow == StepGoal.FOCUS_MOVE) complete()
    }
    // Game info rises over the row, then goes again for the next step
    LaunchedEffect(state.info) { if (state.info) { delay(1500); state.info = false } }
    val openInfo = { if (goalNow == StepGoal.INFO && !state.success) { state.info = true; complete() } }
    val menu = ContextMenu("", emptyList())
    CompositionLocalProvider(LocalContextMenuOpener provides { _, _ -> if (goalNow == StepGoal.OPTIONS && !state.success) { state.menu = true; complete() } }) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            // A lesson about one game shows three, centred; the Move lesson scrolls through all of them
            val gap = HomeCompact.coverGap(scale)
            val three = 3f * tile + 2f * gap + 2f * 46f
            LazyRow(
                state = row, userScrollEnabled = scrolling,
                contentPadding = PaddingValues(horizontal = (if (scrolling) 70 else 46).px,
                    vertical = (if (fit.pill && fit.layout != LessonLayout.C && fit.elementScale >= 1f) 90f else LessonSize.REACH).px),
                horizontalArrangement = Arrangement.spacedBy(gap.px),
                modifier = if (scrolling) Modifier.fillMaxWidth().smoothWheelScrolling(row, vertical = false) else Modifier.width(three.px),
            ) {
                itemsIndexed(COVERS) { i, hue ->
                    var drag by remember { mutableFloatStateOf(0f) }
                    var focused by remember { mutableStateOf(false) }
                    val motion = OverviewMotion.drag(drag, OverviewMotion.dragCap(90f, height))
                    val start = {
                        if (goalNow == StepGoal.SELECT && i == selected && !state.success) {
                            state.launching = true
                            complete()
                        }
                    }
                    Box(
                        Modifier.size(tile.px, height.px)
                            .onGloballyPositioned { if (i == selected) state.anchor = it.boundsInRoot() }
                            .graphicsLayer {
                                translationY = motion.lift * k
                                if (state.launching && i == selected) { val s = 1.08f; scaleX = s; scaleY = s }
                            }
                            .focusRequester(focus[i])
                            .focusEffects(
                                onClick = start,
                                corner = 26f * scale, focusScale = HomeCompact.FOCUS_SCALE, sweep = true,
                                contextMenu = menu,
                                onFocusChange = {
                                    if (it) {
                                        val moved = i != selected
                                        selected = i
                                        if (moved && goalNow == StepGoal.FOCUS_MOVE) complete()
                                        if (scrolling) scope.launch { row.animateScrollToItem(maxOf(0, i - 1)) }
                                    }
                                },
                                onLookChange = { focused = it },
                                // A finger: the first tap selects, a tap on the selected game starts it
                                onTouchTap = {
                                    if (i == selected) start()
                                    else {
                                        selected = i
                                        runCatching { focus[i].requestFocus() }
                                        if (goalNow == StepGoal.FOCUS_MOVE) complete()
                                    }
                                    true
                                },
                            )
                            .onPreviewKeyEvent { event ->
                                if (event.key != Key.DirectionDown) false
                                else { if (event.type == KeyEventType.KeyUp) openInfo(); true }
                            }
                            .pointerInput(goal) {
                                // The mouse wheel down opens Game info, as on Home
                                awaitEachGesture {
                                    val e = awaitPointerEvent(PointerEventPass.Initial)
                                    if (e.type == PointerEventType.Scroll && e.changes.any { it.scrollDelta.y > 0f }) openInfo()
                                }
                            }
                            .pointerInput(goal) {
                                if (goal == StepGoal.INFO && input == TutorialInput.TOUCH) detectVerticalDragGestures(
                                    onDragEnd = { if (drag <= -OverviewMotion.DRAG_OPENS) openInfo(); drag = 0f },
                                    onDragCancel = { drag = 0f },
                                    onVerticalDrag = { change, amount -> change.consume(); drag = (drag + amount / k).coerceAtMost(0f) },
                                )
                            }
                            .clip(RoundedCornerShape((26f * scale).px)),
                    ) {
                        // The "Game info" chip sits on the focused cover's lower edge, as on Home: the title is not drawn under it
                        TutorialCover(hue, scale, title = !(focused && goal == StepGoal.INFO && !state.success))
                        if (focused && goal == StepGoal.INFO && !state.success) GameInfoHint(true, { (-drag / OverviewMotion.DRAG_OPENS).coerceIn(0f, 1f) }, { openInfo() }, Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
            // Game info: the overview's opening lines rise over the row
            androidx.compose.animation.AnimatedVisibility(state.info,
                enter = fadeIn(tween(300)) + slideInVertically(tween(520, easing = EaseOut)) { it / 3 }) { InfoCard() }
            if (state.launching) androidx.compose.animation.AnimatedVisibility(true, Modifier.align(Alignment.TopCenter).padding(top = 20.px), enter = fadeIn()) {
                TutorialChip(Symbols.PLAY_ARROW, stringResource(R.string.tutorial_starting), LocalDelosColors.current.accent)
            }
        }
    }
}

private val COVERS = listOf(205f, 265f, 320f, 20f, 150f)

/** The demo covers' size: a fraction of Home's full-size cover. */
internal object TutorialCovers {
    const val ROW = .78f
}

/** A demo cover's placeholder art, its title set as Home's covers set theirs at [scale] ([CoverTitle]): it breaks only between words. */
@Composable
private fun TutorialCover(hue: Float, scale: Float, title: Boolean = true) {
    val fit = CoverTitle.of(scale)
    PlaceholderArt(hue, hue + 40f, Symbols.SPORTS_ESPORTS, Modifier.fillMaxSize(), title = if (title) stringResource(R.string.tutorial_game) else null,
        titleSize = fit.size, titleInset = fit.inset, titleBottom = fit.bottom, titleFit = fit.fit)
}

/** The overview's head in small: eyebrow, the title, playtime and two tags. */
@Composable
private fun InfoCard() {
    val colors = LocalDelosColors.current
    val shape = RoundedCornerShape(30.px)
    Column(Modifier.width(640.px).clip(shape).glass(colors.surface2).border(1.px, colors.line, shape).padding(36.px), verticalArrangement = Arrangement.spacedBy(18.px)) {
        OverviewEyebrow(stringResource(R.string.overview_game_info).uppercase(), colors.accent)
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

/** The stream's dock rising from the bottom of the game, as the stream menu's control brings it. */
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

private fun StepGoal.shortHint(): Int = when (this) {
    StepGoal.FOCUS_MOVE -> R.string.tutorial_short_move
    StepGoal.SELECT -> R.string.tutorial_short_start
    StepGoal.CLOSE_MENU -> R.string.shell_hint_close
    StepGoal.INFO -> R.string.tutorial_short_info
    StepGoal.OPTIONS -> R.string.tutorial_short_options
    StepGoal.STREAM_MENU -> R.string.tutorial_short_stream
    StepGoal.DISCONNECT -> R.string.tutorial_short_select
}

/**
 * The hint bar of a page: the step's controls and action, Continue once offered, and the way out ([WayOut]): Y Skip and Y held to skip
 * the tutorial (its ring fills with the hold); a remote's Skip the tutorial pill (focused with Up); a finger's Skip and Skip the tutorial
 * pills. The way out stays essential; actions already shown on the page are redundant.
 */
@Composable
private fun TutorialHints(
    page: Page, step: LessonStep?, state: LessonState, wayOut: WayOut, skipFocus: Boolean, tryPill: Boolean, skipHold: () -> Float,
    skipPage: () -> Unit, skipAll: () -> Unit, advance: () -> Unit, modifier: Modifier,
) {
    val res = textResources()
    val skip = stringResource(R.string.tutorial_skip)
    val skipAllLabel = stringResource(R.string.tutorial_skip_all)
    val continueLabel = stringResource(R.string.tutorial_continue)
    // A keyboard player using the mouse gets the pills to click (Y's hints have no click)
    val kind = ControllerGlyphs.kind
    val compact = LocalStage.current.compact
    val shownWay = if (wayOut == WayOut.HOLD_Y && (kind == InputKind.TOUCH || kind == InputKind.POINTER)) WayOut.TAP_PILLS else wayOut
    val way: List<Hint> = when (shownWay) {
        WayOut.SKIP_PILL -> listOf(Hint(Glyph.TAP, skipAllLabel, keep = HintKeep.ESSENTIAL, pill = true, focused = skipFocus))
        WayOut.TAP_PILLS -> listOfNotNull(Hint(Glyph.Y, skip, tappable = true, keep = HintKeep.ESSENTIAL).takeIf { page is Page.Learn },
            Hint(Glyph.Y, skipAllLabel, tappable = true, keep = HintKeep.ESSENTIAL))
        WayOut.HOLD_Y -> if (compact && page is Page.Learn) {
            listOf(Hint(Glyph.Y, stringResource(R.string.tutorial_skip_hold_compact), shortLabel = stringResource(R.string.tutorial_skip_all_short), keep = HintKeep.ESSENTIAL, hold = skipHold))
        } else listOfNotNull(Hint(Glyph.Y, skip, keep = HintKeep.ESSENTIAL).takeIf { page is Page.Learn },
            Hint(Glyph.Y, stringResource(R.string.tutorial_hold_skip_all), keep = HintKeep.ESSENTIAL, hold = skipHold))
    }
    val hints = when (page) {
        Page.Intro, Page.End -> return
        Page.Input -> listOf(Hint(Glyph.A, stringResource(R.string.shell_hint_select))) + way
        is Page.Learn -> listOfNotNull(
            step?.takeIf { kind != InputKind.TOUCH }?.let { s ->
                val chord = s.glyphs.firstOrNull() ?: return@let null
                // A chord (the keyboard's shortcut) is one key cap with its legend
                val glyph = if (chord.size > 1) Glyph.Key(StreamMenuKeyboard.legend()) else chord.first()
                Hint(glyph, s.arg?.let { res.getString(s.action, it) } ?: res.getString(s.action), shortLabel = stringResource(s.goal.shortHint()), keep = if (tryPill) HintKeep.REDUNDANT else HintKeep.ESSENTIAL)
            },
            Hint(Glyph.A, continueLabel, keep = HintKeep.REDUNDANT, tappable = true).takeIf { state.continueShown && step?.selfConfirming == false && !state.success },
        ) + way
    }
    // The keyboard's own keys stay as the step names them (Ctrl, Shift, M); the rest is adapted to the input in use
    val adapted = hints.adaptedTo(ControllerGlyphs.kind)
    // Zoomed by the interface scale like the shell's hint bar, so ScreenFooter.PAGE_HINT_BAR holds its height
    ZoomedBar(LocalStage.current.textScale) {
        HintBar(adapted, null, modifier.padding(ScreenInsets.PAGE_HINT_LIFT.px), onTap = { hint ->
            when (hint.label) {
                skipAllLabel -> skipAll()
                continueLabel -> advance()
                else -> skipPage()
            }
        })
    }
}

/**
 * The end: a ring drawn round a check, sparks, and by [kind]: "Let's test your device" and Start the benchmark (owner 2026-12-14),
 * "That's everything" and Done (a replay, or a returning player with a device paired), or "Pair your first device" and Let's start.
 */
@Composable
private fun EndPage(key: Any, kind: EndKind, onDone: () -> Unit) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val entrance = rememberEntrance(key)
    val focus = remember { FocusRequester() }
    InitialFocus(focus)
    val kicker = stringResource(when (kind) { EndKind.DONE -> R.string.tutorial_end_replay_kicker; EndKind.BENCHMARK -> R.string.tutorial_end_benchmark_kicker; EndKind.PAIR -> R.string.tutorial_end_kicker })
    val title = stringResource(when (kind) { EndKind.DONE -> R.string.tutorial_end_replay; EndKind.BENCHMARK -> R.string.tutorial_end_benchmark; EndKind.PAIR -> R.string.tutorial_end })
    val note = stringResource(when (kind) { EndKind.DONE -> R.string.tutorial_end_replay_note; EndKind.BENCHMARK -> R.string.tutorial_end_benchmark_note; EndKind.PAIR -> R.string.tutorial_end_note })
    val kickerStyle = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 22.tpx, letterSpacing = .24.em)
    val titleStyle = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.Bold, fontSize = (if (stage.compact) 60 else 84).tpx, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    val noteStyle = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 30.tpx, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    // The content area under and over the edges (audit P1 #22); on a compact stage the Start button's ring counted in place of its 44 px
    // room; the note no wider than the area
    val room = if (stage.compact) 0f else EndSize.BUTTON_ROOM
    val area = stage.contentArea(ScreenHeader.EDGE, ScreenFooter.PAGE_HINT_BAR, reach = if (stage.compact) EndSize.BUTTON_REACH else 0f)
    val side = if (stage.compact) Compact.MARGIN else 0f
    val width = stage.stageWidth - 2 * side - stage.safe.left - stage.safe.right
    val noteWidth = minOf(EndSize.NOTE_MAX, width)
    val measurer = rememberTextMeasurer()
    val k = stage.dpPerPx * androidx.compose.ui.platform.LocalDensity.current.density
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
            TutorialStartButton(stringResource(when (kind) { EndKind.DONE -> R.string.shell_hint_done; EndKind.BENCHMARK -> R.string.tutorial_start_benchmark; EndKind.PAIR -> R.string.tutorial_start }),
                when (kind) { EndKind.DONE -> Symbols.CHECK; EndKind.BENCHMARK -> Symbols.SPEED; EndKind.PAIR -> Symbols.PLAY_ARROW }, onDone, focus, room)
        }
    }
}
