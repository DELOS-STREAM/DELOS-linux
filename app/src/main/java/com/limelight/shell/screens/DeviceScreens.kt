package com.limelight.shell.screens

import androidx.compose.foundation.background
import com.limelight.shell.ui.GlassRole
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import com.limelight.shell.settings.storedLabel
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.xbox.XBOX_SUPPORTED
import com.limelight.shell.side.ShellSide
import com.limelight.shell.side.SideSwitch
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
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
import com.limelight.shell.ui.BarZoom
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.LocalStatusBarEdges
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenInsets
import com.limelight.shell.ui.StatusBarLayout
import com.limelight.shell.ui.compact
import com.limelight.shell.ui.placeBetween
import com.limelight.shell.ui.LocalFeedback
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.popEntrance
import com.limelight.shell.ui.staggerEntrance
import com.limelight.shell.ui.PillButton
import com.limelight.shell.ui.focusEffects
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.glassHalo
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx
import com.limelight.shell.ui.pillLine
import com.limelight.shell.ui.restShadow

/**
 * The start screen on every launch (GUI.md): the paired PCs in circles, the default one marked, and
 * the current profile in the top-left corner (switch or create one there).
 */
@Composable
fun StartScreen(profiles: Profiles, store: ProfileStore, pcs: List<Pc>, startup: Startup, repo: com.limelight.shell.data.PcRepository) {
    val res = textResources()
    val actions = LocalDeviceActions.current
    val shell = LocalShell.current
    val paired = com.limelight.shell.data.startOrder(pcs)
    // The focus starts on the first circle from the left; back on this screen it returns to the element the user was on (owner,
    // 2026-12-06), as long as it is still there
    val focusKey = StartFocus.pc?.takeIf { key -> key == StartFocus.ADD || key == StartFocus.SETTINGS || paired.any { it.uuid == key } }
        ?: paired.firstOrNull()?.uuid ?: StartFocus.ADD
    val first = remember { FocusRequester() }
    val active by ShellSide.active.collectAsStateWithLifecycle()
    // Coming back from another tab the PC circles are new: the focus goes to the remembered element again, not the profile chip
    if (!ShellSide.swiping && active == PlatformSide.PC) {
        InitialFocus(first, focusKey)
        com.limelight.shell.ui.RestoresScreenFocus(first)
    }
    // The PC the focus is on, for the companion screen's card of it (null on the "Pair a new PC" circle: the welcome or fallback card shows)
    var focusedUuid by remember { mutableStateOf<String?>(null) }
    PublishCompanionPc(paired.firstOrNull { it.uuid == focusedUuid && active == PlatformSide.PC }, PcContext.START, startup.defaultPc)
    // A tablet's card follows the circle the focus is on (a PC's uuid or StartFocus.ADD); the pill keeps the last one
    var cardKey by remember { mutableStateOf(focusKey.takeIf { it != StartFocus.SETTINGS } ?: paired.firstOrNull()?.uuid ?: StartFocus.ADD) }
    // The sides: L1 / R1 (through the shell's shoulder hook, prototype F) or a tap on a tab; a change sounds like a Settings tab
    val feedback = LocalFeedback.current
    val switchSide: (PlatformSide) -> Unit = { side ->
        if (side != ShellSide.active.value) {
            feedback.play(Cue.TAB)
            ShellSide.set(side)
        }
    }
    val directSwitch: (PlatformSide) -> Unit = { side ->
        ShellSide.endSwipe()
        switchSide(side)
        // Even selecting the current tab cancels an unfinished swipe.
        ShellSide.set(side)
    }
    // A platform with the PC side alone (DELOS for Linux without a console host) has nothing to switch to
    val shownSides = PlatformSide.shown
    if (shownSides.size > 1) androidx.compose.runtime.DisposableEffect(shell, shownSides) {
        // The sides go round: past the last one comes the first (owner, 2026-12-27)
        val handler: (Int) -> Unit = { dir -> directSwitch(shownSides[Math.floorMod(shownSides.indexOf(ShellSide.active.value) + dir, shownSides.size)]) }
        shell.onShoulder = handler
        onDispose { if (shell.onShoulder === handler) shell.onShoulder = null }
    }
    val stage = LocalStage.current
    // The sides' texts, measured together so all take the same layout and stand level (#179)
    val name = profiles.current?.name
    val title = if (name != null) stringResource(R.string.devices_start_greeting, name) else stringResource(R.string.devices_start_welcome)
    val pcSide = pcStartSide(paired, startup)
    val psSide = if (PlatformSide.PLAYSTATION in shownSides) com.limelight.shell.ps.psStartSide() else null
    // Read only while the app offers XBOX (a release without it holds nothing of the account)
    val xbox = if (XBOX_SUPPORTED) com.limelight.shell.xbox.rememberXboxStart() else null
    // The PC and PlayStation sides alone decide the column: the XBOX side takes their heights and never moves them (owner, 2026-12-27)
    val sides = listOfNotNull(pcSide, psSide)
    StartWorldPager(switchSide, overlay = {
        Box(Modifier.fillMaxSize()) {
            val compact = stage.compact
            // The profile stays on the hint bar's line; the mode switch always stays on the status bar's line, the header (owner,
            // 2026-12-18: on a compact stage too), between its clusters
            profiles.current?.let {
                ProfileChip(profiles, store, Modifier.align(Alignment.BottomStart)
                    .padding(start = (Compact.SIDE + stage.safe.left).px, bottom = ((if (compact) 12f else 22f) + stage.safe.bottom).px), shrink = compact)
            }
            if (shownSides.size > 1) SideSwitch(shownSides, ShellSide.preview, directSwitch,
                y = stage.safe.top + (Compact.STATUS_BAR * BarZoom.factor - SettingsLayout.TABS_HEIGHT) / 2f,
                onBar = true)
            StartVersion(Modifier.align(Alignment.BottomEnd))
        }
    }) { shown ->
        if (shown == PlatformSide.XBOX) {
            if (XBOX_SUPPORTED && xbox != null) com.limelight.shell.xbox.XboxStartContent(title, xbox, sides, requestFocus = !ShellSide.swiping)
        } else if (shown == PlatformSide.PLAYSTATION) {
            if (psSide != null) com.limelight.shell.ps.PsStartContent(title, psSide, sides, requestFocus = !ShellSide.swiping)
        } else if (shown == PlatformSide.PC) {
            // Kept when the PC side goes (another screen, the PlayStation tab), not while it loads: the first focus may land on
            // "Pair a new PC" before the PCs are there
            val lastFocus = remember { mutableStateOf<String?>(null) }
            androidx.compose.runtime.DisposableEffect(Unit) { onDispose { lastFocus.value?.let { StartFocus.pc = it } } }
            StartColumn(title, sides,
                heading = { plan -> StartHeading(title, pcSide.sub, statusRoom = plan.fit.statusRoom) },
                circles = { plan ->
                    Circles(beside = plan.fit.side.takeIf { plan.fit.beside }) {
                        // Every paired PC: the row scrolls when they do not fit.
                        paired.forEachIndexed { i, pc -> androidx.compose.runtime.key(pc.uuid) {
                            val default = pc.uuid == startup.defaultPc
                            val item = pcSide.items[i]
                            // Keyed by the PC: when the order changes (a PC comes online), a circle's state and callbacks stay its PC's
                            CircleItem(
                                Symbols.DESKTOP_WINDOWS, item.label,
                                onClick = { actions.connect(pc) },
                                modifier = if (pc.uuid == focusKey) Modifier.focusRequester(first) else Modifier,
                                meta = item.meta, metaDot = item.metaDot, big = true, selected = default, width = plan.item, scale = plan.scale,
                                beside = plan.fit.beside, contextMenu = startMenu(res, pc, default, actions),
                                onFocused = { focusedUuid = pc.uuid; cardKey = pc.uuid; lastFocus.value = pc.uuid; shell.startFocus = pc.uuid },
                            )
                        } }
                        val add = pcSide.items.last()
                        CircleItem(
                            Symbols.ADD_DEVICE, add.label, { shell.navigate(Screen.PairPc(back = Screen.Start)) },
                            modifier = if (focusKey == StartFocus.ADD) Modifier.focusRequester(first) else Modifier,
                            meta = add.meta, big = true, width = plan.item, scale = plan.scale, beside = plan.fit.beside,
                            onFocused = { focusedUuid = null; cardKey = StartFocus.ADD; lastFocus.value = StartFocus.ADD; shell.startFocus = StartFocus.ADD },
                        )
                    }
                },
                // Under the circles, centred, as the PlayStation side's settings (#179): the profile's settings for every PC, with
                // a word about DELOS and a thank-you under it (owner, 2026-12-06)
                pill = { plan ->
                    StartPill(pcSide.notice, plan) {
                        PillButton(pcSide.pill, Symbols.SETTINGS, { shell.navigate(Screen.Settings) },
                            Modifier.popEntrance().then(if (focusKey == StartFocus.SETTINGS) Modifier.focusRequester(first) else Modifier)
                                .onFocusChanged { if (it.isFocused) { lastFocus.value = StartFocus.SETTINGS; shell.startFocus = StartFocus.SETTINGS } })
                    }
                },
                card = { cover -> StartPcCard(cardKey, paired, cover, store, repo) },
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
 * A compact stage keeps its own lift. The PC | PlayStation switch stands in the header, so the column has the whole content area.
 */
@Composable @androidx.compose.runtime.ReadOnlyComposable
internal fun startLift(fit: StartFit.Fit): Modifier {
        val stage = LocalStage.current
        return if (!stage.compact) Modifier.padding(bottom = fit.noticeRoom.px)
        else Modifier.padding(bottom = StartBlock.COMPACT_LIFT.px)
    }

/**
 * The start screen's block on a standard stage (docs/DESIGN_SYSTEM.md L10: it never scrolls): the heading with its status line, the
 * circles and the settings pill, centred in the content area less the notice's room ([StartFit.noticeRoom]), with the notice hanging in
 * that room.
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
     * The height the pill [pill] high reports to its column (any one unit): a standard stage's notice hangs in [NOTICE_ROOM] outside
     * the centring; a compact stage's scrolling column must hold the notice [notice] high [gap] ([NOTICE_GAP]) under it, or its
     * viewport cuts it away.
     */
    fun pillExtent(pill: Int, notice: Int, gap: Int, compact: Boolean): Int = if (compact) pill + gap + notice else pill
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
    LocalDelosColors.current.let { TextStyle(color = it.text3, fontFamily = Figtree, fontSize = 20.tpx, lineHeight = 1.4.em, textAlign = align) }

/**
 * A start screen side's settings [pill] with its quiet [notice] (two lines at most under it). The pill pops in after the circles, the
 * notice rises in on its own after it (owner, 2026-12-06). Today's layout: on a standard stage the notice hangs below the pill without
 * taking part in the column's centring; a compact stage's scrolling column holds it. A variant ([StartPlan]) keeps the taller side's
 * notice room under the pill, or stands the notice beside it ([StartFit.Fit.noticeBeside]), so both sides stay level (#179). [follows]: the
 * notice of the side this one stands level with (the PC side's, for the XBOX side); its height counts, never the own one's.
 */
@Composable
internal fun StartPill(notice: String, plan: StartPlan, follows: String? = null, pill: @Composable () -> Unit) {
    val fit = plan.fit
    if (fit.noticeBeside) {
        // The pill and the notice's lines on one line, the pill on their middle; in a column that scrolls at their top, where it shows
        // without scrolling
        val line = maxOf(com.limelight.shell.ui.PILL_HEIGHT, plan.noticeBeside).px
        Row(if (follows != null) Modifier.height(line).wrapContentHeight(unbounded = true).heightIn(min = line) else Modifier.heightIn(min = line),
            verticalAlignment = if (fit.layout == StartFit.Layout.SCROLL) Alignment.Top else Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(StartFit.NOTICE_BESIDE_GAP.px)) {
            pill()
            BasicText(notice, style = startNoticeStyle(TextAlign.Start), modifier = Modifier.staggerEntrance().width(plan.noticeWidth.px))
        }
        return
    }
    val gap = fit.noticeGap.px
    val compact = LocalStage.current.compact
    val today = fit.layout == StartFit.Layout.TODAY
    val room = plan.notice.px
    androidx.compose.ui.layout.Layout(content = {
        pill()
        BasicText(notice, style = startNoticeStyle(TextAlign.Center), modifier = Modifier.staggerEntrance().widthIn(max = StartBlock.NOTICE_WIDTH.px))
        // Measured only
        if (follows != null) BasicText(follows, style = startNoticeStyle(TextAlign.Center), modifier = Modifier.widthIn(max = StartBlock.NOTICE_WIDTH.px))
    }) { parts, constraints ->
        val (button, text) = parts
        val b = button.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val n = text.measure(constraints.copy(minWidth = 0, minHeight = 0))
        val counted = parts.getOrNull(2)?.measure(constraints.copy(minWidth = 0, minHeight = 0))?.height ?: n.height
        val g = gap.roundToPx()
        val height = if (today) StartBlock.pillExtent(b.height, counted, g, compact) else b.height + g + room.roundToPx()
        layout(b.width, height) {
            b.place(0, 0)
            n.place((b.width - n.width) / 2, b.height + g)
        }
    }
}

/** One item of a start screen side, as it is measured: its [label] and status line ([meta] with its [metaDot], under the [status] where it has one). */
internal class StartItem(val label: String, val meta: String?, val metaDot: Color? = null, val status: com.limelight.shell.ui.CircleStatus? = null, val sentence: Boolean = false)

/**
 * A start screen side's texts (the PC or the PlayStation side): its heading's [sub], its [items] (the last is "Pair a new PC" / "Add
 * console"), its settings [pill], its [notice] and the heading's [status] line. Both sides' are measured together ([StartColumn]).
 */
internal class StartSide(val sub: String, val items: List<StartItem>, val pill: String, val notice: String, val status: (@Composable () -> Unit)? = null)

/**
 * The layout [StartColumn] chose ([fit]), the measured [parts] of the sides that decided it, which a side that only follows them stands on (the
 * XBOX side), and what its parts need: the circles' [scale] (null: today's, the stage's own), the notice's
 * room under the pill ([notice]) and beside it ([noticeBeside], [noticeWidth] wide), the taller side's each.
 */
internal class StartPlan(val fit: StartFit.Fit, val notice: Float, val noticeBeside: Float, val noticeWidth: Float, val parts: StartFit.Parts) {

    /** A tablet's column ([StartFit.Layout.TABLET]): the circles grown, the card of the focused PC under them. */
    val tablet: Boolean get() = fit.layout == StartFit.Layout.TABLET
    val scale: Float? get() = if (fit.beside || tablet) fit.side / com.limelight.shell.ui.CircleRowLayout.BIG_CIRCLE else null

    /** A tablet's item width around its grown circle ([StartFit.tabletItem]); null: the item's own. */
    val item: Float? get() = if (tablet) StartFit.tabletItem(fit.side) else null
}

/** The [side]'s notice under the settings pill. */
@Composable
internal fun startNotice(side: PlatformSide): String = stringResource(side.notice)

/** The PC side's texts: the paired PCs (online first) and "Pair a new PC". */
@Composable
internal fun pcStartSide(paired: List<Pc>, startup: Startup): StartSide = StartSide(
    sub = stringResource(if (paired.isEmpty()) R.string.devices_start_pair_note else R.string.devices_start_choose_note),
    items = paired.map { pc -> StartItem(pc.name, pcStatus(pc, pc.uuid == startup.defaultPc), if (pc.online) LocalDelosColors.current.status.online else null) } +
        StartItem(stringResource(R.string.devices_pair_new), stringResource(R.string.devices_pair_new_meta)),
    pill = stringResource(R.string.devices_pc_settings),
    notice = startNotice(PlatformSide.PC),
)

/** [StartColumn]'s subcomposition slots. */
private enum class StartSlot { HEADING, STATUS, BELOW, BESIDE, PILL, NOTICE, NOTICE_BESIDE, SHOWN }

/**
 * A start screen side's column (docs/DESIGN_SYSTEM.md L10; owner, 2026-12-15, prototype `build/audit-protos/start`, variant B): the
 * [heading], the [circles] and the [pill], in the layout [StartFit] picks from both [sides]' parts measured as drawn, so the PC and the
 * PlayStation side always take the same one and stand level (#179). Today's centred column where it fits; else the labels beside the
 * circles in a column centred in the content area (a compact stage: under the PC | PlayStation switch), which never scrolls; the last
 * resort scrolls. A tablet's column ([StartFit.Layout.TABLET]) holds the [card] of the focused PC between the circles and the pill; a side
 * without one keeps its room, so both sides stand level.
 */
@Composable
internal fun StartColumn(
    title: String, sides: List<StartSide>,
    heading: @Composable (StartPlan) -> Unit, circles: @Composable (StartPlan) -> Unit, pill: @Composable (StartPlan) -> Unit,
    card: (@Composable (cover: Float) -> Unit)? = null,
) {
    val stage = LocalStage.current
    val quiet = remember { com.limelight.shell.ui.EntranceStagger(enabled = false) }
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
            below = probe(StartSlot.BELOW, below) { items.forEach { CircleItemText(it.label, it.meta, it.metaDot, big = true, fixed = if (stage.compact) null else com.limelight.shell.ui.CircleRowLayout.ITEM_WIDTH, beside = false, it.status) { 1f } } },
            beside = probe(StartSlot.BESIDE) { items.forEach { CircleItemText(it.label, it.meta, it.metaDot, big = true, fixed = null, beside = true, it.status) { 1f } } },
            notice = probe(StartSlot.NOTICE, Constraints(maxWidth = (width * k).toInt())) {
                sides.forEach { BasicText(it.notice, style = startNoticeStyle(TextAlign.Center), modifier = Modifier.widthIn(max = StartBlock.NOTICE_WIDTH.px)) }
            },
            noticeBeside = probe(StartSlot.NOTICE_BESIDE) { sides.forEach { BasicText(it.notice, style = startNoticeStyle(TextAlign.Start), modifier = Modifier.width(noticeWidth.px)) } },
        )
        val area = SettingsLayout.area(stage).height
        val fit = StartFit.choose(parts, StartFit.Stage(stage.compact, stage.compactScale, area, stage.stageWidth))
        val plan = StartPlan(fit, parts.notice, parts.noticeBeside, noticeWidth, parts)
        val shown = subcompose(StartSlot.SHOWN) {
            val blocks: @Composable () -> Unit = {
                heading(plan)
                Spacer(Modifier.height(fit.gapTop.px))
                circles(plan)
                if (plan.tablet) {
                    // The column's gap (a tablet's notice keeps it too)
                    Spacer(Modifier.height(fit.noticeGap.px))
                    Box(Modifier.height(StartFit.cardHeight(fit.cardCover).px), contentAlignment = Alignment.Center) { card?.invoke(fit.cardCover) }
                }
                Spacer(Modifier.height(fit.gapPill.px))
                pill(plan)
            }
            when (fit.layout) {
                StartFit.Layout.TODAY -> CenterColumn(gap = fit.todayGap, startLift(fit)) { heading(plan); circles(plan); pill(plan) }
                StartFit.Layout.SCROLL -> CenterColumn(gap = 0f, scroll = true) { blocks() }
                else -> WholeColumn { blocks() }
            }
        }.single().measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight))
        layout(constraints.maxWidth, constraints.maxHeight) { shown.place(0, 0) }
    }
}

