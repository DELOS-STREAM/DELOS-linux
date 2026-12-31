package com.limelight.shell

import com.limelight.shell.platform.ShellKeys
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.LocalWindowControls
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.keepDirectionalFocus
import com.limelight.shell.ui.sideMenuTravelPx
import com.limelight.shell.platform.ShellText
import androidx.annotation.StringRes
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.stringResource
import com.limelight.R
import com.limelight.shell.ui.systemColorsOffered
import com.limelight.shell.ui.textResources
import com.limelight.shell.platform.BackHandler
import com.limelight.shell.platform.LocalActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import com.limelight.shell.settings.BackgroundKind
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.shell.data.App
import com.limelight.shell.data.GameLauncher
import com.limelight.shell.data.Library
import com.limelight.shell.data.Pc
import com.limelight.shell.data.AVATARS
import com.limelight.shell.data.PcRepository
import com.limelight.shell.data.PcSetup
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.data.LocalGameMetadata
import com.limelight.shell.screens.followReport
import com.limelight.shell.screens.HomeScreen
import com.limelight.shell.screens.openMetadataMenu
import com.limelight.shell.screens.BootScreen
import com.limelight.shell.screens.CreateProfileScreen
import com.limelight.shell.screens.DevicesScreen
import com.limelight.shell.screens.PairPcScreen
import com.limelight.shell.screens.PinScreen
import com.limelight.shell.screens.ProfileScreen
import com.limelight.shell.screens.StartScreen
import com.limelight.shell.screens.SettingsScreen
import com.limelight.shell.screens.GameSettingsScreen
import com.limelight.shell.screens.appArt
import com.limelight.shell.screens.step
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.StartupStore
import com.limelight.shell.settings.ThemeChoice
import com.limelight.shell.settings.TutorialStore
import com.limelight.shell.settings.TutorialStart
import com.limelight.shell.system.rememberBatteryStatus
import com.limelight.shell.system.rememberClock
import com.limelight.shell.system.rememberWifiStatus
import com.limelight.shell.ui.Backdrop
import com.limelight.shell.ui.DelosColors
import com.limelight.shell.ui.ContextMenuLayer
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.EaseOut
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.Glyph
import com.limelight.shell.ui.Hint
import com.limelight.shell.ui.InputCap
import com.limelight.shell.ui.InputKind
import com.limelight.shell.ui.HintBar
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.adaptedTo
import com.limelight.shell.ui.HeroBitmaps
import com.limelight.shell.ui.HeroMotion
import com.limelight.shell.ui.HANDOFF_PROGRESS
import com.limelight.shell.ui.LaunchCard
import com.limelight.shell.ui.LaunchHandoff
import com.limelight.shell.ui.prepareLaunchTunnel
import com.limelight.shell.ui.restLaunchTunnel
import com.limelight.shell.ui.supportsHyperspaceTunnel
import com.limelight.shell.ui.systemAccentHue
import com.limelight.shell.ui.LaunchOverlay
import com.limelight.shell.ui.LocalBackdropHaze
import com.limelight.shell.ui.LocalBackdropMirror
import com.limelight.shell.ui.backdropMirrorSource
import com.limelight.shell.ui.rememberBackdropMirror
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalFocusWaves
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.NavButton
import com.limelight.shell.ui.LocalRowPicker
import com.limelight.shell.ui.RowPickerLayer
import com.limelight.shell.ui.RowPopup
import com.limelight.shell.ui.RowValue
import com.limelight.shell.ui.Scrim
import com.limelight.shell.ui.screenTransition
import com.limelight.shell.ui.SettingRow
import com.limelight.shell.ui.FocusedListNavigation
import com.limelight.shell.ui.focusedListRow
import com.limelight.shell.ui.rememberFocusedListNavigation
import com.limelight.shell.screens.SideMenuHeader
import com.limelight.shell.screens.pcLine
import com.limelight.shell.screens.playtimeStats
import com.limelight.shell.screens.rememberProfilePlaytime
import com.limelight.shell.screens.sideMenuHeaderNeed
import com.limelight.shell.ui.SideMenuLayer
import com.limelight.shell.ui.SideMenuScroll
import com.limelight.shell.xbox.XboxSideRows
import com.limelight.shell.xbox.xboxSideRows
import com.limelight.shell.ui.SIDE_MENU_PADDING
import com.limelight.shell.ui.SIDE_MENU_WIDTH
import com.limelight.shell.ui.px
import com.limelight.shell.ui.StatusBar
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.ToastHost
import com.limelight.utils.ToastKind
import com.limelight.shell.ui.AvatarBadge
import com.limelight.shell.ui.ButtonCaptureLayer
import com.limelight.shell.ui.DialogLayer
import com.limelight.shell.ui.PortalOverlay
import com.limelight.shell.ui.StreamResultLayer
import com.limelight.shell.ui.ProblemOfferCard
import com.limelight.shell.ui.UpdateOfferCard
import com.limelight.update.UpdateSchedule
import com.limelight.update.UpdateState
import com.limelight.update.Updates
import com.limelight.diag.ProblemMonitor
import com.limelight.diag.ProblemReporter
import com.limelight.diag.ReportMode
import com.limelight.diag.ReportOutcomeText
import com.limelight.diag.ReportUploader
import com.limelight.shell.ui.LocalImeAvoidance
import com.limelight.shell.ui.rememberImeAvoidance
import com.limelight.shell.keyboard.dialogOverKeys
import com.limelight.shell.ui.secondaryClickOutside
import com.limelight.shell.data.LocalArtwork
import com.limelight.shell.data.downloadAll
import com.limelight.shell.data.BundledArtwork
import com.limelight.shell.data.ArtKind
import com.limelight.shell.data.rememberArtwork
import com.limelight.shell.ui.ArtworkProgressBar
import com.limelight.shell.screens.ArtworkScreen
import com.limelight.shell.screens.DebugInfoScreen
import com.limelight.shell.screens.OscPreviewScreen
import com.limelight.shell.screens.FilterDraft
import com.limelight.shell.screens.FilterModalLayer
import com.limelight.shell.screens.filterHintLabel
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/** [now] while a menu is [open] and, from then on, what it was last until the menu has faded out: what leaves is what was there. */
@Composable
internal fun <T> asOpened(open: Boolean, now: T): T {
    var shown by remember { mutableStateOf(now) }
    if (open) shown = now
    else LaunchedEffect(now) {
        delay(Motion.EXIT.toLong())
        shown = now
    }
    return shown
}

/**
 * The new UI (Phase 6, step 6.3): background, screens with transitions, status bar, hint bar, the
 * side menu (left menu button), context menus (right menu button / Start / X) and toasts.
 */
