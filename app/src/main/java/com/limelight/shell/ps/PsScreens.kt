package com.limelight.shell.ps

import com.limelight.shell.ui.BreathingPair
import com.limelight.shell.ui.GlassRole
import com.limelight.shell.ui.breathingItem
import com.limelight.shell.ui.breathingSpace
import com.limelight.shell.ui.onStatusBarLine
import com.limelight.shell.ui.FocusBreath
import com.limelight.shell.platform.shellKeyEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.runtime.saveable.rememberSaveable
import com.limelight.shell.ui.CheckOption
import com.limelight.shell.ui.EaseOut
import androidx.compose.animation.core.tween
import com.limelight.shell.ui.Motion
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import com.limelight.shell.screens.StartFocus
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.R
import com.limelight.ps.PsAccountId
import com.limelight.ps.PsDiscovery
import com.limelight.ps.PsHost
import com.limelight.ps.PsRegistrationClient
import com.limelight.ps.PsRoutes
import com.limelight.shell.ContextMenu
import com.limelight.shell.LocalShell
import com.limelight.shell.ToastAction
import com.limelight.shell.MenuItem
import com.limelight.shell.Screen
import com.limelight.shell.ui.CenterColumn
import com.limelight.shell.ui.CircleItem
import com.limelight.shell.ui.Circles
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.compact
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.FocusGap
import com.limelight.shell.ui.FocusRow
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.stageUnit
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.onSizeChanged
import com.limelight.shell.ui.Heading
import com.limelight.shell.ui.InitialFocus
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.compactScale
import com.limelight.shell.ui.OnlineGreen
import com.limelight.shell.ui.PillButton
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.popEntrance
import com.limelight.shell.ui.staggerEntrance
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.focusEffects
import com.limelight.shell.screens.LetterPicker
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.glassHalo
import com.limelight.shell.ui.glassPanel
import com.limelight.shell.ui.px
import com.limelight.shell.ui.textResources
import com.limelight.shell.ui.tpx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetAddress
import com.limelight.shell.ui.contentAreaPadding
import com.limelight.shell.ui.contentArea
import com.limelight.shell.ui.fadeEdges
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints

/**
 * The PlayStation pairing flow (prototype F, variant A's three steps), and [InternetSignIn]: internet play's sign-in from the
 * PlayStation settings, the same sign-in screen without the steps, so every PSN sign-in in DELOS opens the same way.
 */
sealed interface PsPairStep {
    data object Find : PsPairStep
    data class SignIn(val host: PsHost) : PsPairStep
    data class Pin(val host: PsHost, val accountId: String) : PsPairStep
    data class Done(val name: String, val consoleId: String) : PsPairStep
    data object InternetSignIn : PsPairStep
}

/**
 * `PC | PlayStation` at the top of the start screen (prototype F, from variant B): the Settings tab row itself, with its L1 / R1 badges
 * at the sides and its gliding selection plate, centred on the stage at [y]. L1 / R1 switch too (the shell's shoulder hook).
 * [onBar]: [y] is on the status bar's line, so the row stays between the bar's clusters ([com.limelight.shell.ui.LocalStatusBarEdges]) with
 * the navigation's air ([com.limelight.shell.ui.StatusBarLayout.MIN_GAP], zoomed with the bar): centred while that leaves it, else in the
 * middle of the room (a desktop window's buttons beside the clock make the right cluster wider). Where the whole row is wider than that
 * room (the smallest stages' header), the tab that is not selected shows its icon alone ([com.limelight.shell.screens.TabPill]'s
 * `collapse`), never a scrolling switch.
 */
@Composable
fun PsModeSwitch(playStation: Boolean, onPick: (Boolean) -> Unit, y: Float, onBar: Boolean = false) {
    val stage = com.limelight.shell.ui.LocalStage.current
    val edges = com.limelight.shell.ui.LocalStatusBarEdges.current?.takeIf { onBar && it.leftEndPx >= 0 && it.rightStartPx >= 0 }
    val k = stage.dpPerPx * LocalDensity.current.density
    val gap = com.limelight.shell.ui.StatusBarLayout.MIN_GAP * com.limelight.shell.ui.BarZoom.factor
    val pcLabel = stringResource(R.string.ps_mode_pc)
    val psLabel = stringResource(R.string.ps_mode_playstation)
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val pcStyle = androidx.compose.ui.text.TextStyle(fontFamily = com.limelight.shell.ui.Figtree,
        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = com.limelight.shell.screens.SettingsLayout.TAB_LABEL.tpx)
    val shoulderStyle = androidx.compose.ui.text.TextStyle(fontFamily = com.limelight.shell.ui.Figtree,
        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, fontSize = com.limelight.shell.screens.SettingsLayout.TAB_SHOULDER.tpx)
    val collapse = edges != null && run {
        fun width(text: String, style: androidx.compose.ui.text.TextStyle) = measurer.measure(text, style).size.width / k
        PsSwitchWidth.row(
            width(pcLabel, pcStyle), width(psLabel, pcStyle),
            // The wider of the two badges as they are named now (the badges follow the controller: LB / RB, L1 / R1, [ / ])
            listOf(com.limelight.shell.ui.GlyphRole.LEFT_SHOULDER, com.limelight.shell.ui.GlyphRole.RIGHT_SHOULDER).maxOf { role ->
                width(com.limelight.shell.screens.shoulderBadgeText(role) ?: "", shoulderStyle)
            },
        ) > edges.rightStartPx / k - edges.leftEndPx / k - 2f * gap
    }
    // One call for both cases: the row keeps its state when the bar's edges come in (the bar is laid out after the screen)
    com.limelight.shell.screens.TabRow(
        y, com.limelight.shell.screens.SettingsLayout.TABS_HEIGHT.px,
        left = if (edges != null) edges.leftEndPx / k + gap else 0f,
        right = if (edges != null) edges.rightStartPx / k - gap else stage.stageWidth,
        between = edges != null,
    ) {
        // Like every tab row, the tabs are switched with L1 / R1, a tap or a click, and are never a D-pad or keyboard focus stop (except on
        // a TV, [com.limelight.shell.screens.TabPill]): Up from the start circles keeps the focus on the circles. They keep their clicks
        // under a desktop window's drag area
        com.limelight.shell.screens.ShoulderLabel(com.limelight.shell.ui.GlyphRole.LEFT_SHOULDER)
        com.limelight.shell.screens.TabPill(Symbols.DESKTOP_WINDOWS, pcLabel, !playStation,
            Modifier.onStatusBarLine().padding(horizontal = PsSwitchWidth.TAB_SIDE.px), collapse = collapse, changeCue = null) { onPick(false) }
        com.limelight.shell.screens.TabPill(Symbols.PLAYSTATION_MARK, psLabel, playStation,
            Modifier.onStatusBarLine().padding(horizontal = PsSwitchWidth.TAB_SIDE.px), collapse = collapse, changeCue = null) { onPick(true) }
        com.limelight.shell.screens.ShoulderLabel(com.limelight.shell.ui.GlyphRole.RIGHT_SHOULDER)
    }
}