/** A column that fits, centred in the content area: it never scrolls, so no glow in it is cut. */
@Composable
private fun WholeColumn(content: @Composable () -> Unit) {
    val stage = LocalStage.current
    Box(Modifier.fillMaxSize().contentAreaPadding(), contentAlignment = Alignment.Center) {
        // Its headline and circles enter one after the other (docs/GUI.md, "Motion"); measured at its full height, it never scrolls
        EntranceScope {
            // A compact stage keeps its 48 px margins, which the circles' row reaches over to the stage's edges
            Column(Modifier.wrapContentHeight(unbounded = true).then(if (stage.compact) Modifier.fillMaxWidth().padding(horizontal = Compact.MARGIN.px) else Modifier),
                horizontalAlignment = Alignment.CenterHorizontally) { content() }
        }
    }
}

/** A way to stand a [CircleColumn]'s [heading], over circles of [circle] stage px (a compact stage scales them). */
internal class CircleStep(val circle: Float = com.limelight.shell.ui.CircleRowLayout.BIG_CIRCLE, val heading: @Composable () -> Unit) {
    val big: Boolean get() = circle == com.limelight.shell.ui.CircleRowLayout.BIG_CIRCLE
}

/** How a [CircleColumn]'s circles stand under [step]'s heading: [CircleItem]'s `big`, `scale` and `beside`. */
internal class CirclePlan(val step: CircleStep, val beside: Boolean, val scale: Float?) {
    val big: Boolean get() = step.big
}

