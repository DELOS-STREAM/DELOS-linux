package com.limelight.shell.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import com.limelight.shell.ui.CircleItemText
import com.limelight.shell.ui.EntranceScope
import com.limelight.shell.ui.compactScale
import com.limelight.shell.ui.contentAreaPadding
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
    val paired = com.limelight.shell.data.startOrder(pcs)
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
    // Both sides' texts, measured together so both take the same layout and stand level (#179)
    val name = profiles.current?.name
    val title = if (name != null) stringResource(R.string.devices_start_greeting, name) else stringResource(R.string.devices_start_welcome)
    val pcSide = pcStartSide(paired, startup)
    val sides = listOfNotNull(pcSide, if (com.limelight.shell.ps.PLAYSTATION_SUPPORTED) com.limelight.shell.ps.psStartSide() else null)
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
            com.limelight.shell.ps.PsStartContent(title, sides, requestFocus = !com.limelight.shell.ps.PsMode.swiping)
        } else {
            // Kept when the PC side goes (another screen, the PlayStation tab), not while it loads: the first focus may land on
            // "Pair a new PC" before the PCs are there
            val lastFocus = remember { mutableStateOf<String?>(null) }
            androidx.compose.runtime.DisposableEffect(Unit) { onDispose { lastFocus.value?.let { StartFocus.pc = it } } }
            StartColumn(title, sides,
                heading = { plan -> StartHeading(title, pcSide.sub, statusRoom = plan.fit.statusRoom) },
                circles = { plan ->
                    Circles(beside = plan.fit.side.takeIf { plan.fit.beside }) {
                        // Every paired PC: the row scrolls when they do not fit.
                        paired.forEachIndexed { i, pc ->
                            val default = pc.uuid == startup.defaultPc
                            val item = pcSide.items[i]
                            CircleItem(
                                Symbols.DESKTOP_WINDOWS, item.label,
                                onClick = { actions.connect(pc) },
                                modifier = if (pc.uuid == focusKey) Modifier.focusRequester(first) else Modifier,
                                meta = item.meta, metaDot = item.metaDot, big = true, selected = default, scale = plan.scale, beside = plan.fit.beside,
                                contextMenu = startMenu(res, pc, default, actions),
                                onFocused = { focusedUuid = pc.uuid; lastFocus.value = pc.uuid },
                            )
                        }
                        val add = pcSide.items.last()
                        CircleItem(
                            Symbols.ADD_DEVICE, add.label, { shell.navigate(Screen.PairPc(back = Screen.Start)) },
                            modifier = if (focusKey == StartFocus.ADD) Modifier.focusRequester(first) else Modifier,
                            meta = add.meta, big = true, scale = plan.scale, beside = plan.fit.beside,
                            onFocused = { focusedUuid = null; lastFocus.value = StartFocus.ADD },
                        )
                    }
                },
                // Under the circles, centred, as the PlayStation side's settings (#179): the profile's settings for every PC, with
                // a word about DELOS and a thank-you under it (owner, 2026-12-06)
                pill = { plan ->
                    StartPill(pcSide.notice, plan) {
                        PillButton(pcSide.pill, Symbols.SETTINGS, { shell.navigate(Screen.Settings) },
                            Modifier.popEntrance().then(if (focusKey == StartFocus.SETTINGS) Modifier.focusRequester(first) else Modifier)
                                .onFocusChanged { if (it.isFocused) lastFocus.value = StartFocus.SETTINGS })
                    }
                },
            )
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
 * A compact stage keeps its own lift, and its column starts under the PC | PlayStation switch, which stands where the settings' tab
 * row does ([StartBlock.compactInset]).
 */
internal val StartLift: Modifier
    @Composable @androidx.compose.runtime.ReadOnlyComposable
    get() {
        val stage = LocalStage.current
        return if (!stage.compact) Modifier.padding(bottom = StartBlock.NOTICE_ROOM.px)
        else Modifier.padding(top = (if (com.limelight.shell.ps.PLAYSTATION_SUPPORTED) StartBlock.compactInset(stage) else 0f).px, bottom = StartBlock.COMPACT_LIFT.px)
    }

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

    /** A compact stage's lift under today's scrolling column (the variants of [StartFit] keep the whole area). */
    const val COMPACT_LIFT = 40f

    /** The notice's distance under the pill, and the widest it is there. */
    const val NOTICE_GAP = 48f
    const val NOTICE_WIDTH = 1200f

    /**
     * Where a compact stage's scrolling column starts under its content area's top: under the PC | PlayStation switch, which stands
     * [SettingsLayout.TABS_HEIGHT] high at [SettingsLayout.tabsY] (the settings' tab row). The column's own ring room
     * (`CENTER_RING_ROOM`, 24, the gap between neighbouring blocks) then keeps the heading clear of it.
     */
    fun compactInset(stage: com.limelight.shell.ui.StageMetrics): Float =
        SettingsLayout.tabsY(stage) + SettingsLayout.TABS_HEIGHT - SettingsLayout.area(stage).top

    /**
     * The height the pill [pill] high reports to its column (any one unit): a standard stage's notice hangs in [NOTICE_ROOM] outside
     * the centring; a compact stage's scrolling column must hold the notice [notice] high [gap] ([NOTICE_GAP]) under it, or its
     * viewport cuts it away.
     */
    fun pillExtent(pill: Int, notice: Int, gap: Int, compact: Boolean): Int = if (compact) pill + gap + notice else pill

    /**
     * The block's height from the heading's glyph tops to the pill's bottom at interface scale 1, PC tab: measured on the Odin at 16:9
     * (2026-12-14) as 790 from the heading to the notice's bottom, less [NOTICE_ROOM].
     */
    const val REFERENCE_HEIGHT = 790f - NOTICE_ROOM

    /** One line of a circle's label (Figtree 26 at its 1.2 line height), at interface scale 1. */
    const val LABEL_LINE = 26f * 1.2f

    /**
     * The parts of [REFERENCE_HEIGHT] that zoom with the interface size: the heading (Unbounded 44, line 1.24), its note (26, line 1.4),
     * one line of the circles' label and the two lines their status keeps (20, line 1.2). The rest (gaps, circles, pill) keeps its size.
     */
    private const val SCALED = 44f * 1.24f + 26f * 1.4f + LABEL_LINE + 2f * 20f * 1.2f

    /**
     * The block's height at interface scale [textScale] with the circles' longest label on [labelLines] lines (a full-size label
     * wraps to two, [com.limelight.shell.ui.CircleRowLayout.LABEL_LINES]).
     */
    fun height(textScale: Float, labelLines: Int = 1): Float =
        REFERENCE_HEIGHT + (textScale - 1f) * SCALED + (labelLines - 1) * LABEL_LINE * textScale

    /** Where a block [height] high starts on a standard stage with [area]: centred in the area less [NOTICE_ROOM]. */
    fun top(area: com.limelight.shell.ui.ContentArea, height: Float = REFERENCE_HEIGHT): Float =
        area.top + (area.height - NOTICE_ROOM - height) / 2f

    /** Whether the block and its notice fit [area] without scrolling. */
    fun fits(area: com.limelight.shell.ui.ContentArea, height: Float = REFERENCE_HEIGHT): Boolean = area.fits(height + NOTICE_ROOM)
}

