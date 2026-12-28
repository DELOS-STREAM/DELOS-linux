package com.limelight.shell.xbox

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import com.limelight.shell.screens.StartPlan
import kotlin.math.roundToInt
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.em
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.R
import com.limelight.shell.ContextMenu
import com.limelight.shell.LocalShell
import com.limelight.shell.MenuItem
import com.limelight.shell.Screen
import com.limelight.shell.ShellState
import com.limelight.shell.ToastAction
import com.limelight.shell.platform.stringResource
import com.limelight.shell.screens.SettingsLayout
import com.limelight.shell.screens.StartColumn
import com.limelight.shell.screens.StartFit
import com.limelight.shell.screens.StartFocus
import com.limelight.shell.screens.StartHeading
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
import com.limelight.xbox.XboxFailure
import com.limelight.xbox.XboxStartContent
import com.limelight.xbox.XboxStartContent.Phase
import com.limelight.xbox.XboxStatus
import com.limelight.xbox.XboxWarning

/** What the XBOX side of the start screen shows now: its [content], the account behind it and the [side]'s texts for the shared column. */
internal class XboxStart(val source: XboxSource, val content: XboxStartContent, val account: XboxAccountState, val player: XboxPlayer?, val side: StartSide) {
    /** The Game Pass tile stands beside the consoles: with the cloud, a signed-in player who is known and is not without a subscription. */
    val card: Boolean get() = content.cloud && content.phase == Phase.READY && account.signedIn == true && player != null && player.subscribed != false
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
        Phase.LOADING -> if (cloud) R.string.xbox_start_loading else R.string.xbox_start_loading_consoles
        Phase.READY -> if (content.consoles.isEmpty()) { if (cloud) R.string.xbox_start_add_cloud else R.string.xbox_start_add }
            else if (cloud) R.string.xbox_start_choose_cloud else R.string.xbox_start_choose
    })
    val add = StartItem(stringResource(R.string.xbox_add_console), stringResource(R.string.xbox_add_meta))
    val items = if (content.phase == Phase.SETUP) listOfNotNull(add, if (cloud) StartItem(stringResource(R.string.xbox_game_pass), stringResource(R.string.xbox_entry_cloud_meta)) else null)
        else content.consoles.map { StartItem(it.name, it.model, status = consoleStatus(it, account)) } + add
    return XboxStart(source, content, account, player, StartSide(sub, items, stringResource(R.string.xbox_settings_title), startNotice(PlatformSide.XBOX)))
}

/** A console's line: what the service warns about first (it changes how a stream will be), else its state. */
@Composable
internal fun consoleStatus(console: XboxEntry, account: XboxAccountState): CircleStatus {
    val warn = StatusColors.warnText(LocalDelosColors.current.dark)
    val playable = console.status == XboxStatus.ON || console.status == XboxStatus.ASLEEP
    if (playable && XboxWarning.AWAY in console.warnings) return CircleStatus(stringResource(R.string.xbox_warning_away), Symbols.HOME, color = warn)
    if (playable && XboxWarning.WIRELESS in console.warnings) return CircleStatus(stringResource(R.string.xbox_warning_wifi), Symbols.WIFI, color = warn)
    return when (console.status) {
        XboxStatus.ON -> CircleStatus(stringResource(R.string.xbox_status_on), dot = OnlineGreen)
        XboxStatus.ASLEEP -> CircleStatus(stringResource(R.string.xbox_status_asleep), Symbols.DARK_MODE, filled = true)
        XboxStatus.OFF -> CircleStatus(stringResource(R.string.xbox_status_off), Symbols.POWER_SETTINGS_NEW)
        XboxStatus.UNREACHABLE -> CircleStatus(stringResource(R.string.xbox_status_unreachable), Symbols.WIFI_OFF)
        XboxStatus.UNKNOWN -> when {
            account.failure == XboxFailure.SIGNED_OUT -> CircleStatus(stringResource(R.string.xbox_status_signed_out), Symbols.WARNING, color = warn)
            account.loading || account.failure == null -> CircleStatus(stringResource(R.string.xbox_status_checking))
            else -> CircleStatus(stringResource(R.string.xbox_status_unknown))
        }
    }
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
    shell.showToast(res.getString(R.string.xbox_signed_out), Symbols.LOGOUT, ToastAction(res.getString(R.string.profile_undo), undo))
}

/**
 * The XBOX side of the start screen under [title]: the consoles in circles and, with a subscription, the Game Pass tile on the same line
 * ([XboxLine]). It stands on the heights of [sides], the PC and PlayStation sides, and never changes them (owner, 2026-12-27). Without an
 * account the circles are the ways to sign in.
 */
