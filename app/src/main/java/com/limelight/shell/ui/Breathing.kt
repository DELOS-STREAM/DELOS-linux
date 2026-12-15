package com.limelight.shell.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.ParentDataModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.offset
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Breathing rows (docs/DESIGN_SYSTEM.md, "Breathing row"; owner, 2026-12-15, prototype `build/focus-row-protos`, variant A): a row or a
 * stack of controls rests at its own design gap, never under the focus air ([FocusSpacing.AIR]). When one of them takes the focus, the
 * gaps beside it open just enough for its focus edge at the top of its spring ([FocusLook.peakReach]) to keep the focus air from its
 * neighbours; the group splits there and its parts slide apart ([BreathAnchor]). Each element has one progress (0 at rest, 1 open) that
 * opens in [OPEN] ms on [EaseOut] and closes in [CLOSE] ms on [Motion.EaseInOut], neither overshooting; a gap opens by the larger of its
 * two elements' progress times their [target]. The opening leads the element's own lit look (its ring fades in over
 * [Motion.FOCUS_RING_IN] and it grows on the focus spring over [Motion.FOCUS]) and the closing trails it shrinking back, so the focus air
 * holds in every frame, also when the focus comes back halfway (BreathingTest).
 */
object Breathing {
    /** How fast a gap opens for a newly focused element: with its ring's fade-in, ahead of its lift. */
    const val OPEN = Motion.FOCUS_RING_IN

    /** How fast it closes again: the focus spring's time, on [Motion.EaseInOut], so it starts slower than the element shrinks back. */
    const val CLOSE = Motion.FOCUS

    /** A breathing group's resting gap: its design [gap], never under the focus air. */
    fun rest(gap: Float): Float = maxOf(gap, FocusSpacing.AIR)

    /**
     * How far a gap resting [rest] apart opens beside an element with [look], [size] long along the group's axis, when it has the focus:
     * its edge at the spring's top keeps the focus air, whole stage pixels.
     */
    fun target(look: FocusLook, size: Float, rest: Float): Float = maxOf(0f, ceil(look.peakReach(size) + FocusSpacing.AIR - rest - 1e-3f))

    /**
     * The shift of each of a group's elements along its axis (stage px) when its gaps open by [openings] (one per gap, n − 1 for n
     * elements): the group splits at every opened gap and keeps its [anchor] in place.
     */
    fun shifts(openings: FloatArray, anchor: BreathAnchor): FloatArray {
        val n = openings.size + 1
        val total = openings.sum()
        val out = FloatArray(n)
        var before = 0f
        for (i in 0 until n) {
            out[i] = when (anchor) {
                BreathAnchor.START -> before
                BreathAnchor.CENTER -> before - total / 2f
                BreathAnchor.END -> before - total
            }
            if (i < openings.size) before += openings[i]
        }
        return out
    }

    /**
     * The openings of a group's gaps: gap j (between elements j and j + 1) opens by the larger of element j's [progress] times its
     * target toward that gap ([after]) and element j + 1's toward it ([before]).
     */
    fun openings(progress: FloatArray, before: FloatArray, after: FloatArray): FloatArray =
        FloatArray((progress.size - 1).coerceAtLeast(0)) { j -> maxOf(progress[j] * after[j], progress[j + 1] * before[j + 1]) }

    /**
     * Label slide-away (docs/DESIGN_SYSTEM.md, Patterns): how far a label that rests [air] stage px from where its element's focused
     * outer edge will reach slides away while the element has the focus, so it keeps the focus air ([FocusSpacing.AIR]); 0 where it
     * already does. Animate it with [animateLabelSlide].
     */
    fun labelSlide(air: Float): Float = maxOf(0f, FocusSpacing.AIR - air)
}

/**
 * The label slide-away of a focused element's own label ([Breathing.labelSlide]: [distance] stage px while [focused], 0 at rest), in step
 * with the element's growth ([durationMillis], its focus duration) on [EaseOut], so the text never overshoots; reduced motion: at once.
 * Draw the label moved by it (a graphicsLayer translation), so nothing else shifts.
 */
