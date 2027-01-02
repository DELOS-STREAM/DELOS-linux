// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.installer

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import com.limelight.shell.ui.FocusGlow
import com.limelight.shell.ui.PointerFocus
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.limelight.R
import com.limelight.desktop.WindowChrome
import com.limelight.diag.DiagLog
import com.limelight.shell.platform.LocalShellText
import com.limelight.shell.platform.ShellText
import com.limelight.shell.settings.AppLanguage
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.Backdrop
import com.limelight.shell.ui.BreathAnchor
import com.limelight.shell.ui.FocusRow
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.focusEffects
import com.limelight.shell.ui.DelosColors
import com.limelight.shell.ui.Feedback
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.LogoMark
import com.limelight.shell.ui.PillButton
import com.limelight.shell.ui.ProgressTrack
import com.limelight.shell.ui.Spinner
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.Switch
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.delosColors
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.system.exitProcess

/**
 * The DELOS installer window (DELOS-STREAM/DELOS-linux#45; prototype `installer-proto` variant B, owner 2026-12-18): DELOS's own
 * runtime opened by `delos-installer.sh` with `--installer`. A small, resizable window in the DELOS frame (14 px corners, a line,
 * round minimise and close buttons, the contour background) with the DELOS banner on top, the page under it and the step dots and
 * buttons at the bottom. It reads what is installed from the script (`--status`) and has the script do the work (`--ui machine`),
 * showing its steps. Sizes are stage px of a stage at 0.5 dp each, so the shared components keep their proportions.
 */
object InstallerWindow {
    private const val WIDTH = 760
    private const val HEIGHT = 560
    private const val MIN_WIDTH = 520
    private const val MIN_HEIGHT = 400

    /** A window lower than this (dp) gets the slim banner. */
    private const val SLIM_BELOW = 460

    /** The invisible node the focus moves to when the pointer leaves an element ([focusLeavesWithPointer]). */
    private val park = FocusRequester()

    /** The cards' focus glow: the pill's (PillButton), so it fits the page's bottom room instead of the tiles' long shadow. */
    private val CARD_GLOW = FocusGlow(18f, 50f, -12f)

    /** The installer's options: `--installer-script FILE` (required), `--installer-from DIR`, `--installer-work DIR`. */
    data class Options(val script: File, val from: String?, val work: File?) {
        companion object {
            fun parse(args: Array<String>): Options {
                fun value(name: String) = args.indexOf(name).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
                val script = value("--installer-script") ?: error("--installer needs --installer-script")
                return Options(File(script), value("--installer-from"), value("--installer-work")?.let(::File))
            }
        }
    }

