package com.limelight.shell.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.roundToInt
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.limelight.shell.platform.ShellText
import com.limelight.shell.platform.stringResource
import com.limelight.R
import com.limelight.shell.ui.textResources
import com.limelight.shell.companion.PcContext
import com.limelight.shell.companion.PublishCompanionPc
import com.limelight.shell.ContextMenu
import com.limelight.shell.DeviceActions
import com.limelight.shell.Layer
import com.limelight.shell.LocalDeviceActions
import com.limelight.shell.LocalFocusTracker
import com.limelight.shell.LocalShell
import com.limelight.shell.MenuItem
import com.limelight.shell.Screen
import com.limelight.shell.data.Pc
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.data.Profiles
import com.limelight.shell.settings.Startup
import com.limelight.shell.ui.AvatarBadge
import com.limelight.shell.ui.CenterColumn
import com.limelight.shell.ui.CircleItem
import com.limelight.shell.ui.Circles
import com.limelight.shell.ui.Cue
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.FocusGlow
import com.limelight.shell.ui.FocusRing
import com.limelight.shell.ui.Heading
import com.limelight.shell.ui.InitialFocus
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.LocalStatusBarEdges
import com.limelight.shell.ui.StatusBarLayout
import com.limelight.shell.ui.compact
import com.limelight.shell.ui.placeBetween
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.OnlineGreen
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.popEntrance
import com.limelight.shell.ui.staggerEntrance
import com.limelight.shell.ui.PillButton
import com.limelight.shell.ui.focusEffects
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx

/**
 * The start screen on every launch (GUI.md): the paired PCs in circles, the default one marked, and
 * the current profile in the top-left corner (switch or create one there).
 */