@Composable
fun animateLabelSlide(focused: Boolean, distance: Float, durationMillis: Int = Motion.FOCUS, label: String = "labelSlide"): State<Float> =
    animateFloatAsState(
        if (focused) distance else 0f,
        if (LocalReducedMotion.current) snap() else tween(durationMillis, easing = EaseOut),
        label = label,
    )

/**
 * Two neighbours of a breathing group that are not one [FocusRow] or [FocusColumn] (a dialog's last field over its buttons): the focus
 * look of the one [before] and of the one [after] (null: none, it never opens the gap), their sizes along the axis and their design [gap].
 */
@Immutable
data class BreathingPair(val before: FocusLook?, val beforeSize: Float, val after: FocusLook?, val afterSize: Float, val gap: Float) {
    /** The gap at rest. */
    val rest: Float get() = Breathing.rest(gap)

    /** How far the gap opens with the element before it at [beforeProgress] and the one after it at [afterProgress] (their [FocusBreath]s). */
    fun opening(beforeProgress: Float, afterProgress: Float): Float = maxOf(
        before?.let { beforeProgress * Breathing.target(it, beforeSize, rest) } ?: 0f,
        after?.let { afterProgress * Breathing.target(it, afterSize, rest) } ?: 0f,
    )
}

/** Which part of a breathing group stays in place while its gaps open: its start (a column's top), its centre, or its end. */
enum class BreathAnchor { START, CENTER, END }

/**
 * A handle on one element's breath, for groups that are not one [FocusRow] or [FocusColumn] (a dialog's fields over its buttons, a
 * screen that places its parts itself): [BreathingPair.opening] reads its [progress]. Give it to [breathingItem] (or [FocusRow],
 * [TextFieldPill]).
 */
@Stable
class FocusBreath {
    internal var item by mutableStateOf<BreathingItemNode?>(null)

    /** 0 at rest, 1 while the element has the focus (animated). */
    val progress: Float get() = item?.progress?.value ?: 0f

    /** The element's focus look, null before it is laid out. */
    val look: FocusLook? get() = item?.look
}

/**
 * Makes this element one of a breathing group's: [look] is its focus look. [lit]: whether it looks focused, when its caller knows
 * (focusEffects: also while its context menu holds the look); null follows the focus of the element or anything inside it.
 */
fun Modifier.breathingItem(look: FocusLook, lit: Boolean? = null, breath: FocusBreath? = null): Modifier =
    this then BreathingItemElement(look, lit, breath)

/** The gap before this element in a [FocusRow] or [FocusColumn] (its rest, stage px), instead of the group's own. */
fun Modifier.gapBefore(gap: Float): Modifier = this then GapBeforeElement(gap)

/** What a breathing group reads from a child: its breathing [item] (none: it never opens a gap) and its own [gapBefore]. */
internal data class BreathingData(val item: BreathingItemNode?, val gapBefore: Float?)

internal class BreathingItemNode(var look: FocusLook, var lit: Boolean?, var breath: FocusBreath?) :
    Modifier.Node(), ParentDataModifierNode, FocusEventModifierNode, CompositionLocalConsumerModifierNode {
    val progress = Animatable(0f)
    private var on = false
    private var job: Job? = null

    override fun onAttach() {
        breath?.item = this
        lit?.let { set(it, animate = false) }
    }

    override fun onDetach() {
        if (breath?.item === this) breath?.item = null
        job = null
    }

    override fun Density.modifyParentData(parentData: Any?): Any? = when (parentData) {
        null -> BreathingData(this@BreathingItemNode, null)
        is BreathingData -> parentData.copy(item = this@BreathingItemNode)
        else -> parentData
    }

    override fun onFocusEvent(focusState: FocusState) {
        if (lit == null) set(focusState.hasFocus)
    }

    fun set(value: Boolean, animate: Boolean = true) {
        if (value == on) return
        on = value
        if (!isAttached) return
        val reduced = currentValueOf(LocalReducedMotion)
        job?.cancel()
        job = coroutineScope.launch {
            val to = if (value) 1f else 0f
            if (reduced || !animate) progress.snapTo(to)
            else progress.animateTo(to, if (value) tween(Breathing.OPEN, easing = EaseOut) else tween(Breathing.CLOSE, easing = Motion.EaseInOut))
        }
    }
}