/**
 * The visible width of the start screen's `PC | PlayStation` switch with both labels shown (stage px): the L1 and R1 badges (their 14 px
 * padding, 1 px border and their [com.limelight.shell.screens.SHOULDER_OUTSET] toward the tabs) and two tabs (5 px outside, 25 px
 * padding, a [com.limelight.shell.screens.SettingsLayout.TAB_ICON] glyph, 14 apart from the label), from the measured label widths.
 */
internal object PsSwitchWidth {
    /** The room outside each side of a tab. */
    const val TAB_SIDE = 5f

    fun row(pc: Float, playStation: Float, shoulder: Float): Float {
        val badge = 2f * 14f + 2f + shoulder
        fun tab(label: Float) = 2f * TAB_SIDE + 2f * 25f + com.limelight.shell.screens.SettingsLayout.TAB_ICON + 14f + label
        return 2f * badge + 2f * com.limelight.shell.screens.SHOULDER_OUTSET + tab(pc) + tab(playStation)
    }
}

/**
 * The PlayStation side's texts for the start screen's fit ([com.limelight.shell.screens.StartColumn]): the paired consoles and "Add
 * console", the heading's note and internet play's state line (while a PS5 is paired, owner 2026-12-12), the settings pill and the notice.
 */
@Composable
internal fun psStartSide(): com.limelight.shell.screens.StartSide {
    val context = LocalContext.current
    val store = remember { PsConsoleStore.get(context) }
    val consoles by store.consoles.collectAsStateWithLifecycle()
    val internetPlay = PsRoutes.internet?.takeIf { PsInternetIndicator.shown(consoles) }
    return com.limelight.shell.screens.StartSide(
        sub = stringResource(if (consoles.isEmpty()) R.string.ps_start_pair_note else R.string.ps_start_choose_note),
        // The model comes from the console's target, never a fixed one (#180): the names are not translated
        items = consoles.map { c -> com.limelight.shell.screens.StartItem(c.name, stringResource(R.string.ps_console_meta, if (c.console.target.ps5) "PS5" else "PS4")) } + // l10n-ignore
            com.limelight.shell.screens.StartItem(stringResource(R.string.ps_pair_new), stringResource(R.string.ps_pair_new_meta)),
        pill = stringResource(R.string.ps_settings_title),
        notice = stringResource(R.string.ps_notice),
        status = internetPlay?.let { play -> { PsInternetLine(play) } },
    )
}

/**
 * The PlayStation world of the start screen: the paired consoles in circles and "Add console", under [title]. [sides] are both sides'
 * texts (the last is this side's, [psStartSide]): the column takes the layout both fit in.
 */
