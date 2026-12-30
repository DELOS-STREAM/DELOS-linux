package com.limelight.shell.xbox

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.limelight.R
import com.limelight.shell.ContextMenu
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.LocalShell
import com.limelight.shell.MenuItem
import com.limelight.shell.Screen
import com.limelight.shell.ShellState
import com.limelight.shell.ToastAction
import com.limelight.shell.openConsoleRename
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.stringResource
import com.limelight.shell.screens.StartColumn
import com.limelight.shell.screens.StartFocus
import com.limelight.shell.screens.StartItem
import com.limelight.shell.screens.StartPill
import com.limelight.shell.screens.StartSide
import com.limelight.shell.screens.startNotice
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.ShellSide
import com.limelight.shell.ui.*
import com.limelight.utils.ToastKind
import com.limelight.xbox.XboxAccountState
import com.limelight.xbox.XboxEntry
import com.limelight.xbox.XboxStartContent
import com.limelight.xbox.XboxStartContent.Phase
import com.limelight.xbox.XboxStatus

/** What the XBOX side of the start screen shows now: its [content], the account behind it and the [side]'s texts for the shared column. */
internal class XboxStart(val source: XboxSource, val content: XboxStartContent, val account: XboxAccountState, val player: XboxPlayer?, val side: StartSide) {
    /** The side has two halves, the consoles and the cloud: with the cloud and a signed-in player, whatever is known of his Game Pass. */
    val halves: Boolean get() = content.cloud && account.signedIn == true

    /** The player as the cloud half shows him, which says what is not known yet. */
    val shownPlayer: XboxPlayer get() = player ?: account.player()
}

/** The start screen's XBOX side as it is now. */
@Composable
internal fun rememberXboxStart(): XboxStart {
    val source = rememberXbox()
    val account by source.account.collectAsStateWithLifecycle()
    val kept by source.kept.collectAsStateWithLifecycle()
    val player by source.player.collectAsStateWithLifecycle()
    val content = remember(account, kept) { XboxStartContent.of(account, kept, XBOX_CLOUD_SUPPORTED) }
    val cloud = content.cloud
    val sub = stringResource(when (content.phase) {
        Phase.SETUP -> R.string.xbox_start_setup_note
        Phase.LOADING -> R.string.xbox_start_loading_consoles
        Phase.READY -> if (content.consoles.isEmpty()) R.string.xbox_start_add else R.string.xbox_start_choose
    })
    val add = StartItem(stringResource(R.string.xbox_add_console), stringResource(R.string.xbox_add_meta))
    val items = if (content.phase == Phase.SETUP) listOfNotNull(add, if (cloud) StartItem(stringResource(R.string.xbox_side_cloud), stringResource(R.string.xbox_entry_cloud_meta)) else null)
        else content.consoles.map { StartItem(it.name, it.model, status = consoleStatus(it, account)) } + add
    return XboxStart(source, content, account, player, StartSide(sub, items, stringResource(R.string.xbox_settings_title), startNotice(PlatformSide.XBOX)))
}

/** A console's line ([XboxLine]) as its circle shows it. */
@Composable
internal fun consoleStatus(console: XboxEntry, account: XboxAccountState): CircleStatus {
    val line = XboxLine.of(console, account)
    return CircleStatus(stringResource(line.text), line.icon, filled = line == XboxLine.ASLEEP, dot = if (line.online) OnlineGreen else null,
        color = if (line.warns) StatusColors.warnText(LocalDelosColors.current.dark) else null)
}

/** How strong a console's glyph is: one that sleeps or is off differs from one that is on. */
internal fun glyphAlpha(status: XboxStatus): Float = when (status) {
    XboxStatus.ASLEEP -> .78f
    XboxStatus.OFF, XboxStatus.UNREACHABLE -> .5f
    else -> 1f
}

/** The player asked for a new list ([refreshXbox]); the start screen says when it is there ([XboxRefreshed]). Main thread. */
private var refreshAsked by mutableStateOf(false)

internal fun refreshXbox(source: XboxSource) {
    refreshAsked = true
    source.refresh()
}