private data class BreathingItemElement(val look: FocusLook, val lit: Boolean?, val breath: FocusBreath?) : ModifierNodeElement<BreathingItemNode>() {
    override fun create() = BreathingItemNode(look, lit, breath)
    override fun update(node: BreathingItemNode) {
        node.look = look
        if (node.breath !== breath) {
            if (node.breath?.item === node) node.breath?.item = null
            node.breath = breath
            breath?.item = node
        }
        node.lit = lit
        lit?.let { node.set(it) }
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "breathingItem"
    }
}

private class GapBeforeNode(var gap: Float) : Modifier.Node(), ParentDataModifierNode {
    override fun Density.modifyParentData(parentData: Any?): Any? = when (parentData) {
        null -> BreathingData(null, gap)
        is BreathingData -> parentData.copy(gapBefore = gap)
        else -> parentData
    }
}

private data class GapBeforeElement(val gap: Float) : ModifierNodeElement<GapBeforeNode>() {
    override fun create() = GapBeforeNode(gap)
    override fun update(node: GapBeforeNode) {
        node.gap = gap
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "gapBefore"
    }
}

/**
 * Where a breathing group's ends are now relative to its rest (stage px; for a glass behind it that breathes along, the top
 * navigation's): [start] ≤ 0 is how far its first element moved toward the start, [end] ≥ 0 how far its last moved toward the end.
 */
@Stable
class BreathingEdges {
    internal var shifts: () -> FloatArray = { FloatArray(0) }
    val start: Float get() = shifts().firstOrNull() ?: 0f
    val end: Float get() = shifts().lastOrNull() ?: 0f
}

/**
 * Adds [space] stage px after this element ([before]: before it), along the row or, when not [horizontal], down the column, read in
 * layout each frame: a breathing gap kept as the element's own padding, for a group laid out by its own code (the PlayStation sign-in's
 * Keep pill gives way with its gap; the letter picker's keys and pills move down under the focused field or pills). [stagePx]: [stageUnit].
 */
fun Modifier.breathingSpace(stagePx: Float, horizontal: Boolean = true, before: Boolean = false, space: () -> Float): Modifier =
    layout { measurable, constraints ->
        val extra = (space() * stagePx).roundToInt().coerceAtLeast(0)
        val placeable = measurable.measure(if (horizontal) constraints.offset(horizontal = -extra) else constraints.offset(vertical = -extra))
        layout(placeable.width + (if (horizontal) extra else 0), placeable.height + (if (horizontal) 0 else extra)) {
            placeable.place(if (before && horizontal) extra else 0, if (before && !horizontal) extra else 0)
        }
    }

/** Draws this element (a glass behind a breathing row) wider by what the row's [edges] moved, at its own place: a layout read each frame. */
fun Modifier.breathingExtent(edges: BreathingEdges, stagePx: Float): Modifier = layout { measurable, constraints ->
    val start = (-edges.start * stagePx).roundToInt().coerceAtLeast(0)
    val end = (edges.end * stagePx).roundToInt().coerceAtLeast(0)
    val placeable = measurable.measure(Constraints.fixed((constraints.maxWidth + start + end).coerceAtLeast(0), constraints.maxHeight))
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(-start, 0) }
}

/**
 * A breathing row ([Breathing]): its children [gap] apart at rest (never under the focus air; a child's own [gapBefore] overrides it), centred
 * vertically; a child with a focus look of its own (focusEffects, [TextFieldPill], [breathingItem]) opens the gaps beside it while it
 * has the focus, and the row keeps its [anchor] in place. The row as a whole is a breathing element of the group it stands in (a
 * dialog's footer column) with [look]; [breath] hands that out. [edges]: where its ends are now, for a glass behind it.
 */