@Composable
internal fun PsStartContent(title: String, sides: List<com.limelight.shell.screens.StartSide>, requestFocus: Boolean = true) {
    val context = LocalContext.current
    val shell = LocalShell.current
    val res = textResources()
    val store = remember { PsConsoleStore.get(context) }
    val tracker = com.limelight.shell.LocalFocusTracker.current
    val feedback = com.limelight.shell.ui.LocalFeedback.current
    // The same rename dialog as a PC's: the name is used in DELOS only; empty goes back to the console's own name
    fun rename(c: PsConsole) {
        feedback.play(Cue.OPEN)
        shell.openLayer(com.limelight.shell.Layer.Dialog(com.limelight.shell.DialogSpec(
            res.getString(R.string.ps_rename_title),
            res.getString(R.string.ps_rename_note, c.console.nickname ?: c.name),
            listOf(com.limelight.shell.DialogField(Symbols.EDIT, initial = c.name, maxLength = 24)),
            res.getString(R.string.devices_rename_action),
        ) { (name) ->
            store.rename(c.id, name)
            feedback.play(Cue.SELECT)
            shell.showToast(res.getString(R.string.devices_rename_done_toast, name.trim().ifEmpty { c.console.nickname ?: c.name }), Symbols.CHECK_CIRCLE)
            true
        }), tracker)
    }
    val consoles by store.consoles.collectAsStateWithLifecycle()
    // Faster start (F6): the paired consoles are searched for while this screen shows, so a tap skips the search
    LaunchedEffect(consoles.map { it.id }) {
        withContext(Dispatchers.IO) { for (c in consoles) prefetchPsStream(context, c.id) }
    }
    val first = remember { FocusRequester() }
    // The first circle from the left, or back where the user was (StartFocus, owner 2026-12-06)
    val focusKey = StartFocus.console?.takeIf { key -> key == StartFocus.ADD || key == StartFocus.SETTINGS || consoles.any { it.id == key } }
        ?: consoles.firstOrNull()?.id ?: StartFocus.ADD
    if (requestFocus) {
        InitialFocus(first, focusKey)
        com.limelight.shell.ui.RestoresScreenFocus(first)
    }
    // Kept when this side goes, not while the consoles load (as the PC side)
    val lastFocus = remember { mutableStateOf<String?>(null) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { lastFocus.value?.let { StartFocus.console = it } } }
    // The console the focus is on, for the companion screen; both sides exist while the start screen is swiped, the active one publishes
    var focused by remember { mutableStateOf<String?>(null) }
    val active by PsMode.active.collectAsStateWithLifecycle()
    com.limelight.shell.companion.PublishCompanionConsole(consoles.firstOrNull { it.id == focused && active }, adding = active && focused == StartFocus.ADD, PsRoutes.internet,
        onPlay = { startPsStream(context, it.id, it.name, feedback) }, onRename = ::rename)
    // Internet play's state at a glance under the heading (owner, 2026-12-12), while a PS5 is paired
    val side = sides.last()
    com.limelight.shell.screens.StartColumn(title, sides, heading = { plan ->
        com.limelight.shell.screens.StartHeading(title, side.sub, status = side.status, statusRoom = plan.fit.statusRoom)
    }, circles = { plan ->
        Circles(beside = plan.fit.side.takeIf { plan.fit.beside }) {
            consoles.forEachIndexed { i, c ->
                CircleItem(
                    if (c.console.target.ps5) Symbols.CONSOLE_PS5 else Symbols.CONSOLE_PS4, c.name,
                    onClick = { startPsStream(context, c.id, c.name, feedback) },
                    modifier = if (c.id == focusKey) Modifier.focusRequester(first) else Modifier,
                    onFocused = { focused = c.id; lastFocus.value = c.id; shell.startFocus = c.id },
                    meta = side.items.getOrNull(i)?.meta,
                    big = true, selected = i == 0, width = plan.item, scale = plan.scale, beside = plan.fit.beside,
                    contextMenu = ContextMenu(c.name, below = true, items = listOf(
                        MenuItem(Symbols.EDIT, res.getString(R.string.devices_menu_rename)) { rename(c) },
                        MenuItem(Symbols.CLOSE, res.getString(R.string.ps_console_remove)) {
                            store.remove(c.id)?.let { undo ->
                                // Internet play forgets the console's PSN id, and its sign-in with the last PlayStation
                                PsRoutes.internet?.consoleRemoved(context, c.id, store.consoles.value)
                                shell.showToast(res.getString(R.string.ps_console_removed, c.name), Symbols.CHECK_CIRCLE,
                                    ToastAction(res.getString(R.string.profile_undo), undo))
                            }
                        },
                    )),
                )
            }
            val add = side.items.last()
            CircleItem(
                Symbols.ADD_DEVICE, add.label, { shell.navigate(Screen.PairPs(PsPairStep.Find, back = Screen.Start)) },
                modifier = if (focusKey == StartFocus.ADD) Modifier.focusRequester(first) else Modifier,
                meta = add.meta, big = true, width = plan.item, scale = plan.scale, beside = plan.fit.beside,
                onFocused = { focused = StartFocus.ADD; lastFocus.value = StartFocus.ADD; shell.startFocus = StartFocus.ADD },
            )
        }
    }, pill = { plan ->
        // Under the circles, centred: Down from a console reaches it. The trademark and non-affiliation notice (docs/THIRD_PARTY.md,
        // section 7) is the quiet text under it or beside it (StartPill)
        com.limelight.shell.screens.StartPill(side.notice, plan) {
            PillButton(side.pill, Symbols.SETTINGS, { shell.openLayer(com.limelight.shell.Layer.PsModel, tracker) },
                Modifier.popEntrance().then(if (focusKey == StartFocus.SETTINGS) Modifier.focusRequester(first) else Modifier)
                    .onFocusChanged { if (it.isFocused) { focused = null; lastFocus.value = StartFocus.SETTINGS; shell.startFocus = StartFocus.SETTINGS } })
        }
    })
}

/**
 * Opens the stream window of console [consoleId] as a PC game does (Shell's launch): the stream runs in its own task, where the
 * system slides a new window in from the side; a scale-up from the whole screen fades it in over this one instead. Also Try again
 * after a failed PlayStation stream. [resumed]: the return into a session kept in the background, which shows no tunnel.
 * [feedback] plays the stream start cue (null: silent, a parked session coming back on its own).
 */
internal fun startPsStream(context: com.limelight.shell.platform.Context, consoleId: String, name: String, feedback: com.limelight.shell.ui.Feedback?, resumed: Boolean = false) {
    launchPsStream(context, consoleId, name, feedback, resumed)
}

/**
 * The three-step progress line of the pairing flow (variant A). [mini]: the compact line of the PIN step's compact layouts (done steps
 * as ✓ discs, only the current one labelled, 14 apart).
 */