/**
 * The start screen's smaller heading with the room of a status line under it, on both sides, so they keep the heading, circles and
 * pill level (#179). The PlayStation side shows internet play's state there (owner, 2026-12-12); the PC side, and a PlayStation side
 * without a PS5, leave it empty. Today's layout keeps one line's room and a [status] that wraps hangs into the gap below; the
 * variants give it the measured [statusRoom] of the taller side ([StartFit]).
 */
@Composable
internal fun StartHeading(title: String, sub: String, status: (@Composable () -> Unit)? = null, statusRoom: Float = StartFit.STATUS_LINE) {
    androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(StartFit.STATUS_GAP.px)) {
        Heading(title, sub, small = true)
        val line = statusRoom.px
        Layout(content = { status?.invoke() }) { measurables, constraints ->
            val placeable = measurables.firstOrNull()?.measure(constraints.copy(minWidth = 0, minHeight = 0))
            layout(placeable?.width ?: 0, line.roundToPx()) { placeable?.place(0, 0) }
        }
    }
}

/** The start screen's notice: quiet 18 px text, centred under the pill or start-aligned beside it. */
@Composable
private fun startNoticeStyle(align: TextAlign): TextStyle =
    TextStyle(color = LocalDelosColors.current.text3, fontFamily = Figtree, fontSize = 18.tpx, lineHeight = 1.4.em, textAlign = align)

/**
 * A start screen side's settings [pill] with its quiet [notice] (two lines at most under it). The pill pops in after the circles, the
 * notice rises in on its own after it (owner, 2026-12-06). Today's layout: on a standard stage the notice hangs below the pill without
 * taking part in the column's centring; a compact stage's scrolling column holds it. A variant ([StartPlan]) keeps the taller side's
 * notice room under the pill, or stands the notice beside it ([StartFit.Fit.noticeBeside]), so both sides stay level (#179).
 */
