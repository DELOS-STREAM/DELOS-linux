package com.limelight.shell.screens

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.side.ShellSide
import com.limelight.shell.ui.EaseOut
import com.limelight.shell.ui.LocalReducedMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * Positions are page widths from the first page; finger velocity is positive to the right. The start screen's sides go round: past the last
 * page comes the first one again, so a position there has no bounds ([page], [offset], [turn]). The benchmark's slides end at [last]
 * ([rubberBand], [target]).
 */
internal object StartWorldSwipe {
    fun rubberBand(position: Float, last: Int): Float = when {
        position < 0f -> position * .25f
        position > last -> last + (position - last) * .25f
        else -> position
    }

    /** Which of [count] pages going round shows most at [position]: the next one from halfway on. */
    fun page(position: Float, count: Int): Int = Math.floorMod(floor(position + .5f).toInt(), count)

    /** Where [page] of [count] pages going round stands at [position], in page widths: on whichever side it is nearer. */
    fun offset(page: Int, position: Float, count: Int): Float = (page - position + count / 2f).mod(count.toFloat()) - count / 2f

    /** A drag of this share of a page turns it, without a flick (owner, 2026-12-16: half a page was far too much): the tab swipe's. */
    const val COMMIT = TabSwipe.COMMIT

    /** A flick turns the page when the finger still moves this share of a page per second ([target]'s [pageWidth]): the tab swipe's. */
    const val FLING = TabSwipe.FLING

    /**
     * The place a let-go swipe that began at place [from] settles on: a flick ([velocity] faster than [FLING] pages a second, in the units of
     * [pageWidth]) goes its way; otherwise a drag of [COMMIT] of a page turns it, a shorter one goes back. A swipe turns one page at
     * most. The same rule as DELOS for Apple's `WorldSwipe.target`.
     */
    fun turn(from: Int, position: Float, velocity: Float, pageWidth: Float): Int {
        val moved = position - from
        val page = when {
            abs(velocity) > pageWidth * FLING -> if (velocity < 0f) floor(position).toInt() + 1 else ceil(position).toInt() - 1
            abs(moved) >= COMMIT - 1e-5f -> if (moved > 0f) from + 1 else from - 1
            else -> from
        }
        return page.coerceIn(from - 1, from + 1)
    }

    /** [turn] among pages that end at the first and the [last] one. */
    fun target(from: Int, position: Float, velocity: Float, pageWidth: Float, last: Int): Int =
        turn(from, position.coerceIn(0f, last.toFloat()), velocity, pageWidth).coerceIn(0, last)
}

/** Only translations and the backdrop read position each frame; the shell observes the halfway crossing only. */
@Composable
internal fun StartWorldPager(
    onCommit: (PlatformSide) -> Unit,
    overlay: @Composable () -> Unit,
    content: @Composable (PlatformSide) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val commit by rememberUpdatedState(onCommit)
    val reduced by rememberUpdatedState(LocalReducedMotion.current)
    var width by remember { mutableIntStateOf(1) }
    val settling = remember { arrayOfNulls<Job>(1) }
    // The place a let-go swipe is gliding to, until its side is committed
    val pending = remember { arrayOfNulls<Int>(1) }
    LaunchedEffect(ShellSide.swiping) {
        if (!ShellSide.swiping) { settling[0]?.cancel(); pending[0] = null }
    }
    DisposableEffect(Unit) {
        onDispose {
            settling[0]?.cancel()
            ShellSide.endSwipe()
        }
    }
    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { width = it.width.coerceAtLeast(1) }
        .pointerInput(Unit) {
            // Read after the pages (Final pass): a row that scrolls sideways (more PCs than fit) consumes the drag first and
            // keeps it; only a drag no child took slides between the sides.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                val sides = PlatformSide.shown
                if (down.type != PointerType.Touch || sides.size < 2) return@awaitEachGesture
                var current = sides.indexOf(ShellSide.active.value).coerceAtLeast(0)
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                var start = ShellSide.swipePosition
                var travel = 0f
                var vertical = 0f
                var claimed = false
                var cancelled = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    tracker.addPosition(change.uptimeMillis, change.position)
                    if (change.isConsumed) { cancelled = true; break }
                    val delta = change.position - change.previousPosition
                    travel += delta.x
                    vertical += delta.y
                    if (!claimed && maxOf(abs(travel), abs(vertical)) > viewConfiguration.touchSlop) {
                        if (abs(vertical) >= abs(travel)) break
                        settling[0]?.cancel()
                        // A swipe that takes over a glide completes it first: each change of the side is one, with its sound
                        pending[0]?.let { commit(sides[Math.floorMod(it, sides.size)]) }
                        current = pending[0] ?: sides.indexOf(ShellSide.active.value).coerceAtLeast(0)
                        pending[0] = null
                        start = if (ShellSide.swiping) ShellSide.swipePosition else current.toFloat()
                        ShellSide.beginSwipe(start)
                        claimed = true
                    }
                    if (claimed) {
                        change.consume()
                        ShellSide.followSwipe(start - travel / width)
                    }
                    if (!change.pressed) break
                }
                if (claimed) {
                    // Only this finger's own way counts: a swipe that took over a glide goes on from the side that glide was turning to
                    val target = if (cancelled) current else
                        StartWorldSwipe.turn(current, current + ShellSide.swipePosition - start, tracker.calculateVelocity().x, width.toFloat())
                    pending[0] = target
                    settling[0] = scope.launch {
                        val from = ShellSide.swipePosition
                        val to = target.toFloat()
                        // The gallery completes a page on this 260 ms EaseOut curve; reduced motion never overshoots.
                        val spec: AnimationSpec<Float> = when {
                            reduced -> tween(100, easing = EaseOut)
                            target == current -> ViewerSpring
                            else -> tween(260, easing = EaseOut)
                        }
                        animate(from, to, animationSpec = spec) { value, _ ->
                            ShellSide.followSwipe(value)
                        }
                        pending[0] = null
                        commit(sides[Math.floorMod(target, sides.size)])
                        ShellSide.endSwipe()
                    }
                }
            }
        }) {
        val moving = ShellSide.swiping
        val active by ShellSide.active.collectAsState()
        val count = PlatformSide.shown.size
        PlatformSide.shown.forEachIndexed { page, side ->
            key(side) {
                val visible by remember(page, count) { derivedStateOf { abs(StartWorldSwipe.offset(page, ShellSide.swipePosition, count)) < 1f } }
                if (if (moving) visible else side == active) {
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        translationX = if (ShellSide.swiping) StartWorldSwipe.offset(page, ShellSide.swipePosition, count) * size.width else 0f
                    }) { content(side) }
                }
            }
        }
        overlay()
    }
}

