package com.limelight.shell.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInParent
import kotlinx.coroutines.CoroutineScope
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The dashboard cover row's scrolling, shared by every horizontal row that behaves like it (the dashboard, the overview's carousel and
 * similar games): each focus step glides the focused item to the row's anchor, the start of its content padding, so the previous item
 * peeks in through the start fade; at the end the row stops by itself with the last item resting before the end padding.
 *
 * On a phone or handheld the glide is the library filter's ([ListScrollDriver] through [FocusScroller]; owner, 2026-12-15): a step adds
 * its distance to what the running glide still has to go and keeps its velocity, so holding the D-pad glides on at a steady pace and
 * slows down softly at the last item; it aims no further than the row's end, so it lands there instead of stopping hard. A TV keeps
 * [Glide] (docs/gui/PERFORMANCE.md).
 */
object AnchorRow {
    /** The prototype's library scroll: easeOutCubic over 200 ms. A TV's focus step. */
    val Glide = tween<Float>(200, easing = CubicBezierEasing(.33f, 1f, .68f, 1f))

    /** The start fade's solid end (stage pixels): where the previous item peeks out. */
    const val START_SOLID = 120f
    const val END_SOLID = 260f
    const val END_CLEAR = 20f

    sealed interface Step {
        /** Scroll by [delta] pixels more to bring the item to the anchor. */
        data class Glide(val delta: Float) : Step
        /** The item's place is not known: jump to it. */
        data object Jump : Step
        /** The item already rests at the anchor, or the running glide already takes it there. */
        data object Stay : Step
    }

    /**
     * How to bring item [index] to the anchor, given the laid-out items' offsets from it now ([offsetOf]: null when not laid out), the
     * pixels a running glide still has to go ([remaining], forward positive) and the room left now towards the row's start ([back]) and
     * end ([forward]); null room: not known (the row's first or last item is not laid out), no limit.
     */
    fun step(index: Int, remaining: Float = 0f, back: Float? = null, forward: Float? = null, offsetOf: (Int) -> Int?): Step {
        val offset = offsetOf(index) ?: return Step.Jump
        val delta = aim(offset.toFloat(), remaining, back, forward)
        return if (abs(delta) < 1f) Step.Stay else Step.Glide(delta)
    }

    /**
     * The offset from the anchor of item [index] in a row whose items [first]..[last] are laid out ([offsetOf]): its own when it is laid
     * out, else counted on from the nearest laid-out item in steps of the laid-out items' pitch (from the second item on: the dashboard's
     * first cover is wide); null when fewer than two of those are laid out. A glide's fast steps run ahead of the layout (going left
     * the next item is soon past the row's start), and the spring glides there instead of jumping; [RowAnchor] corrects the course once
     * the item is laid out.
     */
    fun reach(index: Int, first: Int, last: Int, offsetOf: (Int) -> Int?): Int? {
        offsetOf(index)?.let { return it }
        val a = maxOf(first, 1)
        if (last <= a) return null
        val from = offsetOf(a) ?: return null
        val to = offsetOf(last) ?: return null
        val pitch = (to - from).toFloat() / (last - a)
        return kotlin.math.round(if (index < a) from - (a - index) * pitch else to + (index - last) * pitch).toInt()
    }

    /**
     * The scroll to add to a running glide with [remaining] pixels to go so an item [offset] pixels from the anchor now rests at it,
     * aimed no further than the room the row has now ([back], [forward]; null: no limit).
     */
    fun aim(offset: Float, remaining: Float, back: Float?, forward: Float?): Float {
        var to = offset
        if (forward != null) to = min(to, forward)
        if (back != null) to = max(to, -back)
        return to - remaining
    }

    /**
     * How far (pixels, forward positive) the row still glides past where a long-pressed item of it is drawn now, so its context menu
     * opens at once where the item comes to rest (its bounds moved back by that); null: wait a frame. [asked]: the row has taken the
     * press's focus step; [laidOut]: the row has been laid out since, with [restAtLayout] still to glide at that layout (the item's
     * bounds are that layout's); [restNow]: what is left to glide now. [frames]: frames waited: once nothing glides, an item the step
     * did not move (already at the anchor), moved at once (reduced motion) or that no step follows (the pointer's focus,
     * [PointerFocus]) rests where it is drawn after [MENU_FRAMES], each of which lays the row out.
     */
    fun menuRest(asked: Boolean, laidOut: Boolean, restAtLayout: Float, restNow: Float, frames: Int): Float? = when {
        asked && laidOut -> restAtLayout
        abs(restNow) < 1f && frames >= MENU_FRAMES -> 0f
        else -> null
    }