/**
 * A page that is a heading over a row of circles (Devices, Pair a PC, the PlayStation find step). A compact stage measures the [steps]'
 * headings and the texts of [items] as drawn and takes [StartFit.row]'s fit before anything shows, so nothing is cut or scrolls while
 * smaller circles, or labels beside them, still fit (L12); every other stage shows the first step.
 */
@Composable
internal fun CircleColumn(gap: Float, steps: List<CircleStep>, items: List<StartItem>, circles: @Composable RowScope.(CirclePlan) -> Unit) {
    val stage = LocalStage.current
    if (!stage.compact) {
        val plan = CirclePlan(steps.first(), beside = false, scale = null)
        CenterColumn(gap) {
            plan.step.heading()
            Circles { circles(plan) }
        }
        return
    }
    val quiet = remember { com.limelight.shell.ui.EntranceStagger(enabled = false) }
    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        val k = stage.dpPerPx * density
        val loose = Constraints(maxWidth = constraints.maxWidth)
        // As in [StartColumn]: the tallest as drawn, never placed
        fun height(slot: Any, content: @Composable () -> Unit): Float =
            (subcompose(slot) { CompositionLocalProvider(com.limelight.shell.ui.LocalEntranceStagger provides quiet, content = content) }
                .maxOfOrNull { it.measure(loose).height } ?: 0) / k
        val measured = steps.mapIndexed { i, step ->
            StartFit.RowStep(
                heading = height("heading$i") { Box { step.heading() } }, circle = step.circle,
                below = height("below$i") { items.forEach { CircleItemText(it.label, it.meta, it.metaDot, step.big, fixed = null, beside = false, it.status, wrap = true, sentence = it.sentence) { 1f } } },
            )
        }
        val beside = height(StartSlot.BESIDE) { items.forEach { CircleItemText(it.label, it.meta, it.metaDot, big = true, fixed = null, beside = true, it.status) { 1f } } }
        val fit = StartFit.row(measured, beside, gap, StartFit.Stage(compact = true, stage.compactScale, SettingsLayout.area(stage).height))
        val step = steps[fit.step]
        val plan = CirclePlan(step, fit.beside, fit.side / step.circle)
        val shown = subcompose(StartSlot.SHOWN) {
            // The circles are the lowest part beside their labels: a scrolling column would cut the focused one's glow
            if (fit.beside && !fit.scrolls) WholeColumn {
                step.heading()
                Spacer(Modifier.height((gap * stage.compactScale).px))
                Circles(beside = fit.side) { circles(plan) }
            } else CenterColumn(gap) {
                step.heading()
                Circles(beside = fit.side.takeIf { fit.beside }) { circles(plan) }
            }
        }.single().measure(Constraints.fixed(constraints.maxWidth, constraints.maxHeight))
        layout(constraints.maxWidth, constraints.maxHeight) { shown.place(0, 0) }
    }
}

