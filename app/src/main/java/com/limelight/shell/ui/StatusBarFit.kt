package com.limelight.shell.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned

/**
 * The compact status bar's arithmetic (issue #9): where the top navigation sits between the brand cluster on the left (logo, wordmark, the
 * connected PC's dot) and the status cluster on the right (Wi-Fi, battery, clock), and what the bar gives up when they do not all fit.
 * Pure: the composable measures the clusters and asks here; `StatusBarFitTest` runs it over the compact stage widths.
 */
object StatusBarLayout {
    /** The bar's side margin (the display cutout comes on top) and the least air between the navigation and either cluster. */
    const val SIDE = Compact.SIDE
    /** About how wide the network, battery and clock are: where the picture under them is measured. */
    const val CLUSTER = 340f
    const val MIN_GAP = 24f

    /**
     * How far a full-size bar's content (the logo's left edge, the clock's right edge) stands from the screen's edge in stage pixels:
     * [SIDE] zoomed with the bar ([BarZoom]) and the cutout on that side.
     */
    fun edge(safe: Float): Float = SIDE * BarZoom.factor + safe

    /**
     * The back button at the start of the bar (`BackButton` of DELOS for Apple): its circle, its arrow and the gap after it, which goes
     * with it. It is for fingers, pointers and keyboards; a controller's B goes back ([BACK_RULE]).
     */
    const val BACK_SIZE = 68f
    const val BACK_ARROW = 34f
    const val BACK_GAP = 24f
    val BACK_RULE = InputKindRule.WITHOUT_CONTROLLER

    /**
     * A navigation button on a compact stage (64 elsewhere) and the pill's padding around the buttons. A focused button grows to 1.12
     * ([NAV_LOOK]; no ring, the transient pill glides to its scaled bounds). The pill never changes size (owner, 2026-12-16; an approved
     * exception to the focus air, docs/DESIGN_SYSTEM.md "Focus air"): its buttons ([NAV_SIZE] wide, [NAV_BUTTON] on a compact stage) stay
     * [NAV_GAP] apart and do not breathe. In every [StatusBarStep].
     */
    const val NAV_BUTTON = 56f
    const val NAV_SIZE = 64f
    const val NAV_GAP = 24f
    const val NAV_PADDING = 8f
    val NAV_LOOK = FocusLook(1.12f)

    /** The gap between Wi-Fi, battery and clock and the one between the battery and its percentage (normal, tight). */
    const val STATUS_GAP = 28f
    const val STATUS_GAP_TIGHT = 16f
    const val BATTERY_GAP = 10f
    const val BATTERY_GAP_TIGHT = 6f

    /** The width of a navigation pill of [buttons] buttons [button] wide and [gap] apart. */
    fun navWidth(buttons: Int, button: Float, gap: Float): Float =
        if (buttons <= 0) 0f else buttons * button + (buttons - 1) * gap + 2 * NAV_PADDING
}

/**
 * What the compact status bar gives up, in this order, when the navigation cannot keep its air: nothing, the status cluster's inner gaps
 * (the navigation's keep the focus rule's), then also the battery's percentage.
 */
enum class StatusBarStep(val tight: Boolean, val percent: Boolean) {
    FULL(tight = false, percent = true),
    TIGHT(tight = true, percent = true),
    NO_PERCENT(tight = true, percent = false),
}

/** The widths of the three parts of the bar for one [StatusBarStep]; 0 for a part that is not shown. */
class StatusBarWidths(val left: Float, val nav: Float, val right: Float)

/**
 * The result: the [step] that is drawn, the navigation's left edge [navX] (from the bar's left edge), whether it sits on the bar's
 * middle ([centred]) or in the middle of the free space between the clusters, and [fits]: false only when not even the last step
 * keeps the gap (then the navigation still sits in the middle of what is left).
 */
class StatusBarFit(val step: StatusBarStep, val navX: Float, val centred: Boolean, val fits: Boolean)

/**
 * Where something [width] wide goes between [start] and [end] (the free space, the gaps already taken off): on [centre] when it fits
 * there, else in the middle of the free space; null when the free space is narrower than it.
 */
fun placeBetween(start: Float, end: Float, width: Float, centre: Float): Float? {
    if (end - start < width) return null
    val centred = centre - width / 2f
    return if (centred >= start && centred + width <= end) centred else start + (end - start - width) / 2f
}

/**
 * Lays the compact status bar out on [width] pixels with the side margins [sideLeft] and [sideRight] (cutout included): tries the
 * [StatusBarStep]s in order ([widths] measures one) and takes the first whose navigation keeps [minGap] to both clusters, centred on
 * the middle of the bar when that leaves the gap, otherwise in the middle of the free space between the clusters. A cluster that is
 * not shown (width 0) needs no gap: the side margin is the limit there.
 */