@Composable
fun StartScreen(profiles: Profiles, store: ProfileStore, pcs: List<Pc>, startup: Startup) {
    val res = textResources()
    val actions = LocalDeviceActions.current
    val shell = LocalShell.current
    val paired = pcs.filter { it.paired }.sortedBy { it.name.lowercase() }
    // The focus starts on the first circle from the left; back on this screen it returns to the element the user was on (owner,
    // 2026-12-06), as long as it is still there
    val focusKey = StartFocus.pc?.takeIf { key -> key == StartFocus.ADD || key == StartFocus.SETTINGS || paired.any { it.uuid == key } }
        ?: paired.firstOrNull()?.uuid ?: StartFocus.ADD
    val first = remember { FocusRequester() }
    val playStation by com.limelight.shell.ps.PsMode.active.collectAsStateWithLifecycle()
    // Coming back from the PlayStation tab the PC circles are new: the focus goes to the remembered element again, not the profile chip
    if (!com.limelight.shell.ps.PsMode.swiping && !playStation) InitialFocus(first, focusKey)
    // The PC the focus is on, for the companion screen's card of it (null on the "Pair a new PC" circle: the welcome or fallback card shows)
    var focusedUuid by remember { mutableStateOf<String?>(null) }
    PublishCompanionPc(paired.firstOrNull { it.uuid == focusedUuid }, PcContext.START, startup.defaultPc)
    // PC | PlayStation: L1 / R1 (through the shell's shoulder hook, prototype F) or a tap on a tab; a change sounds like a Settings tab
    val feedback = LocalFeedback.current
    val switchMode: (Boolean) -> Unit = { on ->
        if (on != com.limelight.shell.ps.PsMode.active.value) {
            feedback.play(Cue.TAB)
            com.limelight.shell.ps.PsMode.set(on)
        }
    }
    val directSwitch: (Boolean) -> Unit = { on ->
        com.limelight.shell.ps.PsMode.endSwipe()
        switchMode(on)
        // Even selecting the current tab cancels an unfinished swipe.
        com.limelight.shell.ps.PsMode.set(on)
    }
    // Without PlayStation support on this platform (DELOS for Linux) there is no PlayStation side to switch to
    if (com.limelight.shell.ps.PLAYSTATION_SUPPORTED) androidx.compose.runtime.DisposableEffect(shell) {
        val handler: (Int) -> Unit = { dir -> directSwitch(dir > 0) }
        shell.onShoulder = handler
        onDispose { if (shell.onShoulder === handler) shell.onShoulder = null }
    }
    val stage = LocalStage.current
    StartWorldPager(switchMode, overlay = {
        Box(Modifier.fillMaxSize()) {
            val compact = stage.compact
            // The profile stays on the hint bar's line; the mode switch stays on the status bar's line (zoomed by the interface scale), and on
            // a compact stage it is the content's first row, where the settings' tab row stands
            profiles.current?.let {
                ProfileChip(profiles, store, Modifier.align(Alignment.BottomStart)
                    .padding(start = (Compact.SIDE + stage.safe.left).px, bottom = ((if (compact) 12f else 22f) + stage.safe.bottom).px), shrink = compact)
            }
            if (com.limelight.shell.ps.PLAYSTATION_SUPPORTED) com.limelight.shell.ps.PsModeSwitch(com.limelight.shell.ps.PsMode.preview, directSwitch,
                y = if (compact) SettingsLayout.tabsY(stage)
                else stage.safe.top + (Compact.STATUS_BAR * stage.textScale - SettingsLayout.TABS_HEIGHT) / 2f)
        }
    }) { ps ->
        if (ps) {
            com.limelight.shell.ps.PsStartContent(profiles.current?.name, requestFocus = !com.limelight.shell.ps.PsMode.swiping)
        } else {
            // Kept when the PC side goes (another screen, the PlayStation tab), not while it loads: the first focus may land on
            // "Pair a new PC" before the PCs are there
            val lastFocus = remember { mutableStateOf<String?>(null) }
            androidx.compose.runtime.DisposableEffect(Unit) { onDispose { lastFocus.value?.let { StartFocus.pc = it } } }
            CenterColumn(gap = 48f, StartLift) {
                val name = profiles.current?.name
                StartHeading(
                    if (name != null) stringResource(R.string.devices_start_greeting, name) else stringResource(R.string.devices_start_welcome),
                    stringResource(if (paired.isEmpty()) R.string.devices_start_pair_note else R.string.devices_start_choose_note),
                )
                Circles {
                    // Every paired PC: the row scrolls when they do not fit.
                    paired.forEach { pc ->
                        val default = pc.uuid == startup.defaultPc
                        CircleItem(
                            Symbols.DESKTOP_WINDOWS, pc.name,
                            onClick = { actions.connect(pc) },
                            modifier = if (pc.uuid == focusKey) Modifier.focusRequester(first) else Modifier,
                            meta = pcStatus(pc, default),
                            metaDot = if (pc.online) OnlineGreen else null,
                            big = true,
                            selected = default,
                            contextMenu = startMenu(res, pc, default, actions),
                            onFocused = { focusedUuid = pc.uuid; lastFocus.value = pc.uuid },
                        )
                    }
                    CircleItem(
                        Symbols.ADD_DEVICE, stringResource(R.string.devices_pair_new), { shell.navigate(Screen.PairPc(back = Screen.Start)) },
                        modifier = if (focusKey == StartFocus.ADD) Modifier.focusRequester(first) else Modifier,
                        meta = stringResource(R.string.devices_pair_new_meta), big = true,
                        onFocused = { focusedUuid = null; lastFocus.value = StartFocus.ADD },
                    )
                }
                // Under the circles, centred, as the PlayStation side's settings (#179): the profile's settings for every PC, with
                // a word about DELOS and a thank-you under it (owner, 2026-12-06)
                StartPill(stringResource(R.string.devices_start_notice)) {
                    PillButton(stringResource(R.string.devices_pc_settings), Symbols.SETTINGS, { shell.navigate(Screen.Settings) },
                        Modifier.popEntrance().then(if (focusKey == StartFocus.SETTINGS) Modifier.focusRequester(first) else Modifier)
                            .onFocusChanged { if (it.isFocused) lastFocus.value = StartFocus.SETTINGS })
                }
            }
        }
    }
}

/**
 * Where the focus was on each side of the start screen ([pc]: a PC's uuid, [ADD] or [SETTINGS]; [console]: a console's id, [ADD] or
 * [SETTINGS]), for as long as the app runs: coming back to the start screen puts it there again, else on the first circle.
 */
/**
 * Both sides of the start screen keep the room of their settings pill's notice free at the content area's bottom (owner, 2026-12-06):
 * the notice hangs under the pill without taking part in the centring, and the PC side stands exactly as high, so both stay level.
 * A compact stage keeps its own lift.
 */
internal val StartLift: Modifier
    @Composable @androidx.compose.runtime.ReadOnlyComposable
    get() = Modifier.padding(bottom = (if (LocalStage.current.compact) StartBlock.COMPACT_LIFT else StartBlock.NOTICE_ROOM).px)

/**
 * The start screen's block on a standard stage (docs/DESIGN_SYSTEM.md L10: it never scrolls): the heading with its status line, the
 * circles and the settings pill, centred in the content area less [NOTICE_ROOM], with the notice hanging in that room.
 */
internal object StartBlock {
    /**
     * The room kept under the pill for its hanging notice, set on the Odin at 16:9 (2026-12-14) so the heading's glyphs stand
     * [com.limelight.shell.ui.ScreenInsets.GAP_TOP] under the mode pill: the layout boxes of the heading and the notice reach past
     * their ink, so this is more than the notice's 48 px gap and two lines of ink.
     */
    const val NOTICE_ROOM = 116f