/** A [CircleItem] of a [CircleColumn]: [item]'s texts, standing as [plan] says. */
@Composable
internal fun PlannedCircle(
    plan: CirclePlan, item: StartItem, icon: String, onClick: () -> Unit, modifier: Modifier = Modifier, selected: Boolean = false, pulse: Boolean = false,
    contextMenu: ContextMenu? = null, onFocused: () -> Unit,
) = CircleItem(
    icon, item.label, onClick, modifier, meta = item.meta, metaDot = item.metaDot, big = plan.big, selected = selected, pulse = pulse, scale = plan.scale,
    contextMenu = contextMenu, onFocused = onFocused, beside = plan.beside, status = item.status, sentence = item.sentence, wrapLabel = true,
)

/**
 * A tablet start screen's card about the focused PC ([key]: a uuid of [paired]; owner, 2026-12-18, #306; prototype
 * `build/tablet-proto/start.html`, B): its state, name and address; the games last played on it ([PcRepository.recentApps], their
 * covers); the video the profile streams at (its resolution, frame rate, codec and HDR: DELOS keeps stream settings per profile, not per
 * PC). On "Pair a new PC" how pairing goes. [StartFit.cardHeight] high (covers [cover] high) for every PC; it crossfades as the focus moves.
 */
@Composable
private fun StartPcCard(key: String, paired: List<Pc>, cover: Float, store: ProfileStore, repo: com.limelight.shell.data.PcRepository) {
    val colors = LocalDelosColors.current
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(34.px)
    val reduced = com.limelight.shell.ui.LocalReducedMotion.current
    // The covers play their animated artwork as on Home: only while the start screen is shown and nothing covers it, never with reduced
    // motion or the system's animations off (rememberArtworkMotion), never on a TV (ArtworkStore.animatedFile), not while the PlayStation
    // world is shown; one ticker for the card
    val artMotion = rememberArtworkMotion { it == com.limelight.shell.Screen.Start && ShellSide.preview == PlatformSide.PC }
    val ticker = com.limelight.shell.ui.rememberAnimationTicker(artMotion.value)
    val art = remember(ticker, artMotion) { DashboardArt(ticker, artMotion, androidx.compose.runtime.mutableStateOf(emptySet())) }
    androidx.compose.animation.Crossfade(key, label = "startPcCard",
        animationSpec = androidx.compose.animation.core.tween(if (reduced) com.limelight.shell.ui.Motion.FADE else 280)) { shownKey ->
        val shown = paired.firstOrNull { it.uuid == shownKey }
        Row(
            Modifier.height(StartFit.cardHeight(cover).px).glassHalo(shape).clip(shape).glass(GlassRole.PANEL, colors.surface, shape).border(1.px, colors.line, shape)
                .padding(horizontal = 44.px, vertical = StartFit.CARD_PAD.px),
            horizontalArrangement = Arrangement.spacedBy(48.px),
        ) {
            if (shown == null) {
                CardSection(stringResource(R.string.devices_pair_new), Modifier.width(640.px)) {
                    CardTitle(stringResource(R.string.pairing_pc_with_pin))
                    CardLine(stringResource(R.string.pairing_pin_note), lines = 2)
                }
                return@Row
            }
            val status = stringResource(if (shown.online) R.string.devices_status_online else if (shown.canWake) R.string.devices_status_asleep else R.string.devices_status_offline)
            CardSection(status, Modifier.widthIn(max = 420.px)) {
                CardTitle(shown.name)
                val details = shown.details
                (details.activeAddress ?: details.localAddress ?: details.manualAddress ?: details.remoteAddress)?.address?.let { CardLine(it) }
            }
            val recent by androidx.compose.runtime.produceState(emptyList<com.limelight.shell.data.App>(), shown.uuid) { value = repo.recentApps(shown, 4) }
            if (recent.isNotEmpty()) {
                CardDivider()
                CardSection(stringResource(R.string.home_badge_last_played)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(18.px)) {
                        recent.forEach { app ->
                            CardArt(shown, app, Modifier.size((cover * 2f / 3f).px, cover.px)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(16.px)), animated = art)
                        }
                    }
                }
            }
            CardDivider()
            CardSection(stringResource(R.string.settings_section_video)) { streamLines(store).forEach { CardLine(it) } }
        }
    }
}

