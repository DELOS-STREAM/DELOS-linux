package com.limelight.shell.ui

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ViewConfiguration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.round
import kotlin.math.sign

/**
 * What the platform knows of the finger on the trackpad that turns the wheel. DELOS for Linux reports the Steam Deck's left trackpad,
 * whose wheel spins on after a flick ([down], [up], [stopped]); elsewhere nothing reports it and a pause in the scrolling ends a swipe
 * ([WheelPaging]). Window thread.
 */
object WheelFinger {
    /** A finger is on the trackpad. */
    @Volatile var held = false
        private set

    /** The finger is off and the wheel still spins on from its flick. */
    @Volatile var coasting = false
        private set

    /** Counts the touches: each finger down starts a new swipe. */
    @Volatile var touch = 0
        private set

    fun down() {
        touch++
        held = true
        coasting = false
    }

    /** The finger lifted; [spins] when the wheel spins on from its flick. */
    fun up(spins: Boolean) {
        held = false
        coasting = spins
    }

    /** The wheel stopped spinning. */
    fun stopped() {
        coasting = false
    }

    internal fun reset() {
        held = false
        coasting = false
        touch = 0
    }
}

/**
 * A carousel's wheel paging (docs/gui/CONTROLS_AND_TEXT.md, "Scrolling has one owner"): one swipe of a trackpad (or a notch of a mouse's tilt wheel) moves it
 * exactly one item. The row follows the swipe a little ([FOLLOW] of its travel), and once the swipe has gone a notch's [step] (pixels) or
 * ends short of it, it pages; the rest of that swipe, its momentum included, moves nothing. A swipe ends when its finger lifts
 * ([WheelFinger], where the platform reports it) or after a pause of [PAUSE_MS]. Pure state; [wheelPages] runs it on a lazy row.
 */
class WheelPaging(private val step: Float) {
    /** What the row does after an input. */
    sealed interface Move {
        /** Stand [pixels] off the item at rest, following the swipe (positive: forward). */
        data class Follow(val pixels: Float) : Move

        /** Glide one item forward (1), back (-1), or back to the item at rest (0). */
        data class Page(val direction: Int) : Move

        data object None : Move
    }

    private enum class Phase { IDLE, SWIPE, SPENT }

    private var phase = Phase.IDLE
    private var sum = 0f
    private var held = false
    private var touch = 0
    private var last = 0L
    private var fresh = false

    /** A swipe is going on or its rest is still being swallowed: every scroll belongs to it. */
    val active: Boolean get() = phase != Phase.IDLE

    /**
     * A scroll of [delta] notches along the row (positive: forward) while the finger is [held] or [coasting] in its touch number [touch]
     * ([WheelFinger]).
     */
    fun scroll(delta: Float, held: Boolean, coasting: Boolean, touch: Int): Move {
        fresh = true
        return when (phase) {
            Phase.IDLE -> when {
                // The spin of a swipe made elsewhere
                coasting -> spend(touch)
                // A mouse's tilt-wheel notch pages on its own
                !held && delta != 0f && delta == round(delta) -> Move.Page(sign(delta).toInt())
                else -> start(delta, held, touch)
            }
            Phase.SWIPE -> if (this.held && (!held || touch != this.touch)) release() else add(delta)
            Phase.SPENT -> if (held && touch != this.touch) start(delta, true, touch) else Move.None
        }
    }

    /** A frame at [now] (milliseconds) with the finger as in [scroll]: ends a swipe whose finger lifted or that paused. */
    fun frame(now: Long, held: Boolean, coasting: Boolean, touch: Int): Move {
        if (fresh) {
            fresh = false
            last = now
        }
        val quiet = now - last >= PAUSE_MS
        return when (phase) {
            Phase.IDLE -> Move.None
            Phase.SWIPE -> when {
                this.held && (!held || touch != this.touch) -> release()
                !this.held && quiet -> release()
                else -> Move.None
            }
            Phase.SPENT -> {
                if (quiet && !coasting && !(held && touch == this.touch)) phase = Phase.IDLE
                Move.None
            }
        }
    }

    private fun start(delta: Float, held: Boolean, touch: Int): Move {
        phase = Phase.SWIPE
        this.held = held
        this.touch = touch
        sum = 0f
        return add(delta)
    }

    private fun add(delta: Float): Move {
        sum += delta * step
        if (abs(sum) >= step) {
            val direction = sign(sum).toInt()
            spend(touch)
            return Move.Page(direction)
        }
        return Move.Follow(sum * FOLLOW)
    }

    private fun release(): Move {
        val direction = if (abs(sum) >= step * MIN) sign(sum).toInt() else 0
        spend(touch)
        return Move.Page(direction)
    }