    fun run(args: Array<String>) {
        val options = Options.parse(args)
        Runtime.getRuntime().addShutdownHook(Thread { options.work?.deleteRecursively() })
        val text = ShellText(AppLanguage.effectiveTag(listOf(Locale.getDefault().toLanguageTag())))
        // The shared parts read a Context (the background reads none of the user's data): a scratch one, gone at the end
        val scratch = java.nio.file.Files.createTempDirectory("delos-installer-ui").toFile().apply { deleteOnExit() }
        val context = com.limelight.shell.platform.Context(scratch, scratch, text)
        Runtime.getRuntime().addShutdownHook(Thread { scratch.deleteRecursively() })
        // Read before the window opens, so it appears with its whole first page instead of an empty frame
        val status = InstallerRunner.status(options.script)
        application {
            // The first size inside the screen's usable area (a small or scaled screen: 1366 x 768 at 150 % has 512 units of height), never
            // under the minimum (inventory G-18; as WindowChrome.initialSize)
            val usable = remember { runCatching { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }.getOrNull() }
            val state = rememberWindowState(
                size = DpSize(maxOf(MIN_WIDTH, minOf(WIDTH, usable?.width ?: WIDTH)).dp, maxOf(MIN_HEIGHT, minOf(HEIGHT, usable?.height ?: HEIGHT)).dp),
                position = WindowPosition(Alignment.Center),
            )
            // The page's main action; a key pressed while the focus is parked (the pointer took it away) focuses it again
            val main = remember { FocusRequester() }
            var parked by remember { mutableStateOf(false) }
            val tracker = remember { com.limelight.shell.FocusTracker() }
            // Work that can no longer be cancelled keeps the window: it tells how the work ended
            var busy by remember { mutableStateOf(false) }
            val close = { if (!busy) exitApplication() }
            Window(onCloseRequest = close, state = state, title = "DELOS", undecorated = true, transparent = true, resizable = true,
                onPreviewKeyEvent = {
                    val navigation = it.key in setOf(Key.Tab, Key.Enter, Key.NumPadEnter, Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown)
                    if (it.type == KeyEventType.KeyDown && navigation && parked) runCatching { main.requestFocus() }.isSuccess else false
                }) {
                window.minimumSize = java.awt.Dimension(MIN_WIDTH, MIN_HEIGHT)
                val colors = remember { delosColors(Appearance(), null) }
                CompositionLocalProvider(
                    com.limelight.shell.platform.LocalContext provides context,
                    com.limelight.shell.LocalFocusTracker provides tracker,
                    LocalShellText provides text, LocalDelosColors provides colors, LocalFeedback provides remember { Feedback() },
                    LocalStage provides StageMetrics(dpPerPx = .5f, stageWidth = WIDTH * 2f, stageHeight = HEIGHT * 2f),
                ) {
                    val shape = RoundedCornerShape(WindowChrome.CORNER)
                    Box(Modifier.fillMaxSize().clip(shape).background(colors.bg).border(1.dp, colors.line, shape)) {
                        Backdrop(Appearance(), colors, hero = null)
                        BoxWithConstraints(Modifier.fillMaxSize().focusLeavesWithPointer(tracker) { parked }) {
                            val slim = maxHeight.value < SLIM_BELOW
                            // Where the focus waits while the pointer is on nothing: an invisible node, so no element looks focused
                            Box(Modifier.focusRequester(park).onFocusChanged { parked = it.isFocused }.focusable())
                            Installer(options, status, main, slim, colors, { busy = it }, close)
                        }
                        WindowDraggableArea(Modifier.fillMaxWidth().height(34.dp).align(Alignment.TopStart)) { Box(Modifier.fillMaxSize()) }
                        // The system's side and order of window buttons, as the DELOS window (no full screen here)
                        val layout = remember { WindowChrome.buttonLayout() }
                        Row(Modifier.align(if (layout.atStart) Alignment.TopStart else Alignment.TopEnd).padding(top = 10.dp, start = 12.dp, end = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (button in layout.order) when (button) {
                                WindowChrome.Button.MINIMIZE -> WindowChrome.RoundButton(Symbols.WINDOW_MINIMIZE, "Minimize", colors, 30.dp, 15.sp) { // l10n-ignore: as the DELOS window's
                                    window.extendedState = window.extendedState or java.awt.Frame.ICONIFIED
                                }
                                WindowChrome.Button.CLOSE -> WindowChrome.RoundButton(Symbols.CLOSE, "Close", colors, 30.dp, 15.sp, danger = true, onClick = close) // l10n-ignore: as the DELOS window's
                                WindowChrome.Button.FULLSCREEN -> Unit
                            }
                        }
                        with(WindowChrome) { ResizeEdges(window, MIN_WIDTH, MIN_HEIGHT) }
                    }
                }
            }
        }
        exitProcess(0)
    }

    /** The banner, the page and the footer, with the flow's state. */
    @Composable
    private fun Installer(options: Options, status: InstallerStatus, main: FocusRequester, slim: Boolean, colors: DelosColors, busy: (Boolean) -> Unit, close: () -> Unit) {
        Column(Modifier.fillMaxSize()) {
            Banner(slim, status.newestVersion)
            Flow(remember { InstallerFlow(status, options.from) }, options, main, colors, busy, close)
        }
    }

    @Composable
    private fun Banner(slim: Boolean, newest: String?) {
        val colors = LocalDelosColors.current
        // The slim bar shares its line with the window buttons: it leaves their side free
        val buttonsAtStart = remember { WindowChrome.buttonLayout().atStart }
        Row(
            Modifier.fillMaxWidth().height(if (slim) 52.dp else 112.dp)
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, colors.bg.copy(alpha = .55f))))
                .padding(start = if (slim) (if (buttonsAtStart) 110.dp else 18.dp) else 26.dp, end = if (slim && !buttonsAtStart) 110.dp else 26.dp,
                    bottom = if (slim) 0.dp else 18.dp),
            verticalAlignment = if (slim) Alignment.CenterVertically else Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            LogoMark(if (slim) 44f else 64f)
            BasicText("DELOS", style = TextStyle(colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, // l10n-ignore: the brand
                fontSize = (if (slim) 30 else 44).tpx, letterSpacing = .14.em))
            if (!slim && newest != null) {
                Spacer(Modifier.weight(1f))
                BasicText(stringOf(R.string.installer_chip, newest), Modifier.clip(CircleShape).background(colors.surface).border(1.dp, colors.line, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 5.dp), style = TextStyle(colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 25.tpx))
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
    }