@Composable
fun Shell(
    appearance: Appearance,
    update: ((Appearance) -> Appearance) -> Unit,
    keys: GlobalKeys,
    repo: PcRepository,
    launcher: GameLauncher,
    profileStore: ProfileStore,
    startupStore: StartupStore,
    setup: PcSetup,
    links: MutableStateFlow<ShellLink?>,
    results: MutableStateFlow<StreamResult?>,
    shell: ShellState,
    /** Debug screen previews only: the profiles the screens show instead of the store's (the store is never given any, see `ScreenPreviews`). */
    previewProfiles: com.limelight.shell.data.Profiles? = null,
) {
    val res = textResources()
    // The stat block's taller lines for Korean, Japanese and Chinese, before any screen measures it
    com.limelight.shell.screens.StatLines.tall = com.limelight.shell.screens.StatLines.isTall(com.limelight.shell.data.PlaytimeFormat.localeOf(res).language)
    val colors = LocalDelosColors.current
    val feedback = LocalFeedback.current
    val tracker = remember { FocusTracker() }
    val screenFocus = rememberScreenFocus(shell, tracker)
    val haze = rememberHazeState()
    // Only the animated background, for glass that is always on (the focused row, the top bar). None on a TV: the glass is
    // its tint alone there, because blurring the game background under every pill on every frame of a focus move cost the
    // Mali GPU of a TV more than the rest of the frame (docs/gui/PERFORMANCE.md)
    val tv = com.limelight.shell.platform.LocalContext.current.let { context -> remember(context) { com.limelight.shell.ui.isTvDevice(context) } }
    val backdropHaze = rememberHazeState()
    // The same background, recorded for a page that continues it over the dashboard (the game overview)
    val backdropMirror = rememberBackdropMirror()
    var blurSource by remember { mutableStateOf(false) }
    // The glass cards over the screen (the problem offer, the update offer, the button capture) blur what lies under them through the same source as the layers
    var updateGlass by remember { mutableStateOf(false) }
    // The artwork and metadata progress card too: without the source it blurred only the background, not the covers under it
    var progressGlass by remember { mutableStateOf(false) }
    val screenGlass = shell.layer != null || shell.hint != null || shell.portal != null || shell.picker != null || shell.buttonCapture != null || (shell.offerShown && shell.problem != null) || updateGlass || progressGlass
    LaunchedEffect(screenGlass) {
        if (screenGlass) {
            blurSource = true
        } else {
            delay(600)
            blurSource = false
        }
    }
    val scope = rememberCoroutineScope()
    // The connection line the launch screen tells under the title (null: the greeting)
    val launchLine = remember { mutableStateOf<String?>(null) }
    // Set when the launch overlay was cleared as the stream window took over; the next resume does the return work
    val returningFromStream = remember { mutableStateOf(false) }
    // Stays set until the next launch: the overlay it cleared leaves without a fade (a fade would run after the return)
    val launchExitInstant = remember { mutableStateOf(false) }
    // The exit portal's arrival in this window while it runs (the resume that took StreamExit's arrival started it)
    val exitArrival = remember { mutableStateOf<Job?>(null) }
    val activity = LocalActivity.current
    // What the system shows while this window comes back to the front is NOT drawn by us: it is a snapshot starting window. Recorded on
    // the Odin (the SurfaceFlinger layer list showed "SnapshotStartingWindow" for this task during the flash): it held the last frame
    // from before the stream, the launch tunnel. The window no longer lets the system snapshot it (ShellActivity), and the system then
    // shows a plain starting window in the task's background color: the palette's own, so it blends into the exit scene.
    val taskBackground = colors.bg.toArgb()
    LaunchedEffect(taskBackground) { activity?.setTaskBackground(taskBackground) }
    val actions = remember(launcher, res) { ShellGameActions(res, shell, launcher, feedback, scope) }
    val reducedMotion by rememberUpdatedState(appearance.reducedMotion)
    val activityContext = com.limelight.shell.platform.LocalContext.current
    val appContext = com.limelight.shell.platform.LocalContext.current.applicationContext
    val linkTests = remember { com.limelight.shell.link.LinkTestStore(appContext) }
    val linkTester = remember { com.limelight.shell.link.LinkTester(appContext, repo) }
    val devices = remember { ShellDeviceActions(activityContext, shell, tracker, repo, setup, startupStore, feedback, scope, linkTester, linkTests) { reducedMotion } }
    val storedProfiles by profileStore.profiles.collectAsStateWithLifecycle()
    val profiles = previewProfiles ?: storedProfiles
    // A profile that never chose a resolution streams at the size Settings picks for this screen, without Settings being opened
    // first (StreamSettingsStore.pickDefaultResolution); the screen is read only while the resolution is unset
    val profileId = profiles.current?.id
    LaunchedEffect(activity, profileId) {
        if (previewProfiles != null || activity == null || profileId == null || profileStore.settings().contains("list_resolution")) return@LaunchedEffect
        val caps = withContext(Dispatchers.Default) { com.limelight.shell.settings.SettingsCapabilities.read(activity) }
        val stream = com.limelight.shell.settings.StreamSettingsStore(profileStore.catalog, profileStore::settings)
        try { stream.pickDefaultResolution(res, caps) } finally { stream.close() }
    }
    val startup by startupStore.startup.collectAsStateWithLifecycle()
    val pcs by repo.pcs.collectAsStateWithLifecycle()
    val tutorialStore = remember(appContext) { TutorialStore(appContext) }
    // Capture stream entry before the link/result effects consume it. Deferral lasts this shell session.
    val tutorialDeferred = remember {
        links.value is ShellLink.Launch || results.value != null ||
            shell.launch != null || shell.portal != null || shell.result != null
    }
    // A PC's shortcut started the shell: that PC is connected, not the default one
    val byShortcut = remember { links.value is ShellLink.OpenPc }

    // Offer the new tutorial before normal startup; keep automatic connection until its return.
    LaunchedEffect(Unit) {
        val opened = (shell.screen as? Screen.Tutorial)?.run == com.limelight.shell.screens.TutorialRun.RETURNING
        if (opened || (previewProfiles == null && TutorialStart.shouldShow(
                tutorialStore.seen, profiles.all.isNotEmpty(), tutorialDeferred))) {
            // The activity opens on it where it can (no Start screen first); elsewhere it is offered here
            if (!opened) shell.navigate(Screen.Tutorial(back = shell.screen, run = com.limelight.shell.screens.TutorialRun.RETURNING))
            snapshotFlow { shell.screen }.first { it !is Screen.Tutorial }
        }
        val start = startupStore.startup.value
        val default = start.defaultPc
        if (shell.screen == Screen.Start && start.skipStart && default != null && !byShortcut) {
            repo.awaitPc(default, 4_000) { it.paired }?.let { devices.connect(it) }
        }
    }

    // Links and shortcuts, once there is a profile (the first launch keeps them until then). Links can
    // come from any web page or app, so pairing and starting a game ask first (a security prompt)
    val link by links.collectAsStateWithLifecycle()
    LaunchedEffect(link, profiles.all.isEmpty()) {
        val l = link ?: return@LaunchedEffect
        if (profiles.all.isEmpty()) return@LaunchedEffect
        when (l) {
            is ShellLink.Pair -> {
                feedback.play(Cue.OPEN)
                val who = l.name?.let { "$it (${l.address})" } ?: l.address
                shell.openLayer(
                    Layer.Dialog(
                        DialogSpec(res.getString(R.string.shell_link_pair_title, who), res.getString(R.string.shell_link_pair_message), emptyList(), res.getString(R.string.shell_link_pair_action)) {
                            devices.addAndPair(l.address, l.otp, Screen.Start)
                            true
                        }
                    ),
                    tracker,
                )
            }
            is ShellLink.Launch -> {
                feedback.play(Cue.OPEN)
                val game = l.appName?.takeIf { it.isNotEmpty() }
                val host = l.hostName?.takeIf { it.isNotEmpty() }
                val title = if (game != null) res.getString(R.string.shell_link_start_title, game) else res.getString(R.string.shell_link_start_title_unnamed)
                val message = when {
                    game != null && host != null -> res.getString(R.string.shell_link_start_message, game, host)
                    game != null -> res.getString(R.string.shell_link_start_message_game, game)
                    host != null -> res.getString(R.string.shell_link_start_message_host, host)
                    else -> res.getString(R.string.shell_link_start_message_unnamed)
                }
                shell.openLayer(
                    Layer.Dialog(
                        DialogSpec(title, message, emptyList(), res.getString(R.string.shell_link_start_action)) {
                            startStreamActivity(activity, l.intent)
                            true
                        }
                    ),
                    tracker,
                )
            }
            is ShellLink.OpenPc -> repo.awaitPc(l.uuid, 4_000) { it.paired }?.let { devices.connect(it) }
        }
        // Not before: the change restarts this effect, and a shortcut that starts the app waits for its PC; never a newer link
        links.compareAndSet(l, null)
    }

    // A stream that ended on its own (it never started, the connection broke, the PC closed it): Home of
    // that PC first (a console's stream: the start screen's tab of that console), then a toast or the result overlay.
    // Shown once; the activity only held it until here.
    val streamResult by results.collectAsStateWithLifecycle()
    LaunchedEffect(streamResult) {
        val r = streamResult ?: return@LaunchedEffect
        // Cleared only once it has been taken over below (the change restarts this effect)
        val console = r.side != com.limelight.shell.side.PlatformSide.PC
        if (console) com.limelight.shell.side.ShellSide.set(r.side) else if (r.pcUuid.isNotEmpty()) repo.selectPc(r.pcUuid)
        if (profiles.all.isNotEmpty() && shell.screen !is Screen.Boot && shell.screen !is Screen.CreateProfile) shell.navigate(when {
            // A game that ended in its own menu, as one of a PC does: back where it was started
            com.limelight.shell.xbox.XBOX_BUILT && r.kind == StreamResultKind.HOST_CLOSED && com.limelight.shell.xbox.XboxHandOver.fromCloud(r) -> Screen.XboxCloud
            console -> Screen.Start
            else -> Screen.Home
        })
        if (r.kind == StreamResultKind.HOST_CLOSED) {
            results.value = null
            shell.showToast(r.title, Symbols.INFO)
            return@LaunchedEffect
        }
        // The launch scene that was waiting for the stream goes away when the shell resumes; the overlay follows it
        withTimeoutOrNull(3_000) { snapshotFlow { shell.launch == null }.first { it } }
        // What an XBOX stream ended with may have a page of its own, with what to do about it
        if (com.limelight.shell.xbox.XBOX_BUILT && com.limelight.shell.xbox.XboxHandOver.showProblem(shell, r) { com.limelight.shell.xbox.XboxWorld.source(appContext) }) {
            results.value = null
            return@LaunchedEffect
        }
        feedback.play(Cue.OPEN)
        results.value = null
        shell.result = r
        // A failed stream is also a problem the user may report: the card follows once the result has been answered
        ProblemMonitor.streamFailed(appContext, r.title, r.details)?.let { if (shell.problem == null) shell.problem = it }
    }

    // A crash, ANR or unclean exit of the last run: one card offers the report, once per problem (docs/DIAGNOSTICS.md)
    LaunchedEffect(Unit) {
        val found = withContext(Dispatchers.IO) { ProblemMonitor.detectAtStart(appContext) }
        if (found != null && shell.problem == null) shell.problem = found
    }
    // A start that has not run this benchmark revision yet (an update that changed DELOS Pearl or DELOS Tide, or the first start with
    // the device benchmark) opens on it at once (owner, 2026-12-14; Android picks it as the first screen, a desktop host lands here).
    // Otherwise DELOS Pearl's and DELOS Tide's GPU benchmark measures the profiles' sizes in the background once the start has settled
    // (owner, 2026-12-13), so Settings shows their result at once. A TV offers neither, so it measures nothing.
    LaunchedEffect(Unit) {
        if (com.limelight.shell.ui.isTvDevice(appContext)) return@LaunchedEffect
        val screen = shell.screen
        if ((screen == Screen.Start || screen == Screen.Home) && profiles.all.isNotEmpty() && deviceBenchmarkDue(appContext)) {
            shell.navigate(Screen.DeviceBenchmark(back = screen))
            return@LaunchedEffect
        }
        if (screen is Screen.DeviceBenchmark) return@LaunchedEffect
        delay(GPU_PREWARM_DELAY_MS)
        com.limelight.shell.screens.prewarmGpuFit(appContext)
    }
    // The video modes of the profile's and the consoles' settings that no decoder reports are tried once the start has settled, on a TV
    // too, so a stream starts in a mode the device can decode (DecoderLimits)
    LaunchedEffect(Unit) {
        if (previewProfiles != null) return@LaunchedEffect
        delay(GPU_PREWARM_DELAY_MS)
        com.limelight.shell.screens.prewarmDecoderLimits(appContext)
    }
    // A failed stream the user got past ("Try again" streamed) is not offered when the shell shows again
    val offerShown = shell.offerShown
    LaunchedEffect(offerShown) {
        val p = shell.problem
        if (offerShown && p != null && ProblemMonitor.outdated(p)) shell.problem = null
    }
    fun dismissProblem() {
        val p = shell.problem ?: return
        shell.problem = null
        ProblemMonitor.resolve(p)
    }
    // Report: upload the cleaned log to the report service and open the prefilled GitHub issue with its link; when the upload is
    // off, fails or the user chose Downloads, save the log there and let the user attach it (docs/DIAGNOSTICS.md)
    fun reportProblem(mode: ReportMode) {
        val p = shell.problem ?: return
        shell.problem = null
        scope.launch {
            if (mode == ReportMode.UPLOAD && ReportUploader.shared.enabled) shell.showToast(ReportOutcomeText.uploading(res), Symbols.REPORT_ISSUE)
            val result = ProblemReporter.report(appContext, p, mode)
            ProblemMonitor.resolve(p)
            if (!shell.followReport(appContext, res, result)) {
                feedback.play(Cue.ERROR)
                shell.showToast(res.getString(R.string.shell_report_no_browser), Symbols.ERROR)
            }
        }
    }
    // An update (docs/UPDATES.md): the check on app start is silent unless a newer version can be installed; the card follows the
    // problem card and shows on the same screens and never over a layer, the portal, the launch loader or the result
    val updates = remember { Updates.controller(appContext) }
    val updateState by updates.state.collectAsStateWithLifecycle()
    // Asked at start, at a return to the interface and every UpdateSchedule.RECHECK_WHILE_OPEN_MS while it stays open, so a release made
    // meanwhile shows without a restart, but never more often than that: a desktop window whose focus comes and goes resumes the
    // shell each time (a loop of them hit GitHub's rate limit, DELOS-linux#37). Never during a stream (the stream is another activity)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lastUpdateCheck = remember { longArrayOf(0L) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(UpdateSchedule.nextCheckIn(System.currentTimeMillis(), lastUpdateCheck[0]))
                lastUpdateCheck[0] = System.currentTimeMillis()
                updates.checkInBackground().join()
            }
        }
    }
    val updateRequested by updates.requested.collectAsStateWithLifecycle()
    // A background offer waits for the start or home screen; an offer from Check now shows over Settings at once
    val updateScreen = shell.screen == Screen.Home || shell.screen == Screen.Start || (updateRequested && shell.screen.settingsSide != null)
    val updateShown = updateState !is UpdateState.Idle && shell.problem == null && updateScreen &&
        shell.layer == null && shell.portal == null && shell.launch == null && shell.result == null
    LaunchedEffect(updateShown) { updateGlass = updateShown }
    // The verified file goes to the system installer only while the card shows, so Android's prompt never lands on a stream or a loader
    LaunchedEffect(updateShown, updateState) { if (updateShown && updateState is UpdateState.Verified) updates.installVerified() }
    // Back from the system page where the user allowed installing: the update goes on
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { updates.onResume() }
    fun updateBack() {
        feedback.play(Cue.BACK)
        if (updateState is UpdateState.Downloading) updates.cancel() else updates.later()
    }
    fun dismissResult() { shell.result = null }
    // Try again: the same game on the same PC, started the way Home starts it (the per-game settings are read again);
    // a console's stream starts the same console again
    fun retryStream() {
        val r = shell.result ?: return
        shell.result = null
        when (r.side) {
            com.limelight.shell.side.PlatformSide.PLAYSTATION -> activity?.let { com.limelight.shell.ps.startPsStream(it, r.consoleId, r.pcName, feedback) }
            com.limelight.shell.side.PlatformSide.XBOX ->
                if (com.limelight.shell.xbox.XBOX_BUILT) activity?.let { com.limelight.shell.xbox.launchXboxStream(it, r.consoleId, r.pcName, feedback, r.product) }
            com.limelight.shell.side.PlatformSide.PC -> Unit
        }
        if (r.side != com.limelight.shell.side.PlatformSide.PC) return
        scope.launch {
            val target = if (r.pcUuid.isEmpty()) null else repo.awaitPc(r.pcUuid, 4_000) { it.paired && it.online }
            if (target == null) {
                feedback.play(Cue.ERROR)
                shell.showToast(res.getString(R.string.shell_retry_unreachable, r.pcName), Symbols.WIFI_OFF)
                return@launch
            }
            repo.selectPc(target.uuid)
            val ready = withTimeoutOrNull(5_000) { repo.library.first { it is Library.Ready && it.pc.uuid == target.uuid } } as? Library.Ready
            val app = ready?.apps?.let { apps -> apps.firstOrNull { it.id == r.appId } ?: apps.firstOrNull { it.name == r.appName } }
            if (app == null) {
                feedback.play(Cue.ERROR)
                shell.showToast(
                    if (r.appName.isEmpty()) res.getString(R.string.shell_retry_game_missing_unnamed, target.name) else res.getString(R.string.shell_retry_game_missing, r.appName, target.name),
                    Symbols.ERROR,
                )
                return@launch
            }
            val cover = activity?.let { withContext(Dispatchers.IO) { StreamLoader.loadCover(it, target.uuid, app.id) } }
            actions.start(target, app, cover)
        }
    }

    // The stream window inherits the last drawn tunnel progress, scene origin and game identity.
    LaunchedEffect(shell.launch?.id) {
        val launch = shell.launch ?: return@LaunchedEffect
        launchExitInstant.value = false
        LaunchHandoff.background = launch.background
        LaunchHandoff.cancelRequested = false
        LaunchHandoff.heroTurn = if (appearance.reducedMotion || activity?.let(HeroMotion::animatorsOff) == true) Float.NaN else HeroMotion.turnAt(System.nanoTime())
        LaunchHandoff.progress = 0f
        LaunchHandoff.travel = 0f
        LaunchHandoff.speedProgress = 0f
        // The first witty connection line is told here already; the stream window goes on with the next ones
        StreamLoader.resetLines()
        launchLine.value = null
        delay(if (appearance.reducedMotion) 150 else 350)
        launchLine.value = StreamLoader.firstLine(res, launch.pc.name)
        delay(if (appearance.reducedMotion) 150 else 350)
        shell.diving = true
        feedback.play(Cue.STREAM_START)
        // Only a game that really opens counts as last played (not one cancelled in the loader)
        repo.setLastPlayed(launch.pc.uuid, launch.app.id)
        // The stream (DelosStreamActivity, launchMode singleTask) opens in its own task, where the system ignores custom
        // activity animations and slides the new window in. A scale-up is honoured for new tasks; from the
        // whole screen it only fades the stream window in over this one (a clip reveal also shifts it up a
        // little), and that starts with the same scene.
        startStreamActivity(activity, launch.intent)
    }
    // Back from the stream: the overlay goes away, the focus stays on the game, the PC's state is refreshed.
    // Left through the stream menu, the portal's burst that began over the stream ends here.
    // The stream window fully covers this one: the launch overlay (and its tunnel) goes away now, not at the next resume,
    // where it would flash for a few frames when the stream is left. The resume work is remembered for that moment.
    // The system keeps a snapshot of this window from the moment it stops and shows it while the window comes back to the
    // front (recorded on the Odin: the tunnel flashed for 0.3 s on leaving a stream, and the log proved the overlay itself was
    // already gone: it was the snapshot). The snapshot is taken at stop, about 0.45 s after the pause, so the overlay is swapped
    // for the opaque background of the exit scene early enough for a frame of it to be drawn before that.
    fun handOverToStream() {
        if (shell.launch != null && shell.diving) {
            shell.exitCover = true
            shell.exitLights = false
            shell.launch = null
            shell.diving = false
            returningFromStream.value = true
            launchExitInstant.value = true
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) {
        if (shell.launch != null && shell.diving) scope.launch {
            delay(HAND_OVER_DELAY_MS)
            handOverToStream()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { handOverToStream(); restLaunchTunnel() }
    // The next start's tunnel compiles while the player looks around, never when he starts something
    val tunnels = !tv && !appearance.reducedMotion && supportsHyperspaceTunnel()
    if (tunnels) LaunchedEffect(lifecycle, shell.launch == null) {
        if (shell.launch == null) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(TUNNEL_AHEAD_MS)
            withContext(Dispatchers.IO) { prepareLaunchTunnel(activityContext) }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val arrival = StreamExit.take()
        if (arrival != null || returningFromStream.value) feedback.play(Cue.STREAM_END)
        // Not coming back through the exit portal (a cancelled or failed launch): the cover of the hand-over goes away. A resume while
        // the portal still arrives keeps it: on a desktop the window resumes again with every focus change (DELOS for Linux: the
        // dashboard showed through the portal as the window took the focus back from the HDR stream window, DELOS-linux#12)
        if (arrival == null && shell.exitCover && exitArrival.value?.isActive != true) {
            shell.exitCover = false
            shell.exitLights = false
        }
        arrival?.let { exit ->
            // Quit game: the portal waits, with its text and pulses, until the PC has really quit the game (at most 25 s),
            // and only then bursts into the dashboard. Disconnect bursts at once.
            val waitForQuit = StreamExit.quitting
            // The chosen animated background fades in over the dashboard first (the dashboard's own background still
            // settles after the return), and only then does the portal burst into it. Set at once, not in the coroutine: the first
            // frame after the return already has them
            shell.exitCover = true
            // The flat background first (what the system window and the end of the stream window's scene showed), then the lights
            shell.exitLights = true
            shell.portalBurst = false
            shell.portal = Portal(-1, if (waitForQuit) Symbols.POWER_SETTINGS_NEW else Symbols.HOME, exit.label, exit.sub, cancellable = false, arriving = true)
            exitArrival.value = scope.launch {
                delay(if (waitForQuit) 400 else 600)
                if (waitForQuit) {
                    var waited = 0
                    while (StreamExit.quitting && waited < 25_000) {
                        delay(100)
                        waited += 100
                    }
                }
                // The loader just ends: the background and the portal fade away together into the dashboard, no second scene
                feedback.play(Cue.SELECT)
                shell.exitCover = false
                shell.exitLights = false
                shell.portal = null
            }
        }
        if (returningFromStream.value || (shell.launch != null && shell.diving)) {
            returningFromStream.value = false
            shell.launch = null
            shell.diving = false
            repo.refresh()
        }
    }
    val wifi by rememberWifiStatus()
    // The cellular indicator and the problem pill: one source, listening only while the shell is started
    val signal by com.limelight.shell.system.rememberNetworkSignal()
    val battery by rememberBatteryStatus()
    val clock by rememberClock(appearance.clock)
    val library by repo.library.collectAsStateWithLifecycle()
    val metadata = LocalGameMetadata.current
    // The library filter's choices while it is open: applied only on confirm, dropped when it closes without
    val filterDraft = remember(metadata) { FilterDraft({ metadata.filters }, metadata::updateFilters) }
    val openMetadata: (Pc, App) -> Unit = remember(scope, shell, tracker, metadata) {
        { selectedPc, app -> openMetadataMenu(res, scope, shell, tracker, metadata, selectedPc, app) }
    }
    LaunchedEffect(metadata, profiles.current?.id, (library as? Library.Ready)?.let { it.pc.uuid to it.apps.map { app -> app.id to app.name } }) {
        val ready = library as? Library.Ready ?: return@LaunchedEffect
        metadata.ensureLibrary(ready.pc, ready.apps)
    }
    // SteamGridDB: games never looked up get their best-rated artwork in the background
    val artwork = LocalArtwork.current
    LaunchedEffect((library as? Library.Ready)?.let { it.pc.uuid to it.apps.map { a -> a.id } }, artwork.enabled, artwork.automatic) {
        val ready = library as? Library.Ready ?: return@LaunchedEffect
        if (!artwork.enabled || !artwork.automatic) return@LaunchedEffect
        artwork.downloadAll(ready.pc, ready.apps, refresh = false) { shell.showToast(it.text(res), Symbols.ERROR) }
    }
    val showHidden by repo.showHidden.collectAsStateWithLifecycle()
    val pc = when (val l = library) {
        is Library.Ready -> l.pc
        is Library.Offline -> l.pc
        else -> null
    }
    // The companion screen of a dual-screen device shows the same PC as the status bar
    val companionPc = pc?.name.takeIf { shell.screen.main }
    LaunchedEffect(companionPc) { shell.pcName = companionPc }

    // Touch: a drag in from the left edge opens the side menu and the panel follows the finger; a drag to the left closes it
    // (SideMenuSwipe). Reduced motion: the drag only toggles the menu once it is long enough.
    val sideDrag = remember { SideMenuDrag() }
    // The side menu widens for its header's texts (the streaming time never shrinks or gets cut)
    val sidePlaytime = rememberProfilePlaytime(profileStore)
    val xboxSide = asOpened(shell.layer == Layer.Side, com.limelight.shell.xbox.xboxSideMenu(shell))
    val sideStats = if (xboxSide) com.limelight.shell.xbox.xboxSideStats() else playtimeStats(sidePlaytime)
    // A reading that comes while the menu is open lets the panel grow, never jump; under the least width nothing changes
    val sideNeed by androidx.compose.animation.core.animateFloatAsState(maxOf(sideMenuHeaderNeed(sideStats), SIDE_MENU_WIDTH - 2 * SIDE_MENU_PADDING),
        if (shell.layer == Layer.Side && !appearance.reducedMotion) tween(Motion.FADE, easing = Motion.Ease) else androidx.compose.animation.core.snap(), label = "sideNeed")
    val sideWidth by rememberUpdatedState(sideMenuTravelPx(sideNeed))
    val density = LocalDensity.current
    val sideFling by rememberUpdatedState(with(density) { SideMenuSwipe.FLING_DP_PER_S.dp.toPx() })

    fun toggleSide() {
        if (shell.layer != null && shell.layer != Layer.Side) return
        // A touch drag owns the menu until it has settled
        if (sideDrag.engaged) return
        if (shell.layer == Layer.Side) {
            feedback.play(Cue.BACK)
            shell.closeLayer()
        } else {
            feedback.play(Cue.OPEN)
            shell.openLayer(Layer.Side, tracker)
        }
    }

    fun sideSwipeOpens() = shell.screen.sideMenu && shell.overviewGame == null && shell.layer == null && shell.picker == null && shell.launch == null &&
        shell.portal == null && shell.result == null && shell.buttonCapture == null

    fun sideSwipeCloses() = shell.layer == Layer.Side && shell.picker == null

    fun startSideDrag(opening: Boolean) {
        if (reducedMotion) return
        sideDrag.settle?.cancel()
        sideDrag.start = when {
            opening -> 0f
            sideDrag.engaged -> sideDrag.progress.coerceAtMost(1f)
            else -> 1f
        }
        sideDrag.progress = sideDrag.start
        sideDrag.engaged = true
        if (opening) shell.openLayer(Layer.Side, tracker)
    }

    fun moveSideDrag(travel: Float) {
        if (!reducedMotion && sideDrag.engaged) sideDrag.progress = SideMenuSwipe.progress(sideDrag.start, travel, sideWidth)
    }

    fun endSideDrag(opening: Boolean, travel: Float, velocity: Float) {
        if (reducedMotion) {
            if (SideMenuSwipe.reducedToggles(opening, travel, sideWidth)) toggleSide()
            return
        }
        if (!sideDrag.engaged) return
        val open = SideMenuSwipe.settlesOpen(opening, sideDrag.progress, velocity, sideFling)
        if (open && opening) feedback.play(Cue.OPEN)
        if (!open && !opening) feedback.play(Cue.BACK)
        sideDrag.settle = scope.launch {
            animate(sideDrag.progress, if (open) 1f else 0f, velocity / sideWidth, spring(Motion.GEO_DAMPING, Motion.GEO_STIFFNESS)) { value, _ ->
                sideDrag.progress = value
            }
            if (!open) {
                if (shell.layer == Layer.Side) shell.closeLayer()
                // The panel and the scrim leave from where the drag left them (no exit transition) before they take their transitions back
                delay(Motion.EXIT.toLong())
            }
            sideDrag.engaged = false
        }
    }

    fun confirmFilters() {
        if (shell.layer != Layer.Filters) return
        feedback.play(Cue.BACK)
        filterDraft.confirm()
        shell.closeLayer()
    }

    fun toggleFilters() {
        when (shell.layer) {
            // Y in the open filter applies its choices, as its "Show N apps" pill does
            Layer.Filters -> confirmFilters()
            null -> {
                feedback.play(Cue.OPEN)
                filterDraft.begin()
                shell.openLayer(Layer.Filters, tracker)
            }
            else -> Unit
        }
    }

    /**
     * B with a popup open plays the popup's close: a row's popup, or the context menu from its top level (from a submenu B only
     * goes back to the parent: the usual Back).
     */
    fun backCue() = if (shell.picker != null || (shell.layer is Layer.Context && shell.menuPath.isEmpty())) Cue.MENU_CLOSE else Cue.BACK

    fun toggleContext() {
        when (shell.layer) {
            is Layer.Context -> {
                feedback.play(Cue.MENU_CLOSE)
                shell.closeLayer()
            }
            null -> {
                // A settings row's Options opens its popup, the one a tap opens (it plays its own cue)
                tracker.options?.let { it(); return }
                val menu = tracker.contextMenu ?: return
                feedback.play(Cue.MENU_OPEN)
                shell.openLayer(Layer.Context(menu, tracker.bounds()), tracker)
            }
            else -> Unit
        }
    }

    DisposableEffect(keys) {
        keys.canUndo = { shell.toast?.action != null && shell.portal == null && shell.launch == null && shell.result == null }
        keys.onUndo = { shell.runToastAction() }
        // Y: the search of a platform's settings, the cloud library's filter, or the artwork page's filter sheet
        keys.canSearch = {
            shell.layer == null && shell.picker == null && shell.portal == null && shell.launch == null &&
                (if (shell.screen is Screen.Artwork) shell.onArtworkFilter != null else (shell.screen.settingsSide != null || shell.screen == Screen.XboxCloud) && shell.onSettingsSearch != null) ||
                shell.layer == Layer.XboxCloud(com.limelight.shell.xbox.XboxCloudSheet.Filter)
        }
        keys.onSearch = { if (shell.layer is Layer.XboxCloud) { feedback.play(Cue.BACK); shell.closeLayer() } else if (shell.screen is Screen.Artwork) shell.onArtworkFilter?.invoke() else shell.onSettingsSearch?.invoke() }
        // Y opens the filters over a library with games (and closes them again); nothing else may react to it
        keys.canFilter = {
            shell.screen == Screen.Home && shell.overviewGame == null && shell.picker == null && shell.portal == null && shell.launch == null && shell.result == null && (
                shell.layer == Layer.Filters || (shell.layer == null && (library as? Library.Ready)?.apps?.isNotEmpty() == true)
            )
        }
        keys.onFilter = { toggleFilters() }
        keys.listener = listener@{ code ->
            if (shell.launch != null || shell.portal != null || shell.result != null || shell.picker != null) return@listener
            when (code) {
                // Read the screen now: this listener is set once, so a value captured at the first composition (the first launch) would stay false
                ShellKeys.KEYCODE_BUTTON_SELECT -> if (shell.screen.sideMenu && shell.overviewGame == null) toggleSide()
                ShellKeys.KEYCODE_BUTTON_START -> toggleContext()
                ShellKeys.KEYCODE_BUTTON_X -> if (shell.layer == Layer.Filters) {
                    if (filterDraft.value.active) {
                        feedback.play(Cue.SELECT)
                        filterDraft.reset()
                    }
                } else if (shell.layer is Layer.XboxCloud) com.limelight.shell.xbox.XboxCloudBar.clearFilter(shell, feedback)
                else if (shell.screen is Screen.Artwork && shell.layer == null && shell.onArtworkSearch != null) shell.onArtworkSearch?.invoke()
                else if (shell.screen is Screen.GameSettings && shell.layer == null && shell.onGameReset != null) shell.onGameReset?.invoke()
                else if (shell.layer == null && shell.onScreenX != null) shell.onScreenX?.invoke()
                else toggleContext()
                ShellKeys.KEYCODE_BUTTON_L1 -> if (shell.layer == null) shell.onShoulder?.invoke(-1)
                ShellKeys.KEYCODE_BUTTON_R1 -> if (shell.layer == null) shell.onShoulder?.invoke(1)
                ShellKeys.KEYCODE_BUTTON_L2 -> if (shell.layer == null) shell.onTrigger?.invoke(-1)
                ShellKeys.KEYCODE_BUTTON_R2 -> if (shell.layer == null) shell.onTrigger?.invoke(1)
            }
        }
        onDispose {
            keys.listener = null
            keys.onUndo = null
            keys.canUndo = { false }
            keys.onSearch = null
            keys.canSearch = { false }
            keys.onFilter = null
            keys.canFilter = { false }
        }
    }

    BackHandler(enabled = shell.layer != null || shell.picker != null || shell.screen.back != null) {
        feedback.play(backCue())
        shell.back()
    }
    // B in the portal only cancels waiting for a PC to wake up; nothing underneath moves meanwhile
    BackHandler(enabled = shell.portal != null) { devices.cancelPortal() }
    // B during the loader cancels the start (registered last, so it wins while a game is starting); the companion's Cancel runs the same function
    fun cancelLaunch() {
        if (shell.launch == null) return
        feedback.play(Cue.BACK)
        // The stream window was already asked for: it ends its own attempt (now, or at the end of its onCreate) and the overlay goes away at once
        if (shell.diving) StreamLoader.cancelFromShell()
        shell.launch = null
        shell.diving = false
    }
    BackHandler(enabled = shell.launch != null) { cancelLaunch() }
    // B on the result overlay is Back to library (registered last, so it wins while the overlay is shown)
    BackHandler(enabled = shell.result != null) {
        feedback.play(Cue.BACK)
        dismissResult()
    }
    // B on the report card is Dismiss, wherever the focus is while the card shows
    BackHandler(enabled = shell.offerShown) {
        feedback.play(Cue.BACK)
        dismissProblem()
    }

    // B on the update card is Later (Cancel while downloading), registered after the report card's so the report wins while both could show
    BackHandler(enabled = updateShown && updateState !is UpdateState.Verified && updateState !is UpdateState.Installing) { updateBack() }

    // The filter modal belongs to a ready library: a PC that goes offline takes it down with it
    LaunchedEffect(shell.layer, library is Library.Ready) {
        if (shell.layer == Layer.Filters && library !is Library.Ready) shell.closeLayer()
    }

    // When a layer has closed, the focus returns to where it was (silently, like the prototype)
    LaunchedEffect(shell.layer) {
        if (shell.layer != null) return@LaunchedEffect
        val previous = shell.takeReturnFocus() ?: return@LaunchedEffect
        feedback.silenceNextFocus()
        val restored = runCatching { previous.requestFocus() }.getOrDefault(false)
        if (!restored) screenFocus.giveSoon()
        // The held element has the focus again by now (it let go of its hold then); otherwise the hold must not outlive the menu
        delay(150)
        tracker.release()
    }

    // When a row's popup has closed, the focus returns to the row (silently)
    LaunchedEffect(shell.picker) {
        if (shell.picker != null) return@LaunchedEffect
        val previous = shell.takePickerReturn() ?: return@LaunchedEffect
        feedback.silenceNextFocus()
        val restored = runCatching { previous.requestFocus() }.getOrDefault(false)
        if (!restored) screenFocus.giveSoon()
        delay(150)
        tracker.release()
    }

    val profile = profiles.current
    val configuration = LocalConfiguration.current
    val nav = remember(shell, shell.screen, configuration) {
        listOf(
            NavButton(Symbols.SETTINGS, res.getString(R.string.shell_nav_settings), shell.screen == Screen.Settings) { shell.navigate(Screen.Settings) },
            NavButton(Symbols.ACCOUNT_CIRCLE, res.getString(R.string.shell_nav_profile), shell.screen == Screen.Profile) { shell.navigate(Screen.Profile) },
            NavButton(Symbols.DEVICES, res.getString(R.string.shell_nav_devices), shell.screen == Screen.Devices) { shell.navigate(Screen.Devices) },
        )
    }

    val cloudNav = remember(shell, configuration) {
        listOf(
            NavButton(Symbols.SETTINGS, res.getString(R.string.xbox_settings_title), false) { shell.navigate(Screen.XboxSettings()) },
            NavButton(Symbols.ACCOUNT_CIRCLE, res.getString(R.string.shell_nav_profile), false) { shell.navigate(Screen.Profile) },
            NavButton(Symbols.DEVICES, res.getString(R.string.shell_nav_devices), false) { shell.navigate(Screen.Start) },
        )
    }

    // The keyboard never covers the text field being edited: the dialog or the page content that holds it moves up (docs/GUI.md, "Text input")
    val imeAvoidance = rememberImeAvoidance()
    // Where the status bar's Wi-Fi, battery and clock start: the start screen's profile chip keeps clear of them on a compact stage
    val statusEdges = remember { com.limelight.shell.ui.StatusBarEdges() }
    // The elements a first-use hint points at, lifted above its scrim (Modifier.hintLift)
    val hintLifts = remember { com.limelight.shell.ui.HintLifts() }
    // The focus border moves only on the level on top: under a layer, the launch or a card it stands still as it is (ui/FocusWave.kt)
    val waves = LocalFocusWaves.current
    val currentUpdateShown by rememberUpdatedState(updateShown)
    val pageWaves = remember(waves) {
        waves?.under {
            shell.layer != null || shell.picker != null || shell.launch != null || shell.portal != null || shell.result != null || shell.buttonCapture != null ||
                shell.offerShown || shell.hint != null || currentUpdateShown
        }
    }
    val layerWaves = remember(waves) { waves?.under { shell.picker != null } }
    CompositionLocalProvider(
        LocalShell provides shell, LocalFocusTracker provides tracker, LocalGameActions provides actions, LocalDeviceActions provides devices,
        LocalFocusWaves provides pageWaves, com.limelight.shell.ui.LocalHintLifts provides hintLifts, com.limelight.shell.keyboard.LocalTextEntry provides shell.textEntry,
        com.limelight.shell.ui.LocalShownHero provides {
            if (shell.screen != Screen.Home || !appearance.heroBackground || appearance.heroOpacity <= 0) null
            else shell.hero?.let { com.limelight.shell.ui.ShownHero(it.id, appearance.heroOpacity / 100f, picture = it.image != null, deep = shell.heroDeep) }
        },
        LocalBackdropHaze provides backdropHaze.takeUnless { tv }, LocalBackdropMirror provides backdropMirror, LocalLibrary provides library, LocalImeAvoidance provides imeAvoidance,
        com.limelight.shell.screens.LocalLinkTests provides linkTests, com.limelight.shell.ui.LocalStatusBarEdges provides statusEdges,
        // Touch: a focused choice or slider row's tap opens its popup at the row (issue #92)
        LocalRowPicker provides { popup -> shell.openPicker(popup, tracker) },
        // Touch: a long press on a cover (or any element with a context menu) opens it, as Start does
        LocalContextMenuOpener provides { menu, bounds ->
            if (longPressOpensContext(menu, true, shell.layer != null, shell.launch != null || shell.portal != null || shell.result != null || shell.picker != null)) {
                feedback.play(Cue.MENU_OPEN)
                shell.openLayer(Layer.Context(menu, bounds ?: tracker.bounds()), tracker)
            }
        },
    ) {
        // Gesture navigation reserves the left edge for Back: a band of it in the middle (Android grants at most 200 dp per edge) is
        // kept for the side menu's swipe while it can start; with 3-button navigation the whole edge works
        val sideEdge = with(density) { SideMenuSwipe.EDGE_DP.dp.toPx() }
        val sideExclusionMax = with(density) { SideMenuSwipe.MAX_EXCLUSION_DP.dp.toPx() }
        Box(
            Modifier
                .fillMaxSize()
                .keepScreenFocus(screenFocus, shell, tracker, keys, card = updateShown)
                .keepDirectionalFocus()
                .then(if (sideSwipeOpens()) Modifier.excludeSystemGestures { coordinates ->
                    val band = SideMenuSwipe.exclusion(coordinates.size.height.toFloat(), sideEdge, sideExclusionMax)
                    Rect(band.left, band.top, band.right, band.bottom)
                } else Modifier)
                .sideMenuSwipe(
                    canOpen = ::sideSwipeOpens, isOpen = ::sideSwipeCloses,
                    onStart = ::startSideDrag, onMove = { _, travel -> moveSideDrag(travel) }, onEnd = ::endSideDrag,
                )
                // A right click beside the items of an open layer (a menu, the side menu, a popup) closes it, as B does; one on an item
                // is the item's (focusEffects: its Options)
                .secondaryClickOutside {
                    if (shell.layer != null || shell.picker != null) {
                        feedback.play(backCue())
                        shell.back()
                    }
                },
        ) {
            // The blur source re-records the whole screen every frame, so it is only active while an overlay
            // is shown (and while it fades out)
            // On in the very frame an overlay appears (its blur would otherwise start empty and clipped)
            // A TV has no blur (backdropBlur draws its tint there), so it records no blur source either
            Box(Modifier.fillMaxSize().then(if (!tv && (blurSource || screenGlass || shell.result != null)) Modifier.hazeSource(haze) else Modifier)) {
                // The intro's shockwave warps the animated background while it runs (ui/Shockwave.kt)
                Box(Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.hazeSource(backdropHaze)).backdropMirrorSource(backdropMirror).then(with(com.limelight.shell.ui.Shockwave) { Modifier.shockwave() })) {
                    // The intro on a TV stands on the still background: the first profile, which brings the TV look, is made after it
                    val backdropLook = if (tv && shell.screen is Screen.Boot) appearance.copy(background = com.limelight.shell.settings.BackgroundKind.STILL) else appearance
                    ShellBackdrop(shell, backdropLook, colors, heroShown = shell.screen == Screen.Home, animate = shell.launch == null && shell.portal == null)
                }
                val windowControls = LocalWindowControls.current != null
                AnimatedContent(
                    shell.screen,
                    // `.screen` (docs/GUI.md, "Motion"): the shared transition, only fades with reduced motion
                    transitionSpec = { screenTransition(appearance.reducedMotion) },
                    label = "screen",
                ) { screen ->
                    // A screen that is leaving never takes the focus from the one coming in (owner, 2026-12-15); its content area
                    // follows what its own status bar can show (L1), the same for as long as it is open
                    val screenStage = LocalStage.current.copy(barReach = screen.barReach(windowControls))
                    CompositionLocalProvider(com.limelight.shell.ui.LocalScreenLeaving provides (screen != shell.screen), LocalStage provides screenStage) {
                    when (screen) {
                        Screen.Home -> HomeScreen(library, appearance, repo, profileStore, openMetadata)
                        Screen.Settings, Screen.SettingsSearch, is Screen.PsSettings, is Screen.PsSettingsSearch, is Screen.XboxSettings, Screen.XboxSettingsSearch ->
                            SettingsScreen(screen, appearance, update, startup, startupStore::update, pcs, profileStore)
                        Screen.Profile -> ProfileScreen(profiles, profileStore, pcs.firstOrNull { it.uuid == startup.defaultPc }?.name)
                        Screen.Devices -> DevicesScreen(pcs, pc?.uuid, startup.defaultPc)
                        Screen.Start -> StartScreen(profiles, profileStore, pcs, startup, repo)
                        is Screen.Boot -> BootScreen(
                            onBegin = { shell.navigate(Screen.CreateProfile(editing = false, back = screen)) },
                            // PCs paired in the classic UI already: a default profile, then straight into home
                            onSkip = pcs.filter { it.paired }.let { paired ->
                                if (paired.isEmpty()) null else {
                                    {
                                        tutorialStore.markSeen()
                                        profileStore.create(res.getString(R.string.shell_default_profile_name), AVATARS.indexOfFirst { it.name == "Player" }.coerceAtLeast(0)) // l10n-ignore
                                        devices.connect(paired.firstOrNull { it.online } ?: paired.first())
                                    }
                                }
                            },
                        )
                        is Screen.CreateProfile -> CreateProfileScreen(screen.editing, profile.takeIf { screen.editing }) { name, avatar ->
                            if (screen.editing) {
                                profile?.let { p -> profileStore.update(p.id) { it.copy(name = name, avatar = avatar) } }
                                shell.showToast(res.getString(R.string.shell_profile_updated), Symbols.CHECK_CIRCLE)
                                shell.navigate(screen.back ?: Screen.Profile)
                            } else {
                                profileStore.create(name, avatar)
                                shell.showToast(res.getString(R.string.shell_welcome, name), Symbols.WAVING_HAND, kind = ToastKind.SUCCESS)
                                // The first launch goes on to the tutorial
                                shell.navigate(
                                    when {
                                        screen.back !is Screen.Boot -> screen.back ?: Screen.Start
                                        else -> Screen.Tutorial(back = null, run = com.limelight.shell.screens.TutorialRun.FIRST)
                                    }
                                )
                            }
                        }
                        is Screen.Tutorial -> com.limelight.shell.screens.TutorialScreen(screen, keys, paired = pcs.any { it.paired }) {
                            tutorialStore.markSeen()
                            // A returning player (1.7.0's tutorial shown once to existing players, owner 2026-12-16) goes back where the
                            // start was going. Nothing paired yet: the start screen, whose PC and PlayStation tabs each offer pairing
                            // (owner, 2026-12-18: no PC-only pair screen right after the tutorial and the benchmark)
                            val next = when {
                                screen.replay -> screen.back ?: Screen.Settings
                                screen.run == com.limelight.shell.screens.TutorialRun.RETURNING -> screen.back ?: Screen.Start
                                else -> Screen.Start
                            }
                            // The device is measured before pairing (owner, 2026-12-14) where this benchmark has not run yet; a TV offers
                            // neither DELOS Pearl nor DELOS Tide
                            shell.navigate(if (!screen.replay && deviceBenchmarkDue(appContext)) Screen.DeviceBenchmark(back = next) else next)
                        }
                        is Screen.DeviceBenchmark -> com.limelight.shell.screens.DeviceBenchmarkScreen(screen)
                        is Screen.PairPc -> PairPcScreen(screen, pcs, startup.defaultPc)
                        is Screen.PairPs -> com.limelight.shell.ps.PsPairScreen(screen)
                        is Screen.Xbox -> if (com.limelight.shell.xbox.XBOX_BUILT) com.limelight.shell.xbox.XboxScreen(screen)
                        Screen.XboxCloud -> if (com.limelight.shell.xbox.XBOX_BUILT) com.limelight.shell.xbox.XboxCloudScreen(appearance)
                        is Screen.Artwork -> ArtworkScreen(screen)
                        is Screen.GameSettings -> GameSettingsScreen(screen, profileStore, appearance)
                        is Screen.DebugInfo -> DebugInfoScreen(screen)
                        is Screen.DeviceDetails -> com.limelight.shell.screens.DeviceDetailsScreen()
                        Screen.PhoneKey -> com.limelight.shell.screens.PhoneKeyScreen { shell.back() }
                        is Screen.ReportCode -> com.limelight.shell.screens.ReportCodeScreen(screen.code) { shell.back() }
                        is Screen.OscPreview -> OscPreviewScreen(screen)
                        is Screen.Pin -> PinScreen(
                            screen, repo, setup,
                            onFailed = { message ->
                                feedback.play(Cue.ERROR)
                                shell.showToast(message, Symbols.ERROR)
                                shell.navigate(screen.back)
                            },
                            onCancel = { shell.navigate(screen.back) },
                        )
                    }
                    }
                }
                // The on-screen controls preview is full screen like a stream
                if (shell.screen !is Screen.OscPreview) com.limelight.shell.ui.ZoomedBar {
                    // The back button (no controller in use) does what B does: the same back dispatch, so a screen's own handler wins as for B
                    val goBack = rememberSystemBack()
                    // The game overview's screenshot viewer covers the whole screen, the status bar too; so do the intro film and the tutorial
                    val immersive = shell.overviewViewer != null || shell.screen is Screen.Boot || shell.screen is Screen.Tutorial ||
                        shell.screen is Screen.DeviceBenchmark
                    val barAlpha by androidx.compose.animation.core.animateFloatAsState(
                        if (immersive) 0f else 1f, tween(Motion.FADE, easing = Motion.Ease), label = "statusBarUnderViewer",
                    )
                    // A hidden bar takes no clicks and holds no window buttons, so a desktop window shows its corner buttons there instead
                    // (DELOS-linux inventory G-02: invisible buttons that still closed the window)
                    if (barAlpha > 0f) CompositionLocalProvider(
                        com.limelight.shell.ui.LocalWindowControls provides com.limelight.shell.ui.LocalWindowControls.current.takeUnless { immersive },
                    ) { Box(Modifier.graphicsLayer { alpha = barAlpha }) {
                        StatusBar(
                            // Settings are the profile's, global for every PC (#179): no PC in the bar there, a badge names the settings instead
                            if (shell.screen == Screen.XboxCloud) cloudNav.takeIf { !com.limelight.shell.xbox.XboxCloudBar.info } else nav.takeIf { shell.screen.main }, pcName = pc?.name.takeIf { shell.screen.main && shell.screen != Screen.Settings }, pcOnline = pc?.online == true,
                            wifi = wifi, battery = battery, clock = clock,
                            // The game overview goes back with the same button (its own back handler closes it)
                            onBack = goBack.takeIf { shell.screen.back != null || shell.overviewGame != null },
                            cell = signal.cell,
                            badge = when (val s = shell.screen) {
                                Screen.Settings -> res.getString(R.string.devices_pc_settings)
                                is Screen.PsSettings -> res.getString(R.string.ps_settings_model, com.limelight.shell.ps.PsModel.of(s.ps5).fullName)
                                is Screen.PsSettingsSearch -> res.getString(R.string.ps_settings_model, com.limelight.shell.ps.PsModel.of(s.ps5).fullName)
                                is Screen.XboxSettings, Screen.XboxSettingsSearch -> res.getString(R.string.xbox_settings_title)
                                else -> null
                            },
                            section = if (shell.screen == Screen.XboxCloud) "XBOX Game Pass" else null, // l10n-ignore
                        )
                        // Under the bar, over the start screen only (its PC and PlayStation tabs; owner, 2026-11-27): it names a
                        // network problem and is gone while there is none
                        if (shell.screen == Screen.Start) com.limelight.shell.ui.SignalPill(signal)
                    } }
                }
            }

            // Overlays sit on their own glass: controls in them must not blur the background through it
            CompositionLocalProvider(LocalBackdropHaze provides null, LocalFocusWaves provides layerWaves) {
                // While a touch drag moves the side menu, the scrim follows its progress (also as it leaves after a drag closed it)
                val sideProgress: (() -> Float)? = if (sideDrag.engaged && (shell.layer == Layer.Side || shell.layer == null)) ({ sideDrag.progress }) else null
                Scrim(shell.layer != null, light = shell.layer is Layer.Context, haze, progress = sideProgress) {
                    feedback.play(if (shell.layer is Layer.Context) Cue.MENU_CLOSE else Cue.BACK)
                    shell.closeLayer()
                }
                val context = shell.layer as? Layer.Context
                ContextMenuLayer(context?.menu, context?.anchor, shell.menuPath, { shell.menuPath = it }, haze) { shell.closeLayer() }
                SideMenuLayer(
                    shell.layer == Layer.Side,
                    haze,
                    sideNeed,
                    drag = if (sideDrag.engaged) ({ sideDrag.progress }) else null,
                    header = {
                        if (xboxSide) com.limelight.shell.xbox.XboxSideHeader(sideStats)
                        else SideMenuHeader(
                            avatar = { profile?.let { AvatarBadge(it.look, 72f, 40f) } },
                            name = profile?.name ?: "Delos", // l10n-ignore
                            line = pcLine(res, pc, connecting = pc != null && shell.launch?.pc?.uuid == pc.uuid),
                            stats = sideStats,
                        )
                    },
                ) { first ->
                    val hiddenCount = (library as? Library.Ready)?.hiddenCount ?: 0
                    val hiddenRow = showsHiddenRow(shell.screen, library, showHidden)
                    val hapticsRow = com.limelight.shell.ui.uiHapticsAvailable()
                    val xboxRows = if (xboxSide) xboxSideRows() else emptyList()
                    val rowKeys = remember(hiddenRow, hapticsRow, tv, xboxRows) {
                        // A TV has no wallpaper colors to take over, as an Apple TV
                        (if (tv) listOf("theme", "background") else listOf("theme", "material-you", "background")) + listOf("sounds") +
                            (if (hapticsRow) listOf("haptics") else emptyList()) +
                            (if (hiddenRow) listOf("show-hidden") else emptyList()) + xboxRows.map { it.key }
                    }
                    val navigation = rememberFocusedListNavigation(rowKeys, allowUpExit = false)
                    SideMenuScroll(navigation) {
                        SideMenuRows(appearance, update, navigation, Modifier.focusRequester(first), tv, hapticsRow)
                        if (hiddenRow) {
                            SettingRow(
                                Symbols.VISIBILITY, res.getString(R.string.shell_side_show_hidden), RowValue.Toggle(showHidden) { repo.setShowHidden(it) },
                                Modifier.focusedListRow(navigation, "show-hidden"),
                                description = pc?.let { res.getString(R.string.shell_side_hidden_on, hiddenCount, it.name) } ?: res.getString(R.string.shell_side_hidden_on_this_pc, hiddenCount), compact = true,
                            )
                        }
                        if (xboxRows.isNotEmpty()) XboxSideRows(xboxRows, navigation)
                    }
                }

                Box(Modifier.fillMaxSize().dialogOverKeys(shell.textEntry)) {
                    DialogLayer((shell.layer as? Layer.Dialog)?.dialog, haze) {
                        feedback.play(Cue.BACK)
                        shell.closeLayer()
                    }
                }

                // Over the dialog or the page whose field it types into, under the hint bar
                com.limelight.shell.keyboard.TextKeyboardLayer(shell.textEntry)

                // "Which console?" (#180): the card goes first, then the chosen model's settings open
                com.limelight.shell.ps.PsModelLayer(shell.layer == Layer.PsModel, haze) { model ->
                    shell.closeLayer()
                    scope.launch {
                        delay(Motion.EXIT.toLong())
                        shell.navigate(Screen.PsSettings(model.ps5))
                    }
                }

                if (com.limelight.shell.xbox.XBOX_BUILT) com.limelight.shell.xbox.XboxCloudLayer((shell.layer as? Layer.XboxCloud)?.sheet, haze) {
                    feedback.play(Cue.BACK)
                    shell.closeLayer()
                }

                FilterModalLayer(shell.layer == Layer.Filters, library as? Library.Ready, filterDraft, haze, appearance.reducedMotion) { confirmFilters() }

                // The popup of a settings row (touch, issue #92): over every layer, the side menu's rows open it too
                CompositionLocalProvider(LocalFocusWaves provides waves) { RowPickerLayer(shell.picker, haze) { shell.closePicker() } }

                // Fully there from the first frame: the stream window's portal already ended on this very background
                val cover by animateFloatAsState(if (shell.exitCover) 1f else 0f, if (shell.exitCover) snap() else tween(350, easing = EaseOut), label = "exitCover")
                val lights by animateFloatAsState(if (shell.exitLights) 1f else 0f, tween(if (shell.exitLights) 400 else 350, easing = EaseOut), label = "exitLights")
                if (cover > 0f) {
                    // Opaque flat background at once (it hides the dashboard and is the color the system window showed), the lights fade in over it
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = cover }.background(colors.bg)) {
                        Box(Modifier.fillMaxSize().graphicsLayer { alpha = lights }) {
                            ShellBackdrop(shell, appearance, colors, heroShown = appearance.background == BackgroundKind.STILL, animate = false)
                        }
                    }
                }
                // The portal of a stream exit sits on the opaque cover: it must not blur the dashboard behind (that was the third scene)
                PortalOverlay(shell.portal, shell.portalBurst, if (shell.portal?.arriving == true) null else haze, appearance.reducedMotion, onCancel = devices::cancelPortal)

                StreamResultLayer(shell.result, haze, appearance.reducedMotion, onRetry = ::retryStream, onBack = ::dismissResult)

                ButtonCaptureLayer(shell.buttonCapture != null, keys, haze) { buttons ->
                    val save = shell.buttonCapture
                    shell.buttonCapture = null
                    if (buttons != null) save?.invoke(buttons)
                }
            }

            // Not over the intro and the tutorial: they own the whole window. Nor over the Game Pass library, which has buttons and texts there and no
            // part in it: it is a PC's artwork
            val artworkProgress = artwork.progress.value
            val fullWindow = shell.screen is Screen.Boot || shell.screen is Screen.Tutorial || shell.screen is Screen.DeviceBenchmark || shell.screen == Screen.XboxCloud
            val progress = (artworkProgress ?: metadata.progress.value).takeUnless { fullWindow }
            LaunchedEffect(progress != null) { progressGlass = progress != null }
            ArtworkProgressBar(progress, label = res.getString(if (artworkProgress != null) R.string.shell_progress_artwork else R.string.shell_progress_metadata),
                source = haze.takeIf { blurSource })
            ShellHints(shell, library, pcs, tracker, keys)
            val launch = shell.launch
            val launchLogo = launch?.let { rememberArtwork(artwork, it.pc, it.app, ArtKind.LOGO).value }
            // Read off the main thread: profile and per-game settings; the card gets them when they are ready
            val launchParameters by produceState("", launch?.id) {
                value = launch?.takeUnless { it.app.nvApp.isInputOnly }
                    ?.let { item -> activity?.let { withContext(Dispatchers.IO) { StreamLoader.parametersFor(it, item.pc.uuid, item.app.id) } } }.orEmpty()
            }
            // The tunnel's own light is dark in the light theme too, and so are the texts over it
            val passage = remember(appearance, tunnels) { com.limelight.shell.side.PlatformSide.PC.passageColors(appearance, systemAccentHue(activityContext), tunnel = tunnels) }
            CompositionLocalProvider(LocalDelosColors provides passage) { LaunchOverlay(
                launch?.let { LaunchCard(it.id, it.app.name, launchLine.value ?: StreamLoader.greeting(res, it.pc.name),
                    appArt(it.pc, it.app, it.image), it.background, launchLogo, launchParameters) },
                // A TV shows the calm launch scene in place of the hyperspace tunnel (as StreamLoader does)
                appearance.reducedMotion || tv,
                instantExit = launchExitInstant.value,
                onCancel = ::cancelLaunch,
            ) }
            CompositionLocalProvider(LocalFocusWaves provides waves) {
                ProblemOfferCard(if (shell.offerShown) shell.problem else null, haze, appearance.reducedMotion, onReport = { reportProblem(ReportMode.UPLOAD) }, onSaveToDownloads = { reportProblem(ReportMode.DOWNLOADS) }, onDismiss = ::dismissProblem)
                UpdateOfferCard(
                    if (updateShown) updateState else null, haze, appearance.reducedMotion,
                    onUpdate = { updates.accept() }, onAllow = updates::openPermissionSettings, onCancel = ::updateBack, onLater = ::updateBack,
                    // A release without an install of its own (DELOS for Linux): its page opens in the browser and the card goes away as with Later
                    onOpenPage = { url ->
                        runCatching { com.limelight.shell.screens.openUrl(activityContext, url) }
                        updateBack()
                    },
                )
            }
            // The second panel of a dual-screen device shows the launch, the portal, the result and the problem too, with the callbacks of these layers
            com.limelight.shell.companion.PublishCompanionOverlays(
                launchParameters, ::cancelLaunch, devices::cancelPortal, ::retryStream, ::dismissResult, { reportProblem(ReportMode.UPLOAD) }, ::dismissProblem,
            )
            // The first-use hint (owner, 2026-12-16): over the screen, under the toast; B closes it first (HintKeys)
            CompositionLocalProvider(LocalBackdropHaze provides null) {
                val hint = shell.hint
                com.limelight.shell.ui.FirstUseHintLayer(hint?.kind, hint?.content, hint?.place, haze.takeIf { !tv }) { shell.hint?.close?.invoke() }
            }
            HintKeys(shell, keys)
            ToastHost(shell.toast, onHidden = { shell.hideToast(it) }, onAction = { shell.runToastAction() }, actionPress = shell.toastPress)
            // Debug builds: the edge dissolve's cost line (Settings → About → Edge dissolve, "On + cost")
            com.limelight.shell.ui.EdgeDissolveCostOverlay()
        }
    }
}