@Composable
internal fun XboxStartContent(title: String, start: XboxStart, sides: List<StartSide>, requestFocus: Boolean) {
    val shell = LocalShell.current
    val res = textResources()
    val content = start.content
    XboxRefreshed(start.source)
    val first = remember { FocusRequester() }
    val loading = content.phase == Phase.LOADING
    val setup = content.phase == Phase.SETUP
    val circles = when {
        loading -> emptyList()
        setup -> listOfNotNull(StartFocus.ENTRY, StartFocus.ENTRY_CLOUD.takeIf { content.cloud })
        else -> content.consoles.map { it.id } + StartFocus.ADD
    }
    fun known(key: String) = key == StartFocus.SETTINGS || key == StartFocus.CARD && start.card || key in circles
    // The first element, or back where the player was
    val focusKey = StartFocus.xbox?.takeIf(::known) ?: circles.firstOrNull() ?: StartFocus.SETTINGS
    var focused by remember { mutableStateOf<String?>(null) }
    if (requestFocus) {
        // Again only where the focused element is gone, never for the player's own moves: the first focus silences the focus sounds for a while
        InitialFocus(first, content.phase to focused?.takeUnless(::known))
        RestoresScreenFocus(first)
    }
    // The circle and the element of the line left last: Left from the tile and Up from the settings go back there
    var lastCircle by remember { mutableStateOf<String?>(null) }
    var lastInLine by remember { mutableStateOf<String?>(null) }
    // While the list loads the focus waits on the settings, which is no choice of the player's
    val waiting by rememberUpdatedState(loading)
    DisposableEffect(Unit) { onDispose { if (!waiting) focused?.let { StartFocus.xbox = it } } }
    fun onFocus(key: String) {
        focused = key
        if (key in circles) lastCircle = key
        if (key != StartFocus.SETTINGS) lastInLine = key
        shell.startFocus = if (key == StartFocus.ADD) StartFocus.XBOX_ADD else key
        if (!loading) StartFocus.xbox = key
    }
    val active = ShellSide.active.collectAsStateWithLifecycle().value == PlatformSide.XBOX
    com.limelight.shell.companion.PublishCompanionXbox(start, focused.takeIf { active })
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    fun requester(key: String) = requesters.getOrPut(key) { FocusRequester() }
    fun target(key: String): Modifier = Modifier.focusRequester(requester(key)).then(if (key == focusKey) Modifier.focusRequester(first) else Modifier)
    // The line's order is said outright: a scrolled-out circle lies behind the tile, where the geometry would not find it
    fun circle(key: String): Modifier = Modifier.focusProperties {
        val i = circles.indexOf(key)
        circles.getOrNull(i - 1)?.let { left = requester(it) }
        val next = circles.getOrNull(i + 1) ?: StartFocus.CARD.takeIf { start.card }
        if (next != null) right = requester(next)
        down = requester(StartFocus.SETTINGS)
    }.then(target(key))
    val tile = if (start.card) rememberGamePassTile(start.player!!) else null

    StartColumn(title, sides,
        // Each block is as high as the other sides' ([StartHeading], [Circles]), rounded to pixels part by part as theirs, whatever stands in it
        heading = { plan ->
            Column(verticalArrangement = Arrangement.spacedBy(StartFit.STATUS_GAP.px)) {
                Box(Modifier.height(plan.parts.heading.px).wrapContentHeight(Alignment.Top, unbounded = true)) { Heading(title, start.side.sub, small = true) }
                Spacer(Modifier.height(plan.fit.statusRoom.px))
            }
        },
        circles = { plan ->
            XboxLine(plan, start.side.items, loading, tile, { room, fit ->
                GamePassCard(tile!!, room, fit, Modifier.staggerEntrance().focusProperties {
                    circles.lastOrNull()?.let { left = requester(lastCircle?.takeIf(circles::contains) ?: it) }
                    down = requester(StartFocus.SETTINGS)
                }.then(target(StartFocus.CARD)), { onFocus(StartFocus.CARD) }) { XboxHandOver.openLibrary(shell) }
            }) { wrap, brief ->
                @Composable fun Item(key: String, i: Int, icon: String, onClick: () -> Unit, console: XboxEntry? = null) {
                    val texts = start.side.items[i]
                    CircleItem(icon, texts.label, onClick, circle(key), meta = if (plan.fit.beside && console != null) null else texts.meta, big = true, selected = console != null && i == 0, width = plan.item, scale = plan.scale,
                        beside = plan.fit.beside, status = if (plan.fit.beside) texts.besideStatus(brief) else texts.status, iconAlpha = console?.let { glyphAlpha(it.status) } ?: 1f, wrapLabel = wrap,
                        contextMenu = console?.let { consoleMenu(it, start.source, shell, res) }, onFocused = { onFocus(key) })
                }
                if (setup) {
                    Item(StartFocus.ENTRY, 0, Symbols.ADD_DEVICE, { shell.navigate(Screen.Xbox(XboxStep.Notice(XboxWant.CONSOLE), back = Screen.Start)) })
                    if (content.cloud) Item(StartFocus.ENTRY_CLOUD, 1, Symbols.CLOUD, { shell.navigate(Screen.Xbox(XboxStep.Notice(XboxWant.CLOUD), back = Screen.Start)) })
                } else {
                    content.consoles.forEachIndexed { i, console -> key(console.id) {
                        Item(console.id, i, xboxIcon(console.console.type), { XboxHandOver.play(shell, console, start.account) }, console)
                    } }
                    Item(StartFocus.ADD, content.consoles.size, Symbols.ADD_DEVICE, { shell.navigate(Screen.Xbox(XboxStep.Consoles, back = Screen.Start)) })
                }
            }
        },
        pill = { plan ->
            StartPill(start.side.notice, plan, follows = true) {
                PillButton(start.side.pill, Symbols.SETTINGS, { shell.navigate(Screen.XboxSettings()) },
                    Modifier.popEntrance().focusProperties { (lastInLine?.takeIf(::known) ?: circles.firstOrNull())?.let { up = requester(it) } }
                        .then(target(StartFocus.SETTINGS)).onFocusChanged { if (it.isFocused) onFocus(StartFocus.SETTINGS) })
            }
        })
}