/** The profile's video settings as the settings rows name them: the resolution, the frame rate, the codec (and HDR where it is on). */
@Composable
internal fun streamLines(store: ProfileStore): List<String> {
    val res = textResources()
    val profiles by store.profiles.collectAsStateWithLifecycle()
    val stream = remember(store, profiles.currentId) { com.limelight.shell.settings.StreamSettingsStore(store.catalog, store::settings) }
    val values by stream.values.collectAsStateWithLifecycle()
    return remember(values, store.catalog) {
        fun label(key: String): String? = store.catalog.all.firstOrNull { it.key == key }?.let { spec ->
            stream.value(spec)?.let { spec.storedLabel(it) }
        }
        val codec = label("video_format")
        val hdr = store.catalog.all.firstOrNull { it.key == "checkbox_enable_hdr" }?.let { stream.value(it) == true } == true
        listOfNotNull(label("list_resolution"), label("list_fps"), if (hdr && codec != null) res.getString(R.string.home_meta_join, codec, "HDR") else codec)
    }
}

/** One part of [StartPcCard]: its [eyebrow] over its content, [CARD_GAP][StartFit.CARD_GAP] apart. */
@Composable
private fun CardSection(eyebrow: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(StartFit.CARD_GAP.px)) {
        Box(Modifier.height(StartFit.CARD_EYEBROW.px), contentAlignment = Alignment.CenterStart) {
            OverviewEyebrow(eyebrow, LocalDelosColors.current.text3, size = 14)
        }
        content()
    }
}