    @Composable
    private fun androidx.compose.foundation.layout.ColumnScope.Flow(flow: InstallerFlow, options: Options, main: FocusRequester, colors: DelosColors, busy: (Boolean) -> Unit, close: () -> Unit) {
        var page by remember { mutableStateOf(flow.choicePages.first()) }
        var forward by remember { mutableStateOf(true) }
        val run = remember { InstallerRunner() }
        val steps = remember { mutableStateListOf<String>() }
        val notes = remember { mutableStateListOf<String>() }
        var percent by remember { mutableStateOf(0) }
        var error by remember { mutableStateOf<String?>(null) }
        val text = LocalShellText.current
        val cancellable = page == InstallerPage.PROGRESS && flow.cancellable(percent)
        androidx.compose.runtime.SideEffect { busy(page == InstallerPage.PROGRESS && !cancellable) }

        fun go(to: InstallerPage, ahead: Boolean = true) { forward = ahead; page = to }
        fun start() {
            steps.clear(); notes.clear(); percent = 0; error = null
            go(InstallerPage.PROGRESS)
        }
        LaunchedEffect(page) {
            if (page != InstallerPage.PROGRESS) return@LaunchedEffect
            val result = withContext(Dispatchers.IO) {
                run.work(options.script, flow.scriptArgs()) { event ->
                    when (event) {
                        is InstallerEvent.Progress -> {
                            percent = event.percent
                            InstallerEvent.STEPS[event.text]?.let { id -> text.getString(id).let { if (steps.lastOrNull() != it) steps += it } }
                        }
                        is InstallerEvent.Note -> InstallerEvent.NOTES[event.text]?.let { notes += text.getString(it) }
                        is InstallerEvent.Error -> error = event.text
                        is InstallerEvent.Done -> Unit
                    }
                }
            }
            DiagLog.i("Installer", "script ended: $result") // l10n-ignore
            when (result) {
                InstallerRunner.Result.DONE -> go(InstallerPage.DONE)
                // Cancel goes back to the page that started the work
                InstallerRunner.Result.CANCELLED -> go(flow.choicePages.last(), ahead = false)
                InstallerRunner.Result.FAILED -> go(InstallerPage.ERROR)
            }
        }

        AnimatedContent(page, Modifier.weight(1f).fillMaxWidth(), transitionSpec = {
            (fadeIn(tween(420)) + slideInHorizontally(tween(420, easing = com.limelight.shell.ui.EaseOut)) { if (forward) it / 24 else -it / 24 }) togetherWith fadeOut(tween(160))
        }, label = "installerPage") { shown ->
            // Each page its own scroll: a new page opens at its top, not at the last page's offset (inventory G-20)
            val scroll = rememberScrollState()
            // The progress page follows its newest step, which would otherwise be below the fold in a small window (inventory G-26)
            if (shown == InstallerPage.PROGRESS) LaunchedEffect(steps.size) { scroll.animateScrollTo(scroll.maxValue) }
            Column(Modifier.fillMaxSize().background(colors.bg.copy(alpha = .72f)).verticalScroll(scroll).padding(start = 52.px, end = 52.px, top = 44.px, bottom = 72.px)) {
                when (shown) {
                    InstallerPage.WELCOME -> Welcome(flow)
                    InstallerPage.EXISTING -> Existing(flow) { flow.action = it }
                    InstallerPage.PACKAGE -> Package(flow) { flow.kind = it }
                    InstallerPage.EXTRAS -> Extras(flow)
                    InstallerPage.PROGRESS -> Progress(flow, percent, steps)
                    InstallerPage.DONE -> Done(flow, notes)
                    InstallerPage.ERROR -> Failed(flow, error)
                }
            }
        }
        Footer(flow, page, cancellable, main, onBack = { flow.back(page)?.let { go(it, ahead = false) } }, onNext = {
            flow.next(page)?.let { go(it) } ?: start()
        }, onCancel = run::cancel, onRetry = ::start, onOpen = { InstallerRunner.openDelos(flow); close() }, onClose = close)
    }