    /** Frames a long press waits before an item nothing glides takes the place it is drawn at as its resting place. */
    const val MENU_FRAMES = 2

    /**
     * How far (pixels, forward positive) the row still moves an item from where its last layout placed it ([laidOffset] from the
     * anchor) until the row rests: what the row has scrolled since that layout ([laidOffset] − [offsetNow], its offset in the row's
     * scroll state now) and what the glide still has to go ([remaining]). A glide step scrolls after the frame that asked for it has
     * been laid out and drawn, so between frames an item's bounds are a step behind the scroll state; [remaining] alone leaves that
     * step out.
     */
    fun restShift(laidOffset: Float, offsetNow: Float, remaining: Float): Float = laidOffset - offsetNow + remaining
}

/** The anchored row an element sits in ([RowAnchor]): a long press opens its context menu where the element comes to rest. */
val LocalAnchoredRow = staticCompositionLocalOf<RowAnchor?> { null }

/**
 * One anchored row ([AnchorRow]): its [state] and, off a TV, the spring of its focus steps (the library filter's [FocusScroller]).
 * Create it with [rememberRowAnchor].
 */
@Stable
class RowAnchor internal constructor(val state: LazyListState, scope: CoroutineScope?, stagePx: Float) {
    /** The item the running glide brings to the anchor. */
    private var target = -1

    /** Off a TV: the filter's spring, corrected each frame towards [target] once it is laid out ([aimNow]). */
    private val scroller = scope?.let { FocusScroller(state, it, stagePx, reducedMotion = false, aim = ::aimNow) }

    /** What a TV's tween ([AnchorRow.Glide]) still has to go. */
    private var tweenLeft = 0f

    /** Pixels the running focus glide still has to go (forward positive): where the row comes to rest, relative to where it is. */
    val remaining: Float get() = scroller?.remaining ?: tweenLeft

    /** Focus steps taken so far ([anchor] calls), so a long press can tell that its own step has been taken. Main thread. */
    var steps = 0
        private set

    /**
     * How far (pixels, forward positive) the row still moves its item [key] from where its last layout placed it ([laid]: the item's
     * coordinates, a child of the row) until the row rests ([AnchorRow.restShift]); what the glide has left while it is not laid out.
     */
    fun restShift(key: Any, laid: LayoutCoordinates): Float {
        val info = state.layoutInfo
        val now = info.visibleItemsInfo.firstOrNull { it.key == key }?.offset ?: return remaining
        return AnchorRow.restShift(laid.positionInParent().x - info.beforeContentPadding, now.toFloat(), remaining)
    }

    /** Brings item [index] to the anchor; with [reducedMotion] at once. A drag, a fling or the wheel takes over and ends the glide. */
    suspend fun anchor(index: Int, reducedMotion: Boolean) {
        steps++
        val spring = scroller != null && !reducedMotion
        target = index
        val items = state.layoutInfo.visibleItemsInfo
        val laid = { i: Int -> items.firstOrNull { it.index == i }?.offset }
        val step = AnchorRow.step(
            // A TV's tween starts again from where the row is
            index, if (spring) remaining else 0f,
            back = if (spring) state.roomBack() else null,
            forward = if (spring) state.roomForward() else null,
            // The spring glides to an item past the layout too (fast steps run ahead of it); a TV and reduced motion jump there
            offsetOf = if (spring && items.isNotEmpty()) { i -> AnchorRow.reach(i, items.first().index, items.last().index, laid) } else laid,
        )
        when (step) {
            AnchorRow.Step.Jump -> state.scrollToItem(index)
            AnchorRow.Step.Stay -> Unit
            is AnchorRow.Step.Glide -> when {
                reducedMotion -> state.scrollBy(step.delta)
                scroller == null -> tween(step.delta)
                else -> scroller.request(step.delta)
            }
        }
    }

    /** Where [target] really is, once it is laid out: what the glide has left to go from here ([ListScrollDriver.run]'s aim). */
    private fun aimNow(): Float? {
        val offset = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }?.offset ?: return null
        return AnchorRow.aim(offset.toFloat(), 0f, state.roomBack(), state.roomForward())
    }

    /** A TV's step: `animateScrollBy` on [AnchorRow.Glide], keeping what is left of it in [tweenLeft]; a new step starts it again. */
    private suspend fun tween(delta: Float) {
        state.scroll {
            var done = 0f
            tweenLeft = delta
            try {
                animate(0f, delta, animationSpec = AnchorRow.Glide) { value, _ ->
                    done += scrollBy(value - done)
                    tweenLeft = delta - done
                }
            } finally {
                tweenLeft = 0f
            }
        }
    }
}

