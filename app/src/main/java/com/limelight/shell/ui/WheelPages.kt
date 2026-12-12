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
 * The media viewer's wheel paging (docs/gui/GAME_INFO.md, the viewer): one swipe of a trackpad (or a notch of a mouse's tilt wheel) moves it
 * exactly one item. The item follows the swipe a little ([FOLLOW] of its travel), and once the swipe has gone a notch's [step] (pixels) or
 * ends short of it, it pages; the rest of that swipe, its momentum included, moves nothing. A swipe ends when its finger lifts
 * ([WheelFinger], where the platform reports it) or after a pause of [PAUSE_MS]. Pure state; [wheelPaging] runs it.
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
    private var sum = 0f
    private var held = false
    private var touch = 0
    private var last = 0L
    private var fresh = false

    /** A swipe is going on or its rest is still being swallowed: every scroll belongs to it. */
    val active: Boolean get() = phase != Phase.IDLE

    /**
     * A scroll of [delta] notches sideways (positive: forward) while the finger is [held] or [coasting] in its touch number [touch]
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
        /** How much of a swipe's travel the item follows before it pages. */
        const val FOLLOW = .5f

        /** A swipe that ends shorter than this share of a notch goes back instead of paging. */
        const val MIN = .2f

        /** A pause in the scrolling this long ends a swipe where the finger is not reported (milliseconds). */
        const val PAUSE_MS = 120L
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