/** Quick settings of the side menu. */
@Composable
private fun SideMenuRows(
    appearance: Appearance,
    update: ((Appearance) -> Appearance) -> Unit,
    navigation: FocusedListNavigation<String>,
    firstModifier: Modifier,
    tv: Boolean,
    /** Whether something can play the interface haptics ([com.limelight.shell.ui.uiHapticsAvailable]). */
    haptics: Boolean,
) {
    val res = textResources()
    val themes = ThemeChoice.offered
    SettingRow(Symbols.DARK_MODE, stringResource(R.string.shell_side_theme), RowValue.Choice(appearance.theme.label(res), { dir -> update { it.withTheme(it.theme.step(dir)) } },
        options = themes.map { it.label(res) }, selected = themes.indexOf(appearance.theme), onPick = { i -> update { it.withTheme(themes[i]) } }),
        firstModifier.focusedListRow(navigation, "theme"), compact = true)
    if (!tv && systemColorsOffered) SettingRow(Symbols.SYSTEM_COLORS, stringResource(R.string.shell_side_material_you), RowValue.Toggle(appearance.materialYou) { on -> update { it.copy(materialYou = on) } }, Modifier.focusedListRow(navigation, "material-you"), compact = true)
    SettingRow(Symbols.ANIMATION, stringResource(R.string.shell_side_background), RowValue.Choice(appearance.background.label(res), { dir -> update { it.copy(background = it.background.step(dir)) } },
        options = BackgroundKind.entries.map { it.label(res) }, selected = appearance.background.ordinal, onPick = { i -> update { it.copy(background = BackgroundKind.entries[i]) } }),
        Modifier.focusedListRow(navigation, "background"), compact = true)
    SettingRow(Symbols.MUSIC_NOTE, stringResource(R.string.shell_side_sounds), RowValue.Toggle(appearance.sounds) { on -> update { it.copy(sounds = on) } },
        Modifier.focusedListRow(navigation, "sounds"), compact = true)
    if (haptics) SettingRow(Symbols.HAPTICS, stringResource(R.string.shell_side_haptics), RowValue.Toggle(appearance.haptics) { on -> update { it.copy(haptics = on) } }, Modifier.focusedListRow(navigation, "haptics"), compact = true)
}