/** Says once that the list the player asked for is there; a failure shows on the consoles themselves. */
@Composable
private fun XboxRefreshed(source: XboxSource) {
    val shell = LocalShell.current
    val res = textResources()
    LaunchedEffect(refreshAsked) {
        if (!refreshAsked) return@LaunchedEffect
        // The request starts off the main thread
        withTimeoutOrNull(REFRESH_START_MS) { source.account.first { it.loading } }
        val done = source.account.first { !it.loading }
        refreshAsked = false
        if (done.failure == null && done.signedIn == true) shell.showToast(res.getString(R.string.xbox_refreshed), Symbols.CHECK_CIRCLE, kind = ToastKind.SUCCESS)
    }
}

private const val REFRESH_START_MS = 500L

/** Signs out, says so and offers to take it back. */
internal fun signOutOfXbox(source: XboxSource, shell: ShellState, res: com.limelight.shell.platform.ShellText) {
    val undo = source.signOut()
    StartFocus.xbox = null
    XboxHalves.reset()
    shell.showToast(res.getString(R.string.xbox_signed_out), Symbols.LOGOUT, ToastAction(res.getString(R.string.profile_undo), undo))
}

/**
 * The XBOX side of the start screen under [title]: a switch (L2 / R2, a tap, a swipe along it) between the consoles in circles and the
 * cloud's account ([XboxHalves]; owner, 2026-12-28, prototype `build/xbox-row-proto`, B). It stands on the heights of [sides], the PC and
 * PlayStation sides, and never changes them. Without an account, or without the cloud, there is no switch; without an account the circles
 * are the ways to sign in.
 */