@Composable
private fun Steps(current: Int, mini: Boolean = false) {
    val colors = LocalDelosColors.current
    Row(horizontalArrangement = Arrangement.spacedBy((if (mini) 14 else 28).px), verticalAlignment = Alignment.CenterVertically) {
        listOf(R.string.ps_step_find, R.string.ps_step_sign_in, R.string.ps_step_pin).forEachIndexed { i, label ->
            val n = i + 1
            val on = n == current
            val done = n < current
            Row(horizontalArrangement = Arrangement.spacedBy(12.px), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(42.px).then(if (on) Modifier.glassHalo(CircleShape) else Modifier).clip(CircleShape).then(if (on) Modifier.glass(GlassRole.BADGE, colors.accent, CircleShape) else Modifier).border(1.5.px, if (on) colors.accent else colors.line, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(if (done) "✓" else n.toString(), style = TextStyle(color = if (on) colors.onAccent else if (done) colors.accent2Text else colors.text3, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 21.tpx))
                }
                if (!mini || on) BasicText(stringResource(label), style = TextStyle(color = if (on) colors.text else if (done) colors.accent2Text else colors.text3, fontFamily = Figtree, fontSize = 23.tpx))
            }
        }
    }
}

/** Pairing a PlayStation: find the console, sign in to PSN once, enter the PIN from the TV. */
@Composable
fun PsPairScreen(screen: Screen.PairPs) {
    LaunchedEffect(Unit) { PsMode.set(true) }
    when (val step = screen.step) {
        PsPairStep.Find -> FindStep(screen)
        is PsPairStep.SignIn -> SignInStep(screen, step)
        is PsPairStep.Pin -> PinStep(screen, step)
        PsPairStep.InternetSignIn -> InternetSignInStep(screen)
        is PsPairStep.Done -> DoneStep(step)
    }
}

@Composable
private fun FindStep(screen: Screen.PairPs) {
    val shell = LocalShell.current
    val context = LocalContext.current
    var hosts by remember { mutableStateOf<List<PsHost>?>(null) }
    var round by remember { mutableStateOf(0) }
    LaunchedEffect(round) {
        hosts = null
        val preview = PsPairPreview.search
        hosts = if (preview != null) preview()
            else withContext(Dispatchers.IO) { runCatching { PsDiscovery.search(InetAddress.getByName("255.255.255.255"), 2500) }.getOrDefault(emptyList()) }
    }
    val first = remember { FocusRequester() }
    InitialFocus(first, hosts?.size)
    val pick = { host: PsHost -> shell.navigate(Screen.PairPs(PsPairStep.SignIn(host), back = screen)) }
    var focused by remember { mutableStateOf<PsHost?>(null) }
    com.limelight.shell.companion.PublishCompanionConsoleFind(hosts, focused, onPick = pick, onSearch = { round++ })
    CenterColumn(gap = 44f) {
        // Smaller before scrolling (L12): where the column overflows (a phone in landscape) the circles take their normal size and the
        // step line sits close over the heading instead of a whole gap above it; where even that overflows (a small 3:2 screen) the step
        // line steps out, the heading says the step
        val variant = findVariant(com.limelight.shell.ui.LocalCenterShrink.current?.amount ?: 0f, LocalStage.current.compactScale)
        val big = variant == FindVariant.FULL
        val steps = variant != FindVariant.NO_STEPS
        val heading = @Composable {
            Heading(
                stringResource(R.string.ps_find_title),
                stringResource(when { hosts == null -> R.string.ps_find_searching; hosts!!.isEmpty() -> R.string.ps_find_none; else -> R.string.ps_find_found }),
            )
        }
        if (big) {
            Steps(1)
            heading()
        } else if (steps) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(FIND_TIGHT_STEPS_GAP.px)) {
                Steps(1)
                heading()
            }
        } else {
            heading()
        }
        Circles {
            hosts.orEmpty().forEachIndexed { i, h ->
                CircleItem(
                    if (h.ps5) Symbols.CONSOLE_PS5 else Symbols.CONSOLE_PS4, h.name ?: h.address.hostAddress.orEmpty(),
                    onClick = { pick(h) },
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                    meta = stringResource(if (h.awake) R.string.ps_find_on else R.string.ps_find_rest),
                    metaDot = if (h.awake) OnlineGreen else null, big = big, pulse = h.awake, onFocused = { focused = h },
                )
            }
            CircleItem(
                Symbols.REFRESH, stringResource(R.string.ps_search_again), { round++ },
                modifier = if (hosts.isNullOrEmpty()) Modifier.focusRequester(first) else Modifier,
                meta = stringResource(R.string.ps_search_meta), big = big, onFocused = { focused = null },
            )
        }
    }
}

/** The find step's step line over its heading in the tight variant (L12), stage pixels. */
private const val FIND_TIGHT_STEPS_GAP = 18f

/** The find step's compact layout variants (L12), from the largest down: the scrolling column is used only after the last. */
internal enum class FindVariant { FULL, TIGHT, NO_STEPS }

/**
 * The find step's variant for a column that overflows its area by [overflow] stage pixels at compact scale [cs]: the full one while it
 * fits; the tight one (normal circles, the step line close over the heading) while the overflow is no more than what it saves; else the
 * one without the step line.
 */
internal fun findVariant(overflow: Float, cs: Float): FindVariant {
    val tightSaving = (com.limelight.shell.ui.CircleRowLayout.BIG_CIRCLE - com.limelight.shell.ui.CircleRowLayout.CIRCLE) * cs +
        maxOf(44f * cs - FIND_TIGHT_STEPS_GAP, 0f)
    return when {
        overflow <= 0f -> FindVariant.FULL
        overflow <= tightSaving -> FindVariant.TIGHT
        else -> FindVariant.NO_STEPS
    }
}

/** Debug screen previews only (`preview_screen pair_ps`): what the Find step's search answers instead of the network (it may never answer). */
internal object PsPairPreview {
    var search: (suspend () -> List<PsHost>)? = null
}

/**
 * Pairing's "Also play over the internet" (owner, 2026-12-12, prototype A in build/pair-internet-proto): one Sony sign-in pairs the
 * console and turns internet play on. The choice binds the sign-in to a client duid ([rememberPsSignIn]'s internet), so it is made on
 * this step, before Sony's page opens; the code of a plain sign-in cannot give the tokens afterwards.
 */