/** The game actions of the shell: start with the launch animation, quit with toasts, no dialogs. */
private class ShellGameActions(
    private val res: ShellText,
    private val shell: ShellState,
    private val launcher: GameLauncher,
    private val feedback: Feedback,
    private val scope: CoroutineScope,
) : GameActions {
    private var launches = 0

    override fun start(pc: Pc, app: App, image: ImageBitmap?) {
        if (shell.launch != null) return
        val start = launcher.prepare(pc, app)
        if (start == null) {
            feedback.play(Cue.ERROR)
            shell.showToast(res.getString(R.string.shell_game_unreachable, pc.name), Symbols.WIFI_OFF)
            return
        }
        if (start.virtualDisplayUnavailable) {
            shell.showToast(res.getString(R.string.shell_game_virtual_display_missing, pc.name), Symbols.MONITOR, kind = ToastKind.WARNING)
        }
        shell.diving = false
        shell.launch = LaunchRequest(++launches, pc, app, start.intent, image, HeroBitmaps.latest("${pc.uuid}/${app.id}"))
    }

    override fun quit(pc: Pc, app: App) {
        scope.launch {
            shell.showToast(res.getString(R.string.shell_game_quitting, app.name), Symbols.POWER_SETTINGS_NEW)
            report(launcher.quit(pc, app), pc, app)
        }
    }

    override fun quitAndStart(pc: Pc, running: App, app: App, image: ImageBitmap?) {
        scope.launch {
            shell.showToast(res.getString(R.string.shell_game_quitting, running.name), Symbols.POWER_SETTINGS_NEW)
            val result = launcher.quit(pc, running)
            if (result.success) start(pc, app, image) else report(result, pc, running)
        }
    }

    private fun report(result: GameLauncher.QuitResult, pc: Pc, app: App) {
        if (!result.success) feedback.play(Cue.ERROR)
        shell.showToast(result.text(res, pc.name, app.name), if (result.success) Symbols.CHECK_CIRCLE else Symbols.ERROR)
    }
}

