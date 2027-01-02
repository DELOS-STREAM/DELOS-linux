package com.limelight.shell.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import com.limelight.R
import com.limelight.shell.platform.stringResource
import com.limelight.shell.settings.SettingsPage
import com.limelight.shell.ui.FadeThrough
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.TvLook
import com.limelight.shell.ui.rememberScrollAnchor
import com.limelight.shell.ui.rememberTv
import com.limelight.shell.ui.stageUnit
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.FocusBreath
import com.limelight.shell.ui.FocusedListNavigation
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.SelectionPillHost
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.compact
import com.limelight.shell.ui.compactScale
import com.limelight.shell.ui.px
import com.limelight.shell.ui.targetPx
import com.limelight.shell.ui.tpx
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/** One tab of a [TabStrip]: its icon (none: the label alone), its label and a count beside it (0: none). */
@Immutable
internal data class HeaderTab(val icon: String?, val label: String, val badge: Int = 0)

/**
 * The header row of the settings family (Settings, the PlayStation settings, the per-game settings; owner, 2026-12-18): ONE row at the
 * content area's top ([SettingsLayout.top]) with the screen's title flush with the content's left edge, the tab row in the middle and a
 * round button (Search; per game Reset all) flush with the content's right edge. The tabs keep their labels; a row wider than its room
 * scrolls in it, and only a room too narrow to show [MIN_VISIBLE_TABS] whole labelled tabs shows the unselected ones as icons ([collapses]).
 */
internal object SettingsHeaderLayout {
    /** The title on the row (Unbounded SemiBold): smaller than the old 46 px title over the tabs. */
    const val TITLE_SIZE = 34f

    /** Between the title's end and the L1 badge's visible edge. */
    const val TITLE_GAP = 32f

    /** A scrolling row shows at least this many whole labelled tabs; a narrower room collapses the unselected tabs to their icons. */
    const val MIN_VISIBLE_TABS = 3

    /** A tab's own padding at each end and between its icon, label and count ([TabPill]); [TAB_PAD] is scaled with a compact stage. */
    const val TAB_PAD = 25f
    const val TAB_GAP = 14f

    /** The count beside a tab's label: 9 px at each side of 16 px bold digits (about 10 px each). */
    fun badgeWidth(count: Int): Float = if (count <= 0) 0f else 18f + 10f * count.toString().length

    /** The room a caller keeps at each side of a tab ([TabFocus.CALLER_PAD] on a compact stage). */
    fun callerPad(stage: StageMetrics): Float = if (stage.compact) TabFocus.CALLER_PAD else 5f

    /** The width of a labelled tab (stage px) whose label is [labelWidth] wide, with its caller's room. */
    fun tabWidth(stage: StageMetrics, labelWidth: Float, icon: Boolean, badge: Int): Float =
        2f * callerPad(stage) + 2f * TAB_PAD * stage.compactScale + (if (icon) SettingsLayout.TAB_ICON + TAB_GAP else 0f) + labelWidth +
            badgeWidth(badge).let { if (it > 0f) TAB_GAP + it else 0f }

    /**
     * Whether a row of labelled tabs [tabWidths] wide shows its unselected tabs as icons alone: only where its [room] (stage px, between the
     * title and the button) is too narrow to show [MIN_VISIBLE_TABS] of them even while it scrolls. A row that fits, or scrolls with
     * three tabs in view, keeps every label.
     */
    fun collapses(room: Float, tabWidths: List<Float>): Boolean =
        tabWidths.size > MIN_VISIBLE_TABS && room < MIN_VISIBLE_TABS * tabWidths.average().toFloat()

    /** The room the tabs get between a title [titleWidth] wide and a button [buttonWidth] wide (0: none) on [stage]. */
    fun tabsRoom(stage: StageMetrics, titleWidth: Float, buttonWidth: Float): Float {
        val margin = SettingsLayout.margin(stage)
        val button = if (buttonWidth > 0f) buttonWidth + SettingsLayout.SEARCH_GAP else 0f
        return stage.stageWidth - 2f * margin - titleWidth - TITLE_GAP - button
    }
}