    private fun spend(touch: Int): Move {
        phase = Phase.SPENT
        this.touch = touch
        sum = 0f
        return Move.None
    }

    companion object {
        /** How much of a swipe's travel the row follows before it pages. */
        const val FOLLOW = .5f

        /** A swipe that ends shorter than this share of a notch goes back instead of paging. */
        const val MIN = .2f

        /** A pause in the scrolling this long ends a swipe where the finger is not reported (milliseconds). */
        const val PAUSE_MS = 120L
    }
}

/**
 * The row of [state] pages with the wheel ([WheelPaging]): a sideways scroll over it brings the next or previous item to the row's
 * anchor ([AnchorRow]) with the anchor's glide, at once with reduced motion. The row stops hard at both ends: nothing scrolls past the
 * first or the last item. A scroll that is mostly vertical while no swipe is going on stays the page's.
 */
fun Modifier.wheelPages(state: LazyListState): Modifier = composed {
    val context = LocalContext.current
    val step = remember(context) { ViewConfiguration.get(context).scaledHorizontalScrollFactor }
    wheelPagesBy(state, LocalReducedMotion.current, step)
}

/** [wheelPages] with the wheel's [step] in pixels per notch. */
internal fun Modifier.wheelPagesBy(state: LazyListState, reducedMotion: Boolean, step: Float): Modifier = composed {
    val paging = remember(step) { WheelPaging(step) }
    val pager = remember(state) { RowPager(state) }
    val scope = rememberCoroutineScope()
    pointerInput(paging, pager, reducedMotion) {
        var watcher: Job? = null
        fun apply(move: WheelPaging.Move) {
            when (move) {
                is WheelPaging.Move.Follow -> pager.follow(move.pixels)
                is WheelPaging.Move.Page -> pager.page(move.direction, reducedMotion, scope)
                WheelPaging.Move.None -> Unit
            }
        }
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type != PointerEventType.Scroll) continue
                val change = event.changes.firstOrNull() ?: continue
                if (change.isConsumed) continue
                val delta = change.scrollDelta
                if (!paging.active && abs(delta.x) <= abs(delta.y)) continue
                change.consume()
                apply(paging.scroll(delta.x, WheelFinger.held, WheelFinger.coasting, WheelFinger.touch))
                if (paging.active && watcher?.isActive != true) {
                    watcher = scope.launch {
                        while (paging.active) {
                            withFrameMillis { now -> apply(paging.frame(now, WheelFinger.held, WheelFinger.coasting, WheelFinger.touch)) }
                        }
                    }
                }
            }
        }
    }
}

/** Moves a lazy row for [WheelPaging]: follows a swipe and glides an item to the anchor. */
private class RowPager(private val state: LazyListState) {
    /** How far the row stands off its rest, following a swipe (pixels). */
    private var followed = 0f
    /** The item a glide brings to the anchor, while it runs; the glides started so far. */
    private var target: Int? = null
    private var glides = 0
    private var glide: Job? = null

    /** A swipe's follow runs alongside a glide still going: both only add their distances. */
    fun follow(pixels: Float) {
        // The row clamps the move: it never follows past its first or last item
        followed += state.dispatchRawDelta(pixels - followed)
    }

    fun page(direction: Int, reducedMotion: Boolean, scope: CoroutineScope) {
        val info = state.layoutInfo
        if (info.totalItemsCount == 0) return
        val items = info.visibleItemsInfo
        val running = target
        // The item at rest at the anchor (at the end: the one nearest to it); a glide still going counts from its item
        val current = running ?: items.minByOrNull { abs(it.offset + followed) }?.index ?: return
        val index = if (direction == 0 && running == null) null else (current + direction).coerceIn(0, info.totalItemsCount - 1)
        var reaches = true
        // Null: the item is not laid out, the row jumps to it
        val delta = if (index == null) -followed else items.firstOrNull { it.index == index }?.offset?.toFloat()?.let { offset ->
            // At the end the row stops with the last item before the end padding
            val lastItem = items.last()
            if (offset > 0 && lastItem.index == info.totalItemsCount - 1) {
                val end = (lastItem.offset + lastItem.size + info.afterContentPadding - info.viewportEndOffset).toFloat().coerceAtLeast(0f)
                reaches = offset <= end
                minOf(offset, end)
            } else offset
        }
        followed = 0f
        // An item the end keeps from the anchor is no item to count the next page from
        target = index.takeIf { reaches }
        val run = ++glides
        glide?.cancel()
        glide = scope.launch {
            try {
                when {
                    delta == null -> state.scrollToItem(index!!)
                    abs(delta) < .5f -> Unit
                    reducedMotion -> state.scrollBy(delta)
                    else -> state.animateScrollBy(delta, AnchorRow.Glide)
                }
            } finally {
                if (glides == run) target = null
            }
        }
    }
}