@Composable
private fun CardTitle(text: String) = BasicText(text, maxLines = 1, overflow = TextOverflow.Ellipsis,
    style = TextStyle(color = LocalDelosColors.current.text, fontFamily = com.limelight.shell.ui.Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 30.tpx))

@Composable
private fun CardLine(text: String, lines: Int = 1) = BasicText(text, maxLines = lines, overflow = TextOverflow.Ellipsis,
    style = TextStyle(color = LocalDelosColors.current.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 24.tpx))

@Composable
private fun CardDivider() = Box(Modifier.width(1.px).fillMaxHeight().background(LocalDelosColors.current.line))

internal object StartFocus {
    const val ADD = "add"
    const val SETTINGS = "settings"
    /** The profile chip in the bottom-left corner (only for [aHint]; the focus never returns there). */
    const val PROFILE = "profile"
    /** On the XBOX side the account of its cloud half, the halves' switch (a TV focuses it) and, without an account, the two ways to begin. */
    const val CARD = "game_pass"
    const val HALF_CONSOLES = "half_consoles"
    const val HALF_CLOUD = "half_cloud"
    const val ENTRY = "entry"
    const val ENTRY_CLOUD = "entry_cloud"
    /** "Add console" of the XBOX side (only for [aHint]: there it adds, on the others it pairs). */
    const val XBOX_ADD = "xbox_add"
    var pc: String? = null
    var console: String? = null
    var xbox: String? = null