/** The labelled widths of [tabs] on this stage ([SettingsHeaderLayout.tabWidth]), for [SettingsHeaderLayout.collapses]. */
@Composable
internal fun rememberTabWidths(tabs: List<HeaderTab>): List<Float> {
    val stage = LocalStage.current
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = SettingsLayout.TAB_LABEL.tpx)
    val k = stage.dpPerPx * androidx.compose.ui.platform.LocalDensity.current.density
    val labels = tabs.map { it.label }
    return remember(labels, tabs.map { it.badge }, stage, k) {
        tabs.map { SettingsHeaderLayout.tabWidth(stage, measurer.measure(it.label, style, maxLines = 1).size.width / k, it.icon != null, it.badge) }
    }
}

/**
 * A row of tabs between its shoulder badges ([shoulders], [ShoulderLabel]): one [TabPill] per entry of [tabs], [selected] on the accent pill of
 * the surrounding [SelectionPillHost]. [collapse]: the unselected tabs show their icons alone ([SettingsHeaderLayout.collapses]). [shoulders]
 * false: the badges stand outside the strip ([SettingsHeader]). [starts], [ends]: an anchored row ([ScrollAnchor]) records where each tab
 * starts and ends in the strip (px) there, and its tabs do not bring themselves into view. On a TV [chosen] is given to the selected tab and
 * [onFocus] hears of a tab taking (true) or losing the focus; Down goes back to the row of [list] focused last.
 */
@Composable
internal fun TabStrip(tabs: List<HeaderTab>, selected: Int, collapse: Boolean, shoulders: Boolean = true,
                      starts: FloatArray? = null, ends: FloatArray? = null, chosen: FocusRequester? = null, list: FocusedListNavigation<*>? = null,
                      onFocus: ((Int, Boolean) -> Unit)? = null, onSelect: (Int) -> Unit) {
    val pad = SettingsHeaderLayout.callerPad(LocalStage.current)
    if (shoulders) ShoulderLabel(com.limelight.shell.ui.GlyphRole.LEFT_SHOULDER)
    tabs.forEachIndexed { i, tab ->
        val place = if (starts == null) Modifier else Modifier.onPlaced {
            if (i < starts.size) starts[i] = it.positionInParent().x
            if (ends != null && i < ends.size) ends[i] = it.positionInParent().x + it.size.width
        }
        val focus = (if (chosen != null && i == selected) Modifier.focusRequester(chosen) else Modifier)
            .then(if (onFocus != null) Modifier.onFocusChanged { onFocus(i, it.hasFocus) } else Modifier)
            .then(if (chosen != null && list != null) Modifier.focusProperties { down = list.returnTarget() } else Modifier)
        TabPill(tab.icon, tab.label, i == selected, place.then(focus).padding(horizontal = pad.px), tab.badge, collapse = collapse,
            bringIntoView = starts == null) { onSelect(i) }
    }
    if (shoulders) ShoulderLabel(com.limelight.shell.ui.GlyphRole.RIGHT_SHOULDER)
}

/** A settings screen's [header] in a scope of its own: another selected tab composes the header, not the screen, which still shows the tab before ([TabTurn]). */
@Composable
internal fun HeaderScope(header: @Composable () -> Unit) = header()

/** A settings screen's title on its header row ([SettingsHeaderLayout.TITLE_SIZE], one line). */
@Composable
internal fun HeaderTitle(text: String) {
    val colors = LocalDelosColors.current
    BasicText(text, Modifier, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = colors.text, fontFamily = Unbounded,
        fontWeight = FontWeight.SemiBold, fontSize = SettingsHeaderLayout.TITLE_SIZE.tpx))
}

/**
 * A settings screen's title: [entries] ("Settings", or a game's name), or on a subpage its [page]'s name under [over] (the look of one game's
 * title, [EyebrowTitle]). They change as the content does (Directional fade-through).
 */
@Composable
internal fun SettingsTitle(page: SettingsPage?, over: String, entries: @Composable () -> Unit = { HeaderTitle(stringResource(R.string.settings_screen_title)) }) {
    val still = LocalReducedMotion.current || TvLook.on
    FadeThrough(page, travel = { _, to -> if (still) 0 else if (to == null) -1 else 1 }, contentKey = { it?.id }, label = "settingsTitle") { shown ->
        if (shown == null) entries() else EyebrowTitle(over, stringResource(shown.label), whole = true)
    }
}