/**
 * The animated background with the focused game's hero. It reads [ShellState.hero] itself, so a new hero (every focus move on the home
 * screen) recomposes just this, not the whole shell.
 */
@Composable
private fun ShellBackdrop(shell: ShellState, appearance: Appearance, colors: DelosColors, heroShown: Boolean, animate: Boolean) {
    Backdrop(appearance, colors, hero = if (heroShown) shell.hero else null, animate = animate)
}

/**
 * The hint bar and the library note. It reads the shell's state itself, so what only changes the hints (the game overview opening
 * or closing, its viewer) recomposes just this, not the whole shell.
 */
@Composable
private fun ShellHints(shell: ShellState, library: Library, pcs: List<Pc>, tracker: FocusTracker, keys: GlobalKeys) {
    val res = textResources()
    val metadata = LocalGameMetadata.current
    // While the account's consoles are looked for there is nothing to choose
    val searching = com.limelight.shell.xbox.XBOX_BUILT && shell.layer == null && (shell.screen as? Screen.Xbox)?.step == com.limelight.shell.xbox.XboxStep.Consoles && com.limelight.shell.xbox.rememberXbox().account.collectAsStateWithLifecycle().value.let { it.listed == null && it.loading }
    val note = (library as? Library.Ready)?.takeIf { shell.screen == Screen.Home && shell.layer == null && shell.overviewGame == null }?.let { ready ->
        val shown = if (metadata.filters.active) ready.apps.count { metadata.filters.matches(it, metadata.entry(ready.pc, it).data) } else ready.apps.size
        if (shown == ready.apps.size) res.getQuantityString(R.plurals.shell_home_apps_on_pc, shown, shown, ready.pc.name)
        else res.getQuantityString(R.plurals.shell_home_apps_filtered, ready.apps.size, shown, ready.apps.size, ready.pc.name)
    }
    val filterHint = (library as? Library.Ready)?.takeIf { it.apps.isNotEmpty() }?.let { filterHintLabel(res, metadata.filters) }
    // Written for a controller, shown for the input in use (a finger, a mouse, a keyboard: ui/HintKinds.kt)
    val hintEntries = hints(res, shell, tracker.adjustable, tracker.hasContextMenu, filterHint).filterNot { searching && it.glyph == Glyph.A }.adaptedTo(ControllerGlyphs.kind)
    com.limelight.shell.companion.PublishCompanionContext(library, pcs)
    // A tap on the Filter pill (no controller in use) does what Y does: opens the library's filters
    HintBarLayer(shell, hintEntries, note) { if (keys.canFilter()) keys.onFilter?.invoke() }
}