    /** A compact stage's lift under its scrolling column (unchanged; L10's compact variant needs an approved prototype). */
    const val COMPACT_LIFT = 40f

    /**
     * The block's height from the heading's glyph tops to the pill's bottom at interface scale 1, PC tab: measured on the Odin at 16:9
     * (2026-12-14) as 790 from the heading to the notice's bottom, less [NOTICE_ROOM].
     */
    const val REFERENCE_HEIGHT = 790f - NOTICE_ROOM

    /** Where a block [height] high starts on a standard stage with [area]: centred in the area less [NOTICE_ROOM]. */
    fun top(area: com.limelight.shell.ui.ContentArea, height: Float = REFERENCE_HEIGHT): Float =
        area.top + (area.height - NOTICE_ROOM - height) / 2f

    /** Whether the block and its notice fit [area] without scrolling. */
    fun fits(area: com.limelight.shell.ui.ContentArea, height: Float = REFERENCE_HEIGHT): Boolean = area.fits(height + NOTICE_ROOM)
}

/**
 * The start screen's smaller heading with the room of one status line under it, on both sides, so they keep the heading, circles and
 * pill level (#179). The PlayStation side shows internet play's state there (owner, 2026-12-12); the PC side, and a PlayStation side
 * without a PS5, leave it empty. A [status] that wraps on a narrow stage hangs into the gap below without moving the circles.
 */
@Composable
internal fun StartHeading(title: String, sub: String, status: (@Composable () -> Unit)? = null) {
    androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(START_STATUS_GAP.px)) {
        Heading(title, sub, small = true)
        val line = START_STATUS_LINE.px
        Layout(content = { status?.invoke() }) { measurables, constraints ->
            val placeable = measurables.firstOrNull()?.measure(constraints.copy(minWidth = 0, minHeight = 0))
            layout(placeable?.width ?: 0, line.roundToPx()) { placeable?.place(0, 0) }
        }
    }
}

/** The gap between the start screen's heading and its status line, and the line's room (one line of 20 px text). */
private const val START_STATUS_GAP = 16f
private const val START_STATUS_LINE = 28f

/**
 * A start screen side's settings [pill] with its quiet [notice] under it (two lines at most). The pill pops in after the circles, the
 * notice rises in on its own after it (owner, 2026-12-06); the notice hangs below the pill without taking part in the column's
 * centring, so both sides keep the heading, circles and pill level (#179).
 */
@Composable
internal fun StartPill(notice: String, pill: @Composable () -> Unit) {
    val gap = 48.px
    androidx.compose.ui.layout.Layout(content = {
        pill()
        BasicText(notice,
            style = TextStyle(color = LocalDelosColors.current.text3, fontFamily = Figtree, fontSize = 18.tpx, lineHeight = 1.4.em, textAlign = TextAlign.Center),
            modifier = Modifier.staggerEntrance().widthIn(max = 1200.px))
    }) { (button, text), constraints ->
        val b = button.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val n = text.measure(constraints.copy(minWidth = 0, minHeight = 0))
        layout(b.width, b.height) {
            b.place(0, 0)
            n.place((b.width - n.width) / 2, b.height + gap.roundToPx())
        }
    }
}

internal object StartFocus {
    const val ADD = "add"
    const val SETTINGS = "settings"
    var pc: String? = null
    var console: String? = null
}

/** The status line under a PC on the start screen: online, asleep or offline, and whether it is the default one. */
@Composable
private fun pcStatus(pc: Pc, default: Boolean): String {
    val status = stringResource(if (pc.online) R.string.devices_status_online else if (pc.canWake) R.string.devices_status_asleep_wakes else R.string.devices_status_offline)
    return if (default) stringResource(R.string.devices_status_with_default, status, stringResource(R.string.devices_status_default)) else status
}

private fun startMenu(res: ShellText, pc: Pc, default: Boolean, actions: DeviceActions) = ContextMenu(
    pc.name,
    below = true,
    items = listOfNotNull(
        if (default) MenuItem(Symbols.STAR, res.getString(R.string.devices_menu_default_off)) { actions.setDefault(null) }
        else MenuItem(Symbols.STAR, res.getString(R.string.devices_menu_default_on)) { actions.setDefault(pc) },
        if (!pc.online && pc.canWake) MenuItem(Symbols.WAKE, res.getString(R.string.devices_menu_wake)) { actions.wake(pc) } else null,
        MenuItem(Symbols.EDIT, res.getString(R.string.devices_menu_rename)) { actions.rename(pc) },
    ),
)