internal object PsPairInternet {
    /** Offered on a platform with internet play, for a PS5 (a PS4 keeps the LAN path), while internet play is off. */
    fun offered(platform: Boolean, ps5: Boolean, internetOn: Boolean): Boolean = platform && ps5 && !internetOn

    /** Whether the sign-in keeps the PSN tokens: internet play is on (the account may change), or the offered box is ticked. */
    fun keepsTokens(internetOn: Boolean, offered: Boolean, ticked: Boolean): Boolean = internetOn || (offered && ticked)

    /** The saved account offered first; none while the box is ticked: only a new sign-in gives the tokens. */
    fun saved(account: String?, offered: Boolean, ticked: Boolean): String? = account.takeUnless { offered && ticked }
}

@Composable
private fun SignInStep(screen: Screen.PairPs, step: PsPairStep.SignIn) {
    val shell = LocalShell.current
    val context = LocalContext.current
    val res = textResources()
    val store = remember { PsConsoleStore.get(context) }
    // With internet play on, the sign-in keeps its PSN tokens again (the account may change)
    val internetPlay = PsRoutes.internet
    val internet = internetPlay?.let { remember { it.on(context) }.collectAsStateWithLifecycle().value } ?: false
    val offered = PsPairInternet.offered(internetPlay != null, step.host.ps5, internet)
    var ticked by rememberSaveable { mutableStateOf(false) }
    val back = screen.back ?: Screen.Start
    SignInPrompt(step = 2, internet = PsPairInternet.keepsTokens(internet, offered, ticked), saved = PsPairInternet.saved(store.accountId, offered, ticked),
        onKeep = { saved -> shell.navigate(Screen.PairPs(PsPairStep.Pin(step.host, saved), back = back)) },
        option = if (!offered) null else ({
            CheckOption(
                ticked, { ticked = !ticked }, stringResource(R.string.ps_pair_internet), stringResource(if (ticked) R.string.ps_pair_internet_on else R.string.ps_pair_internet_off),
                // 64 px under the buttons (the column's 44 and 20 more): the option is not one of them
                Modifier.staggerEntrance().padding(top = 20.px), tag = stringResource(R.string.ps_pair_internet_tag),
            )
        })) { outcome ->
        store.accountId = outcome.id
        // The box asked for internet play: say whether PSN gave a sign-in that can be kept (pairing goes on either way)
        if (offered && ticked) {
            if (outcome.internetKept) shell.showToast(res.getString(R.string.ps_internet_play_on), Symbols.PUBLIC, kind = com.limelight.utils.ToastKind.SUCCESS)
            else shell.showToast(res.getString(R.string.ps_internet_play_not_kept), Symbols.ERROR, kind = com.limelight.utils.ToastKind.ERROR)
        }
        shell.navigate(Screen.PairPs(PsPairStep.Pin(step.host, outcome.id), back = back))
    }
}

/**
 * Internet play's sign-in (PlayStation settings > Network): pairing's sign-in screen, which keeps the PSN tokens; back to the settings
 * with a toast that says whether they were kept. Never the saved account: only a new sign-in gives the tokens.
 */
@Composable
private fun InternetSignInStep(screen: Screen.PairPs) {
    val shell = LocalShell.current
    val context = LocalContext.current
    val res = textResources()
    SignInPrompt(step = null, internet = true, saved = null, onKeep = {}) { outcome ->
        PsConsoleStore.get(context).accountId = outcome.id
        if (outcome.internetKept) shell.showToast(res.getString(R.string.ps_internet_play_on), Symbols.PUBLIC, kind = com.limelight.utils.ToastKind.SUCCESS)
        else shell.showToast(res.getString(R.string.ps_internet_play_not_kept), Symbols.ERROR, kind = com.limelight.utils.ToastKind.ERROR)
        shell.navigate(screen.back ?: Screen.Start)
    }
}

/**
 * The sign-in screen of every PSN sign-in: the title, the note (or the failure) and the button that opens Sony's page in its own
 * full-screen activity, back there returns here (a desktop: the host's own sign-in window, else the browser and the redirect address
 * taken from the clipboard; psSignInNote says which). [step]: pairing's progress line; [saved]: the account kept from an earlier
 * sign-in, offered first (it gives way, and comes back, when it stops or starts being offered); [internet]: the sign-in keeps the PSN
 * tokens for internet play; [option]: under the buttons (pairing's "Also play over the internet").
 */