/** The hint bar at the bottom, with the library [note]; it fades out with the game overview viewer's overlay. */
@Composable
private fun HintBarLayer(shell: ShellState, entries: List<Hint>, note: String?, onTap: ((Hint) -> Unit)?) {
    val res = textResources()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        val viewerHintsAlpha by androidx.compose.animation.core.animateFloatAsState(
            if (shell.overviewViewer != null && !shell.overviewViewerControlsVisible) 0f else 1f,
            tween(Motion.FADE, easing = Motion.Ease), label = "viewerHints",
        )
        Box(Modifier.graphicsLayer { alpha = viewerHintsAlpha }) {
            com.limelight.shell.ui.ZoomedBar {
                val cloud = com.limelight.shell.xbox.XboxCloudBar.note?.takeIf { shell.screen == Screen.XboxCloud && shell.layer == null && !shell.textEntry.isOpen }
                if (cloud != null) HintBar(entries, note = cloud.text ?: cloud.strong, noteLabel = cloud.strong.takeIf { cloud.text != null }, onTap = onTap, noteLook = { com.limelight.shell.xbox.CloudNoteLook(cloud, it) })
                else HintBar(entries, note = note, noteLabel = if (note != null) res.getString(R.string.shell_hint_library_label) else null, onTap = onTap)
            }
        }
    }
}

