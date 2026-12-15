package com.limelight.shell.ui

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/**
 * The media viewer's wheel paging (docs/gui/GAME_INFO.md, the viewer): one swipe of a trackpad (or a turn of a mouse's tilt wheel)
 * moves it at most one item, however fast it goes and however many scroll events it sends (owner, 2026-12-15: the Steam Deck's left
 * trackpad skipped two or more pictures per swipe). The item follows the finger (owner, 2026-12-16): a swipe of [SWIPE] notches,
 * about the whole of the Deck's trackpad, moves it one whole item, and it pages there; a swipe that ends between pages if it got
 * [COMMIT] of the way, else the item goes back. The rest of a swipe that paged, its momentum included, moves nothing. A swipe is a
 * run of scrolls without a pause of [QUIET_MS]: the scroll events do not say where a swipe ends (Linux hands the Deck's trackpad over
 * as plain wheel scrolling, whole notches or fractions of one), so the pause alone does. Pure state; [wheelPaging] runs it.
 */
class WheelPaging {
    /** What the item does after an input. */
    sealed interface Move {
        /** Stand [part] of an item's width off the item at rest, following the swipe (positive: forward, under 1). */
        data class Follow(val part: Float) : Move

        /** Glide one item forward (1), back (-1), or back to the item at rest (0). */
        data class Page(val direction: Int) : Move

        data object None : Move
    }

    private enum class Phase { IDLE, SWIPE, SPENT }

    private var phase = Phase.IDLE
    /** The swipe's travel so far, notches (positive: forward). */
    private var sum = 0f
    private var last = 0L
    private var fresh = false

    /** A swipe is going on or its rest is still being swallowed: every scroll belongs to it. */
    val active: Boolean get() = phase != Phase.IDLE

    /**
     * The finger on the trackpad, where the platform reports it ([WheelTouch]: the Steam Deck's left trackpad on Linux): a new touch
     * starts a new swipe at once, also while the last one's spin is still being swallowed (owner, 2026-12-16: the next swipe had to
     * wait for the spin to stop); a lift ends the swipe there, paging if it got [COMMIT] of the way, and the spin after it moves nothing.
     */
    fun touch(down: Boolean): Move {
        if (down) {
            phase = Phase.IDLE
            sum = 0f
            return Move.None
        }
        if (phase != Phase.SWIPE) return Move.None
        val part = sum / SWIPE
        phase = Phase.SPENT
        sum = 0f
        return Move.Page(if (abs(part) >= COMMIT) sign(part).toInt() else 0)
    }

    /** A scroll of [delta] notches sideways (positive: forward). */
    fun scroll(delta: Float): Move {
        fresh = true
        return when (phase) {
            Phase.IDLE -> {
                phase = Phase.SWIPE
                sum = 0f
                add(delta)
            }
            Phase.SWIPE -> add(delta)
            Phase.SPENT -> Move.None
        }
    }

    /**
     * A frame at [now] (milliseconds): a swipe that has paused for [QUIET_MS] ends: one that got [COMMIT] of the way pages, a shorter one
     * goes back to rest.
     */
    fun frame(now: Long): Move {
        if (fresh) {
            fresh = false
            last = now
        }
        if (phase == Phase.IDLE || now - last < QUIET_MS) return Move.None
        val open = phase == Phase.SWIPE
        val part = sum / SWIPE
        phase = Phase.IDLE
        sum = 0f
        return if (!open) Move.None else Move.Page(if (abs(part) >= COMMIT) sign(part).toInt() else 0)
    }

    private fun add(delta: Float): Move {
        sum += delta
        if (abs(sum) < SWIPE) return Move.Follow(sum / SWIPE)
        phase = Phase.SPENT
        return Move.Page(sign(sum).toInt())
    }

    companion object {
        /**
         * The travel of one whole item, notches: about a swipe across the whole of the Steam Deck's left trackpad at a calm speed
         * (sdl_controller.cpp turns a full swipe into ten notches, eased down to four for a slow finger and up for a fast one).
         */
        const val SWIPE = 5f

        /** The share of an item a swipe that ends between pages needs to page; less goes back. */
        const val COMMIT = .4f

        /**
         * A pause in the scrolling this long ends a swipe (milliseconds): longer than the gaps inside one swipe and its spin (the
         * Deck's flywheel thins out towards its end), shorter than the lift and the new touch of the next swipe.
         */
        const val QUIET_MS = 250L
    }
}

/**
 * The wheel trackpad's finger where the platform reports it (Linux: the Steam Deck's left trackpad, sdl_controller.cpp's
 * EVENT_WHEEL_FINGER), for the [wheelPaging] on screen: [finger] down or lifted, on the UI thread and in order with the scrolls.
 */
object WheelTouch {
    internal var listener: ((Boolean) -> Unit)? = null

    fun finger(down: Boolean) {
        listener?.invoke(down)
    }
}

/**
 * The pointer's sideways scrolling over this element pages with [WheelPaging] (the full-screen media viewer): [onFollow] while a
 * swipe goes on (the share of an item's width to stand off it, forward positive), [onPage] once it pages (1 forward, -1 back, 0 back
 * to the item). A scroll that is mostly vertical while no swipe is going on passes by.
 */
fun Modifier.wheelPaging(onFollow: (Float) -> Unit, onPage: (Int) -> Unit): Modifier = composed {
    val paging = remember { WheelPaging() }
    val follow by rememberUpdatedState(onFollow)
    val page by rememberUpdatedState(onPage)
    val scope = rememberCoroutineScope()
    fun apply(move: WheelPaging.Move) {
        when (move) {
            is WheelPaging.Move.Follow -> follow(move.part)
            is WheelPaging.Move.Page -> page(move.direction)
            WheelPaging.Move.None -> Unit
        }
    }
    DisposableEffect(paging) {
        val listener: (Boolean) -> Unit = { down -> apply(paging.touch(down)) }
        WheelTouch.listener = listener
        onDispose { if (WheelTouch.listener === listener) WheelTouch.listener = null }
    }
    pointerInput(paging) {
        var watcher: Job? = null
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type != PointerEventType.Scroll) continue
                val change = event.changes.firstOrNull() ?: continue
                if (change.isConsumed) continue
                val delta = change.scrollDelta
                if (!paging.active && abs(delta.x) <= abs(delta.y)) continue
                change.consume()
                apply(paging.scroll(delta.x))
                if (paging.active && watcher?.isActive != true) {
                    watcher = scope.launch {
                        while (paging.active) {
                            withFrameMillis { now -> apply(paging.frame(now)) }
                        }
                    }
                }
            }
        }
    }
}