@Composable
private fun SignInPrompt(
    step: Int?, internet: Boolean, saved: String?, onKeep: (String) -> Unit, option: (@Composable () -> Unit)? = null,
    onAccount: (PsSignInOutcome.Account) -> Unit,
) {
    val res = textResources()
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    InitialFocus(first)
    val signIn = rememberPsSignIn(internet) { outcome ->
        when (outcome) {
            is PsSignInOutcome.Account -> onAccount(outcome)
            is PsSignInOutcome.Failed -> error = res.getString(R.string.ps_sign_in_failed, outcome.message)
            null -> Unit
        }
    }
    com.limelight.shell.companion.PublishCompanionConsoleSignIn(stringResource(psSignInNote), error, onSignIn = { error = null; signIn() }, onKeep = saved?.let { { onKeep(it) } })
    // The account the "Continue" pill shows while it gives way; the pills stand 36 px apart (owner, 2026-12-12: more room)
    var shownSaved by remember { mutableStateOf(saved) }
    if (saved != null) shownSaved = saved
    // The two pills rest 36 apart and breathe apart around the focused one (docs/DESIGN_SYSTEM.md, "Breathing row"); the gap is the Keep
    // pill's end padding, so it gives way with the pill
    val k = stageUnit()
    var keepWidth by remember { mutableFloatStateOf(0f) }
    var signInWidth by remember { mutableFloatStateOf(0f) }
    val keepBreath = remember { FocusBreath() }
    val signInBreath = remember { FocusBreath() }
    CenterColumn(gap = 44f) {
        if (step != null) Steps(step)
        Heading(stringResource(R.string.ps_sign_in_title), error ?: stringResource(psSignInNote))
        Row {
            AnimatedVisibility(
                saved != null,
                enter = fadeIn(tween(Motion.FADE, easing = Motion.Ease)) + expandHorizontally(tween(Motion.FADE, easing = EaseOut), clip = false),
                exit = fadeOut(tween(Motion.EXIT, easing = Motion.Ease)) + shrinkHorizontally(tween(Motion.EXIT, easing = EaseOut), clip = false),
            ) {
                val account = shownSaved
                if (account != null) PillButton(stringResource(R.string.ps_sign_in_keep), Symbols.CHECK, { onKeep(account) },
                    Modifier
                        .breathingSpace(k) { PsPills.signIn(keepWidth, signInWidth).opening(keepBreath.progress, signInBreath.progress) }
                        .padding(end = PsPills.SIGN_IN_GAP.px)
                        .onSizeChanged { keepWidth = it.width / k }
                        .breathingItem(FocusSpacing.PILL, breath = keepBreath)
                        .then(if (saved != null) Modifier.focusRequester(first) else Modifier), primary = true)
            }
            PillButton(stringResource(R.string.ps_sign_in_button), Symbols.PLAYSTATION_MARK, { error = null; signIn() },
                Modifier.onSizeChanged { signInWidth = it.width / k }.breathingItem(FocusSpacing.PILL, breath = signInBreath)
                    .then(if (saved == null) Modifier.focusRequester(first) else Modifier), primary = saved == null)
        }
        option?.invoke()
    }
}