@Composable
fun FocusRow(
    look: FocusLook, gap: Float, modifier: Modifier = Modifier, anchor: BreathAnchor = BreathAnchor.CENTER, breath: FocusBreath? = null,
    edges: BreathingEdges? = null, content: @Composable () -> Unit,
) = BreathingGroup(horizontal = true, look, gap, modifier, anchor, breath, edges, Alignment.CenterHorizontally, content)

/**
 * A breathing column ([Breathing]): [FocusRow] on the vertical axis. Its children stand [gap] apart (a child's [gapBefore] overrides it;
 * a gap between two children without a focus look keeps its own value, under the focus air too: a title over its note), aligned by
 * [horizontalAlignment]; by default its top stays, so only what is under a focused element moves down.
 */
@Composable
fun FocusColumn(
    gap: Float, modifier: Modifier = Modifier, horizontalAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
    anchor: BreathAnchor = BreathAnchor.START, look: FocusLook = FocusSpacing.PILL, breath: FocusBreath? = null, content: @Composable () -> Unit,
) = BreathingGroup(horizontal = false, look, gap, modifier, anchor, breath, null, horizontalAlignment, content)

@Composable
private fun BreathingGroup(
    horizontal: Boolean, look: FocusLook, gap: Float, modifier: Modifier, anchor: BreathAnchor, breath: FocusBreath?, edges: BreathingEdges?,
    cross: Alignment.Horizontal, content: @Composable () -> Unit,
) {
    val k = stageUnit()
    Layout(content, modifier.breathingItem(look, breath = breath)) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(loose) }
        val items = measurables.map { it.breathingData() }
        val n = placeables.size
        val along = FloatArray(n) { (if (horizontal) placeables[it].width else placeables[it].height) / k }
        // A gap rests at its design value, never under the focus air where it stands beside an element with a focus look
        val rests = FloatArray((n - 1).coerceAtLeast(0)) { j ->
            val own = items[j + 1]?.gapBefore ?: gap
            if (items[j]?.item != null || items[j + 1]?.item != null) Breathing.rest(own) else own
        }
        val spaces = IntArray(rests.size) { ceil(rests[it] * k).toInt() }
        val before = FloatArray(n) { i -> if (i == 0) 0f else items[i]?.item?.let { Breathing.target(it.look, along[i], rests[i - 1]) } ?: 0f }
        val after = FloatArray(n) { i -> if (i == n - 1) 0f else items[i]?.item?.let { Breathing.target(it.look, along[i], rests[i]) } ?: 0f }
        fun shifts(): FloatArray {
            val progress = FloatArray(n) { items[it]?.item?.progress?.value ?: 0f }
            return Breathing.shifts(Breathing.openings(progress, before, after), anchor)
        }
        edges?.shifts = ::shifts
        val main = placeables.sumOf { if (horizontal) it.width else it.height } + spaces.sum()
        val crossSize = placeables.maxOfOrNull { if (horizontal) it.height else it.width } ?: 0
        val width = (if (horizontal) main else crossSize).coerceIn(constraints.minWidth, constraints.maxWidth)
        val height = (if (horizontal) crossSize else main).coerceIn(constraints.minHeight, constraints.maxHeight)
        layout(width, height) {
            // Read here, in placement: a frame of the breath places the children again and measures nothing
            val shift = shifts()
            var at = 0
            placeables.forEachIndexed { i, p ->
                val moved = at + (shift[i] * k).roundToInt()
                if (horizontal) p.place(moved, Alignment.CenterVertically.align(p.height, height))
                else p.place(cross.align(p.width, width, layoutDirection), moved)
                at += (if (horizontal) p.width else p.height) + (spaces.getOrNull(i) ?: 0)
            }
        }
    }
}

private fun Measurable.breathingData(): BreathingData? = parentData as? BreathingData