    /**
     * What A does on the focused element [key] of either side ([ShellState.startFocus]), for the hint bar: connect to a PC or console,
     * pair a new one, open the settings, the profiles or the cloud's games (Steam Deck, 2026-12-19: "Connect" showed on PC settings).
     */
    fun aHint(key: String?): Int = when (key) {
        ADD -> R.string.shell_hint_pair
        XBOX_ADD -> R.string.xbox_hint_add
        ENTRY, ENTRY_CLOUD, HALF_CONSOLES, HALF_CLOUD -> R.string.shell_hint_select
        CARD, SETTINGS, PROFILE -> R.string.shell_hint_open
        else -> R.string.shell_hint_connect
    }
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

/**
 * The version in the welcome's info pill (owner, 2026-12-27), on both sides of the start screen: over the button hints, flush with their
 * right end, in the gap the content area keeps free above them ([ScreenInsets.CORNER_PILL_LIFT]). Display only.
 */
@Composable
private fun StartVersion(modifier: Modifier) {
    val stage = LocalStage.current
    val bottom = ScreenInsets.footerContent(ScreenFooter.HINT_BAR, stage.safe.bottom) + ScreenInsets.CORNER_PILL_LIFT
    Box(modifier.padding(end = (Compact.SIDE * BarZoom.factor + stage.safe.right).px, bottom = bottom.px).staggerEntrance()) {
        Chip(Symbols.VERSION, appVersionLabel(textResources()))
    }
}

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
                clickCue = null, onLookChange = { focused = it; if (it) shell.startFocus = StartFocus.PROFILE },
            )
            .restShadow(CircleShape, focused)
            .glassHalo(CircleShape)
            .clip(CircleShape)
            .glass(GlassRole.CONTROL, colors.surface, CircleShape)
            .border(1.px, colors.pillLine, CircleShape)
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
        Symbol(Symbols.EXPAND_MORE, 28.tpx, if (focused) colors.accentText else colors.text3)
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
    com.limelight.shell.ui.RestoresScreenFocus(first)
    var focusedUuid by remember { mutableStateOf<String?>(null) }
    PublishCompanionPc(paired.firstOrNull { it.uuid == focusedUuid }, PcContext.DEVICES, defaultPc)
    val online = LocalDelosColors.current.status.online
    val items = paired.map { pc ->
        StartItem(pc.name, stringResource(when {
            pc.uuid == activeUuid && pc.online -> R.string.devices_status_connected
            pc.online -> R.string.devices_status_online
            pc.canWake -> R.string.devices_status_asleep
            else -> R.string.devices_status_offline
        }), online.takeIf { pc.online })
    } + StartItem(stringResource(R.string.devices_pair_new), stringResource(R.string.devices_pair_new_meta))
    val heading = CircleStep { Heading(stringResource(R.string.devices_title), stringResource(R.string.devices_note)) }
    CircleColumn(gap = 48f, listOf(heading), items) { plan ->
        paired.forEachIndexed { i, pc ->
            val active = pc.uuid == activeUuid
            val menu = deviceMenu(res, pc, active, actions)
            PlannedCircle(
                plan, items[i], Symbols.DESKTOP_WINDOWS,
                onClick = {
                    feedback.play(Cue.MENU_OPEN)
                    shell.openLayer(Layer.Context(menu, tracker.bounds()), tracker)
                },
                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                selected = active,
                onFocused = { focusedUuid = pc.uuid },
            )
        }
        PlannedCircle(
            plan, items.last(), Symbols.ADD_DEVICE, { shell.navigate(Screen.PairPc(back = Screen.Devices)) },
            modifier = if (paired.isEmpty()) Modifier.focusRequester(first) else Modifier,
            onFocused = { focusedUuid = null },
        )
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