/** A [RowAnchor] for the row of [state]: the filter's spring on a phone or handheld, [AnchorRow.Glide] on a TV. */
@Composable
fun rememberRowAnchor(state: LazyListState): RowAnchor {
    val tv = rememberTv()
    val scope = rememberCoroutineScope()
    val stagePx = stageUnit()
    // Reduced motion is the caller's per step (RowAnchor.anchor), so the scroller itself always glides
    return remember(state, tv, scope, stagePx) { RowAnchor(state, if (tv) null else scope, stagePx) }
}

/**
 * An anchored row ([AnchorRow]) that is a plain horizontally scrolled row of a few items ([state], a `horizontalScroll`): the settings
 * family's tab row, whose selected tab glides to the row's first slot and stays there until the row reaches its end, from where only the
 * selection moves on (owner, 2026-12-18). The same glide as [RowAnchor]: the filter's spring off a TV, [AnchorRow.Glide] on a TV.
 * Create it with [rememberScrollAnchor].
 */
@Stable
class ScrollAnchor internal constructor(val state: androidx.compose.foundation.ScrollState, scope: CoroutineScope?, stagePx: Float) {
    private val scroller = scope?.let { FocusScroller(state, it, stagePx, reducedMotion = false) }

    /**
     * Brings an item whose start is [offset] pixels past the anchor now (its x in the row's content less the anchor's, less the scroll)
     * to the anchor, no further than the row's ends; with [reducedMotion] at once. A drag or the wheel takes over and ends the glide.
     */
    suspend fun anchor(offset: Float, reducedMotion: Boolean) {
        val remaining = if (reducedMotion) 0f else scroller?.remaining ?: 0f
        val value = state.value.toFloat()
        val delta = AnchorRow.aim(offset, remaining, back = value, forward = state.maxValue - value)
        if (abs(delta) < 1f) return
        when {
            reducedMotion -> state.scrollBy(delta)
            scroller == null -> state.animateScrollBy(delta, AnchorRow.Glide)
            else -> scroller.request(delta)
        }
    }
}

/** A [ScrollAnchor] for the row scrolled by [state]: the filter's spring on a phone or handheld, [AnchorRow.Glide] on a TV. */
@Composable
fun rememberScrollAnchor(state: androidx.compose.foundation.ScrollState): ScrollAnchor {
    val tv = rememberTv()
    val scope = rememberCoroutineScope()
    val stagePx = stageUnit()
    return remember(state, tv, scope, stagePx) { ScrollAnchor(state, if (tv) null else scope, stagePx) }
}

/** Pixels [this] row can still scroll back to its start; null while its first item is not laid out (not known yet). */
fun LazyListState.roomBack(): Float? = when {
    !canScrollBackward -> 0f
    firstVisibleItemIndex == 0 -> firstVisibleItemScrollOffset.toFloat()
    else -> null
}

/** Pixels [this] list can still scroll on to its end; null while its last item is not laid out (not known yet). */
fun LazyListState.roomForward(): Float? {
    if (!canScrollForward) return 0f
    val info = layoutInfo
    val last = info.visibleItemsInfo.lastOrNull()
    return if (last == null || last.index != info.totalItemsCount - 1) null
    else maxOf(0, last.offset + last.size + info.afterContentPadding - info.viewportEndOffset).toFloat()
}

/**
 * The dashboard row's edge fades on [state]'s row: each end fades only while the row goes on beyond it, so the first item resting at the
 * anchor and the last one at the end are never dimmed.
 */
@Composable
fun Modifier.anchorRowFade(stage: StageMetrics, state: LazyListState, endSolid: Float = AnchorRow.END_SOLID, endClear: Float = AnchorRow.END_CLEAR): Modifier {
    // On a TV the covers clip at the screen edge instead: the fade is a full-screen offscreen layer redrawn on every frame of the
    // row's glide, which a TV's Mali GPU cannot afford within a frame (docs/gui/PERFORMANCE.md)
    val context = com.limelight.shell.platform.LocalContext.current
    if (androidx.compose.runtime.remember(context) { isTvDevice(context) }) return this
    val shows = state.edgeShows()
    return fadeMask(stage, vertical = false, startClear = 0f, startSolid = AnchorRow.START_SOLID, endSolid = endSolid, endClear = endClear, startShow = shows.start, endShow = shows.end)
}