/** The current profile in the start screen's bottom-left corner; A opens the profiles. [shrink]: a long name is cut to the width the chip gets. */
@Composable
private fun ProfileChip(profiles: Profiles, store: ProfileStore, modifier: Modifier, shrink: Boolean = false) {
    val res = com.limelight.shell.ui.textResources()
    val colors = LocalDelosColors.current
    val shell = LocalShell.current
    val tracker = LocalFocusTracker.current
    val feedback = LocalFeedback.current
    val profile = profiles.current ?: return
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .focusEffects(
                onClick = { openProfilesMenu(res, shell, tracker, feedback, profiles, store, Screen.Start) },
                corner = 999f, focusScale = 1.06f, ring = FocusRing(4f, 4f), glow = FocusGlow(14f, 40f, -12f),
                clickCue = null, onLookChange = { focused = it },
            )
            .clip(CircleShape)
            .glass(colors.surface)
            .border(1.px, colors.line, CircleShape)
            .height(68.px)
            .padding(start = 6.px, end = 26.px),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.px),
    ) {
        AvatarBadge(profile.look, 56f, 30f)
        BasicText(
            profile.name, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 24.tpx),
            maxLines = if (shrink) 1 else Int.MAX_VALUE, overflow = if (shrink) TextOverflow.Ellipsis else TextOverflow.Clip,
            modifier = if (shrink) Modifier.weight(1f, fill = false) else Modifier,
        )
        Symbol(Symbols.EXPAND_MORE, 28.tpx, if (focused) colors.accent else colors.text3)
    }
}

/**
 * `#scr-devices`: the paired PCs (the one home shows marked), each with its menu: connect, rename
 * (only in Delos), wake, unpair, remove; and pairing a new one.
 */
@Composable
fun DevicesScreen(pcs: List<Pc>, activeUuid: String?, defaultPc: String?) {
    val res = textResources()
    val actions = LocalDeviceActions.current
    val shell = LocalShell.current
    val tracker = LocalFocusTracker.current
    val feedback = LocalFeedback.current
    val paired = pcs.filter { it.paired }.sortedBy { it.name.lowercase() }
    val first = remember { FocusRequester() }
    InitialFocus(first)
    var focusedUuid by remember { mutableStateOf<String?>(null) }
    PublishCompanionPc(paired.firstOrNull { it.uuid == focusedUuid }, PcContext.DEVICES, defaultPc)
    CenterColumn(gap = 48f) {
        Heading(stringResource(R.string.devices_title), stringResource(R.string.devices_note))
        Circles {
            paired.forEachIndexed { i, pc ->
                val active = pc.uuid == activeUuid
                val menu = deviceMenu(res, pc, active, actions)
                CircleItem(
                    Symbols.DESKTOP_WINDOWS, pc.name,
                    onClick = {
                        feedback.play(Cue.MENU_OPEN)
                        shell.openLayer(Layer.Context(menu, tracker.bounds()), tracker)
                    },
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                    meta = when {
                        active && pc.online -> stringResource(R.string.devices_status_connected)
                        pc.online -> stringResource(R.string.devices_status_online)
                        pc.canWake -> stringResource(R.string.devices_status_asleep)
                        else -> stringResource(R.string.devices_status_offline)
                    },
                    metaDot = if (pc.online) OnlineGreen else null,
                    big = true,
                    selected = active,
                    onFocused = { focusedUuid = pc.uuid },
                )
            }
            CircleItem(
                Symbols.ADD_DEVICE, stringResource(R.string.devices_pair_new), { shell.navigate(Screen.PairPc(back = Screen.Devices)) },
                modifier = if (paired.isEmpty()) Modifier.focusRequester(first) else Modifier,
                meta = stringResource(R.string.devices_pair_new_meta), big = true,
                onFocused = { focusedUuid = null },
            )
        }
    }
}

private fun deviceMenu(res: ShellText, pc: Pc, active: Boolean, actions: DeviceActions) = ContextMenu(
    pc.name,
    below = true,
    items = listOfNotNull(
        MenuItem(Symbols.LOGIN, res.getString(if (active) R.string.devices_menu_open_games else R.string.devices_menu_connect)) { actions.connect(pc) },
        MenuItem(Symbols.EDIT, res.getString(R.string.devices_menu_rename)) { actions.rename(pc) },
        if (!pc.online && pc.canWake) MenuItem(Symbols.WAKE, res.getString(R.string.devices_menu_wake)) { actions.wake(pc) } else null,
        if (pc.online) MenuItem(Symbols.LINK_OFF, res.getString(R.string.devices_menu_unpair)) { actions.unpair(pc) } else null,
        MenuItem(Symbols.DELETE, res.getString(R.string.devices_menu_remove), danger = true) { actions.remove(pc) },
    ),
)