    // ---- Pages -------------------------------------------------------------------------------------------------------------

    @Composable
    private fun Title(title: String, sub: String?) {
        val colors = LocalDelosColors.current
        BasicText(title, style = TextStyle(colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 40.tpx, lineHeight = 1.25.em))
        if (sub != null) {
            Spacer(Modifier.height(10.px))
            BasicText(sub, style = TextStyle(colors.text2, fontFamily = Figtree, fontSize = 29.tpx, lineHeight = 1.45.em))
        }
        Spacer(Modifier.height(32.px))
    }

    @Composable
    private fun Welcome(flow: InstallerFlow) {
        val newest = flow.status.newestVersion
        Title(stringOf(R.string.installer_welcome_title),
            if (newest != null) stringOf(R.string.installer_welcome_text, newest) else stringOf(R.string.installer_welcome_text_newest))
        Note(Symbols.DESKTOP_APP, stringOf(R.string.installer_found, flow.status.pretty))
    }

    @Composable
    private fun Existing(flow: InstallerFlow, choose: (InstallerAction) -> Unit) {
        val status = flow.status
        val newest = status.newestVersion
        if (status.upToDate) Title(stringOf(R.string.installer_current_title), stringOf(R.string.installer_current_text))
        else Title(stringOf(R.string.installer_update_title), stringOf(R.string.installer_update_text))
        Row(horizontalArrangement = Arrangement.spacedBy(20.px)) {
            Version(stringOf(R.string.installer_installed), status.installedVersion, highlight = false)
            Version(stringOf(R.string.installer_newest), newest, highlight = !status.upToDate)
        }
        Spacer(Modifier.height(28.px))
        Column(verticalArrangement = Arrangement.spacedBy(20.px)) {
            for (action in flow.actions) {
                val (icon, title, body) = when (action) {
                    InstallerAction.UPDATE -> Triple(Symbols.DOWNLOAD, newest?.let { stringOf(R.string.installer_action_update, it) } ?: stringOf(R.string.installer_action_update_newest),
                        stringOf(R.string.installer_action_update_text))
                    InstallerAction.REPAIR -> Triple(Symbols.REFRESH, stringOf(R.string.installer_action_repair), stringOf(R.string.installer_action_repair_text))
                    InstallerAction.REMOVE -> Triple(Symbols.DELETE, stringOf(R.string.installer_action_remove), stringOf(R.string.installer_action_remove_text))
                }
                Choice(icon, title, body, selected = flow.action == action, tag = if (action == InstallerAction.UPDATE) stringOf(R.string.installer_recommended) else null) { choose(action) }
            }
        }
    }

    @Composable
    private fun Package(flow: InstallerFlow, choose: (InstallKind) -> Unit) {
        Title(stringOf(R.string.installer_package_title), stringOf(R.string.installer_package_text))
        Column(verticalArrangement = Arrangement.spacedBy(20.px)) {
            for (kind in flow.kinds) {
                val (icon, title, body) = when (kind) {
                    InstallKind.STANDARD -> Triple(Symbols.DESKTOP_APP, stringOf(R.string.installer_package_standard), stringOf(R.string.installer_package_standard_text))
                    InstallKind.FLATPAK -> Triple(Symbols.SPARKLE, stringOf(R.string.installer_package_flatpak), stringOf(R.string.installer_package_flatpak_text))
                    InstallKind.ARCH -> Triple(Symbols.KEY, stringOf(R.string.installer_package_arch), stringOf(R.string.installer_package_arch_text))
                }
                Choice(icon, title, body, selected = flow.kind == kind, tag = if (kind == InstallKind.STANDARD) stringOf(R.string.installer_recommended) else null) { choose(kind) }
            }
        }
    }