/**
 * The settings family's header row ([SettingsHeaderLayout]) at [y], [height] high: [title] at the content's left edge (it keeps its whole
 * width, or at most [titleKeeps] stage px where the tabs need the room: a game's name), the [tabs] placed by [TabRowLayout] between it and
 * [button] (exactly centred on the stage while that leaves them inside their room, else flush against the button; scrolling where they are
 * wider than the room), and [button] flush with the content's right edge. Everything is centred on the row's height.
 *
 * A breathing row (docs/DESIGN_SYSTEM.md, "Breathing row"): while [button] has the focus ([buttonBreath]) the tabs give way toward the
 * start, so its focus edge keeps the focus air from the R1 badge in every frame ([SettingsLayout.circleGive]).
 *
 * The L1 and R1 badges stand outside the tabs: in a row that scrolls, L1 stays right after the title and R1 right before [button]
 * (owner, 2026-12-18: R1 scrolled out of sight). The tabs are an anchored row (docs/DESIGN_SYSTEM.md, "Anchored row inertia";
 * [ScrollAnchor]): the selected tab glides to the first slot, just clear of the start fade, until the row reaches its end; from there only
 * the selection moves on. A row that fits does not scroll.
 *
 * On a TV the focus walks the tabs, so they stand still (owner, 2026-12-24, as on Apple TV): the row moves only as far as the focused tab
 * (else the selected one) needs to be seen whole ([TabRowLayout.intoView]), nothing else scrolls it, and Up from the [list]'s first row, or
 * Down from the status bar, lands on the selected tab.
 *
 * The artwork screen's compact header is the same row (owner, 2026-12-19): its game chip is the [title] ([titleFills]: it keeps exactly
 * [titleKeeps] = `ArtworkLayout.CHIP_MIN`, is never asked its own width (a marquee cannot tell it) and fills what the tabs leave), [gap]
 * 24 to the L1 badge, no button, and the tabs flush with the content's right edge ([centred] false). [modifier] moves the whole row (a
 * breathing opening above it).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun SettingsHeader(
    y: Float, tabs: List<HeaderTab>, selected: Int, onSelect: (Int) -> Unit, title: @Composable () -> Unit,
    height: Float = SettingsLayout.TABS_HEIGHT, titleKeeps: Float = Float.MAX_VALUE,
    buttonBreath: FocusBreath? = null, gap: Float = SettingsHeaderLayout.TITLE_GAP, centred: Boolean = true, titleFills: Boolean = false,
    modifier: Modifier = Modifier, list: FocusedListNavigation<*>? = null, button: (@Composable () -> Unit)? = null,
) {
    val stage = LocalStage.current
    val margin = SettingsLayout.margin(stage)
    val widths = rememberTabWidths(tabs)
    val scroll = rememberScrollState()
    val anchor = rememberScrollAnchor(scroll)
    val reduced = LocalReducedMotion.current
    val unit = stageUnit()
    val tv = rememberTv()
    val starts = remember(tabs.size) { FloatArray(tabs.size) { Float.NaN } }
    val ends = remember(tabs.size) { FloatArray(tabs.size) { Float.NaN } }
    val chosen = remember { FocusRequester() }
    if (tv) list?.tabs = chosen
    var focusedTab by remember(tabs.size) { mutableIntStateOf(-1) }
    var anchored by remember { mutableStateOf(false) }
    // A title of another width (a subpage's): the tabs glide to their new place, they never jump
    var titleWants by remember { mutableFloatStateOf(Float.NaN) }
    val titleWidth = remember { Animatable(Float.NaN) }
    LaunchedEffect(titleWants) {
        if (titleWidth.value.isNaN() || reduced) titleWidth.snapTo(titleWants)
        else titleWidth.animateTo(titleWants, if (tv) tween(Motion.INFO_OUT, easing = Motion.Ease) else spring(Motion.GEO_DAMPING, Motion.GEO_STIFFNESS, .5f))
    }
    LaunchedEffect(selected, tabs.size, focusedTab) {
        if (selected !in tabs.indices) return@LaunchedEffect
        // Once the row is laid out (its tab known and its length too); the first time at once, where the screen opens. Again when the row or its
        // room changes its length (a count on a tab, a subpage's title): the selected tab stays whole
        snapshotFlow { scroll.maxValue to scroll.viewportSize }.collectLatest { (end, room) ->
            if (end == Int.MAX_VALUE) return@collectLatest
            while (starts[selected].isNaN()) withFrameNanos { }
            val target = if (tv) {
                val shown = if (focusedTab in tabs.indices) focusedTab else selected
                TabRowLayout.intoView(anchor.rest, starts[shown], ends[shown], room.toFloat(), TabRowLayout.SCROLL_SPARE * unit, (end + room).toFloat())
            } else starts[selected] - TAB_SCROLL_FADE * unit
            anchor.anchor(target - scroll.value, reduced || !anchored)
            anchored = true
        }
    }
    val select by rememberUpdatedState(onSelect)
    // Kept between the frames: made while measuring, it was composed again each time the header was measured
    val strip: @Composable (collapse: Boolean) -> Unit = { collapse ->
        // The anchor alone moves the row: a focused tab does not bring itself into view against its glide
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoAutoScroll) {
            val entry = if (tv) Modifier.focusProperties {
                onEnter = { if (requestedFocusDirection == FocusDirection.Up || requestedFocusDirection == FocusDirection.Down) chosen.requestFocus() }
            }.focusGroup() else Modifier
            SelectionPillHost(entry.height(targetPx(SettingsLayout.TABS_HEIGHT)).tabScroll(scroll)) {
                TabStrip(tabs, selected, collapse, shoulders = false, starts = starts, ends = ends, chosen = if (tv) chosen else null, list = if (tv) list else null,
                    onFocus = if (tv) { i, has -> if (has) focusedTab = i else if (focusedTab == i) focusedTab = -1 } else null, onSelect = { select(it) })
            }
        }
    }
    val labelled: @Composable () -> Unit = { strip(false) }
    val collapsed: @Composable () -> Unit = { strip(true) }
    SubcomposeLayout(modifier.offset(y = y.px).fillMaxWidth().height(height.px)) { constraints ->
        val k = stage.dpPerPx * density
        val width = constraints.maxWidth
        val rowHeight = constraints.maxHeight
        val edge = margin * k
        val outset = SHOULDER_OUTSET * k
        val gapPx = gap * k
        val action = button?.let { subcompose(Slot.BUTTON, it).first().measure(Constraints(maxHeight = rowHeight)) }
        val heading = subcompose(Slot.TITLE, title).first()
        val whole = if (titleFills) titleKeeps * k else minOf(heading.maxIntrinsicWidth(rowHeight).toFloat(), titleKeeps * k)
        titleWants = whole
        val titleRoom = titleWidth.value.let { if (it.isNaN()) whole else it }
        val left = edge + titleRoom + gapPx
        val right = width - edge - (action?.let { it.width + SettingsLayout.SEARCH_GAP * k } ?: 0f)
        val collapse = SettingsHeaderLayout.collapses((right - left) / k, widths)
        val loose = Constraints(maxHeight = rowHeight)
        val l1 = subcompose(Slot.L1) { ShoulderLabel(com.limelight.shell.ui.GlyphRole.LEFT_SHOULDER) }.first().measure(loose)
        val r1 = subcompose(Slot.R1) { ShoulderLabel(com.limelight.shell.ui.GlyphRole.RIGHT_SHOULDER) }.first().measure(loose)
        val tabRow = subcompose(Slot.TABS, if (collapse) collapsed else labelled).first()
        val badges = l1.width + r1.width
        val placement = TabRowLayout.place(width.toFloat(), badges + tabRow.maxIntrinsicWidth(rowHeight).toFloat(), outset, left, right, centred)
        val row = tabRow.measure(Constraints(maxWidth = (placement.width.roundToInt().coerceAtMost(width) - badges).coerceAtLeast(0), maxHeight = rowHeight))
        // The title has what the placed row leaves it (its whole width, unless the tabs scroll and it is longer than [titleKeeps]); a row that
        // overhangs its room by up to TabRowLayout.OVERHANG takes that from the gap, never from the title
        val name = heading.measure(Constraints(maxWidth = maxOf(whole, placement.x + outset - gapPx - edge).roundToInt(), maxHeight = rowHeight))
        layout(width, rowHeight) {
            name.place(edge.roundToInt(), (rowHeight - name.height) / 2)
            val give = if (action != null && buttonBreath != null) {
                val room = (width - edge - action.width - (placement.x + placement.width - outset)) / k
                SettingsLayout.circleGive(action.width / k, room, buttonBreath.progress) * k
            } else 0f
            val x = placement.x - give
            l1.place(IntOffset(x.roundToInt(), (rowHeight - l1.height) / 2))
            row.place(IntOffset((x + l1.width).roundToInt(), (rowHeight - row.height) / 2))
            r1.place(IntOffset((x + l1.width + row.width).roundToInt(), (rowHeight - r1.height) / 2))
            action?.place((width - edge - action.width).roundToInt(), (rowHeight - action.height) / 2)
        }
    }
}

private enum class Slot { TITLE, L1, TABS, R1, BUTTON }