@Composable
private fun PinStep(screen: Screen.PairPs, step: PsPairStep.Pin) {
    val shell = LocalShell.current
    val context = LocalContext.current
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val res = textResources()
    // What is typed, whether it pairs and why it failed ([PinEntry])
    var entry by remember { mutableStateOf(PinEntry()) }
    val pin = entry.pin
    val busy = entry.busy
    val error = entry.error
    val first = remember { FocusRequester() }
    InitialFocus(first)
    com.limelight.shell.companion.PublishCompanionConsoleCode(busy, error)
    val name = step.host.name ?: "PlayStation"
    fun type(digit: Char) { entry = entry.type(digit) }
    fun erase() { entry = entry.erase() }
    // The eighth digit pairs at once (prototype F); a wrong PIN empties the boxes and says why
    LaunchedEffect(pin) {
        if (!entry.complete) return@LaunchedEffect
        val typed = entry.pin
        entry = entry.pairing()
        val account = PsAccountId.fromBase64(step.accountId)
        val result = withContext(Dispatchers.IO) {
            runCatching { PsRegistrationClient.register(step.host.address, PS_PORT, step.host.target, account!!, typed.toInt()) }
        }
        entry = entry.paired()
        result.onSuccess { c ->
            PsConsoleStore.get(context).add(c.nickname ?: name, step.host.address.hostAddress.orEmpty(), c)
            shell.navigate(Screen.PairPs(PsPairStep.Done(c.nickname ?: name, PsHexId.of(c.mac)), back = Screen.Start))
        }.onFailure { entry = entry.failed(res.getString(R.string.ps_pin_failed, it.message ?: "")) }
    }
    val side = if (stage.compact) Compact.SIDE else 120f
    val pinTitle = stringResource(R.string.ps_pin_title)
    val pinNote = stringResource(R.string.ps_pin_note)
    val eyebrow = stringResource(R.string.ps_pin_eyebrow, name).uppercase()
    val line = error ?: stringResource(if (busy) R.string.ps_pin_pairing else R.string.ps_pin_hint)
    val stepLabels = listOf(R.string.ps_step_find, R.string.ps_step_sign_in, R.string.ps_step_pin).map { stringResource(it) }
    val titleStyle = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = (if (stage.compact) 40 else 48).tpx, letterSpacing = (-.01).em)
    val noteStyle = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 26.tpx)
    val lineStyle = TextStyle(color = if (error != null) colors.text else colors.text3, fontFamily = Figtree, fontSize = 22.tpx)
    val eyebrowStyle = TextStyle(color = colors.accent2Text, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 20.tpx, letterSpacing = .08.em)
    val stepStyle = TextStyle(fontFamily = Figtree, fontSize = 23.tpx)
    // The layout (PinStepFit) from the texts as Compose measures them at the content area's width
    val measurer = rememberTextMeasurer()
    val k = LocalDensity.current.density * stage.dpPerPx
    val area = stage.contentArea(ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
    val width = stage.stageWidth - 2 * side - stage.safe.left - stage.safe.right
    val fit = remember(stage, k, pinTitle, pinNote, eyebrow, line, busy, error != null) {
        fun height(text: String, style: TextStyle, w: Float) =
            measurer.measure(text, style, constraints = Constraints(maxWidth = (w * k).toInt().coerceAtLeast(1))).size.height / k
        fun lineWidth(text: String, style: TextStyle) = measurer.measure(text, style, maxLines = 1).size.width / k
        val labels = stepLabels.map { lineWidth(it, stepStyle) }
        pinStepFit(width, area.height, PinTexts(
            stepsWidth = 3 * (PinStepSize.STEP_DISC + 12f) + labels.sum() + 2 * 28f,
            stepsMiniWidth = 3 * PinStepSize.STEP_DISC + 2 * 14f + 12f + labels[2],
            eyebrow = height(eyebrow, eyebrowStyle, width),
            title = { height(pinTitle, titleStyle, it) },
            note = { height(pinNote, noteStyle, it) },
            line = { height(line, lineStyle, it) },
            status = busy || error != null,
        ))
    }
    val host = Modifier.fillMaxSize()
        // The content area (L1–L2) holds the steps, the boxes and the pad, centred between the status bar and the hint bar
        .contentAreaPadding()
        .padding(start = (side + stage.safe.left).px, end = (side + stage.safe.right).px)
        // Digits typed on a keyboard go into the boxes too
        .onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) false
            else entry.key(e.shellKeyEvent.keyCode)?.let { entry = it; true } ?: false
        }
    val clear = { entry = entry.clear() }
    @Composable fun Eyebrow(top: Boolean = true) = BasicText(eyebrow, style = eyebrowStyle, modifier = if (top) Modifier.padding(top = PinStepSize.EYEBROW_TOP.px) else Modifier)
    @Composable fun Title(modifier: Modifier = Modifier) = BasicText(pinTitle, modifier, style = titleStyle)
    @Composable fun Note() = BasicText(pinNote, style = noteStyle)
    @Composable fun Line(modifier: Modifier = Modifier) = BasicText(line, modifier, style = lineStyle)
    when (fit.layout) {
        PinLayout.TODAY -> Row(host, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PinStepSize.TODAY_SPLIT.px)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(PinStepSize.TODAY_GAP.px)) {
                Steps(3)
                Eyebrow()
                Title()
                Note()
                PinBoxes(pin, busy, grid = false)
                Line()
            }
            PinPad(first, ::type, ::erase, clear)
        }
        // One column (prototype B): the text at full width, the boxes in one row, the pad as two rows of six keys
        PinLayout.ONE_COLUMN -> Column(host, verticalArrangement = Arrangement.spacedBy(PinStepSize.ONE_COLUMN_GAP.px, Alignment.CenterVertically)) {
            if (fit.titleBesideSteps) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(PinStepSize.BESIDE_GAP.px), verticalAlignment = Alignment.CenterVertically) {
                    Title(Modifier.weight(1f))
                    Steps(3, mini = true)
                }
            } else {
                Steps(3, mini = true)
                Eyebrow()
                Title()
            }
            Note()
            Row(horizontalArrangement = Arrangement.spacedBy(PinStepSize.BESIDE_GAP.px), verticalAlignment = Alignment.CenterVertically) {
                PinBoxes(pin, busy, grid = false)
                if (fit.lineBeside) Line(Modifier.padding(top = PinStepSize.BOX_TOP.px))
            }
            if (!fit.lineBeside && (busy || error != null)) Line()
            PinPad(first, ::type, ::erase, clear, Modifier.align(Alignment.CenterHorizontally), columns = 6, fit.keyWidth, fit.keyHeight)
        }
        // The pad right, sized to the area; the text scrolls beside it (prototype C), the boxes kept in view
        PinLayout.SCROLL -> Row(host, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PinStepSize.SCROLL_SPLIT.px)) {
            val scroll = rememberScrollState()
            val boxes = remember { BringIntoViewRequester() }
            LaunchedEffect(pin, busy, error) { boxes.bringIntoView() }
            Column(
                Modifier.weight(1f).fillMaxHeight().fadeEdges(stage, scroll, PinStepSize.SCROLL_FADE, PinStepSize.SCROLL_FADE).verticalScroll(scroll)
                    .padding(bottom = PinStepSize.SCROLL_FADE.px),
                verticalArrangement = Arrangement.spacedBy(PinStepSize.SCROLL_GAP.px),
            ) {
                if (!fit.stepsAtEnd) Steps(3, mini = true)
                Title()
                PinBoxes(pin, busy, grid = fit.boxGrid, Modifier.bringIntoViewRequester(boxes))
                Line()
                Note()
                if (fit.stepsAtEnd) Steps(3, mini = true)
                Eyebrow(top = false)
            }
            PinPad(first, ::type, ::erase, clear, columns = 3, keyWidth = fit.keyWidth, keyHeight = fit.keyHeight)
        }
    }
}

/** The eight PIN boxes in two groups of four (one row), or in 2 × 4 ([grid]); the next one to fill is outlined in the accent. */
@Composable
private fun PinBoxes(pin: String, busy: Boolean, grid: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    @Composable fun Digit(i: Int) {
        val shape = RoundedCornerShape(18.px)
        val next = i == pin.length && !busy
        Box(
            Modifier.size(PinStepSize.BOX_W.px, PinStepSize.BOX_H.px).glassHalo(shape).clip(shape).glass(GlassRole.BADGE, colors.surface2, shape).border(if (next) 2.px else 1.px, if (next) colors.accent else colors.line, shape),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(pin.getOrNull(i)?.toString() ?: "–", style = TextStyle(color = if (i < pin.length) colors.text else colors.text3, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 40.tpx, textAlign = TextAlign.Center))
        }
    }
    val gap = Arrangement.spacedBy(PinStepSize.BOX_GAP.px)
    if (grid) {
        Column(modifier.padding(top = PinStepSize.BOX_TOP.px), verticalArrangement = gap) {
            for (row in 0 until 2) Row(horizontalArrangement = gap) { for (i in 0 until 4) Digit(row * 4 + i) }
        }
    } else {
        Row(modifier.padding(top = PinStepSize.BOX_TOP.px), horizontalArrangement = gap, verticalAlignment = Alignment.CenterVertically) {
            for (i in 0 until 8) {
                if (i == 4) Box(Modifier.width(PinStepSize.BOX_GAP.px))
                Digit(i)
            }
        }
    }
}