/** Button hints for the current screen and layer (the prototype's updateHints). */
private fun hints(res: ShellText, shell: ShellState, adjustable: Boolean, options: Boolean, filterHint: String?): List<Hint> {
    // [short]: an existing, shorter hint word a cramped (compact) bar tries before it drops the label
    fun hint(glyph: Glyph, @StringRes label: Int, @StringRes short: Int? = null) = Hint(glyph, res.getString(label), short?.let { res.getString(it) })
    val optionsHint = hint(Glyph.MENU_RIGHT, R.string.shell_hint_options).takeIf { options }
    val adjust = if (adjustable) listOf(hint(Glyph.ADJUST, R.string.shell_hint_adjust)) else emptyList()
    if (shell.textEntry.isOpen) return textKeyboardHints(res, shell.textEntry)
    shell.portal?.let { return if (it.cancellable) listOf(hint(Glyph.B, R.string.shell_hint_cancel)) else emptyList() }
    shell.result?.let { result ->
        val back = if (result.side == com.limelight.shell.side.PlatformSide.PC) R.string.shell_hint_back_to_library else R.string.ps_back_to_start
        return listOf(hint(Glyph.A, R.string.shell_hint_select), hint(Glyph.B, back, R.string.shell_hint_back))
    }
    shell.picker?.let { request ->
        return when (request.popup) {
            is RowPopup.Options, is RowPopup.Live -> listOf(hint(Glyph.A, R.string.shell_hint_select), hint(Glyph.B, R.string.shell_hint_close))
            is RowPopup.Value -> listOf(hint(Glyph.ADJUST, R.string.shell_hint_adjust), hint(Glyph.A, R.string.shell_hint_done), hint(Glyph.B, R.string.shell_hint_close))
        }
    }
    return when (shell.layer) {
        is Layer.Context -> listOf(hint(Glyph.A, R.string.shell_hint_select), hint(Glyph.B, if (shell.menuPath.isEmpty()) R.string.shell_hint_close else R.string.shell_hint_back))
        Layer.Side -> adjust + listOf(hint(Glyph.A, if (shell.sideRowOpens) R.string.shell_hint_select else R.string.shell_hint_change), hint(Glyph.B, R.string.shell_hint_close))
        // Space toggles a chip and Return applies the choices (FilterChip), so the keyboard's hints name those keys
        Layer.Filters -> if (ControllerGlyphs.kind == InputKind.KEYBOARD) listOf(
            Hint(Glyph.Cap(InputCap.SPACE), res.getString(R.string.shell_hint_select)), Hint(Glyph.Cap(InputCap.RETURN), res.getString(R.string.shell_hint_apply)),
            hint(Glyph.B, R.string.shell_hint_close),
        ) else listOf(hint(Glyph.A, R.string.shell_hint_select), hint(Glyph.X, R.string.shell_hint_reset), hint(Glyph.Y, R.string.shell_hint_apply), hint(Glyph.B, R.string.shell_hint_close))
        is Layer.XboxCloud -> if ((shell.layer as Layer.XboxCloud).sheet == com.limelight.shell.xbox.XboxCloudSheet.Filter)
            listOf(hint(Glyph.A, R.string.shell_hint_select), hint(Glyph.X, R.string.shell_hint_reset), hint(Glyph.Y, R.string.shell_hint_done), hint(Glyph.B, R.string.shell_hint_close))
        else listOf(hint(Glyph.A, com.limelight.shell.xbox.XboxCloudBar.way ?: R.string.shell_hint_select), hint(Glyph.B, R.string.shell_hint_back))
        is Layer.Dialog, Layer.PsModel -> listOf(hint(Glyph.A, R.string.shell_hint_select), hint(Glyph.B, R.string.shell_hint_cancel))
        null -> when (val screen = shell.screen) {
            Screen.Home -> {
                val viewer = shell.overviewViewer
                when {
                    viewer != null -> viewerHints(res, viewer)
                    shell.overviewGame != null -> listOf(hint(Glyph.A, R.string.shell_hint_select), hint(Glyph.B, R.string.shell_hint_back))
                    else -> listOfNotNull(
                        // "Game info" is not repeated here: the hint under the focused cover (GameInfoHint) already names it. B goes back to
                        // the start screen's PC and PlayStation tabs (owner, 2026-12-01: shown for every controller)
                        hint(Glyph.A, R.string.shell_hint_start), filterHint?.let { Hint(Glyph.Y, it, tappable = true, icon = Symbols.FILTER) },
                        hint(Glyph.MENU_LEFT, R.string.shell_hint_menu), optionsHint, hint(Glyph.B, R.string.shell_hint_back),
                    )
                }
            }
            Screen.Settings, is Screen.PsSettings, is Screen.XboxSettings -> adjust + listOfNotNull(hint(Glyph.L1, R.string.shell_hint_previous_tab), hint(Glyph.R1, R.string.shell_hint_next_tab), hint(Glyph.Y, R.string.shell_hint_search), hint(Glyph.A, if (shell.pageEntry != null) R.string.shell_hint_open else R.string.shell_hint_change), optionsHint, hint(Glyph.B, R.string.shell_hint_back))
            Screen.SettingsSearch, is Screen.PsSettingsSearch, Screen.XboxSettingsSearch -> listOf(hint(Glyph.A, R.string.shell_hint_select), hint(Glyph.B, R.string.shell_hint_back))
            Screen.Start -> listOfNotNull(hint(Glyph.A, com.limelight.shell.screens.StartFocus.aHint(shell.startFocus)), hint(Glyph.MENU_LEFT, R.string.shell_hint_menu), optionsHint)
            is Screen.Boot -> emptyList() // The intro says what to press itself
            is Screen.Tutorial -> emptyList() // Each page owns its input-aware hints
            is Screen.DeviceBenchmark -> emptyList() // The page owns its hints and its note
            is Screen.CreateProfile -> listOf(hint(Glyph.A, R.string.shell_hint_select), hint(Glyph.B, R.string.shell_hint_back))
            is Screen.PairPc -> listOfNotNull(hint(Glyph.A, R.string.shell_hint_select), hint(Glyph.B, R.string.shell_hint_back), optionsHint)
            Screen.XboxCloud -> shell.overviewViewer?.let { viewerHints(res, it) } ?: com.limelight.shell.xbox.XboxCloudBar.hints
            is Screen.Xbox -> listOf(hint(Glyph.A, R.string.shell_hint_select), hint(Glyph.B, R.string.shell_hint_back))
            is Screen.PairPs -> listOf(hint(Glyph.A, R.string.shell_hint_select), hint(Glyph.B, R.string.shell_hint_back))
            is Screen.Pin -> listOf(hint(Glyph.B, R.string.shell_hint_cancel))
            is Screen.DebugInfo -> adjust + listOf(hint(Glyph.A, R.string.shell_hint_select), hint(Glyph.B, R.string.shell_hint_back))
            Screen.PhoneKey, is Screen.ReportCode -> listOf(hint(Glyph.A, R.string.shell_hint_select), hint(Glyph.B, R.string.shell_hint_back))
            is Screen.DeviceDetails -> listOfNotNull(hint(Glyph.DPAD_HORIZONTAL, R.string.overview_hint_browse).takeIf { shell.deviceDetailsPages },
                hint(Glyph.A, R.string.device_details_ok), hint(Glyph.B, R.string.shell_hint_back))
            // Like a stream: nothing over the controls
            is Screen.OscPreview -> emptyList()
            is Screen.Artwork -> if (BundledArtwork.kind(screen.app) != null) listOf(hint(Glyph.A, R.string.shell_hint_back), hint(Glyph.B, R.string.shell_hint_back))
                else if (shell.artworkSheetOpen) listOf(hint(Glyph.A, R.string.shell_hint_choose), hint(Glyph.X, R.string.shell_hint_reset_filters, R.string.shell_hint_reset), hint(Glyph.Y, R.string.shell_hint_done), hint(Glyph.B, R.string.shell_hint_close))
                else listOf(hint(Glyph.L1, R.string.shell_hint_previous_tab), hint(Glyph.R1, R.string.shell_hint_next_tab), hint(Glyph.A, R.string.shell_hint_use_image, R.string.shell_hint_choose), hint(Glyph.X, R.string.shell_hint_search_name, R.string.shell_hint_search), hint(Glyph.Y, R.string.shell_hint_filter), hint(Glyph.B, R.string.shell_hint_back))
            is Screen.GameSettings -> adjust + listOfNotNull(hint(Glyph.L1, R.string.shell_hint_previous_tab), hint(Glyph.R1, R.string.shell_hint_next_tab), hint(Glyph.A, if (shell.pageEntry != null) R.string.shell_hint_open else R.string.shell_hint_change),
                hint(Glyph.X, R.string.shell_hint_reset_to_profile, R.string.shell_hint_reset).takeIf { shell.onGameReset != null }, optionsHint, hint(Glyph.B, R.string.shell_hint_back))
            Screen.Profile, Screen.Devices -> listOf(hint(Glyph.A, R.string.shell_hint_select), hint(Glyph.B, R.string.shell_hint_back), hint(Glyph.MENU_LEFT, R.string.shell_hint_menu))
        }
    }
}

