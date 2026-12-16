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
    /**
     * A finger is on a trackpad that reports itself ([touch], [travel]): the swipe follows its own travel, unaccelerated, and the
     * wheel's scrolls (accelerated, and spinning on after a flick) move nothing until it lifts.
     */
    private var finger = false
    /** The swipe's travel so far, notches (positive: forward). */
    private var sum = 0f
    private var last = 0L
    private var fresh = false

    /** A swipe is going on or its rest is still being swallowed: every scroll belongs to it. */
    val active: Boolean get() = phase != Phase.IDLE || finger

    /**
     * The finger on the trackpad, where the platform reports it ([WheelTouch]: the Steam Deck's left trackpad on Linux): a new touch
     * starts a new swipe at once, also while the last one's spin is still being swallowed (owner, 2026-12-16: the next swipe had to
     * wait for the spin to stop); a lift ends the swipe there, paging if it got [COMMIT] of the way, and the spin after it moves nothing.
     */
    fun touch(down: Boolean): Move {
        finger = down
        if (down) {
            phase = Phase.IDLE
            sum = 0f
            return Move.None
        }
        if (phase != Phase.SWIPE) return Move.None
        val part = sum / FINGER_SWIPE
        phase = Phase.SPENT
        sum = 0f
        return Move.Page(if (abs(part) >= FINGER_COMMIT) sign(part).toInt() else 0)
    }

    /**
     * The finger on the trackpad moved [notches] sideways (positive: forward), unaccelerated: a stroke across the Steam Deck's whole
     * left trackpad is ten notches. The item follows it 1:1 and pages once it has gone [FINGER_SWIPE] (owner, 2026-12-16: the
     * accelerated wheel paged after a short flick, too fast to follow).
     */
    fun travel(notches: Float): Move {
        if (!finger) return Move.None
        return when (phase) {
            Phase.IDLE -> {
                phase = Phase.SWIPE
                sum = 0f
                add(notches, FINGER_SWIPE)
            }
            Phase.SWIPE -> add(notches, FINGER_SWIPE)
            Phase.SPENT -> Move.None
        }
    }

    /** A scroll of [delta] notches sideways (positive: forward). */
    fun scroll(delta: Float): Move {
        fresh = true
        if (finger) return Move.None
        return when (phase) {
            Phase.IDLE -> {
                phase = Phase.SWIPE
                sum = 0f
                add(delta, SWIPE)
            }
            Phase.SWIPE -> add(delta, SWIPE)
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
        // While the finger is down only its lift ends the swipe: it may rest between moves
        if (finger || phase == Phase.IDLE || now - last < QUIET_MS) return Move.None
        val open = phase == Phase.SWIPE
        val part = sum / SWIPE
        phase = Phase.IDLE
        sum = 0f
        return if (!open) Move.None else Move.Page(if (abs(part) >= COMMIT) sign(part).toInt() else 0)
    }

    private fun add(delta: Float, whole: Float): Move {
        sum += delta
        if (abs(sum) < whole) return Move.Follow(sum / whole)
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
         * The finger's travel of one whole item, notches unaccelerated ([travel]): most of the Steam Deck's left trackpad (ten notches
         * across), owner 2026-12-16.
         */
        const val FINGER_SWIPE = 8f

        /** The share of an item a finger lifted between pages needs to page; less goes back. */
        const val FINGER_COMMIT = .5f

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
    internal interface Listener {
        fun finger(down: Boolean)
        fun travel(notches: Float)
    }

    // Read from the platform's input thread too ([listening])
    @Volatile internal var listener: Listener? = null

    /** A viewer pages by the finger now: the platform's wheel ticks (the Deck's haptic per notch) stay off (owner, 2026-12-16). */
    val listening: Boolean get() = listener != null

    fun finger(down: Boolean) {
        listener?.finger(down)
    }

    /** The finger moved [notches] sideways, unaccelerated (a stroke across the pad: [WheelPaging.travel]), forward positive. */
    fun travel(notches: Float) {
        listener?.travel(notches)
    }
}

/**
 * The swiped item's own motion (owner, 2026-12-16: following the finger 1:1 felt too twitchy on the Steam Deck's trackpad): it stands
 * off its place by [SHARE] of the swipe's share of an item, and eases there over about [EASE_MS], so a trembling finger does not shake
 * it. Pure: [step] advances it by a frame.
 */
class FollowEase {
    /** The swipe's share of an item ([WheelPaging.Move.Follow]). */
    var target = 0f
    private var shown = 0f
    /** The frames easing it, while they run. */
    internal var job: Job? = null

    /** Still on its way to where the swipe asks it to stand. */
    val moving: Boolean get() = abs(target * SHARE - shown) > 1e-4f

    /** One frame of [ms]: the share of an item's width the item now stands off its place. */
    fun step(ms: Long): Float {
        val goal = target * SHARE
        shown = if (!moving) goal else goal + (shown - goal) * kotlin.math.exp(-ms / EASE_MS)
        return shown
    }

    fun reset() {
        target = 0f
        shown = 0f
    }

    companion object {
        /** How far the item moves for a swipe: this share of the finger's way. */
        const val SHARE = .6f

        /** The easing's time constant, milliseconds. */
        const val EASE_MS = 90f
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
    // The item eases after the swipe ([FollowEase]): where it stands, where the swipe asks it to stand, and the frames that move it
    val ease = remember { FollowEase() }
    fun apply(move: WheelPaging.Move) {
        when (move) {
            is WheelPaging.Move.Follow -> {
                ease.target = move.part
                if (ease.job?.isActive != true) ease.job = scope.launch {
                    var last = withFrameMillis { it }
                    while (ease.moving) {
                        withFrameMillis { now ->
                            follow(ease.step(now - last))
                            last = now
                        }
                    }
                }
            }
            is WheelPaging.Move.Page -> {
                ease.job?.cancel()
                ease.reset()
                page(move.direction)
            }
            WheelPaging.Move.None -> Unit
        }
    }
    DisposableEffect(paging) {
        val listener = object : WheelTouch.Listener {
            override fun finger(down: Boolean) = apply(paging.touch(down))
            override fun travel(notches: Float) = apply(paging.travel(notches))
        }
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
