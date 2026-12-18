package com.limelight.shell.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import com.limelight.shell.ui.EaseOut
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.TvLook
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The touch swipe between the tabs of a tab row (docs/DESIGN_SYSTEM.md L16, "Tab swipe"): a clearly horizontal drag over a screen's
 * content goes to the neighbouring tab, as L1 / R1 do. Pure arithmetic in pixels (finger travel and velocity positive to the right), so
 * the decision is tested without a screen; the same rule as DELOS for Apple's `TabSwipe`.
 */
internal object TabSwipe {
    /** A drag is the tab swipe only when it is at least this many times as wide as it is high once it passes the touch slop. */
    const val AXIS_RATIO = 2f

    /** A drag of this share of the content's width turns the tab, without a flick (the start screen's pager, owner 2026-12-16). */
    const val COMMIT = .2f

    /** A flick turns the tab when the finger still moves this share of the content's width per second. */
    const val FLING = .3f

    /** Past the last (or before the first) tab the content follows the finger this much, and springs back. */
    const val RUBBER = .25f

    /** The new tab's content slides in from this share of the width on the side the finger pulled it from. */
    const val ENTER = .25f

    /** At the full width away the content is this transparent. */
    const val FADE = .6f

    enum class Axis { UNDECIDED, HORIZONTAL, OTHER }

    /** What a drag of ([dx], [dy]) from its start is: undecided within the touch [slop], the swipe if clearly sideways, else something else. */
    fun axis(dx: Float, dy: Float, slop: Float): Axis = when {
        maxOf(abs(dx), abs(dy)) <= slop -> Axis.UNDECIDED
        abs(dx) >= AXIS_RATIO * abs(dy) -> Axis.HORIZONTAL
        else -> Axis.OTHER
    }

    /** The tab a drag of [travel] heads to: the next one (+1) for a finger moving left, the previous one (−1) for one moving right. */
    fun direction(travel: Float): Int = if (travel < 0f) 1 else -1

    /**
     * Where the content stands for a finger [travel] px from where the swipe began, in a content [width] px wide: with the finger, at
     * most a width away, or damped by [RUBBER] towards a side without a tab ([canStep] false).
     */
    fun offset(travel: Float, width: Float, canStep: (Int) -> Boolean): Float =
        if (travel == 0f) 0f else if (canStep(direction(travel))) travel.coerceIn(-width, width) else travel * RUBBER

    /**
     * The step a let-go swipe takes: a flick ([velocity] faster than [FLING] widths a second) its way, unless it goes back towards
     * where the drag began; otherwise a drag of [COMMIT] of the [width] turns the tab; a side without a tab ([canStep]) never does.
     */
    fun step(travel: Float, velocity: Float, width: Float, canStep: (Int) -> Boolean): Int {
        val flick = abs(velocity) > width * FLING
        val dir = when {
            flick && travel != 0f && direction(velocity) != direction(travel) -> 0
            flick -> direction(velocity)
            abs(travel) >= width * COMMIT - 1e-3f -> direction(travel)
            else -> 0
        }
        return if (dir != 0 && canStep(dir)) dir else 0
    }

    /** The content's opacity [offset] px from its place in a content [width] px wide. */
    fun alpha(offset: Float, width: Float): Float = 1f - FADE * (abs(offset) / width.coerceAtLeast(1f)).coerceIn(0f, 1f)
}

/**
 * A tab row's content that a horizontal swipe switches (docs/DESIGN_SYSTEM.md L16): the content follows the finger and, past
 * [TabSwipe.COMMIT] of its width or with a flick, [onStep] goes to the neighbouring tab (−1 previous, +1 next; by default the screen's
 * own L1 / R1 step, `shell.onShoulder`, with its sound, focus and entrance) while the new content slides in from the side the finger
 * pulled it from; a shorter drag springs back. [canStep]: whether there is a tab that way (a row that does not wrap).
 *
 * Touch only and never on a TV. Read in the Final pass, after the content: a slider, a row that scrolls sideways or the side menu's
 * edge swipe that takes the drag first keeps it, and so does a vertical scroll once its drag is more up and down than [TabSwipe.AXIS_RATIO]
 * allows; once the swipe has the drag, it takes its moves first (Initial pass) so the list under it does not start to scroll. Put it on
 * the content's area only (under the header), so the tabs themselves stay tappable and scrollable.
 */
@Composable
internal fun Modifier.tabSwipe(canStep: (Int) -> Boolean = { true }, onStep: ((Int) -> Unit)? = null): Modifier {
    if (TvLook.on) return this
    val shell = com.limelight.shell.LocalShell.current
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val step by rememberUpdatedState(onStep ?: { dir: Int -> shell.onShoulder?.invoke(dir) })
    val can by rememberUpdatedState(canStep)
    val reduced by rememberUpdatedState(LocalReducedMotion.current)
    return this.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
            if (down.type != PointerType.Touch) return@awaitEachGesture
            val width = size.width.coerceAtLeast(1).toFloat()
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            var claimed = false
            var cancelled = false
            var travel = 0f
            while (true) {
                val change = awaitPointerEvent(if (claimed) PointerEventPass.Initial else PointerEventPass.Final)
                    .changes.firstOrNull { it.id == down.id } ?: break
                tracker.addPosition(change.uptimeMillis, change.position)
                if (change.isConsumed) {
                    cancelled = true
                    break
                }
                travel = change.position.x - down.position.x
                if (!claimed) {
                    when (TabSwipe.axis(travel, change.position.y - down.position.y, viewConfiguration.touchSlop)) {
                        TabSwipe.Axis.OTHER -> return@awaitEachGesture
                        TabSwipe.Axis.UNDECIDED -> if (change.pressed) continue else return@awaitEachGesture
                        TabSwipe.Axis.HORIZONTAL -> claimed = true
                    }
                }
                change.consume()
                val to = TabSwipe.offset(travel, width, can)
                scope.launch { offset.snapTo(to) }
                if (!change.pressed) break
            }
            if (!claimed) return@awaitEachGesture
            val dir = if (cancelled) 0 else TabSwipe.step(travel, tracker.calculateVelocity().x, width, can)
            scope.launch {
                if (dir != 0) {
                    step(dir)
                    // The new tab's content comes in from the side the finger pulled it from (reduced motion: in place)
                    offset.snapTo(if (reduced) 0f else dir * width * TabSwipe.ENTER)
                    offset.animateTo(0f, tween(if (reduced) 100 else 260, easing = EaseOut))
                } else {
                    val spec: AnimationSpec<Float> = if (reduced) tween(100, easing = EaseOut) else ViewerSpring
                    offset.animateTo(0f, spec)
                }
            }
        }
    }.graphicsLayer {
        translationX = offset.value
        alpha = TabSwipe.alpha(offset.value, size.width)
    }
}