@Composable
internal fun StartPill(notice: String, plan: StartPlan, pill: @Composable () -> Unit) {
    val fit = plan.fit
    if (fit.noticeBeside) {
        // The pill and the notice's lines on one line, the pill on their middle
        Row(Modifier.heightIn(min = maxOf(com.limelight.shell.ui.PILL_HEIGHT, plan.noticeBeside).px),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(StartFit.NOTICE_BESIDE_GAP.px)) {
            pill()
            BasicText(notice, style = startNoticeStyle(TextAlign.Start), modifier = Modifier.staggerEntrance().width(plan.noticeWidth.px))
        }
        return
    }
    val gap = StartBlock.NOTICE_GAP.px
    val compact = LocalStage.current.compact
    val today = fit.layout == StartFit.Layout.TODAY
    val room = plan.notice.px
    androidx.compose.ui.layout.Layout(content = {
        pill()
        BasicText(notice, style = startNoticeStyle(TextAlign.Center), modifier = Modifier.staggerEntrance().widthIn(max = StartBlock.NOTICE_WIDTH.px))
    }) { (button, text), constraints ->
        val b = button.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val n = text.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val g = gap.roundToPx()
        val height = if (today) StartBlock.pillExtent(b.height, n.height, g, compact) else b.height + g + room.roundToPx()
        layout(b.width, height) {
            b.place(0, 0)
            n.place((b.width - n.width) / 2, b.height + g)
        }
    }
}

/** One item of a start screen side, as it is measured: its [label] and status line ([meta] with its [metaDot]). */
internal class StartItem(val label: String, val meta: String?, val metaDot: Color? = null)

/**
 * A start screen side's texts (the PC or the PlayStation side): its heading's [sub], its [items] (the last is "Pair a new PC" / "Add
 * console"), its settings [pill], its [notice] and the heading's [status] line. Both sides' are measured together ([StartColumn]).
 */
internal class StartSide(val sub: String, val items: List<StartItem>, val pill: String, val notice: String, val status: (@Composable () -> Unit)? = null)

/**
 * The layout [StartColumn] chose ([fit]) and what its parts need: the circles' [scale] (null: today's, the stage's own), the notice's
 * room under the pill ([notice]) and beside it ([noticeBeside], [noticeWidth] wide), the taller side's each.
 */
internal class StartPlan(val fit: StartFit.Fit, val notice: Float, val noticeBeside: Float, val noticeWidth: Float) {
    val scale: Float? get() = if (fit.beside) fit.side / com.limelight.shell.ui.CircleRowLayout.BIG_CIRCLE else null
}

/** The PC side's texts: the paired PCs (online first) and "Pair a new PC". */
@Composable
internal fun pcStartSide(paired: List<Pc>, startup: Startup): StartSide = StartSide(
    sub = stringResource(if (paired.isEmpty()) R.string.devices_start_pair_note else R.string.devices_start_choose_note),
    items = paired.map { pc -> StartItem(pc.name, pcStatus(pc, pc.uuid == startup.defaultPc), if (pc.online) OnlineGreen else null) } +
        StartItem(stringResource(R.string.devices_pair_new), stringResource(R.string.devices_pair_new_meta)),
    pill = stringResource(R.string.devices_pc_settings),
    notice = stringResource(R.string.devices_start_notice),
)

/** [StartColumn]'s subcomposition slots. */
private enum class StartSlot { HEADING, STATUS, BELOW, BESIDE, PILL, NOTICE, NOTICE_BESIDE, SHOWN }

/**
 * A start screen side's column (docs/DESIGN_SYSTEM.md L10; owner, 2026-12-15, prototype `build/audit-protos/start`, variant B): the
 * [heading], the [circles] and the [pill], in the layout [StartFit] picks from both [sides]' parts measured as drawn, so the PC and the
 * PlayStation side always take the same one and stand level (#179). Today's centred column where it fits; else the labels beside the
 * circles in a column centred in the content area (a compact stage: under the PC | PlayStation switch), which never scrolls; the last
 * resort scrolls.
 */
