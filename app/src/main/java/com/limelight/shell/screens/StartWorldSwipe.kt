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
import com.limelight.shell.ps.PsMode
import com.limelight.shell.ui.EaseOut
import com.limelight.shell.ui.LocalReducedMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Positions are page widths; finger velocity is positive to the right. */
internal object StartWorldSwipe {
    fun rubberBand(position: Float): Float = when {
        position < 0f -> position * .25f
        position > 1f -> 1f + (position - 1f) * .25f
        else -> position
    }

    fun playStation(position: Float): Boolean = position >= .5f

    /** A drag of this share of a page turns it, without a flick (owner, 2026-12-16: half a page was far too much): the tab swipe's. */
    const val COMMIT = TabSwipe.COMMIT

    /** A flick turns the page when the finger still moves this share of a page per second ([target]'s [pageWidth]): the tab swipe's. */
    const val FLING = TabSwipe.FLING

    /**
     * The page (true: the second) a let-go swipe that began on [from] settles on: a flick ([velocity] faster than [FLING] pages
     * a second, in the units of [pageWidth]) goes its way; otherwise a drag of [COMMIT] of a page turns it, a shorter one goes
     * back. The same rule as DELOS for Apple's `WorldSwipe.target`.
     */
    fun target(from: Boolean, position: Float, velocity: Float, pageWidth: Float): Boolean {
        if (abs(velocity) > pageWidth * FLING) return velocity < 0f
        val moved = position - (if (from) 1f else 0f)
        return if (abs(moved) >= COMMIT - 1e-5f) moved > 0f else from
    }
}

/** Only translations and the backdrop read position each frame; the shell observes the halfway crossing only. */
@Composable
internal fun StartWorldPager(
    onCommit: (Boolean) -> Unit,
    overlay: @Composable () -> Unit,
    content: @Composable (Boolean) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val commit by rememberUpdatedState(onCommit)
    val reduced by rememberUpdatedState(LocalReducedMotion.current)
    var width by remember { mutableIntStateOf(1) }
    val settling = remember { arrayOfNulls<Job>(1) }
    LaunchedEffect(PsMode.swiping) {
        if (!PsMode.swiping) settling[0]?.cancel()
    }
    DisposableEffect(Unit) {
        onDispose {
            settling[0]?.cancel()
            PsMode.endSwipe()
        }
    }
    Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { width = it.width.coerceAtLeast(1) }
        .pointerInput(Unit) {
            // Read after the pages (Final pass): a row that scrolls sideways (more PCs than fit) consumes the drag first and
            // keeps it; only a drag no child took slides between PC and PlayStation.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                if (down.type != PointerType.Touch || !com.limelight.shell.ps.PLAYSTATION_SUPPORTED) return@awaitEachGesture
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                var start = PsMode.swipePosition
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
                        start = if (PsMode.swiping) PsMode.swipePosition else if (PsMode.active.value) 1f else 0f
                        PsMode.beginSwipe(start)
                        claimed = true
                    }
                    if (claimed) {
                        change.consume()
                        PsMode.followSwipe(StartWorldSwipe.rubberBand(start - travel / width))
                    }
                    if (!change.pressed) break
                }
                if (claimed) {
                    val target = if (cancelled) PsMode.active.value else
                        StartWorldSwipe.target(start >= .5f, PsMode.swipePosition, tracker.calculateVelocity().x, width.toFloat())
                    settling[0] = scope.launch {
                        val from = PsMode.swipePosition
                        val to = if (target) 1f else 0f
                        // The gallery completes a page on this 260 ms EaseOut curve; reduced motion never overshoots.
                        val spec: AnimationSpec<Float> = when {
                            reduced -> tween(100, easing = EaseOut)
                            target == PsMode.active.value -> ViewerSpring
                            else -> tween(260, easing = EaseOut)
                        }
                        animate(from, to, animationSpec = spec) { value, _ ->
                            PsMode.followSwipe(value)
                        }
                        commit(target)
                        PsMode.endSwipe()
                    }
                }
            }
        }) {
        val moving = PsMode.swiping
        val active by PsMode.active.collectAsState()
        for (page in 0..1) {
            val ps = page == 1
            key(page) {
                val visible by remember { derivedStateOf { if (ps) PsMode.swipePosition > 0f else PsMode.swipePosition < 1f } }
                if (if (moving) visible else ps == active) {
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        translationX = if (PsMode.swiping) (page - PsMode.swipePosition) * size.width else 0f
                    }) { content(ps) }
                }
            }
        }
        overlay()
    }
}

