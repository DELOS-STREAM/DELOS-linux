package com.limelight.shell

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.draw.drawWithContent
import dev.chrisbanes.haze.hazeSource
import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.platform.shellKeyEvent
import com.limelight.shell.platform.BackHandler
import androidx.annotation.StringRes
import com.limelight.shell.platform.stringResource
import com.limelight.R
import com.limelight.shell.ui.textResources
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import com.limelight.binding.video.UpscalerStatus
import com.limelight.preferences.PearlNet
import com.limelight.preferences.UpscalerMode
import com.limelight.ps.PsPrefs
import com.limelight.shell.settings.StreamMenuHelp
import com.limelight.shell.ui.label
import com.limelight.utils.RumblePresets
import com.limelight.shell.StreamMenuLayout as L
import com.limelight.shell.StreamMenuMotion as M
import com.limelight.shell.ui.EaseSpring
import com.limelight.shell.ui.InsetGroup
import com.limelight.shell.ui.InsetGroupState
import com.limelight.shell.ui.insetRow
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.rememberUpdatedState
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.InitialFocus
import com.limelight.shell.ui.rememberFocusedListNavigation
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.popEnter
import com.limelight.shell.ui.popExit
import com.limelight.shell.ui.EntranceStagger
import com.limelight.shell.ui.LocalEntranceStagger
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.LocalImeAvoidance
import com.limelight.shell.ui.LocalRowPicker
import com.limelight.shell.ui.RowPickerLayer
import com.limelight.shell.ui.RowPopup
import com.limelight.shell.ui.RowPopupRequest
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.rememberImeAvoidance
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.icon
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx
import com.limelight.shell.ui.RowNav
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * How the menu starts: on the dock ([MenuPage.MAIN]) with the focus on the Resume tile and its entrance, as in a
 * stream; the debug preview opens it at another [page], [focus] tile and popover [row], with or without the entrance.
 */
internal data class StreamMenuStart(
    val page: MenuPage = MenuPage.MAIN,
    val focus: BarItem = BarItem.RESUME,
    val row: Int = 0,
    val animate: Boolean = true,
)

/**
 * The whole stream menu in one composable (the dock, its popover and their motion), so a window of its own can
 * host it, with the stream behind it however that window draws it. It reads and does everything through [host];
 * [actions] are the controller input an external display forwards, [closeRequests] a close from outside (the
 * shortcut's second press).
 *
 * The motion is prototype B's (docs/GUI.md, "Stream menu"): the dock enters and leaves on two clocks, the ring glides,
 * the focused tile scales, the caption slides in, the dock sinks while a popover is open, the popover grows out of its
 * caret, its rows enter one after the other and another tile's page morphs the card instead of replacing it. With
 * reduced motion everything but the fades is switched off.
 */