    @Composable
    private fun Extras(flow: InstallerFlow) {
        Title(stringOf(R.string.installer_extras_title), stringOf(R.string.installer_extras_text))
        Column(verticalArrangement = Arrangement.spacedBy(16.px)) {
            if (flow.status.steam) Option(Symbols.STEAM, stringOf(R.string.installer_extra_steam), stringOf(R.string.installer_extra_steam_text), flow.steam) { flow.steam = !flow.steam }
            if (flow.offersKishi) Option(Symbols.USB, stringOf(R.string.installer_extra_kishi), stringOf(R.string.installer_extra_kishi_text), flow.kishi) { flow.kishi = !flow.kishi }
        }
    }

    @Composable
    private fun Progress(flow: InstallerFlow, percent: Int, steps: List<String>) {
        val title = when {
            flow.removing -> R.string.installer_progress_remove
            !flow.existing -> R.string.installer_progress_install
            flow.action == InstallerAction.REPAIR -> R.string.installer_progress_repair
            else -> R.string.installer_progress_update
        }
        Title(stringOf(title), stringOf(R.string.installer_percent, percent))
        ProgressTrack(percent / 100f, Modifier.fillMaxWidth())
        Spacer(Modifier.height(32.px))
        val colors = LocalDelosColors.current
        Column(verticalArrangement = Arrangement.spacedBy(18.px)) {
            steps.forEachIndexed { index, step ->
                val now = index == steps.lastIndex
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.px)) {
                    if (now) Spinner(34f) else Symbol(Symbols.CHECK_CIRCLE, 34.tpx, colors.accent2)
                    BasicText(step, style = TextStyle(if (now) colors.text else colors.text2, fontFamily = Figtree, fontSize = 28.tpx))
                }
            }
        }
    }

    @Composable
    private fun Done(flow: InstallerFlow, notes: List<String>) {
        val colors = LocalDelosColors.current
        Symbol(Symbols.CHECK_CIRCLE, 120.tpx, colors.accent2, filled = true)
        Spacer(Modifier.height(16.px))
        if (flow.removing) {
            Title(stringOf(R.string.installer_removed_title), stringOf(R.string.installer_removed_text))
        } else {
            val sub = when {
                flow.existing -> stringOf(R.string.installer_done_kept)
                flow.steam && flow.status.steam -> stringOf(R.string.installer_done_text_steam)
                else -> stringOf(R.string.installer_done_text)
            }
            Title(flow.status.newestVersion?.let { stringOf(R.string.installer_done_title, it) } ?: stringOf(R.string.installer_done_title_newest), sub)
            Note(Symbols.INFO, stringOf(R.string.installer_done_updates))
        }
        notes.forEach { Spacer(Modifier.height(16.px)); Note(Symbols.WARNING, it) }
    }

    @Composable
    private fun Failed(flow: InstallerFlow, detail: String?) {
        Title(stringOf(if (flow.removing) R.string.installer_error_remove_title else R.string.installer_error_title), stringOf(R.string.installer_error_text))
        if (detail != null) Note(Symbols.ERROR, detail, error = true)
    }

    // ---- Parts ---------------------------------------------------------------------------------------------------------------

    @Composable
    private fun Version(label: String, version: String?, highlight: Boolean) {
        val colors = LocalDelosColors.current
        val shape = RoundedCornerShape(24.px)
        Column(Modifier.clip(shape).background(colors.surface).border(1.dp, colors.line, shape).padding(horizontal = 24.px, vertical = 16.px)) {
            BasicText(label, style = TextStyle(colors.text2, fontFamily = Figtree, fontSize = 26.tpx))
            BasicText(version?.let { stringOf(R.string.installer_version, it) } ?: stringOf(R.string.installer_version_unknown),
                style = TextStyle(if (highlight) colors.accent else colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 30.tpx))
        }
    }

    /** A choice card (update / repair / remove, the package): the selected one has the gold line; Enter or a click selects it. */
    @Composable
    private fun Choice(icon: String, title: String, body: String, selected: Boolean, tag: String?, onClick: () -> Unit) {
        val colors = LocalDelosColors.current
        val shape = RoundedCornerShape(28.px)
        // The app's focus (ring, glow; the mouse moves it), so only one element ever looks focused
        Row(
            Modifier.fillMaxWidth().focusEffects(onClick = onClick, corner = 28f, focusScale = 1.015f, glow = CARD_GLOW).clip(shape)
                .background(if (selected) lerpColor(colors.surface, colors.accent, .10f) else colors.surface)
                .border(1.dp, if (selected) colors.accent else colors.line, shape)
                .padding(horizontal = 28.px, vertical = 24.px),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.px),
        ) {
            Symbol(icon, 48.tpx, colors.accent2, filled = selected)
            Column(Modifier.weight(1f)) {
                BasicText(title, style = TextStyle(colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 30.tpx))
                BasicText(body, style = TextStyle(colors.text2, fontFamily = Figtree, fontSize = 26.tpx, lineHeight = 1.35.em))
            }
            if (tag != null) {
                BasicText(tag.uppercase(), Modifier.clip(CircleShape).background(colors.accent).padding(horizontal = 16.px, vertical = 6.px),
                    style = TextStyle(colors.onAccent, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 21.tpx, letterSpacing = .05.em))
            }
        }
    }

    /** An extra with the DELOS switch; Enter, Space or a click turns it. */
    @Composable
    private fun Option(icon: String, title: String, body: String, on: Boolean, toggle: () -> Unit) {
        val colors = LocalDelosColors.current
        val shape = RoundedCornerShape(24.px)
        Row(
            Modifier.fillMaxWidth().focusEffects(onClick = toggle, corner = 24f, focusScale = 1.015f, glow = CARD_GLOW).clip(shape).background(colors.surface)
                .border(1.dp, colors.line, shape)
                .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown && it.key == Key.Spacebar) { toggle(); true } else false }
                .padding(horizontal = 28.px, vertical = 20.px),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.px),
        ) {
            Symbol(icon, 44.tpx, colors.accent2)
            Column(Modifier.weight(1f)) {
                BasicText(title, style = TextStyle(colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 29.tpx))
                BasicText(body, style = TextStyle(colors.text2, fontFamily = Figtree, fontSize = 25.tpx, lineHeight = 1.35.em))
            }
            Switch(on)
        }
    }

    @Composable
    private fun Note(icon: String, text: String, error: Boolean = false) {
        val colors = LocalDelosColors.current
        val shape = RoundedCornerShape(24.px)
        Row(
            Modifier.fillMaxWidth().clip(shape).background(colors.surface).border(1.dp, if (error) Color(0x73E5484D) else colors.line, shape)
                .padding(horizontal = 24.px, vertical = 20.px),
            horizontalArrangement = Arrangement.spacedBy(20.px),
        ) {
            Symbol(icon, 36.tpx, if (error) Color(0xFFFF8A8A) else colors.accent2)
            BasicText(text, style = TextStyle(colors.text2, fontFamily = Figtree, fontSize = 26.tpx, lineHeight = 1.4.em))
        }
    }

    /** The step dots and the page's buttons: Quit or Back at the start, the main action at the end. */
    @Composable
    private fun Footer(
        flow: InstallerFlow, page: InstallerPage, cancellable: Boolean, main: FocusRequester,
        onBack: () -> Unit, onNext: () -> Unit, onCancel: () -> Unit, onRetry: () -> Unit, onOpen: () -> Unit, onClose: () -> Unit,
    ) {
        val colors = LocalDelosColors.current
        val focus = LocalFocusManager.current
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
        Row(
            Modifier.fillMaxWidth().background(colors.bg.copy(alpha = .72f)).padding(horizontal = 44.px, vertical = 28.px)
                .onPreviewKeyEvent {
                    if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (it.key) {
                        Key.DirectionLeft -> focus.moveFocus(FocusDirection.Left)
                        Key.DirectionRight -> focus.moveFocus(FocusDirection.Right)
                        Key.DirectionUp -> focus.moveFocus(FocusDirection.Up)
                        else -> false
                    }
                },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.px),
        ) {
            val dots = flow.pages
            val at = dots.indexOf(if (page == InstallerPage.ERROR) InstallerPage.PROGRESS else page)
            Row(horizontalArrangement = Arrangement.spacedBy(12.px), verticalAlignment = Alignment.CenterVertically) {
                dots.indices.forEach { i ->
                    val now = i == at
                    Box(Modifier.size(width = if (now) 52.px else 14.px, height = 14.px).clip(CircleShape)
                        .background(when { now -> colors.accent; i < at || page == InstallerPage.DONE -> colors.accent2.copy(alpha = .8f); else -> colors.text3.copy(alpha = .45f) }))
                }
            }
            Spacer(Modifier.weight(1f))
            // The buttons breathe apart around the focused one (docs/DESIGN_SYSTEM.md, "Breathing row")
            FocusRow(FocusSpacing.PILL, gap = 24f, anchor = BreathAnchor.END) { when (page) {
                InstallerPage.WELCOME, InstallerPage.EXISTING -> {
                    PillButton(stringOf(R.string.installer_quit), null, onClose, compact = true)
                    val (label, icon) = when {
                        page == InstallerPage.WELCOME -> R.string.installer_next to Symbols.ARROW_FORWARD
                        flow.action == InstallerAction.UPDATE -> R.string.installer_update to Symbols.DOWNLOAD
                        flow.action == InstallerAction.REPAIR -> R.string.installer_repair to Symbols.REFRESH
                        else -> R.string.installer_remove to Symbols.DELETE
                    }
                    PillButton(stringOf(label), icon, onNext, Modifier.focusRequester(main), primary = true, compact = true)
                }
                InstallerPage.PACKAGE, InstallerPage.EXTRAS -> {
                    PillButton(stringOf(R.string.installer_back), Symbols.ARROW_BACK, onBack, compact = true)
                    val last = flow.next(page) == null
                    PillButton(stringOf(if (last) R.string.installer_install else R.string.installer_next), if (last) Symbols.DOWNLOAD else Symbols.ARROW_FORWARD,
                        onNext, Modifier.focusRequester(main), primary = true, compact = true)
                }
                InstallerPage.PROGRESS -> if (cancellable) PillButton(stringOf(R.string.installer_cancel), null, onCancel, Modifier.focusRequester(main), compact = true)
                InstallerPage.DONE -> {
                    if (flow.removing) PillButton(stringOf(R.string.installer_close), null, onClose, Modifier.focusRequester(main), primary = true, compact = true)
                    else {
                        PillButton(stringOf(R.string.installer_close), null, onClose, compact = true)
                        PillButton(stringOf(R.string.installer_open), Symbols.PLAY_ARROW, onOpen, Modifier.focusRequester(main), primary = true, compact = true)
                    }
                }
                InstallerPage.ERROR -> {
                    PillButton(stringOf(R.string.installer_close), null, onClose, compact = true)
                    PillButton(stringOf(R.string.installer_retry), Symbols.REFRESH, onRetry, Modifier.focusRequester(main), primary = true, compact = true)
                }
            } }
        }
        // The main action takes the focus whenever the page changes, so Enter goes on
        LaunchedEffect(page) { runCatching { main.requestFocus() } }
    }

    @Composable
    private fun stringOf(id: Int, vararg args: Any): String = LocalShellText.current.getString(id, *args)

    /**
     * A mouse that moves off the focused element takes the focus with it (owner, 2026-12-18): in this desktop window the focus marks
     * what the pointer is on, so nothing stays highlighted under no pointer. Judged on the whole window from the pointer's own moves
     * and the focused element's bounds ([com.limelight.shell.FocusTracker.bounds]), not from an element's Exit: a breathing row or a
     * growing card moves an element away from a resting pointer, which is no leave (it parked the focus and took it again, with a
     * second cue). The focus moves to an invisible node ([park]); clearing it lets the window hand it to the first element again.
     */
    private fun Modifier.focusLeavesWithPointer(tracker: com.limelight.shell.FocusTracker, parked: () -> Boolean): Modifier = pointerInput(tracker) {
        var last: androidx.compose.ui.geometry.Offset? = null
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Final)
                val change = event.changes.firstOrNull() ?: continue
                if (!PointerFocus.hovers(change.type) || change.pressed) continue
                val left = when (event.type) {
                    PointerEventType.Exit -> true
                    PointerEventType.Move -> change.position != last && tracker.bounds()?.contains(change.position) == false
                    else -> false
                }
                last = change.position
                if (left && !parked()) runCatching { park.requestFocus() }
            }
        }
    }

    private fun lerpColor(a: Color, b: Color, f: Float) = androidx.compose.ui.graphics.lerp(a, b, f)
}
