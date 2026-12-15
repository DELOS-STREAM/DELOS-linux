package com.limelight.shell.ui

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
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ViewConfiguration
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

/**
 * The media viewer's wheel paging (docs/gui/GAME_INFO.md, the viewer): one swipe of a trackpad (or one turn of a mouse's tilt wheel)
 * moves it at most one item, however fast it goes and however many scroll events it sends (owner, 2026-12-15: the Steam Deck's left
 * trackpad skipped two or more pictures per swipe). A swipe is a run of scrolls without a pause of [QUIET_MS]: the item follows it a
 * little ([FOLLOW] of its travel), it pages once its scrolls add up to [PAGE_AT] notches, and the rest of it, its momentum included,
 * moves nothing; a swipe that ends shorter (a stray touch) moves nothing either. The next swipe after the pause pages again. The
 * scroll events do not say where a swipe ends (Linux hands the Deck's trackpad over as plain wheel scrolling, whole notches or
 * fractions of one), so the pause alone does. Pure state; [wheelPaging] runs it.
 */
class WheelPaging(private val step: Float) {
    /** What the item does after an input. */
    sealed interface Move {
        /** Stand [pixels] off the item at rest, following the swipe (positive: forward). */
        data class Follow(val pixels: Float) : Move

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

    /** A frame at [now] (milliseconds): a swipe that has paused for [QUIET_MS] ends; one that never paged goes back to rest. */
    fun frame(now: Long): Move {
        if (fresh) {
            fresh = false
            last = now
        }
        if (phase == Phase.IDLE || now - last < QUIET_MS) return Move.None
        val short = phase == Phase.SWIPE
        phase = Phase.IDLE
        sum = 0f
        return if (short) Move.Page(0) else Move.None
    }

    private fun add(delta: Float): Move {
        sum += delta
        if (abs(sum) < PAGE_AT) return Move.Follow(sum * step * FOLLOW)
        phase = Phase.SPENT
        return Move.Page(sign(sum).toInt())
    }

    companion object {
        /** How much of a swipe's travel the item follows before it pages. */
        const val FOLLOW = .5f

        /**
         * The travel that pages, notches: one wheel notch, so a tilt wheel's notch pages at once, while a touchpad's smooth scrolling
         * (fractions of a notch) needs a deliberate swipe and stray noise under it moves nothing.
         */
        const val PAGE_AT = 1f

        /**
         * A pause in the scrolling this long ends a swipe (milliseconds): longer than the gaps inside one swipe and its spin (the
         * Deck's flywheel thins out towards its end), shorter than the lift and the new touch of the next swipe.
         */
        const val QUIET_MS = 250L
    }
}

/**
 * The pointer's sideways scrolling over this element pages with [WheelPaging] (the full-screen media viewer): [onFollow] while a
 * swipe goes on (pixels to stand off the item, forward positive), [onPage] once it pages (1 forward, -1 back, 0 back to the item).
 * A scroll that is mostly vertical while no swipe is going on passes by.
 */
fun Modifier.wheelPaging(onFollow: (Float) -> Unit, onPage: (Int) -> Unit): Modifier = composed {
    val context = LocalContext.current
    val step = remember(context) { ViewConfiguration.get(context).scaledHorizontalScrollFactor }
    wheelPagingBy(step, onFollow, onPage)
}

/** [wheelPaging] with the wheel's [step] in pixels per notch. */
internal fun Modifier.wheelPagingBy(step: Float, onFollow: (Float) -> Unit, onPage: (Int) -> Unit): Modifier = composed {
    val paging = remember(step) { WheelPaging(step) }
    val follow by rememberUpdatedState(onFollow)
    val page by rememberUpdatedState(onPage)
    val scope = rememberCoroutineScope()
    pointerInput(paging) {
        var watcher: Job? = null
        fun apply(move: WheelPaging.Move) {
            when (move) {
                is WheelPaging.Move.Follow -> follow(move.pixels)
                is WheelPaging.Move.Page -> page(move.direction)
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