@Composable
internal fun StartColumn(
    title: String, sides: List<StartSide>,
    heading: @Composable (StartPlan) -> Unit, circles: @Composable (StartPlan) -> Unit, pill: @Composable (StartPlan) -> Unit,
) {
    val stage = LocalStage.current
    val quiet = remember { com.limelight.shell.ui.EntranceStagger(enabled = false) }
    val inset = if (stage.compact && com.limelight.shell.ps.PLAYSTATION_SUPPORTED) StartBlock.compactInset(stage) else 0f
    // The content's width: the stage less its 72 px sides (a compact stage's column keeps 48 px more inside them)
    val width = stage.stageWidth - 2f * Compact.SIDE - stage.safe.left - stage.safe.right - (if (stage.compact) 2f * Compact.MARGIN else 0f)
    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        // Stage px → layout px
        val k = stage.dpPerPx * density
        val loose = Constraints(maxWidth = constraints.maxWidth)
        // The tallest (widest) of the parts as drawn: never placed, so never seen or focused
        fun probe(slot: StartSlot, limit: Constraints = loose, wide: Boolean = false, content: @Composable () -> Unit): Float =
            (subcompose(slot) { CompositionLocalProvider(com.limelight.shell.ui.LocalEntranceStagger provides quiet, content = content) }
                .map { it.measure(limit) }.maxOfOrNull { if (wide) it.width else it.height } ?: 0) / k
        val items = sides.flatMap { it.items }
        val below = if (stage.compact) loose else Constraints(maxWidth = (com.limelight.shell.ui.CircleRowLayout.ITEM_WIDTH * k).toInt())
        val pillWidth = probe(StartSlot.PILL, wide = true) { sides.forEach { PillButton(it.pill, Symbols.SETTINGS, {}) } }
        val noticeWidth = StartFit.noticeWidth(width, pillWidth)
        val parts = StartFit.Parts(
            heading = probe(StartSlot.HEADING) { sides.forEach { Heading(title, it.sub, small = true) } },
            status = probe(StartSlot.STATUS) { sides.forEach { it.status?.invoke() } },
            below = probe(StartSlot.BELOW, below) { items.forEach { CircleItemText(it.label, it.meta, it.metaDot, big = true, fixed = if (stage.compact) null else com.limelight.shell.ui.CircleRowLayout.ITEM_WIDTH, beside = false) { 1f } } },
            beside = probe(StartSlot.BESIDE) { items.forEach { CircleItemText(it.label, it.meta, it.metaDot, big = true, fixed = null, beside = true) { 1f } } },
            notice = probe(StartSlot.NOTICE, Constraints(maxWidth = (width * k).toInt())) {
                sides.forEach { BasicText(it.notice, style = startNoticeStyle(TextAlign.Center), modifier = Modifier.widthIn(max = StartBlock.NOTICE_WIDTH.px)) }
            },
            noticeBeside = probe(StartSlot.NOTICE_BESIDE) { sides.forEach { BasicText(it.notice, style = startNoticeStyle(TextAlign.Start), modifier = Modifier.width(noticeWidth.px)) } },
        )
        val area = SettingsLayout.area(stage).height
        val fit = StartFit.choose(parts, StartFit.Stage(stage.compact, stage.compactScale, area, inset))
        val plan = StartPlan(fit, parts.notice, parts.noticeBeside, noticeWidth)
        val shown = subcompose(StartSlot.SHOWN) {
            // A variant's column starts under the switch on a compact stage
            val under = Modifier.padding(top = (if (inset > 0f) inset + StartFit.SWITCH_GAP else 0f).px)
            val blocks: @Composable () -> Unit = {
                heading(plan)
                Spacer(Modifier.height(fit.gapTop.px))
                circles(plan)
                Spacer(Modifier.height(fit.gapPill.px))
                pill(plan)
            }
            when (fit.layout) {
                StartFit.Layout.TODAY -> CenterColumn(gap = StartFit.GAP, StartLift) { heading(plan); circles(plan); pill(plan) }
                StartFit.Layout.SCROLL -> CenterColumn(gap = 0f, under, scroll = true) { blocks() }
                else -> Box(under.fillMaxSize().contentAreaPadding(), contentAlignment = Alignment.Center) {
                    // Its headline and circles enter one after the other (docs/GUI.md, "Motion"); measured at its full height, it never scrolls
                    EntranceScope {
                        // A compact stage keeps its 48 px margins, which the circles' row reaches over to the stage's edges
                        Column(Modifier.wrapContentHeight(unbounded = true).then(if (stage.compact) Modifier.fillMaxWidth().padding(horizontal = Compact.MARGIN.px) else Modifier),
                            horizontalAlignment = Alignment.CenterHorizontally) { blocks() }
                    }
                }
            }
        }.single().measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight))
        layout(constraints.maxWidth, constraints.maxHeight) { shown.place(0, 0) }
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