@Composable
internal fun StreamMenuRoot(
    host: StreamMenuHost,
    actions: Flow<ExternalMenuAction>,
    closeRequests: Flow<Unit>,
    start: StreamMenuStart = StreamMenuStart(),
) {
    val res = textResources()
    // The dock of this stage: the prototype's, or a compact stage's row that scrolls and nearer margins
    val stageMetrics = LocalStage.current
    val console = host.console
    val upscaler = host.upscalerAvailable
    val frameGen = host.frameGenAvailable
    val touchControls = host.touchControlsAvailable
    val dockItems = remember(console, upscaler, frameGen, touchControls) { DockGeometry.items(console, upscaler, frameGen, touchControls, host.inputOnly, host.leavingQuits) }
    // The lines the tiles' labels take (two where neighbours would touch), with either name of the DELOS Pearl tile: switching to
    // Supersampling never moves the caption
    val labelLines = rememberDockLabelLines(dockItems, host.side, host.leavingQuits, DockGeometry.pitch(stageMetrics, dockItems.size))
    val dock = remember(stageMetrics, console, dockItems, labelLines) {
        DockGeometry.forStage(stageMetrics, console, dockItems, labelLines)
    }
    val stagePixel = stageScale()
    // The tile the menu opens on: the first one where the row does not have the asked one
    val startFocus = if (start.focus in dock.items) start.focus else BarItem.RESUME
    // A compact stage's row of tiles scrolls: it starts where the tile the menu opens on (or whose page it opens on) is in view
    val dockScroll = rememberScrollState((dockScrollFor(start.page.barItem()?.takeIf { it in dock.items } ?: startFocus, 0f, dock) * stagePixel).roundToInt())
    // Where the row is, stage pixels: the popover's caret follows its tile (read only where the row scrolls, so nothing else recomposes with it)
    val rowScroll = if (dock.scrolls) dockScroll.value / stagePixel else 0f
    var headWidth by remember { mutableFloatStateOf(0f) }
    var page by remember { mutableStateOf(start.page) }
    // The page of the popover that is open or was open last: it stays while the popover animates out
    var shownPage by remember { mutableStateOf(if (start.page != MenuPage.MAIN) start.page else MenuPage.MORE) }
    if (page != MenuPage.MAIN) shownPage = page
    // The page whose rows are drawn: another page of the same tile replaces them after the old rows have left
    var contentPage by remember { mutableStateOf(shownPage) }
    var leaving by remember { mutableStateOf(false) }
    var titleIn by remember { mutableStateOf(false) }
    // True when [page] was reached while a popover was open (it morphs), false when the popover opens from the dock
    var morph by remember { mutableStateOf(false) }
    // Each time the popover opens from the dock its card appears where its tile is; only a page change while it is open slides it
    var session by remember { mutableIntStateOf(0) }
    // The rows of a page enter one after the other, but not in a menu that starts open without its entrance
    var navigated by remember { mutableStateOf(start.animate) }
    var helpKey by remember(contentPage) { mutableStateOf(pageHelpKey(contentPage)) }
    // The tile whose help the caption shows and that wears the focus: the focused one, and the one that opened the popover while the focus is in it
    var barHelpItem by remember { mutableStateOf(start.page.barItem() ?: startFocus) }
    var focusedItem by remember { mutableStateOf<BarItem?>(null) }
    // The row of More that gets the focus when More shows again (the row that opened a page above it)
    var entryRow by remember { mutableStateOf<String?>(null) }
    val circleFocus = remember { BarItem.entries.associateWith { FocusRequester() } }
    var pendingCircle by remember { mutableStateOf<BarItem?>(null) }
    LaunchedEffect(pendingCircle) {
        val item = pendingCircle ?: return@LaunchedEffect
        runCatching { circleFocus.getValue(item).requestFocus() }
        pendingCircle = null
    }
    val reducedMotion = LocalReducedMotion.current
    val cameraFocus = remember { FocusRequester() }
    var cameraReturn by remember { mutableStateOf(start.focus) }
    var shutter by remember { mutableIntStateOf(0) }
    var savedShots by remember { mutableIntStateOf(0) }
    val screenshotFx = remember { ScreenshotEffect() }
    val fxScope = rememberCoroutineScope()
    // Window pixels per stage pixel (the menu window's blur behind is 50 stage pixels at full strength, StreamMenu.blurRadius)
    val stageK = stageScale()
    // The popover: present from opening until it has animated out. Its geometry snaps when it opens from the dock
    // (after its content reported its size), and follows its target with a spring when another page replaces it.
    var popPresent by remember { mutableStateOf(start.page != MenuPage.MAIN) }
    val geo = remember { PopoverGeometry(popoverPlacement(shownPage, dock, rowScroll)!!) }
    var natural by remember { mutableFloatStateOf(0f) }
    var snapNext by remember { mutableStateOf(start.page != MenuPage.MAIN) }
    var geoReady by remember { mutableStateOf(false) }
    val popScale = remember { Animatable(if (start.page != MenuPage.MAIN) 1f else L.POPOVER_HIDDEN_SCALE) }
    val popAlpha = remember { Animatable(if (start.page != MenuPage.MAIN) 1f else 0f) }
    var closing by remember { mutableStateOf(false) }
    val popOpen = page != MenuPage.MAIN && !closing

    // The clocks of the dock's entrance and exit, milliseconds; the gradient, the scrim and the dock's sinking
    val enterClock = remember { Animatable(if (start.animate) 0f else M.ENTER_TOTAL.toFloat()) }
    val exitClock = remember { Animatable(0f) }
    val gradient = remember { Animatable(if (start.animate) 0f else 1f) }
    val scrim = remember { Animatable(if (start.page != MenuPage.MAIN) 1f else 0f) }
    val dockShift = remember { Animatable(if (start.page != MenuPage.MAIN) dock.dockShift else 0f) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        if (start.animate) enterClock.animateTo(M.ENTER_TOTAL.toFloat(), tween(M.ENTER_TOTAL, easing = LinearEasing))
    }
    // While the Upscaler page is open the stream is shown sharp (from the moment it opens, which feels better than waiting for
    // the toggle), so the changes to the picture can be judged; it blurs again when the page closes (both eased, never a jump)
    val sharp = remember { Animatable(1f) }
    LaunchedEffect(Unit) { snapshotFlow { gradient.value * sharp.value }.collect { host.setBackdrop(it) } }
    LaunchedEffect(closing) {
        gradient.animateTo(if (closing) 0f else 1f, tween(if (closing) M.CLOSE else Motion.GRADIENT, easing = Motion.Ease))
    }
    LaunchedEffect(popOpen) {
        coroutineScope {
            launch { scrim.animateTo(if (popOpen) 1f else 0f, tween(Motion.SCRIM, easing = Motion.Ease)) }
            launch {
                val target = if (popOpen) dock.dockShift else 0f
                if (reducedMotion) dockShift.snapTo(target) else dockShift.animateTo(target, tween(M.DOCK, easing = com.limelight.shell.ui.EaseOut))
            }
        }
    }
    fun close(then: () -> Unit = {}) {
        if (closing) return
        closing = true
        scope.launch {
            exitClock.animateTo(M.CLOSE.toFloat(), tween(M.CLOSE, easing = LinearEasing))
            host.dismiss()
            host.runWhenStreamFocused(then)
        }
    }
    // The popover and the row popup are popups, with the context menu's pair of cues (open: rising clicks, close: falling); the
    // menu itself opens with Open and closes with Back
    val feedback = com.limelight.shell.ui.LocalFeedback.current
    fun go(exit: PageExit) {
        navigated = true
        morph = exit.page != MenuPage.MAIN && page != MenuPage.MAIN
        entryRow = exit.focusRow
        pendingCircle = exit.focusCircle
        page = exit.page
    }
    // B: one level up, to the tile on the dock; on the dock it resumes (closes the menu)
    fun back() {
        val exit = pageAfterBack(page)
        feedback.play(when {
            exit == null -> com.limelight.shell.ui.Cue.BACK
            exit.page == MenuPage.MAIN -> com.limelight.shell.ui.Cue.MENU_CLOSE
            else -> com.limelight.shell.ui.Cue.BACK
        })
        if (exit == null) close() else go(exit)
    }
    // A tap outside the tiles and the card: closes the popover, or the menu on the dock; never the stream
    fun outsideTap() {
        when (outsideTapAction(page, closing)) {
            OutsideTap.NONE -> Unit
            OutsideTap.CLOSE_POPOVER -> pageAfterDismiss(page)?.let { feedback.play(com.limelight.shell.ui.Cue.MENU_CLOSE); go(it) }
            OutsideTap.CLOSE_MENU -> { feedback.play(com.limelight.shell.ui.Cue.BACK); close() }
        }
    }
    // A tile that opens a page; its own tile again closes the popover; another tile's page morphs the card. The tiles play no
    // click cue of their own: the popup's cue is played here. A row opening a deeper page plays its own (Open).
    fun openPage(next: MenuPage) {
        if (page == next) pageAfterDismiss(page)?.let { feedback.play(com.limelight.shell.ui.Cue.MENU_CLOSE); go(it) }
        else {
            if (next.parent() == MenuPage.MAIN) feedback.play(com.limelight.shell.ui.Cue.MENU_OPEN)
            navigated = true
            morph = page != MenuPage.MAIN
            if (page == MenuPage.MAIN) {
                // Opening from the dock: the card appears where its tile is, sized to its page
                session++
                contentPage = next
                natural = 0f
                snapNext = true
                geoReady = false
                // The card is at its tile before its first layout (an undispatched snap runs right here)
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    geo.place(popoverPlacement(next, dock, if (dock.scrolls) dockScroll.value / stagePixel else 0f)!!, snap = true)
                }
            }
            entryRow = null
            page = next
        }
    }
    val focusManager = LocalFocusManager.current
    val focusTracker = LocalFocusTracker.current
    // The popup of a choice or slider row (touch, issue #92): B closes it before it goes back a page
    var picker by remember { mutableStateOf<RowPopupRequest?>(null) }
    var pickerReturn by remember { mutableStateOf<FocusRequester?>(null) }
    val openPicker: (RowPopup) -> Unit = { popup ->
        pickerReturn = focusTracker.requester
        picker = RowPopupRequest(popup, focusTracker.bounds())
    }
    // The keyboard of the slider popup's number field lifts the card (nothing else of the menu moves)
    val imeAvoidance = rememberImeAvoidance()
    LaunchedEffect(picker) {
        if (picker != null) return@LaunchedEffect
        pickerReturn?.let { runCatching { it.requestFocus() } }
        pickerReturn = null
    }
    fun backOrClosePicker() {
        if (picker != null) {
            feedback.play(com.limelight.shell.ui.Cue.MENU_CLOSE)
            picker = null
        } else back()
    }
    BackHandler(enabled = !closing) { backOrClosePicker() }
    LaunchedEffect(Unit) { closeRequests.collect { close() } }
    // Toggles keep the menu open; reading [changes] redraws their On / Off state after each one
    var changes by remember { mutableIntStateOf(0) }
    fun toggle(action: () -> Unit) {
        action()
        changes++
    }
    val upscalerStatus by produceState(host.upscalerStatus) {
        while (true) { value = host.upscalerStatus; delay(250) }
    }
    val supersamplingPossible by produceState(host.supersamplingPossible) {
        while (true) { value = host.supersamplingPossible; delay(250) }
    }
    // Supersampling as the page, the tile and the toggle's help name it: with the mode, at once (only a mode that scales supersamples)
    val supersamplingMode = UpscalerMode.fromIndex(host.upscalerMode).scales() && supersamplingPossible
    // DELOS Pearl's own rows sit in an inset under Mode that opens and closes on one spring; while it moves the card's height comes from
    // it, so its top edge carries the header, Enabled and Mode as one block and the help stays put (owner's variant D, 2026-12-14)
    val pearlMode = host.upscalerMode == UpscalerMode.PEARL.index()
    val pearlInset = remember(session) { InsetGroupState(pearlMode) }
    LaunchedEffect(pearlInset, pearlMode) { pearlInset.show(pearlMode, reducedMotion) }
    val upscalerCard by rememberUpdatedState { open: Float ->
        upscalerCardHeight(open, supersamplingPossible, stageMetrics.stageHeight, dock)
    }
    LaunchedEffect(pearlInset, contentPage) {
        if (contentPage != MenuPage.UPSCALER) return@LaunchedEffect
        try {
            snapshotFlow { pearlInset.progress.isRunning }.collect { running ->
                if (running) geo.pin { upscalerCard(pearlInset.progress.value) } else geo.unpin()
            }
        } finally {
            withContext(NonCancellable) { geo.unpin() }
        }
    }
    // A Pearl or Tide that is on but too slow for the stream as it now runs (a higher supersampling, say) is turned off, as in
    // Settings (StreamSettingsStore.turnOffWhatDoesNotFit; owner, 2026-12-14)
    val gpuVerdict by produceState(host.gpuVerdict) {
        while (true) { value = host.gpuVerdict; delay(250) }
    }
    LaunchedEffect(gpuVerdict) {
        if (host.turnOffWhatDoesNotFit(gpuVerdict)) changes++
    }
    // The level the renderer reports: it follows a press at once, and the poll shows a later correction (the
    // renderer found that 2× does not fit). Reading the level the last frame applied instead made the row
    // show the old value after a press, until the next press redrew it.
    var supersamplingLevel by remember { mutableIntStateOf(host.supersamplingLevel) }
    LaunchedEffect(Unit) { while (true) { supersamplingLevel = host.supersamplingLevel; delay(250) } }
    @Suppress("UNUSED_EXPRESSION") changes // subscribes to it
    LaunchedEffect(page, closing) {
        sharp.animateTo(if (page.showsStreamSharp && !closing) 0f else 1f, tween(Motion.GRADIENT, easing = Motion.Ease))
    }
    // Composed already visible-bound, so the dock's first tile exists when the focus is requested
    if (start.page == MenuPage.MAIN) InitialFocus(circleFocus.getValue(startFocus))

    fun label(item: BarItem) = res.getString(DockLabels.labelRes(item, host.side, supersamplingMode, host.leavingQuits))
    val circles = listOfNotNull(
        BarCircleSpec(BarItem.RESUME, BarItem.RESUME.icon(console), label(BarItem.RESUME)) { close() },
        // The Delos keyboard takes the controller, so the menu closes first. A toggle without a state word: only the accent shows it.
        // A console takes no keyboard: its row has no such tile
        if (console) null else BarCircleSpec(BarItem.KEYBOARD, BarItem.KEYBOARD.icon(console), label(BarItem.KEYBOARD), on = host.fullKeyboardOn, showState = false) {
            close { host.toggleFullKeyboard() }
        },
        // The statistics' own page: on or off, Full or Compact, and their size (owner, 2026-12-19)
        BarCircleSpec(BarItem.OVERLAY, BarItem.OVERLAY.icon(console), label(BarItem.OVERLAY), on = host.overlayOn,
            state = res.getString(if (!host.overlayOn) R.string.common_off else if (host.overlayCompact) R.string.stream_menu_overlay_compact else R.string.common_on),
            opensPage = true) { openPage(MenuPage.OVERLAY) },
        // The Brightness slot: a console keeps its bitrate for the session, so it stays Brightness there; on a PC it holds the Bitrate
        // and brightness is a More row. The Bitrate slot holds the Upscaler, the Upscaler slot Frame generation (owner, 2026-11-22)
        if (console) BarCircleSpec(BarItem.BRIGHTNESS, BarItem.BRIGHTNESS.icon(console), label(BarItem.BRIGHTNESS), opensPage = true) { openPage(MenuPage.BRIGHTNESS) }
        else BarCircleSpec(BarItem.BRIGHTNESS, BarItem.BRIGHTNESS.icon(console), label(BarItem.BRIGHTNESS), opensPage = true) { openPage(MenuPage.BITRATE) },
        BarCircleSpec(BarItem.BITRATE, BarItem.BITRATE.icon(console), label(BarItem.BITRATE),
            on = host.upscalerRequested, state = upscalerStatus.pillText(res), opensPage = true) { openPage(MenuPage.UPSCALER) },
        BarCircleSpec(BarItem.UPSCALER, BarItem.UPSCALER.icon(console), label(BarItem.UPSCALER), on = host.frameGenMultiplier > 1,
            state = if (host.frameGenMultiplier > 1) "${host.frameGenMultiplier}×" else res.getString(R.string.common_off), opensPage = true) { // l10n-ignore
            openPage(MenuPage.FRAME_GEN)
        },
        BarCircleSpec(BarItem.TOUCH, BarItem.TOUCH.icon(console), label(BarItem.TOUCH), on = host.touchControlsOn,
            state = res.getString(if (host.touchControlsOn) R.string.common_on else R.string.common_off), opensPage = true) { openPage(MenuPage.TOUCH) },
        BarCircleSpec(BarItem.MORE, BarItem.MORE.icon(console), label(BarItem.MORE), opensPage = true) { openPage(MenuPage.MORE) },
        BarCircleSpec(BarItem.DISCONNECT, BarItem.DISCONNECT.icon(console), label(BarItem.DISCONNECT)) { close { host.leave(quit = false) } },
        BarCircleSpec(BarItem.QUIT, BarItem.QUIT.icon(console && !host.leavingQuits), label(BarItem.QUIT)) { close { host.leave(quit = true) } },
    ).filter { it.item in dock.items }
    // A rumble preset the device cannot run, or whose technique failed in the stream, says so in its help line; a console's own tiles
    // say what they do on the console
    fun helpText(key: String): String = consoleHelp(key, host.side, host.leavingQuits)?.let { helpLineText(res.getString(it)) } ?: if (key == RECOMMENDED_ROW) {
        helpLineText(host.linkGuidance?.streamHelp(res, System.currentTimeMillis()).orEmpty())
    } else if (key == MoreRow.VIDEO_SCALE_MODE) {
        helpLineText(com.limelight.shell.settings.SettingsHelp.description(res, key, "") + "\n" +
            com.limelight.shell.settings.SettingsHelp.choice(res, key, host.videoScaleMode.name.lowercase(java.util.Locale.ROOT)))
    } else if (key in GeranosPrefs.KEYS || key in GeranosPrefs.PLACES.values) {
        helpLineText(touchControlHelp(res, key, host.touchControlValues[key]) +
            (if (key == GeranosPrefs.FEEL) host.rumblePreset?.let { host.rumbleProblemText(res, it) }?.let { "\n" + res.getString(R.string.stream_menu_rumble_problem, it) } else null).orEmpty())
    } else if (key == MenuKey.MORE && !host.touchscreen) {
        // A device without a touchscreen has no zoom or touch rows in More (moreMenuSections)
        helpLineText(res.getString(R.string.stream_help_more_no_touch))
    } else if (key == MoreRow.ANDROID_KEYBOARD) {
        // The platform's own keyboard: Android's, or on a desktop Steam's or the Delos keyboard (SystemKeyboard)
        helpLineText(res.getString(host.systemKeyboard.help))
    } else helpLineText(
        streamMenuHelp(res, key, upscalerStatus, host.upscalerMode, host.mouseMode, (host.bitrateResult as? BitrateResult.Failed)?.reason?.text(res)) +
            (StreamMenuHelp.rumblePreset(key)?.let { host.rumbleProblemText(res, it) }?.let { "\n" + res.getString(R.string.stream_menu_rumble_problem, it) }.orEmpty()) +
            (gpuFitNote(res, key, host)?.let { "\n\n${it.text}" }.orEmpty())
    )
    val barHelpKey = circleHelpKey(barHelpItem, supersamplingMode, console)

    LaunchedEffect(popOpen) {
        if (popOpen) {
            popPresent = true
        } else {
            coroutineScope {
                launch { popScale.animateTo(L.POPOVER_HIDDEN_SCALE, if (reducedMotion) tween(0) else tween(Motion.POP_OUT, easing = Motion.In)) }
                launch { popAlpha.animateTo(0f, tween(Motion.POP_OUT, easing = Motion.Ease)) }
            }
            popPresent = false
            geoReady = false
        }
    }
    val placement = popoverPlacement(shownPage, dock, rowScroll)!!
    // A compact stage's open card, and any over an input-only stream's short row, lies over the game's name and the hints: they fade out while it does
    val headHidden = (dock.compact || host.inputOnly) && popOpen && dockHeadCovered(placement.left, placement.left + placement.width, dock.tilesLeft, dock.tilesLeft + headWidth)
    LaunchedEffect(placement, session) {
        val snap = snapNext || reducedMotion
        geo.place(placement, snap)
    }
    LaunchedEffect(natural, session) {
        if (natural <= 0f || geo.pinned != null) return@LaunchedEffect
        val snap = snapNext || reducedMotion
        geo.fit(natural, snap)
        snapNext = false
        geoReady = true
    }
    LaunchedEffect(popOpen, geoReady) {
        if (popOpen && geoReady) {
            coroutineScope {
                launch { if (reducedMotion) popScale.snapTo(1f) else popScale.animateTo(1f, tween(Motion.POP_IN, easing = EaseSpring)) }
                launch { popAlpha.animateTo(1f, tween(Motion.CARD_FADE_IN, easing = Motion.Ease)) }
            }
        }
    }
    // Another page of the same tile: the old rows rise out, then the new rows are drawn and the card follows their size
    LaunchedEffect(page) {
        if (page == MenuPage.MAIN || contentPage == page) return@LaunchedEffect
        if (!morph) {
            contentPage = page
            return@LaunchedEffect
        }
        leaving = true
        delay(M.MORPH_SWAP)
        titleIn = true
        contentPage = page
        leaving = false
        delay(50)
        titleIn = false
    }

    // The Screenshot button: just above the tile row, its right edge on the last tile's, sinking with the dock; it fades and shrinks
    // away while it would touch the open card and its caret, the name and hints, the focused tile's ring or the statistics over the
    // menu, and while the picker is up (owner, 2026-12-05)
    val cameraWidth = streamCameraWidth()
    val statsBox by remember(host) { androidx.compose.runtime.derivedStateOf { host.statsInMenu } }
    val menuStageHeight = LocalStage.current.stageHeight
    val cameraShift = if (popOpen) dock.dockShift else 0f
    val cameraRest = screenshotButtonBox(dock, menuStageHeight, cameraWidth)
    val dockLeft = (LocalStage.current.stageWidth - dock.width) / 2f
    val nearCamera = buildList {
        if (!headHidden) add(dockHeadBox(dock, menuStageHeight, headWidth, cameraShift, hours = host.cloudHours?.time != null))
        if (popPresent) {
            val tallest = popoverMaxHeight(menuStageHeight, dock)
            add(popoverBox(placement, if (natural > 0f) minOf(natural, tallest) else tallest, menuStageHeight, dock))
        }
        (focusedItem ?: page.barItem())?.let { add(tileRingBox(it, dock, menuStageHeight, rowScroll, cameraShift)) }
        statsBox?.let { add(it.shifted(-dockLeft, 0f)) }
    }
    // The stream menu's tour (owner, 2026-12-22; StreamMenuTour, prototype build/stream-tour-proto): until it is done, an opening of the
    // menu walks its tiles from left to right, one hint at a time over the tile it explains, which holds the focus; a tile that opens a
    // page is tried and the tour goes on when the page closes; a closed menu pauses it at its step (FirstUseHintStore.pause), B ends it
    val hintContext = com.limelight.shell.platform.LocalContext.current
    val hintStore = remember(hintContext) { com.limelight.shell.settings.FirstUseHintStore(hintContext) }
    val tourKind = com.limelight.shell.ui.HintKind.STREAM_MENU
    var tour by remember { mutableStateOf<TourRun?>(null) }
    // TourRun is plain: each change bumps this, so what reads the tour reads it anew
    var tourTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        delay(400)
        val forced = FirstUseHintPreview.kind == tourKind
        // A tour comes back at every opening until it is done (no showings limit: it goes on where it paused)
        // An input-only stream has only some of the tiles: the tour waits for a stream with all of them
        if (!forced && (host.inputOnly || hintStore.done(tourKind)) || start.page != MenuPage.MAIN) return@LaunchedEffect
        val run = TourRun(StreamMenuTour.steps(circles.map { it.item to it.opensPage }), if (forced) 0 else hintStore.step(tourKind))
        if (run.ended) return@LaunchedEffect
        tour = run
        pendingCircle = run.step.item
        tourTick++
    }
    fun tourChanged() {
        tourTick++
        val run = tour ?: return
        if (FirstUseHintPreview.kind == tourKind) return
        if (run.ended) hintStore.finish(tourKind) else hintStore.pause(tourKind, run.index)
    }
    fun tourMove(next: Boolean) {
        val run = tour ?: return
        if (next) run.next() else run.back()
        if (!run.ended) pendingCircle = run.step.item
        tourChanged()
    }
    fun tourEnd() {
        tour?.end()
        tourChanged()
    }
    // A page the tour's step opened closed again: the next step; a menu closed with a page open counts that tile as tried
    LaunchedEffect(popPresent) {
        val run = tour ?: return@LaunchedEffect
        if (!popPresent && run.trying) {
            run.pageClosed()
            if (!run.ended) pendingCircle = run.step.item
            tourChanged()
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            val run = tour
            if (run != null && run.trying) {
                run.pageClosed()
                tourChanged()
            }
        }
    }
    val tourContent = tour?.takeIf { tourTick >= 0 && !it.ended && !it.trying }?.let { run ->
        tourHint(res, run.step, run.index, run.steps.size, circles.firstOrNull { it.item == run.step.item }?.label.orEmpty(), host.side, host.gpuVerdict, host.leavingQuits)
    }
    val tourItem = tour?.takeIf { tourTick >= 0 && !it.ended }?.step?.item
    // The tour's keys while its hint shows, true when the tour took the key: Right and Left move it (and the focus), B ends it and does
    // nothing else; A tries the step's tile (the page opens, the tour waits) or does its action, which counts as read. One handler for
    // the menu's own keys and the host's (a stream's pad on Linux, a stick on Android), which never reach onPreviewKeyEvent
    val tourKey by rememberUpdatedState { keyCode: Int, down: Boolean ->
        val run = tour
        if (run == null || tourContent == null || page != MenuPage.MAIN || picker != null) false
        else when (StreamMenuTour.key(keyCode, run.step)) {
            TourKey.NEXT -> { if (down) tourMove(next = true); true }
            TourKey.BACK -> { if (down) tourMove(next = false); true }
            TourKey.END -> { if (!down) tourEnd(); true }
            TourKey.TRY -> { if (down && focusedItem == run.step.item) { run.tried(); tourTick++ }; false }
            TourKey.ACT -> { if (down && focusedItem == run.step.item) { run.next(); tourChanged() }; false }
            TourKey.PASS -> false
        }
    }
    // The host's moves, Activate and Back (moves come on press, Activate and Back on release: externalMenuKeyAction)
    LaunchedEffect(Unit) {
        actions.collect { action ->
            when (action) {
                ExternalMenuAction.Activate -> {
                    tourKey(ShellKeys.KEYCODE_BUTTON_A, true)
                    focusTracker.activate()
                }
                ExternalMenuAction.Back -> if (!tourKey(ShellKeys.KEYCODE_BUTTON_B, false)) backOrClosePicker()
                is ExternalMenuAction.Move -> {
                    val adjustment = when (action.direction) {
                        MenuDirection.LEFT -> -1
                        MenuDirection.RIGHT -> 1
                        else -> 0
                    }
                    val tourTook = adjustment != 0 &&
                        tourKey(if (adjustment > 0) ShellKeys.KEYCODE_DPAD_RIGHT else ShellKeys.KEYCODE_DPAD_LEFT, true)
                    if (!tourTook && (adjustment == 0 || !focusTracker.adjust(adjustment, action.repeatCount))) {
                        // Up and Down land on the first element of the next row (RowNav, docs/GUI.md)
                        when (action.direction) {
                            MenuDirection.UP -> RowNav.moveFocus(focusManager, down = false)
                            MenuDirection.DOWN -> RowNav.moveFocus(focusManager, down = true)
                            MenuDirection.LEFT -> focusManager.moveFocus(FocusDirection.Left)
                            MenuDirection.RIGHT -> focusManager.moveFocus(FocusDirection.Right)
                        }
                    }
                }
            }
        }
    }
    val cameraShows = !host.inputOnly && picker == null && tourContent == null && screenshotButtonShows(cameraRest.shifted(0f, cameraShift), nearCamera)
    // The tour hint's anchor: the tile it explains, lifted above the hint's scrim (TileCell marks it with Modifier.hintLift)
    val hintLifts = remember { com.limelight.shell.ui.HintLifts() }

    // The stream menu hint's glass outline (window px): the menu blurs itself under it ([blurUnder]), a real backdrop blur. None on a TV: its
    // hint is a plate, and neither the menu is drawn again for it nor the live picture copied
    var hintGlass by remember { mutableStateOf<androidx.compose.ui.graphics.Path?>(null) }
    // The menu's glass over the stream (G1, "Over the stream's video"): what its tiles, camera, popover and pickers sample, where live glass runs
    val streamGlass = rememberStreamGlass()
    CompositionLocalProvider(
        LocalStreamHelp provides { helpKey = it }, LocalDockGeometry provides dock, LocalRowPicker provides openPicker, LocalImeAvoidance provides imeAvoidance,
        com.limelight.shell.ui.LocalHintLifts provides hintLifts, LocalStreamGlass provides streamGlass,
        com.limelight.shell.ui.LocalGlassOverMedia provides true,
    ) {
        Box(Modifier.fillMaxSize().onPreviewKeyEvent {
            if (tourKey(it.shellKeyEvent.keyCode, it.type == KeyEventType.KeyDown)) return@onPreviewKeyEvent true
            val from = focusedItem
            if (page == MenuPage.MAIN && !popPresent && picker == null && from != null && it.key == Key.DirectionUp) {
                if (cameraShows && it.type == KeyEventType.KeyDown && it.shellKeyEvent.repeatCount == 0) {
                    cameraReturn = from
                    cameraFocus.requestFocus()
                }
                true
            } else false
        }) {
            // A tap anywhere else closes the popover, or the menu on the dock (never quits or disconnects)
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { outsideTap() } })
            // How far the menu's window blurs the stream behind it now, window pixels (StreamMenuHost.setBackdrop)
            val streamBlur = { if (host.backdropBlurs) gradient.value * sharp.value * 50f * stageK else 0f }
            // The capture effect bends the copied picture under the menu's gradient (ScreenshotEffect)
            ScreenshotWarp(screenshotFx, streamBlur)
            // Everything else sits on a 1920-wide box centered on the stage and as high as the real stage, bottom-aligned: the
            // dock and the popover keep their distance from the bottom edge, a taller stage gives the popover more room
            val stageHeight = LocalStage.current.stageHeight
            // The menu's glass and the hint's glass blur the live stream (a copy of it, the picture is another window's) and, over it,
            // the menu's backdrop and dock: everything under them, as liquid glass does. The copy runs only while the menu shows glass
            val backdrop = host.liveBackdrop
            val copies = hintGlass != null || streamGlass != null
            androidx.compose.runtime.DisposableEffect(backdrop, copies) {
                backdrop?.run(copies)
                onDispose { backdrop?.run(false) }
            }
            // The whole stage, not only the dock's box: the title and its hints reach past it on compact stages
            Box(Modifier.fillMaxSize().blurUnder({ hintGlass }, backdrop)) {
                if (streamGlass != null) StreamPictureSource(streamGlass, backdrop, streamBlur)
                StreamMenuBackdrop(gradientAlpha = { gradient.value }, scrimAlpha = { scrim.value },
                    modifier = streamGlass?.let { Modifier.hazeSource(it, zIndex = StreamGlassZ.BACKDROP) } ?: Modifier)
                // The dock and the popover are a glass source too: a row picker's glass over them sees them (their own glass sees only
                // the sources below)
                Box(Modifier.align(Alignment.BottomCenter).size(dock.width.px, stageHeight.px)
                    .then(streamGlass?.let { Modifier.hazeSource(it, zIndex = StreamGlassZ.DOCK) } ?: Modifier)) {
                    StreamMenuDock(
                        title = host.gameName,
                        hours = host.cloudHours,
                        circles = circles,
                        requesters = circleFocus,
                        focusItem = focusedItem ?: page.barItem() ?: barHelpItem,
                        firstItem = start.page.barItem() ?: startFocus,
                        popOpen = popOpen,
                        caption = helpText(barHelpKey),
                        enter = { enterClock.value },
                        exit = { exitClock.value },
                        dockShift = { dockShift.value },
                        onCircleFocused = { item, focused ->
                            if (focused) {
                                focusedItem = item
                                barHelpItem = item
                            } else if (focusedItem == item) focusedItem = null
                        },
                        scroll = dockScroll,
                        headHidden = headHidden,
                        onHeadWidth = { headWidth = it },
                        onOutsideTap = ::outsideTap,
                        modifier = Modifier.offset(0.px, (stageHeight - dock.dockHeight).px),
                        hintItem = tourItem,
                    )
                    val cameraOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 1f)
                    androidx.compose.animation.AnimatedVisibility(cameraShows,
                        Modifier.align(Alignment.TopEnd).padding(end = (dock.width - cameraRest.right).px)
                            .offset { androidx.compose.ui.unit.IntOffset(0, kotlin.math.round((cameraRest.top + dockShift.value) * stageK).toInt()) },
                        enter = popEnter(cameraOrigin, reducedMotion),
                        exit = popExit(cameraOrigin, reducedMotion)) {
                        StreamCamera(cameraFocus, { enterClock.value }, { exitClock.value }, Modifier,
                            shot = shutter, saved = savedShots, onCenter = { screenshotFx.origin = it },
                            onDown = { circleFocus.getValue(cameraReturn).requestFocus(); true }) {
                            shutter++
                            fxScope.launch { screenshotFx.play() }
                            host.takeScreenshot({ bitmap, where -> screenshotFx.show(bitmap, where) }) { saved -> if (saved) savedShots++ }
                        }
                    }

                    // The popover sits above the tile that opened it, its caret pointing down at that tile
                    if (popPresent) {
                        val navigation = key(session, contentPage) {
                            pageFocusKeys(host, contentPage, supersamplingPossible)?.let { keys ->
                                rememberFocusedListNavigation(listOf(PopoverBackFocusKey) + keys, allowUpExit = false)
                            }
                        }
                        StreamMenuPopover(
                            geo = geo,
                            scale = { popScale.value },
                            // Nothing shows until the card has its size (the first frames of an opening popover are empty)
                            alpha = { if (geoReady) popAlpha.value else 0f },
                            active = popOpen,
                            navigation = navigation,
                            onNaturalHeight = { natural = it },
                            modifier = Modifier.align(Alignment.BottomStart).padding(bottom = dock.popoverBottom.px),
                        ) {
                            key(session, contentPage) {
                                val stagger = remember { EntranceStagger(enabled = navigated) }
                                CompositionLocalProvider(LocalEntranceStagger provides stagger) {
                                    PopoverPage(
                                        title = pageTitle(res, contentPage, supersamplingMode),
                                        help = helpText(helpKey),
                                        onBack = { back() },
                                        leaving = leaving,
                                        titleIn = titleIn,
                                        navigation = navigation,
                                        subtitle = when {
                                            contentPage == MenuPage.FRAME_GEN -> res.getString(R.string.subtitle_frame_generation)
                                            contentPage == MenuPage.TOUCH -> res.getString(R.string.subtitle_geranos)
                                            contentPage == MenuPage.UPSCALER -> res.getString(
                                                if (supersamplingMode) R.string.stream_menu_tile_supersampling else R.string.subtitle_sgsr)
                                            else -> null
                                        },
                                        beta = contentPage == MenuPage.FRAME_GEN || contentPage == MenuPage.UPSCALER || contentPage == MenuPage.TOUCH,
                                        titleIcon = when (contentPage) { MenuPage.FRAME_GEN -> Symbols.DELOS_TIDE; MenuPage.UPSCALER -> Symbols.DELOS_PEARL; MenuPage.TOUCH -> Symbols.DELOS_GERANOS; else -> null },
                                        overflowFade = contentPage == MenuPage.UPSCALER,
                                        textSwap = if (contentPage == MenuPage.UPSCALER) host.upscalerMode else null,
                                    ) {
                                        val first = remember { FocusRequester() }
                                        InitialFocus(first)
                                        PreviewRow(start, contentPage)
                                        // [changes] redraws the rows after a toggle or a slider step (their values are not state)
                                        PageRows(
                                            host, contentPage, first, entryRow, supersamplingMode, supersamplingPossible, pearlInset, supersamplingLevel, upscalerStatus, changes,
                                            openPage = { openPage(it) },
                                            close = { close(it) },
                                            toggle = { toggle(it) },
                                            onLevel = { supersamplingLevel = it; changes++ },
                                            changesTick = { changes++ },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            // The popup of a choice or slider row (touch, issue #92), over the dock and the card
            RowPickerLayer(picker, haze = streamGlass) { picker = null }
            com.limelight.shell.ui.FirstUseHintLayer(tourKind, tourContent.takeIf { !popPresent && picker == null },
                // Over the tile it explains, on every stage (placement by context)
                com.limelight.shell.ui.HintPlace.Above, null, com.limelight.shell.ui.ScreenHeader.EDGE, com.limelight.shell.ui.ScreenFooter.EDGE,
                translucent = true, onGlass = if (com.limelight.shell.ui.TvLook.on) null else ({ hintGlass = it }),
                onChip = { id ->
                    when (id) {
                        StreamMenuTour.CHIP_NEXT -> tourMove(next = true)
                        StreamMenuTour.CHIP_BACK -> tourMove(next = false)
                        else -> tourEnd()
                    }
                }) { tourEnd() }
        }
        // The capture's flash and motes over everything, the menu included
        ScreenshotBurst(screenshotFx)
    }
}

/** The preview's starting row: after the page's first row got the focus, it moves down [StreamMenuStart.row] rows. */
@Composable
private fun PreviewRow(start: StreamMenuStart, current: MenuPage) {
    val focusManager = LocalFocusManager.current
    if (start.row <= 0 || current != start.page) return
    LaunchedEffect(Unit) {
        delay(500)
        repeat(start.row) {
            RowNav.moveFocus(focusManager, down = true)
            delay(60)
        }
    }
}

/**
 * Only genuinely linear pages use ordered navigation; wrapping key/command pills keep spatial 2D moves. [supersamples]: DELOS Pearl
 * would supersample the stream ([StreamMenuHost.supersamplingPossible]).
 */
internal fun pageFocusKeys(host: StreamMenuHost, page: MenuPage, supersamples: Boolean): List<String>? =
    when (page) {
        MenuPage.MAIN, MenuPage.KEYS, MenuPage.COMMANDS -> null
        MenuPage.MORE -> moreMenuSections(host).map { it.section.key }
        MenuPage.INPUT, MenuPage.CONTROLLER, MenuPage.DISPLAY, MenuPage.VISUALS, MenuPage.PC, MenuPage.CONSOLE ->
            moreMenuSections(host).firstOrNull { it.section.page == page }?.rows.orEmpty()
        MenuPage.OVERLAY -> listOf(MenuKey.OVERLAY_ON, MenuKey.OVERLAY_MODE, MenuKey.OVERLAY_SIZE)
        MenuPage.BRIGHTNESS -> listOf(MenuKey.SCREEN_BRIGHTNESS)
        MenuPage.BITRATE -> listOfNotNull(MenuKey.BITRATE, RECOMMENDED_ROW.takeIf { host.linkGuidance != null }, MenuKey.APPLY)
        // DELOS Pearl's own rows follow Mode in their inset; a row still fading out of it is no longer in the order
        MenuPage.UPSCALER -> buildList {
            add(MenuKey.ENABLED)
            add(MenuKey.MODE)
            if (showsSupersamplingQuality(supersamples, host.upscalerMode)) add(MenuKey.SUPERSAMPLING_QUALITY)
            if (host.upscalerMode == UpscalerMode.PEARL.index()) add(MenuKey.NEURAL_MODEL)
            add(MenuKey.SHARPNESS)
        }
        MenuPage.FRAME_GEN -> listOf(MenuKey.FRAME_GEN_ON, MenuKey.MULTIPLIER)
        MenuPage.TOUCH -> GeranosPrefs.rows(host.touchControlValues, host.touchControlsHidden)
        MenuPage.MOUSE -> listOf(MenuKey.TOUCHSCREEN_MODE, MenuKey.LOCAL_MOUSE_CURSOR)
        MenuPage.RUMBLE, MenuPage.TOUCH_RUMBLE -> RumblePresets.values().map { StreamMenuHelp.rumbleKey(it) }
    }

/** A row of a page: [key] names it for the focus order and the help lookup, [label] is the text on screen. */
@Composable
private fun KeyedRow(
    icon: String,
    @StringRes label: Int,
    key: String,
    value: RowValue,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    help: String = key,
) = MenuRow(icon, stringResource(label), value, modifier, enabled = enabled, help = help, key = key)

/** The rows (or pills) of [page]: everything the classic Artemis quick menu offered that the dock does not include. */
@Composable
private fun PageRows(
    host: StreamMenuHost,
    page: MenuPage,
    first: FocusRequester,
    entryRow: String?,
    supersamplingMode: Boolean,
    supersamples: Boolean,
    pearlInset: InsetGroupState,
    supersamplingLevel: Int,
    upscalerStatus: UpscalerStatus,
    tick: Int,
    openPage: (MenuPage) -> Unit,
    close: (() -> Unit) -> Unit,
    toggle: (() -> Unit) -> Unit,
    onLevel: (Int) -> Unit,
    changesTick: () -> Unit,
) {
    val colors = LocalDelosColors.current
    val res = textResources()
    @Suppress("UNUSED_EXPRESSION") tick
    when (page) {
        MenuPage.MAIN -> Unit
        MenuPage.MORE -> {
            val categories = moreMenuSections(host)
            val initialRow = entryRow ?: categories.firstOrNull()?.section?.key
            categories.forEach { group ->
                val category = group.section
                key(category) {
                    KeyedRow(if (category == MoreSection.CONSOLE && host.side == PlatformSide.XBOX) Symbols.CONSOLE_XBOX else category.icon, category.title, category.key,
                        RowValue.Action { openPage(category.page) },
                        if (category.key == initialRow) Modifier.focusRequester(first) else Modifier,
                        help = group.rows.first())
                }
            }
        }
        MenuPage.INPUT, MenuPage.CONTROLLER, MenuPage.DISPLAY, MenuPage.VISUALS, MenuPage.PC, MenuPage.CONSOLE -> {
            val rows = moreMenuSections(host).firstOrNull { it.section.page == page }?.rows.orEmpty()
            val initialRow = entryRow ?: rows.firstOrNull()
            fun entry(row: String) = if (row == initialRow) Modifier.focusRequester(first) else Modifier
            rows.forEach { row ->
                        key(row) {
                            when (row) {
                                MoreRow.KEYS -> KeyedRow(Symbols.KEYBOARD_COMMAND_KEY, R.string.stream_menu_row_send_keys, row, RowValue.Action { openPage(MenuPage.KEYS) }, entry(row))
                                MoreRow.MOUSE -> KeyedRow(Symbols.MOUSE, R.string.stream_menu_row_mouse_mode, row, RowValue.Action { openPage(MenuPage.MOUSE) }, entry(row))
                                MoreRow.ANDROID_KEYBOARD -> KeyedRow(Symbols.ANDROID_KEYBOARD, host.systemKeyboard.label, row, RowValue.Action { close { host.toggleSystemKeyboard() } }, entry(row))
                                MenuKey.TOUCH_SENSITIVITY -> KeyedRow(Symbols.TOUCH_SENSITIVITY, R.string.stream_menu_row_touch_sensitivity, row, RowValue.Toggle(host.touchSensitivityOn) { toggle { host.toggleTouchSensitivity() } }, entry(row))
                                MoreRow.RUMBLE -> KeyedRow(Symbols.VIBRATION, R.string.stream_menu_row_rumble_feel, row, RowValue.Text(host.rumblePreset?.label(res) ?: stringResource(R.string.stream_menu_rumble_custom)) { openPage(MenuPage.RUMBLE) }, entry(row))
                                MoreRow.RUMBLE_INTENSITY -> KeyedRow(Symbols.STRENGTH, R.string.title_controller_rumble_intensity, row,
                                    RowValue.Slider(host.controllerRumbleIntensity, 0, com.limelight.utils.RumblePreferences.INTENSITY_MAX, 5, " %") {
                                        host.setControllerRumbleIntensity(it)
                                        changesTick()
                                    }, entry(row))
                                MoreRow.GYRO_AIM -> {
                                    val modes = listOf("off", "aim", "always")
                                    val labels = listOf(R.string.ps_settings_gyro_aim_off, gyroAimHeldLabel(host.side), R.string.ps_settings_gyro_aim_always).map { res.getString(it) }
                                    val at = modes.indexOf(host.gyroAimMode).coerceAtLeast(0)
                                    KeyedRow(Symbols.GYRO_AIM, R.string.ps_settings_gyro_aim_title, row, RowValue.Choice(labels[at], { direction ->
                                        host.setGyroAimMode(modes[Math.floorMod(at + direction, modes.size)])
                                        changesTick()
                                    }, options = labels, selected = at, onPick = { i ->
                                        host.setGyroAimMode(modes[i])
                                        changesTick()
                                    }), entry(row))
                                }
                                MoreRow.GYRO_AIM_H -> KeyedRow(Symbols.GYRO_AIM_SENSITIVITY, R.string.ps_settings_gyro_aim_h_title, row,
                                    RowValue.Slider(host.gyroAimSensitivity(true), PsPrefs.GYRO_AIM_MIN, PsPrefs.GYRO_AIM_MAX, PsPrefs.GYRO_AIM_STEP, " %") {
                                        host.setGyroAimSensitivity(true, it)
                                        changesTick()
                                    }, entry(row))
                                MoreRow.GYRO_AIM_V -> KeyedRow(Symbols.GYRO_AIM_SENSITIVITY, R.string.ps_settings_gyro_aim_v_title, row,
                                    RowValue.Slider(host.gyroAimSensitivity(false), PsPrefs.GYRO_AIM_MIN, PsPrefs.GYRO_AIM_MAX, PsPrefs.GYRO_AIM_STEP, " %") {
                                        host.setGyroAimSensitivity(false, it)
                                        changesTick()
                                    }, entry(row))
                                MoreRow.GYRO -> KeyedRow(Symbols.SMOOTHING, R.string.stream_menu_row_gyro_smoothing, row,
                                    RowValue.Slider(host.gyroSmoothing, 0, 100, 5, " %", minText = stringResource(R.string.stream_menu_gyro_off, 0)) {
                                        host.setGyroSmoothing(it)
                                        changesTick()
                                    }, entry(row), enabled = host.gyroSmoothingEnabled, help = gyroSmoothingHelpKey(host.gyroSmoothingEnabled))
                                // Ambient mode (More → Visuals): live, the bars change behind the menu while the stream shows sharp
                                MoreRow.AMBIENT -> KeyedRow(Symbols.SCREEN_SHARE, R.string.title_ambient_mode, row,
                                    RowValue.Toggle(host.ambient.enabled) {
                                        host.setAmbient(host.ambient.copy(enabled = it))
                                        changesTick()
                                    }, entry(row))
                                MoreRow.AMBIENT_STYLE -> {
                                    val styles = com.limelight.binding.video.AmbientSettings.Style.entries
                                    val labels = listOf(R.string.ambient_style_blur, R.string.ambient_style_glow).map { res.getString(it) }
                                    val at = styles.indexOf(host.ambient.style)
                                    fun pick(i: Int) {
                                        host.setAmbient(host.ambient.copy(style = styles[Math.floorMod(i, styles.size)]))
                                        changesTick()
                                    }
                                    KeyedRow(Symbols.MAGIC_WAND, R.string.title_ambient_style, row,
                                        RowValue.Choice(labels[at], { direction -> pick(at + direction) }, options = labels, selected = at, onPick = ::pick),
                                        entry(row), enabled = host.ambient.enabled)
                                }
                                MoreRow.AMBIENT_OPACITY -> KeyedRow(Symbols.OPACITY, R.string.title_ambient_opacity, row,
                                    RowValue.Slider(host.ambient.opacity, com.limelight.binding.video.AmbientSettings.OPACITY_MIN,
                                        com.limelight.binding.video.AmbientSettings.OPACITY_MAX, com.limelight.binding.video.AmbientSettings.STEP, " %") {
                                        host.setAmbient(host.ambient.copy(opacity = it))
                                        changesTick()
                                    }, entry(row), enabled = host.ambient.enabled)
                                MoreRow.AMBIENT_BLUR -> KeyedRow(Symbols.BLUR_ON, R.string.title_ambient_blur, row,
                                    RowValue.Slider(host.ambient.blur, com.limelight.binding.video.AmbientSettings.BLUR_MIN,
                                        com.limelight.binding.video.AmbientSettings.BLUR_MAX, com.limelight.binding.video.AmbientSettings.STEP, " px") { // l10n-ignore
                                        host.setAmbient(host.ambient.copy(blur = it))
                                        changesTick()
                                    }, entry(row), enabled = host.ambient.enabled)
                                MoreRow.AMBIENT_REMOVE_LETTERBOX -> KeyedRow(Symbols.ASPECT_RATIO, R.string.title_ambient_remove_letterbox, row,
                                    RowValue.Toggle(host.ambient.removeLetterbox) {
                                        host.setAmbient(host.ambient.copy(removeLetterbox = it))
                                        changesTick()
                                    }, entry(row), enabled = host.ambient.enabled)
                                MenuKey.ZOOM -> KeyedRow(Symbols.ZOOM_IN, R.string.stream_menu_row_zoom, row, RowValue.Toggle(host.zoomOn) { toggle { host.toggleZoom() } }, entry(row))
                                MenuKey.SCREEN_BRIGHTNESS -> KeyedRow(Symbols.BRIGHTNESS_MEDIUM, R.string.stream_menu_row_screen_brightness, row,
                                    RowValue.Slider(host.brightnessPercent, 5, 100, 5, " %") { toggle { host.setBrightness(it) } }, entry(row))
                                MoreRow.VIDEO_SCALE_MODE -> {
                                    val modes = com.limelight.preferences.PreferenceConfiguration.ScaleMode.values()
                                    val labels = listOf(R.string.video_scale_mode_fit, R.string.video_scale_mode_fill, R.string.video_scale_mode_stretch).map { res.getString(it) }
                                    val at = modes.indexOf(host.videoScaleMode)
                                    KeyedRow(Symbols.SCALE_MODE, R.string.title_video_scale_mode, row,
                                        RowValue.Choice(labels[at], { direction ->
                                            host.setVideoScaleMode(modes[Math.floorMod(at + direction, modes.size)])
                                            changesTick()
                                        }, options = labels, selected = at, onPick = { i ->
                                            host.setVideoScaleMode(modes[i])
                                            changesTick()
                                        }), entry(row))
                                }
                                MoreRow.CREATE -> KeyedRow(Symbols.CONSOLE_CREATE, R.string.ps_menu_create, row, RowValue.Action { close { host.pressCreateButton() } }, entry(row))
                                MoreRow.XBOX_BUTTON -> KeyedRow(Symbols.XBOX_MARK, R.string.xbox_button, row, RowValue.Action { close { host.pressXboxButton() } }, entry(row))
                                MoreRow.MICROPHONE -> KeyedRow(Symbols.MICROPHONE, R.string.stream_menu_row_microphone, row,
                                    if (host.microphoneRefused) RowValue.Info(res.getString(R.string.stream_menu_upscaler_unavailable))
                                    else RowValue.Toggle(!host.microphoneMuted) { toggle { host.setMicrophoneMuted(!it) } }, entry(row), enabled = !host.microphoneRefused)
                                MenuKey.SEND_CLIPBOARD -> KeyedRow(Symbols.SEND, R.string.stream_menu_row_send_clipboard, row, RowValue.Action { close { host.sendClipboard() } }, entry(row))
                                MenuKey.GET_CLIPBOARD -> KeyedRow(Symbols.RECEIVE, R.string.stream_menu_row_get_clipboard, row, RowValue.Action { close { host.getClipboard() } }, entry(row))
                                MoreRow.COMMANDS -> KeyedRow(Symbols.TERMINAL, R.string.stream_menu_row_commands, row, RowValue.Action { openPage(MenuPage.COMMANDS) }, entry(row))
                                MenuKey.TASK_MANAGER -> KeyedRow(Symbols.TASK_MANAGER, R.string.stream_menu_row_task_manager, row, RowValue.Action { close { host.sendTaskManager() } }, entry(row))
                                else -> error("Unknown More row: $row")
                            }
                        }
                    }
        }
        MenuPage.OVERLAY -> {
            val on = host.overlayOn
            // The mode the statistics come back on with: the cycle alone would always turn them on as Full
            var offCompact by remember { mutableStateOf(on && host.overlayCompact) }
            val compact = if (on) host.overlayCompact else offCompact
            KeyedRow(Symbols.OVERLAY, R.string.stream_menu_row_enabled, MenuKey.OVERLAY_ON, RowValue.Toggle(on) {
                offCompact = compact
                host.setOverlay(it, compact)
                changesTick()
            }, Modifier.focusRequester(first))
            val modes = listOf(R.string.stream_menu_overlay_full, R.string.stream_menu_overlay_compact).map { res.getString(it) }
            fun pick(toCompact: Boolean) {
                offCompact = toCompact
                host.setOverlay(true, toCompact)
                changesTick()
            }
            KeyedRow(Symbols.OVERLAY_COMPACT, R.string.stream_menu_row_mode, MenuKey.OVERLAY_MODE,
                RowValue.Choice(modes[if (compact) 1 else 0], { _ -> pick(!compact) }, options = modes, selected = if (compact) 1 else 0,
                    onPick = { i -> pick(i == 1) }), enabled = on)
            KeyedRow(Symbols.FORMAT_SIZE, R.string.stream_menu_row_size, MenuKey.OVERLAY_SIZE,
                RowValue.Slider(host.overlaySize, StatsSize.MIN, StatsSize.MAX, StatsSize.STEP, " %") {
                    host.setOverlaySize(it)
                    changesTick()
                }, enabled = on)
        }
        MenuPage.BRIGHTNESS -> KeyedRow(
            Symbols.BRIGHTNESS_MEDIUM, R.string.stream_menu_row_screen_brightness, MenuKey.SCREEN_BRIGHTNESS,
            RowValue.Slider(host.brightnessPercent, 5, 100, 5, " %") { toggle { host.setBrightness(it) } },
            Modifier.focusRequester(first),
        )
        MenuPage.BITRATE -> {
            var requested by remember { mutableIntStateOf(host.bitrateKbps.coerceIn(1000, 1000000)) }
            KeyedRow(Symbols.NETWORK_CHECK, R.string.stream_menu_row_bitrate, MenuKey.BITRATE,
                RowValue.Slider(requested, 1000, 1000000, 1000, " Mbps", 1000) { requested = it }, // l10n-ignore
                Modifier.focusRequester(first), enabled = !host.bitrateBusy)
            // PyroWave only: the recommendation with its reason, and the stream's own drop hint, refreshed every second.
            // A fills the slider; nothing is sent until Apply.
            var linkTick by remember { mutableIntStateOf(0) }
            LaunchedEffect(Unit) { while (true) { delay(1000); linkTick++ } }
            @Suppress("UNUSED_EXPRESSION") linkTick
            host.linkGuidance?.let { guidance ->
                val recommended = guidance.recommendation.kbps.coerceIn(1000, 1000000)
                MenuRow(Symbols.RECOMMEND, guidance.line(res), RowValue.Text(stringResource(R.string.stream_menu_bitrate_fill)) { requested = recommended },
                    enabled = !host.bitrateBusy, help = RECOMMENDED_ROW, key = RECOMMENDED_ROW)
            }
            // The outcome stands on the right of the row; a failure explains itself in the help
            val apply = { host.applyBitrate(requested) { requested = it } }
            val status = bitrateStatusText(res, host.bitrateBusy, host.bitrateResult)
            KeyedRow(Symbols.CHECK, R.string.stream_menu_row_apply, MenuKey.APPLY, if (status == null) RowValue.Action(apply) else RowValue.Text(status, onClick = apply),
                enabled = !host.bitrateBusy, help = MenuKey.APPLY_BITRATE)
        }
        MenuPage.UPSCALER -> {
            val available = host.upscalerAvailable
            // A DELOS Pearl that does not fit this device's GPU is not turned on here either (Settings greys it out); on, it can go off
            val pearlBlocked = host.upscalerMode == UpscalerMode.PEARL.index() && host.gpuVerdict?.pearlFits == false && !host.upscalerRequested
            KeyedRow(Symbols.UPSCALER, R.string.stream_menu_row_enabled, MenuKey.ENABLED, RowValue.Toggle(host.upscalerRequested) {
                host.setUpscalingEnabled(it)
                changesTick()
            }, Modifier.focusRequester(first), enabled = available && !upscalerStatus.isChanging && !pearlBlocked,
                help = if (supersamplingMode) MenuKey.SUPERSAMPLING_ON else MenuKey.UPSCALING)
            val upscalerMode = host.upscalerMode
            KeyedRow(Symbols.UPSCALER_MODE, R.string.stream_menu_row_mode, MenuKey.MODE, RowValue.Choice(res.getString(UpscalerMode.fromIndex(upscalerMode).labelRes()), { direction ->
                host.setUpscalingMode(nextUpscalerMode(upscalerMode, direction))
                changesTick()
            }, options = UpscalerMode.values().indices.map { res.getString(UpscalerMode.fromIndex(it).labelRes()) }, selected = upscalerMode, onPick = { i ->
                host.setUpscalingMode(i)
                changesTick()
            }), enabled = available && !(host.gpuVerdict?.pearlFits == false && host.upscalerRequested && upscalerMode != UpscalerMode.PEARL.index()))
            // DELOS Pearl's own rows in their inset under Mode, opening and closing with it (owner's variant D, 2026-12-14): the supersampling
            // quality while the stream can be supersampled, and the neural model (PearlNet), live and kept like the other upscaler rows. The
            // inset carries the gap to Sharpness, so Sharpness glides with its edge
            Column {
                InsetGroup(pearlInset, gapAfter = L.ROW_GAP) {
                    if (supersamples) {
                        val level = supersamplingLevel.coerceIn(1, 2)
                        KeyedRow(Symbols.HIGH_QUALITY, R.string.stream_menu_row_supersampling_quality, MenuKey.SUPERSAMPLING_QUALITY,
                            RowValue.Choice(if (level == 1) "1.33× (1440p)" else "2× (2160p)", { direction -> // l10n-ignore
                                host.setSupersamplingLevel(if (direction < 0) 1 else 2)
                                onLevel(host.supersamplingLevel)
                            }, options = listOf("1.33× (1440p)", "2× (2160p)"), selected = level - 1, onPick = { i -> // l10n-ignore
                                host.setSupersamplingLevel(i + 1)
                                onLevel(host.supersamplingLevel)
                            }), Modifier.insetRow(pearlInset, 0), enabled = available)
                    }
                    val net = PearlNet.fromIndex(host.pearlNet)
                    val nets = PearlNet.values().map { it.label() }
                    KeyedRow(Symbols.NEURAL_MODEL, R.string.stream_menu_row_neural_model, MenuKey.NEURAL_MODEL, RowValue.Choice(net.label(), { step ->
                        host.setPearlNet((net.index() + step).mod(nets.size))
                        changesTick()
                    }, options = nets, selected = net.index(), onPick = { i ->
                        host.setPearlNet(i)
                        changesTick()
                    }), Modifier.insetRow(pearlInset, if (supersamples) 1 else 0), enabled = available)
                }
                KeyedRow(Symbols.SHARPNESS, R.string.stream_menu_row_sharpness, MenuKey.SHARPNESS, RowValue.Slider(host.upscalerSharpness, 0, 100, 5, " %") {
                    host.setUpscalingSharpness(it)
                    changesTick()
                }, enabled = available)
            }
        }
        MenuPage.FRAME_GEN -> {
            val available = host.frameGenAvailable
            val multiplier = host.frameGenMultiplier
            // DELOS Tide without room or that does not fit this device's GPU is not turned on here either (Settings greys it out)
            val tideBlocked = host.gpuVerdict?.tideFits == false && multiplier <= 1
            KeyedRow(Symbols.FRAME_GENERATION, R.string.stream_menu_row_enabled, MenuKey.FRAME_GEN_ON, RowValue.Toggle(multiplier > 1) {
                host.setFrameGenMultiplier(if (it) host.frameGenChoice else 1)
                changesTick()
            }, Modifier.focusRequester(first), enabled = available && !tideBlocked)
            // 2×, 3×, 4×: the labels of the setting's choices
            val choices = listOf(R.string.frame_generation_2x, R.string.frame_generation_3x, R.string.frame_generation_4x).map { res.getString(it) }
            val choice = (if (multiplier > 1) multiplier else host.frameGenChoice).coerceIn(2, 4)
            // While frame generation is off the multiplier only picks what the switch turns on (owner, 2026-11-24)
            fun pick(m: Int) { if (multiplier > 1) host.setFrameGenMultiplier(m) else host.setFrameGenChoice(m) }
            KeyedRow(Symbols.HIGH_QUALITY, R.string.stream_menu_row_multiplier, MenuKey.MULTIPLIER, RowValue.Choice(choices[choice - 2], { direction ->
                pick(2 + Math.floorMod(choice - 2 + direction, choices.size))
                changesTick()
            }, options = choices, selected = choice - 2, onPick = { i ->
                pick(i + 2)
                changesTick()
            }), enabled = available)
        }
        // DELOS Geranos: the rows of Settings → Controls → Touch controls, live
        MenuPage.TOUCH -> {
            val context = com.limelight.shell.platform.LocalContext.current
            val specs = remember(res) { com.limelight.shell.settings.SettingsCatalog(context).all.associateBy { it.key } }
            val values = host.touchControlValues
            fun set(key: String, value: Any) { host.setTouchControl(key, value); changesTick() }
            val initialRow = entryRow ?: GeranosPrefs.ENABLED
            GeranosPrefs.rows(values, host.touchControlsHidden).forEach { row ->
                key(row) {
                    val spec = specs.getValue(row)
                    val current = values.getValue(row)
                    val value = if (row == GeranosPrefs.FEEL) RowValue.Text(host.rumblePreset?.label(res) ?: stringResource(R.string.stream_menu_rumble_custom)) { openPage(MenuPage.TOUCH_RUMBLE) }
                    else when (spec.kind) {
                        com.limelight.shell.settings.SettingKind.TOGGLE -> RowValue.Toggle(current == true) { set(row, it) }
                        com.limelight.shell.settings.SettingKind.SLIDER -> RowValue.Slider(current as Int, spec.min, spec.max, spec.step, spec.unit, spec.divisor) { set(row, it) }
                        else -> {
                            val selected = spec.choices.indexOfFirst { it.value == current }.coerceAtLeast(0)
                            RowValue.Choice(spec.choices[selected].label, { dir -> set(row, spec.choices[Math.floorMod(selected + dir, spec.choices.size)].value) },
                                options = spec.choices.map { it.label }, selected = selected, onPick = { i -> set(row, spec.choices[i].value) })
                        }
                    }
                    val switch = row == GeranosPrefs.ENABLED
                    MenuRow(spec.icon, if (switch) stringResource(R.string.stream_menu_row_enabled) else spec.label, value,
                        if (row == initialRow) Modifier.focusRequester(first) else Modifier, help = row, key = row,
                        enabled = host.gameRumbleOn || (row != GeranosPrefs.RUMBLE && row !in GeranosPrefs.PLACES.values))
                }
            }
        }
        MenuPage.MOUSE -> {
            val modes = remember { host.mouseModes() }
            val selected = modes.indexOfFirst { it.value == host.mouseMode.toString() }.coerceAtLeast(0)
            KeyedRow(Symbols.TOUCH_APP, R.string.stream_menu_row_touchscreen_mode, MenuKey.TOUCHSCREEN_MODE, RowValue.Choice(modes[selected].label, { dir ->
                toggle { host.setMouseMode(modes[Math.floorMod(selected + dir, modes.size)].value.toInt()) }
            }, options = modes.map { it.label }, selected = selected, onPick = { i -> toggle { host.setMouseMode(modes[i].value.toInt()) } }), Modifier.focusRequester(first))
            KeyedRow(Symbols.CURSOR, R.string.stream_menu_row_local_cursor, MenuKey.LOCAL_MOUSE_CURSOR, RowValue.Toggle(host.localMouseCursorVisible) {
                toggle { host.toggleLocalMouseCursor() }
            })
        }
        MenuPage.KEYS -> PopoverPills(host.specialKeys, first) { i ->
            host.dismiss()
            host.sendSpecialKey(i)
        }
        MenuPage.COMMANDS -> {
            val commands = host.serverCommands
            if (commands.isEmpty()) {
                BasicText(
                    stringResource(R.string.stream_menu_no_commands),
                    style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = L.HELP_SIZE.tpx, textAlign = TextAlign.Center),
                    modifier = Modifier.focusRequester(first).focusable().padding(horizontal = 12.px, vertical = 16.px),
                )
            } else {
                PopoverPills(commands, first, command = true) { i -> close { host.runServerCommand(i) } }
            }
        }
        // The laboratory's presets, switched live. A selection applies at once, plays no sample and keeps
        // the menu open so presets can be compared back to back; B returns to More.
        MenuPage.RUMBLE, MenuPage.TOUCH_RUMBLE -> {
            val presets = RumblePresets.values()
            val active = host.rumblePreset
            // The focus starts on the active preset (on the first one while the preset is Custom)
            val start = remember { host.rumblePreset ?: presets.first() }
            presets.forEach { preset ->
                MenuRow(
                    preset.icon(), preset.label(res), RowValue.Action { toggle { host.selectRumblePreset(preset) } },
                    if (preset == start) Modifier.focusRequester(first) else Modifier,
                    confirmation = if (host.rumbleHasProblem(preset)) stringResource(R.string.stream_menu_rumble_problem_word) else if (preset == active) stringResource(R.string.stream_menu_rumble_active) else null,
                    help = StreamMenuHelp.rumbleKey(preset),
                    key = StreamMenuHelp.rumbleKey(preset),
                )
            }
        }
    }
}

/** The dock tile labelled Upscaler: the enum keeps its older slot names (BarItem.BITRATE shows Upscaler, StreamMenuLayout tile labels). */
internal val UPSCALER_TILE = BarItem.BITRATE

/**
 * Draws the content, then the same content blurred inside [glass] (window px), so whatever lies under a glass drawn above it is
 * blurred: a backdrop blur without a separate source (owner, 2026-12-15). Where the platform has no RenderEffect (Android before 12) the
 * denser fill does the work.
 */
@Composable
private fun Modifier.blurUnder(glass: () -> androidx.compose.ui.graphics.Path?, backdrop: LiveBackdrop?): Modifier {
    val sharp = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val blurred = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val stream = androidx.compose.ui.graphics.rememberGraphicsLayer()
    val radius = with(androidx.compose.ui.platform.LocalDensity.current) { com.limelight.shell.ui.HintSize.BLUR.px.toPx() }
    var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    // As every hint's glass colours what it blurs (Haze's colour effect there)
    val tint = remember { com.limelight.shell.ui.hintGlassFilter() }
    return this.onGloballyPositioned { origin = it.positionInWindow() }.drawWithContent {
        val path = glass()
        if (path == null) { drawContent(); return@drawWithContent }
        sharp.record { this@drawWithContent.drawContent() }
        blurred.renderEffect = androidx.compose.ui.graphics.BlurEffect(radius, radius, androidx.compose.ui.graphics.TileMode.Clamp)
        blurred.colorFilter = tint
        blurred.record { this@drawWithContent.drawContent() }
        val local = androidx.compose.ui.graphics.Path().apply { addPath(path); translate(-origin) }
        // Sharp outside the glass, blurred inside it (a blur drawn over the sharp copy would leave the sharp one showing through)
        clipPath(local, androidx.compose.ui.graphics.ClipOp.Difference) { drawLayer(sharp) }
        clipPath(local) {
            // The live stream first, blurred as the menu is, then the menu's own blurred layers over it
            backdrop?.frame?.let { f ->
                stream.renderEffect = androidx.compose.ui.graphics.BlurEffect(radius, radius, androidx.compose.ui.graphics.TileMode.Clamp)
                stream.colorFilter = tint
                stream.record {
                    drawImage(f.image, dstOffset = androidx.compose.ui.unit.IntOffset((f.bounds.left - origin.x).roundToInt(), (f.bounds.top - origin.y).roundToInt()),
                        dstSize = androidx.compose.ui.unit.IntSize(f.bounds.width.roundToInt(), f.bounds.height.roundToInt()),
                        filterQuality = androidx.compose.ui.graphics.FilterQuality.Low)
                }
                drawLayer(stream)
            }
            drawLayer(blurred)
        }
    }
}