/**
 * The game overview's viewer (docs/gui/GAME_INFO.md, "Game overview") and its dock: L1 and R1 browse, on a video Left/Right seek on the
 * timeline (or change the volume on its slider), A plays or pauses there and on play (else selects the focused button), Y mutes; on a
 * screenshot Left/Right only walk previous, next and close.
 */
private fun viewerHints(res: ShellText, viewer: OverviewViewerHints): List<Hint> {
    fun hint(glyph: Glyph, @StringRes label: Int) = Hint(glyph, res.getString(label))
    val browse = Hint(Glyph.L1, res.getString(R.string.overview_hint_browse), pair = Glyph.R1)
    val back = hint(Glyph.B, R.string.shell_hint_back)
    if (!viewer.video) return listOf(hint(Glyph.A, R.string.shell_hint_select), browse, back)
    return listOfNotNull(
        when (viewer.target) {
            ViewerHintTarget.SEEK -> hint(Glyph.DPAD_HORIZONTAL, R.string.overview_hint_seek)
            ViewerHintTarget.VOLUME -> hint(Glyph.DPAD_HORIZONTAL, R.string.overview_video_volume)
            else -> null
        },
        when (viewer.target) {
            ViewerHintTarget.SEEK, ViewerHintTarget.PLAY -> hint(Glyph.A, if (viewer.playing) R.string.overview_hint_pause else R.string.overview_hint_play)
            else -> hint(Glyph.A, R.string.shell_hint_select)
        },
        hint(Glyph.Y, if (viewer.muted) R.string.overview_hint_unmute else R.string.overview_hint_mute),
        browse,
        back,
    )
}

/** The DELOS keyboard's buttons while it types into a field (docs/gui/TEXT_KEYBOARD.md). */
private fun textKeyboardHints(res: ShellText, entry: com.limelight.shell.keyboard.TextEntry): List<Hint> {
    val keyboard = entry.state
    fun hint(glyph: Glyph, @StringRes label: Int) = Hint(glyph, res.getString(label))
    // A hardware keyboard types into the field itself: its Enter finishes and its Escape closes
    if (com.limelight.shell.ui.ControllerGlyphs.kind == com.limelight.shell.ui.InputKind.KEYBOARD)
        return listOf(hint(Glyph.A, R.string.keyboard_hint_done), hint(Glyph.B, R.string.keyboard_hint_close))
    val type = Hint(Glyph.A, res.getString(R.string.keyboard_hint_type), hold = { entry.hold.value })
    if (keyboard.strip != null) return listOf(type, hint(Glyph.B, R.string.keyboard_hint_close))
    val text = !keyboard.field.digits
    return listOfNotNull(
        type,
        // A TV remote's Back closes; it deletes with the key on the keyboard
        hint(Glyph.B, if (com.limelight.shell.ui.ControllerGlyphs.remote != null) R.string.keyboard_hint_close else R.string.keyboard_hint_delete),
        hint(Glyph.X, R.string.keyboard_hint_space).takeIf { text },
        hint(Glyph.Y, R.string.keyboard_hint_shift).takeIf { text && !keyboard.symbols },
        Hint(Glyph.L1, res.getString(R.string.keyboard_hint_cursor), pair = Glyph.R1),
        hint(Glyph.L2, R.string.keyboard_hint_accents).takeIf { keyboard.hasAccents },
        hint(Glyph.MENU_RIGHT, R.string.keyboard_hint_done),
    )
}

/** How long after the stream window took over the launch overlay is swapped for the exit background (before the system snapshots the stopped window). */
private const val HAND_OVER_DELAY_MS = 200L

/** How long the shell is up before the next tunnel is made ready: after its own first frames and loading. */
private const val TUNNEL_AHEAD_MS = 2_000L

/**
 * Whether the side menu shows "Show hidden apps": only over the library it changes (a PC's home screen and the main
 * screens that go back to it), when that library is loaded and has a hidden game or the switch is on. The start screen
 * lists the PCs and consoles to connect to and shows no library, even while the last PC's cached list is loaded, so it
 * has no such row (owner, 2026-12-13).
 */
internal fun showsHiddenRow(screen: Screen, library: Library, showHidden: Boolean): Boolean =
    screen.main && library is Library.Ready && (library.hiddenCount > 0 || showHidden)

/** How long after start the background GPU benchmark and the decoder trials wait, so they never compete with the start's own animation. */
private const val GPU_PREWARM_DELAY_MS = 4000L

/** Whether this device should be offered the device benchmark: it has not run or skipped this revision, and it is not a TV (no DELOS Pearl or DELOS Tide there). */
internal fun deviceBenchmarkDue(context: com.limelight.shell.platform.Context): Boolean =
    !com.limelight.shell.ui.isTvDevice(context) && !com.limelight.shell.settings.GpuFitStore(context).deviceBenchmarkSeen()