/**
 * The PIN pad (prototype F): 1–9, then Clear, 0 and erase, in a glass panel ([columns] 3); or two rows of six, 1–5 Clear and 6–0 erase
 * ([columns] 6, the PIN step's one-column layout). Keys [keyWidth] × [keyHeight] (PinStepFit). Every key is a raised tile, lighter than
 * the panel and outlined, so the grid reads at a glance; the two function keys are a step darker. A focused key fills with the accent
 * like the prototype's and keeps the letter picker's inner ring (no growth: the grid is dense). The D-pad moves, A types.
 */
@Composable
private fun PinPad(
    first: FocusRequester, type: (Char) -> Unit, erase: () -> Unit, clear: () -> Unit, modifier: Modifier = Modifier,
    columns: Int = 3, keyWidth: Float = PinKey.WIDTH, keyHeight: Float = PinKey.HEIGHT,
) {
    val colors = LocalDelosColors.current
    val panel = RoundedCornerShape(36.px)
    Column(
        modifier.glassPanel(colors.surface, panel).border(1.px, colors.line, panel).padding(PinKey.PAD.px),
        verticalArrangement = Arrangement.spacedBy(PinKey.KEYS.gap.px),
    ) {
        pinPadKeys(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(PinKey.KEYS.gap.px)) {
                row.forEach { d ->
                    when (d) {
                        'C' -> PinKey(Modifier, clear, Cue.BACK, function = true, keyWidth, keyHeight) { lit -> PinLabel(stringResource(R.string.ps_clear), lit, 26) }
                        '⌫' -> PinKey(Modifier, erase, Cue.BACK, function = true, keyWidth, keyHeight) { lit -> Symbol(Symbols.BACKSPACE, 38.tpx, if (lit) colors.onAccent else colors.text, filled = lit) }
                        else -> PinKey(if (d == '1') Modifier.focusRequester(first) else Modifier, { type(d) }, width = keyWidth, height = keyHeight) { lit -> PinLabel(d.toString(), lit, 42) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PinLabel(text: String, lit: Boolean, size: Int) {
    val colors = LocalDelosColors.current
    BasicText(text, maxLines = 1, style = TextStyle(color = if (lit) colors.onAccent else colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = size.tpx))
}

/** One key of the [PinPad]; [content] gets whether the key is focused. [function]: Clear and erase, a step darker than the digits. */
@Composable
private fun PinKey(
    modifier: Modifier, onClick: () -> Unit, cue: Cue = Cue.SELECT, function: Boolean = false, width: Float = PinKey.WIDTH,
    height: Float = PinKey.HEIGHT, content: @Composable (Boolean) -> Unit,
) {
    val colors = LocalDelosColors.current
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(PinKey.CORNER.px)
    val fill by animateColorAsState(if (focused) colors.accent else if (function) colors.surface2 else colors.surface3, tween(Motion.FADE), label = "pinKey")
    Box(
        modifier.size(width.px, height.px)
            .focusEffects(onClick, corner = PinKey.CORNER, focusScale = LetterPicker.KEY_LOOK.scale, ring = LetterPicker.KEY_RING, glow = null, clickCue = cue, onFocusChange = { focused = it })
            .clip(shape).background(fill).border(1.px, colors.line, shape),
        contentAlignment = Alignment.Center,
    ) { content(focused) }
}

/** The gaps between the PlayStation screens' pills at rest (stage px); both breathe (docs/DESIGN_SYSTEM.md, "Breathing row"). */
internal object PsPills {
    /** Sign-in: Keep (the saved account) and Sign in, the design's 36 (owner, 2026-12-12: more room). */
    const val SIGN_IN_GAP = 36f

    /** Paired: Play now and Back to start, the design's 18; a [FocusRow] rests it at the focus air. */
    const val DONE_GAP = 18f

    /** The sign-in pills, [keep] and [signIn] stage px wide, as a breathing pair. */
    fun signIn(keep: Float, signIn: Float) = BreathingPair(FocusSpacing.PILL, keep, FocusSpacing.PILL, signIn, SIGN_IN_GAP)
}

/** The [PinPad]'s keys and their gap (stage px); the gap follows the focus spacing rule for the letter picker's look. */
internal object PinKey {
    const val WIDTH = 136f
    const val HEIGHT = 92f
    const val CORNER = 18f
    const val PAD = 26f
    val KEYS = FocusGap(LetterPicker.KEY_LOOK, WIDTH, 18f)
}

@Composable
private fun DoneStep(step: PsPairStep.Done) {
    val shell = LocalShell.current
    val context = LocalContext.current
    val feedback = com.limelight.shell.ui.LocalFeedback.current
    val first = remember { FocusRequester() }
    InitialFocus(first)
    val play = {
        shell.navigate(Screen.Start)
        startPsStream(context, step.consoleId, step.name, feedback)
    }
    com.limelight.shell.companion.PublishCompanionConsoleDone(step.name, onPlay = play, onStart = { shell.navigate(Screen.Start) })
    CenterColumn(gap = 48f) {
        Heading(stringResource(R.string.ps_paired_title, step.name), stringResource(R.string.ps_paired_note))
        FocusRow(FocusSpacing.PILL, PsPills.DONE_GAP) {
            PillButton(stringResource(R.string.ps_play_now), Symbols.PLAY_ARROW, play, Modifier.focusRequester(first), primary = true)
            PillButton(stringResource(R.string.ps_back_to_start), Symbols.CHECK, { shell.navigate(Screen.Start) })
        }
    }
}

/** Registration, session init and ctrl always use 9295, whatever discovery's host-request-port says (spec 5.9 (3)). */
internal const val PS_PORT = 9295