fun fitStatusBar(width: Float, sideLeft: Float, sideRight: Float, minGap: Float, widths: (StatusBarStep) -> StatusBarWidths): StatusBarFit {
    val centre = sideLeft + (width - sideLeft - sideRight) / 2f
    var last: StatusBarWidths? = null
    for (step in StatusBarStep.entries) {
        val w = widths(step)
        last = w
        val start = sideLeft + w.left + if (w.left > 0f) minGap else 0f
        val end = width - sideRight - w.right - if (w.right > 0f) minGap else 0f
        val x = placeBetween(start, end, w.nav, centre) ?: continue
        return StatusBarFit(step, x, x == centre - w.nav / 2f, fits = true)
    }
    val w = last!!
    val start = sideLeft + w.left
    val end = width - sideRight - w.right
    return StatusBarFit(StatusBarStep.entries.last(), start + (end - start - w.nav) / 2f, centred = false, fits = false)
}

/**
 * What a header with a screen's own tabs on its line gives up, in this order, so that the selected tab's label is never cut (owner,
 * 2026-12-27; docs/DESIGN_SYSTEM.md, Tabs): the labels of the other tabs, the logo's wordmark, the battery's percentage, the tabs'
 * L1 / R1 badges. The same steps for every side of the start screen.
 */
enum class HeaderStep { FULL, ICONS, NO_WORDMARK, NO_PERCENT, NO_SHOULDERS }

/**
 * The widths of a tab row on the bar's line, raw pixels: with every label ([full]), with the longest one as the selected tab's ([icons], so
 * the step does not change with the selection) and that without the badges ([bare]); [gap]: its air to the bar's clusters; [last]: the
 * furthest the header goes for them (two tabs only lose their labels and then scroll, as before there was a third).
 */
@Immutable
data class HeaderTabs(val full: Float, val icons: Float, val bare: Float, val gap: Float, val last: HeaderStep = HeaderStep.entries.last())

/** The first [HeaderStep] in which [tabs] fit between the bar's clusters: [room] is what they leave in a step (less nothing); the last one where none does. */
fun headerStep(tabs: HeaderTabs, room: (HeaderStep) -> Float): HeaderStep = HeaderStep.entries.filter { it <= tabs.last }.firstOrNull { step ->
    val width = when (step) {
        HeaderStep.FULL -> tabs.full
        HeaderStep.NO_SHOULDERS -> tabs.bare
        else -> tabs.icons
    }
    width <= room(step) - 2f * tabs.gap
} ?: tabs.last

/**
 * What the status bar tells the screen under it, raw pixels from the stage's left edge (-1 until it is laid out): where its left cluster
 * (a desktop window's buttons on that side, the back button, the brand) ends and where its right cluster (Wi-Fi, battery, clock, a desktop
 * window's buttons on that side) starts. The start screen's mode switch on the bar's line stays between them.
 */
@Stable
class StatusBarEdges {
    var leftEndPx by mutableIntStateOf(-1)
    var rightStartPx by mutableIntStateOf(-1)

    /** The tabs a screen has on the bar's line now, and what the header gave up for them ([headerStep]). */
    var tabs by mutableStateOf<HeaderTabs?>(null)
    var step by mutableStateOf(HeaderStep.FULL)

    /**
     * What a screen draws on the bar's line that takes clicks (the start screen's mode switch), by element: its bounds in the window's
     * pixels ([Modifier.onStatusBarLine]). A desktop window's drag area under the bar leaves them out ([dragSpans]): the screen draws
     * them under the bar, so a drag area over them would take their clicks (DELOS-linux: the PC | PlayStation switch in a window).
     */
    val onBar = mutableStateMapOf<Any, Rect>()
}

/**
 * Reports this element's bounds to the status bar ([StatusBarEdges.onBar]) while it is composed: an element a screen places on the bar's
 * line that must keep its clicks under a desktop window's drag area.
 */
@Composable
fun Modifier.onStatusBarLine(): Modifier {
    val edges = LocalStatusBarEdges.current ?: return this
    val key = remember { Any() }
    DisposableEffect(edges) { onDispose { edges.onBar.remove(key) } }
    return onGloballyPositioned { coordinates ->
        val bounds = coordinates.boundsInRoot()
        if (edges.onBar[key] != bounds) edges.onBar[key] = bounds
    }
}

/**
 * The spans of a bar [width] px wide that a desktop window's drag area covers: all of it but the [holes] (start to end in the bar's pixels,
 * in any order, overlapping or reaching past the bar), so an element on the bar's line keeps its clicks. Empty spans are left out.
 */
fun dragSpans(width: Float, holes: List<ClosedFloatingPointRange<Float>>): List<ClosedFloatingPointRange<Float>> {
    val spans = ArrayList<ClosedFloatingPointRange<Float>>(holes.size + 1)
    var from = 0f
    for (hole in holes.sortedBy { it.start }) {
        val start = hole.start.coerceIn(0f, width)
        if (start > from) spans += from..start
        from = maxOf(from, hole.endInclusive.coerceIn(0f, width))
    }
    if (from < width) spans += from..width
    return spans
}

/** The [StatusBarEdges] of the shell's status bar; null where there is none (previews of single components). */
val LocalStatusBarEdges = staticCompositionLocalOf<StatusBarEdges?> { null }