@Composable
internal fun XboxStartContent(title: String, start: XboxStart, sides: List<StartSide>, requestFocus: Boolean) {
    val shell = LocalShell.current
    val res = textResources()
    val context = LocalContext.current
    val feedback = LocalFeedback.current
    val content = start.content
    XboxRefreshed(start.source)
    val first = remember { FocusRequester() }
    val loading = content.phase == Phase.LOADING
    val setup = content.phase == Phase.SETUP
    val cloud = start.halves && XboxHalves.cloud
    val tv = remember(context) { isTvDevice(context) }
    val focus = XboxStartFocus(content, start.halves, cloud, tv)
    // The first element, or back where the player was
    val focusKey = focus.first(StartFocus.xbox, XboxHalves.console)
    var focused by remember { mutableStateOf<String?>(null) }
    if (requestFocus) {
        // Again only where the focused element is gone from both halves, never for the player's own moves: the first focus silences the focus sounds for a while
        InitialFocus(first, content.phase to focus.gone(focused))
        RestoresScreenFocus(first)
    }
    // The element of the line left last: Up from the settings goes back there
    var lastInLine by remember { mutableStateOf<String?>(null) }
    val waiting by rememberUpdatedState(focus.waiting)
    DisposableEffect(Unit) { onDispose { if (!waiting) focused?.let { StartFocus.xbox = it } } }
    fun onFocus(key: String) {
        focused = key
        if (key in focus.circles) XboxHalves.console = key
        if (key !in focus.always) lastInLine = key
        shell.startFocus = if (key == StartFocus.ADD) StartFocus.XBOX_ADD else key
        if (!waiting) StartFocus.xbox = key
    }
    val active = ShellSide.active.collectAsStateWithLifecycle().value == PlatformSide.XBOX
    // Also when the app comes back to the front, from another one or from a stream; behind a stream it asks nobody
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, start.source, active, start.account.signedIn) {
        if (active && start.account.signedIn == true) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { start.source.shown() }
    }
    // The cloud's half says what the account may play, also before its library was ever opened
    LaunchedEffect(lifecycle, active, start.account.signedIn, start.halves && XboxHalves.cloud) {
        if (active && start.account.signedIn == true && start.halves && XboxHalves.cloud) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            XboxWorld.library(context)?.run { glance(); awaitCount() }
        }
    }
    val tracker = LocalFocusTracker.current
    fun rename(console: XboxEntry) = openConsoleRename(shell, tracker, res, feedback, console.name, console.console.given) { start.source.rename(console.id, it) }
    com.limelight.shell.companion.PublishCompanionXbox(start, focused.takeIf { active }, ::rename)
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    fun requester(key: String) = requesters.getOrPut(key) { FocusRequester() }
    fun target(key: String): Modifier = Modifier.focusRequester(requester(key)).then(if (key == focusKey) Modifier.focusRequester(first) else Modifier)
    // The line's order is said outright: a circle that is scrolled out lies where the geometry would not find it
    fun inLine(key: String): Modifier = Modifier.focusProperties {
        focus.beside(key, -1)?.let { left = requester(it) }
        focus.beside(key, 1)?.let { right = requester(it) }
        focus.over?.let { up = requester(it) }
        down = requester(StartFocus.SETTINGS)
    }.then(target(key))

    // The other half: a focus in the line goes along to it, one on the settings or the switch stays there
    var turned by remember { mutableIntStateOf(0) }
    fun pick(to: Boolean) {
        if (!start.halves || to == XboxHalves.cloud) return
        XboxHalves.cloud = to
        if (focused != null && focused !in focus.always) turned++
    }
    val land by rememberUpdatedState { requester(focus.landing(cloud, XboxHalves.console)) }
    LaunchedEffect(turned) {
        // Silent, the switch has its own cue, and only this one move: the next is announced however soon it comes
        if (turned > 0) repeat(60) {
            feedback.silenceNextFocus()
            if (runCatching { land().requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            withFrameNanos { }
        }
    }
    if (requestFocus && start.halves) DisposableEffect(shell) {
        val trigger: (Int) -> Unit = { dir ->
            val to = dir > 0
            if (to != XboxHalves.cloud) {
                feedback.play(Cue.TAB)
                pick(to)
            }
        }
        shell.onTrigger = trigger
        onDispose { if (shell.onTrigger === trigger) shell.onTrigger = null }
    }

    val still = LocalReducedMotion.current || tv
    StartColumn(title, sides,
        heading = { plan ->
            XboxHeading(title, start.side.sub, plan, if (!start.halves) null else ({ segment ->
                XboxHalfSwitch(cloud, segment, { i ->
                    val key = focus.switch[i]
                    Modifier.focusProperties { down = requester(focus.landing(cloud, XboxHalves.console)) }.then(target(key)).onFocusChanged { if (it.isFocused) onFocus(key) }
                }, ::pick)
            }))
        },
        circles = { plan ->
            FadeThrough(cloud, travel = { _, to -> if (still) 0 else if (to) 1 else -1 }, contentKey = { it }, label = "xboxHalf", room = CircleRowLayout.GLOW_ROOM) { half ->
                if (half) XboxAccountCircle(plan, start.shownPlayer, inLine(StartFocus.CARD), { onFocus(StartFocus.CARD) }) { XboxHandOver.openLibrary(shell, context) }
                else XboxConsoles(plan, start.side.items, loading) { wrap, textAlpha ->
                    @Composable fun Item(key: String, i: Int, icon: String, onClick: () -> Unit, console: XboxEntry? = null) {
                        val texts = start.side.items[i]
                        CircleItem(icon, texts.label, onClick, inLine(key), meta = texts.meta, big = true, selected = console != null && i == 0, width = plan.item, scale = plan.scale,
                            beside = plan.fit.beside, status = texts.status, iconAlpha = console?.let { glyphAlpha(it.status) } ?: 1f, wrapLabel = wrap, textAlpha = textAlpha(i),
                            contextMenu = console?.let { consoleMenu(it, start.source, shell, res) { rename(it) } }, onFocused = { onFocus(key) })
                    }
                    if (setup) {
                        Item(StartFocus.ENTRY, 0, Symbols.ADD_DEVICE, { shell.navigate(Screen.Xbox(XboxStep.Notice(XboxWant.CONSOLE), back = Screen.Start)) })
                        if (content.cloud) Item(StartFocus.ENTRY_CLOUD, 1, Symbols.CLOUD, { shell.navigate(Screen.Xbox(XboxStep.Notice(XboxWant.CLOUD), back = Screen.Start)) })
                    } else {
                        content.consoles.forEachIndexed { i, console -> key(console.id) {
                            Item(console.id, i, xboxIcon(console.console.type), { XboxHandOver.play(shell, context, feedback, console, start.account) }, console)
                        } }
                        Item(StartFocus.ADD, content.consoles.size, Symbols.ADD_DEVICE, { shell.navigate(Screen.Xbox(XboxStep.Consoles, back = Screen.Start)) })
                    }
                }
            }
        },
        pill = { plan ->
            StartPill(start.side.notice, plan, follows = sides.first().notice) {
                PillButton(start.side.pill, Symbols.SETTINGS, { shell.navigate(Screen.XboxSettings()) },
                    Modifier.popEntrance().focusProperties { focus.fromSettings(lastInLine, XboxHalves.console)?.let { up = requester(it) } }
                        .then(target(StartFocus.SETTINGS)).onFocusChanged { if (it.isFocused) onFocus(StartFocus.SETTINGS) })
            }
        })
}

/** A console's options: its name in DELOS, a new list, and off the start screen (taken back from the toast). */
private fun consoleMenu(console: XboxEntry, source: XboxSource, shell: ShellState, res: com.limelight.shell.platform.ShellText, rename: () -> Unit) = ContextMenu(console.name, below = true, items = listOf(
    MenuItem(Symbols.EDIT, res.getString(R.string.devices_menu_rename), action = rename),
    MenuItem(Symbols.REFRESH, res.getString(R.string.xbox_menu_refresh)) { refreshXbox(source) },
    MenuItem(Symbols.CLOSE, res.getString(R.string.xbox_menu_remove), danger = true) {
        val undo = source.remove(console.id)
        StartFocus.xbox = null
        shell.showToast(res.getString(R.string.xbox_removed, console.name), Symbols.CHECK_CIRCLE, ToastAction(res.getString(R.string.profile_undo), undo))
    },
))

/** The picture of a `consoleType`: the Series S, or the tall console for every other one. */
internal fun xboxIcon(type: String): String = if (type == "XboxSeriesS") Symbols.CONSOLE_XBOX_S else Symbols.CONSOLE_XBOX

/** A circle's place while the list is on its way: its bone, breathing with the card's. No focus. */
@Composable
internal fun GhostCircle(side: Float, item: Float?, beside: Boolean) {
    val colors = LocalDelosColors.current
    val breath: State<Float>? = if (LocalAmbientMotion.current)
        rememberEffectLoop(.55f, 1f, androidx.compose.animation.core.infiniteRepeatable(tween(2_600, easing = Motion.EaseInOut), androidx.compose.animation.core.RepeatMode.Reverse)) else null
    val circle: @Composable () -> Unit = {
        Box(Modifier.size(side.px).glassHalo(CircleShape).clip(CircleShape).glass(GlassRole.CONTROL, colors.surface2, CircleShape).border(1.px, colors.line, CircleShape), contentAlignment = Alignment.Center) {
            val ink = colors.text.copy(alpha = .3f)
            Symbol(Symbols.CONSOLE_XBOX, (side * 96f / 220f).tpx, { ink.copy(alpha = ink.alpha * (breath?.value ?: 1f)) }, filled = false)
        }
    }
    if (beside) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(CircleRowLayout.labelGap(side).px)) {
        circle()
        Spacer(Modifier.size(180.px, 1.px))
    } else Column(Modifier.width((item ?: CircleRowLayout.ITEM_WIDTH).px), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(CircleRowLayout.labelGap(side).px)) {
        circle()
        // As tall as a circle's name and its two lines, so nothing moves when they come
        CircleItemText(" ", " ", null, big = true, fixed = item ?: CircleRowLayout.ITEM_WIDTH, beside = false, status = CircleStatus(" "), wrap = true) { 1f }
    }
}