/** Beside its circle a console has two lines as a PC has: the model stands after its state, where both fit and the line is not [brief]. */
@Composable
private fun StartItem.besideStatus(brief: Boolean): CircleStatus? {
    val status = status ?: return null
    if (brief) return status
    val model = meta ?: return status
    val both = "${status.text} · ${model.removePrefix("XBOX ")}" // l10n-ignore
    val measurer = rememberTextMeasurer()
    val k = LocalStage.current.dpPerPx * LocalDensity.current.density
    val width = measurer.measure(both, TextStyle(fontFamily = Figtree, fontSize = 22.tpx), softWrap = false, maxLines = 1).size.width / k
    return if (width + LocalStage.current.textPx(24f) + 8f <= CircleRowLayout.BESIDE_TEXT) status.copy(text = both) else status
}

private enum class LineSlot { UNDER, SHORT, BESIDE, BRIEF, ROW, TILE }

/**
 * The line of the XBOX side ([XboxLineFit]): the [circles], as the PC side's of [plan], and the [tile] at their right. It is as high as the
 * PC and PlayStation sides' circles, whatever stands in it. [items]: the circles' texts, measured as drawn; a name takes two lines only where
 * that height has room for them. [loading]: two circles' places instead.
 */
@Composable
private fun XboxLine(
    plan: StartPlan, items: List<StartItem>, loading: Boolean, tile: GamePassTile?,
    card: @Composable (GamePassCardFit.Room, GamePassCardFit.Fit) -> Unit, circles: @Composable (wrap: Boolean, brief: Boolean) -> Unit,
) {
    val stage = LocalStage.current
    val c = CircleRowLayout
    val fit = plan.fit
    val quiet = remember { EntranceStagger(enabled = false) }
    // A compact stage's column keeps a margin the line reaches over, and air above and under circles with their labels under them ([Circles])
    val air = if (stage.compact && !fit.beside) c.RING_AIR else 0f
    val label = c.labelGap(fit.side)
    fun rowPx(density: Density): Int = with(density) {
        val k = stage.dpPerPx * this.density
        val texts = ((if (fit.beside) plan.parts.beside else plan.parts.below) * k).roundToInt()
        if (fit.beside) maxOf(fit.side.dpOn(stage).roundToPx(), texts) else fit.side.dpOn(stage).roundToPx() + label.dpOn(stage).roundToPx() + texts + 2 * air.dpOn(stage).roundToPx()
    }
    val full = if (stage.compact) Modifier.overdraw(Compact.MARGIN.px, 0.px) else Modifier
    if (loading) {
        Box(full.fillMaxWidth().height(with(LocalDensity.current) { rowPx(this).toDp() }).padding(top = air.px).wrapContentHeight(if (fit.beside) Alignment.CenterVertically else Alignment.Top, unbounded = true), contentAlignment = Alignment.TopCenter) {
            Row(horizontalArrangement = Arrangement.spacedBy(c.GAP.gap.px)) { repeat(2) { GhostCircle(fit.side, plan.item, fit.beside) } }
        }
        return
    }
    GlideRingHost(FocusRing(c.LOOK.band, c.LOOK.outset), corner = 999f, focusScale = c.LOOK.scale) {
        SubcomposeLayout(full.fillMaxWidth()) { constraints ->
            val k = stage.dpPerPx * density
            val fixed = plan.item ?: if (stage.compact) null else c.ITEM_WIDTH
            fun texts(slot: LineSlot, wrap: Boolean, brief: Boolean = false) = subcompose(slot) {
                CompositionLocalProvider(LocalEntranceStagger provides quiet) { items.forEach { CircleItemText(it.label, it.meta.takeUnless { _ -> fit.beside && it.status != null }, null, true, fixed.takeUnless { fit.beside }, fit.beside, if (fit.beside) it.besideStatus(brief) else it.status, wrap) { 1f } } }
            }.map { it.measure(Constraints(maxWidth = if (fit.beside || fixed == null) constraints.maxWidth else (fixed * k).toInt())) }
            val height = rowPx(this)
            val rowHeight = height / k - 2f * air
            var wrap = !stage.compact
            var parts = texts(if (fit.beside) LineSlot.BESIDE else LineSlot.UNDER, wrap)
            if (!fit.beside && wrap && fit.side + label + parts.maxOf { it.height } / k > rowHeight + 1f) {
                wrap = false
                parts = texts(LineSlot.SHORT, wrap)
            }
            fun widths() = parts.map { if (fit.beside) fit.side + label + it.width / k else fixed ?: maxOf(fit.side, it.width / k) }
            // The tile ends where the labels do, or is as high as the circles beside their labels
            val high = if (fit.beside) fit.side else minOf(rowHeight, fit.side + label + parts.maxOf { it.height } / k)
            val lows = if (tile == null || !fit.beside) emptyList() else lowTiles(tile, high)
            val tiles = if (tile == null) emptyList() else if (fit.beside) lows.map { it.second } else GamePassCardFit.WIDTHS
            val gap = c.GAP.gap
            fun choose() = XboxLineFit.choose(widths(), gap, fit.side, stage.stageWidth, stage.safe.left, stage.safe.right, tiles)
            var line = choose()
            // Where one circle alone shows whole, its state without the model leaves the next one a place to peek out
            val brief = fit.beside && line.scrolls && line.whole < 2
            if (brief) {
                parts = texts(LineSlot.BRIEF, wrap, brief = true)
                line = choose()
            }
            val rowTop = air.dpOn(stage).roundToPx()
            val row = subcompose(LineSlot.ROW) {
                val align = if (fit.beside) Alignment.CenterVertically else Alignment.Top
                if (tile == null) LogoRow(c.logoStart(stage.safe.left, fit.side), c.clockEnd(stage.safe.right, c.LABEL_SLIDE), gap, verticalAlignment = align) { circles(wrap, brief) }
                else LogoRow(c.logoStart(stage.safe.left, fit.side), if (line.scrolls) XboxLineFit.AIR - XboxLineFit.CLEAR else 0f, gap, verticalAlignment = align,
                    scrolls = line.scrolls, endSolid = XboxLineFit.FADE) { circles(wrap, brief) }
            }.single().measure(Constraints(maxWidth = if (tile == null) constraints.maxWidth else (line.rowWidth * k).roundToInt()))
            val placed = line.tileX?.let { x ->
                val room = GamePassCardFit.Room(tiles[line.tile], high, fit.beside)
                val parts = if (fit.beside) lows[line.tile].first else GamePassCardFit.tall(tile!!.texts, room, tile.covers.size)
                x to subcompose(LineSlot.TILE) { card(room, parts) }.single().measure(Constraints())
            }
            layout(constraints.maxWidth, height) {
                row.place((line.rowX * k).roundToInt(), if (fit.beside) (height - row.height) / 2 else rowTop)
                placed?.let { (x, tile) -> tile.place((x * k).roundToInt(), if (fit.beside) (height - tile.height) / 2 else rowTop) }
            }
        }
    }
}

/** Stage px as [px] gives them, outside of composition. */
private fun Float.dpOn(stage: StageMetrics) = Dp(this * stage.dpPerPx)

/** The low tiles to try, the richest first; the last one is as narrow as its call to action allows, a longer name ends in an ellipsis. */
private fun lowTiles(tile: GamePassTile, height: Float): List<Pair<GamePassCardFit.Fit, Float>> {
    val f = GamePassCardFit
    return (minOf(tile.covers.size, 3) downTo 0).map { f.low(tile.texts, height, it) }.filter { it.second <= f.WIDTH_LOW }
        .plus(f.low(tile.texts, height, 0, text = maxOf(f.NAME_LEAST, tile.texts.go.width))).distinctBy { it.second }
}

/** A console's options: a new list, and off the start screen (taken back from the toast). */
private fun consoleMenu(console: XboxEntry, source: XboxSource, shell: ShellState, res: com.limelight.shell.platform.ShellText) = ContextMenu(console.name, below = true, items = listOf(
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
