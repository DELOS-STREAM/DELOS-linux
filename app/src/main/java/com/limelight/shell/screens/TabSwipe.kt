package com.limelight.shell.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.TvLook
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The touch swipe between the tabs of a tab row and the turn of its content (docs/DESIGN_SYSTEM.md L16, "Tab swipe"): a clearly
 * horizontal drag over a screen's content goes to the neighbouring tab, as L1 / R1 do. Pure arithmetic in pixels (finger travel and
 * velocity positive to the right), so the decision is tested without a screen; the same rule as DELOS for Apple's `TabSwipe`.
 */
internal object TabSwipe {
    /** A drag is the tab swipe only when it is at least this many times as wide as it is high once it passes the touch slop. */
    const val AXIS_RATIO = 2f

    /** A drag of this share of the content's width turns the tab, without a flick (the start screen's pager, owner 2026-12-16). */
    const val COMMIT = .2f

    /** A flick turns the tab when the finger still moves this share of the content's width per second. */
    const val FLING = .3f

    /** The content follows the finger this much (damped, owner 2026-12-19: the swipe is felt, the content does not leave with it). */
    const val FOLLOW = .5f

    /** Past the last (or before the first) tab the content follows the finger this much, and springs back. */
    const val RUBBER = .25f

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
     * Where the content stands for a finger [travel] px from where the swipe began, in a content [width] px wide: [FOLLOW] of the way
     * with the finger, at most that share of the width away, or damped by [RUBBER] towards a side without a tab ([canStep] false).
     */
    fun offset(travel: Float, width: Float, canStep: (Int) -> Boolean): Float =
        if (travel == 0f) 0f else if (canStep(direction(travel))) (travel * FOLLOW).coerceIn(-width * FOLLOW, width * FOLLOW) else travel * RUBBER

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

    /**
     * Which way the content turns from the tab in place [from] to the one in place [to] of a row of [count] tabs: +1 the new content
     * comes in from the right (a tab further on), −1 from the left. A swipe or a shoulder step says its way itself ([hint], ±1); in a row
     * that [wraps], the step from the last tab to the first goes on to the right (and back the other way), else the places decide.
     */
    fun travel(from: Int, to: Int, count: Int, wraps: Boolean, hint: Int = 0): Int = when {
        hint != 0 -> Integer.signum(hint)
        wraps && count > 2 && Math.floorMod(to - from, count) == 1 -> 1
        wraps && count > 2 && Math.floorMod(from - to, count) == 1 -> -1
        else -> if (to >= from) 1 else -1
    }

    /**
     * How a turn of the tab's content looks: the old content fades out over [outMs], the new one in over [inMs], both on [Motion.Ease],
     * and with [slides] the old one leaves [Motion.INFO_SLIDE] stage px against the travel on [Motion.TitleEase] and the new one comes in
     * from as far on the travel's side over [Motion.TITLE_IN] (Directional fade-through's numbers). Reduced motion: the plain crossfade;
     * the Android TV look: a short crossfade, out and in over [Motion.INFO_OUT].
     */
    data class Look(val outMs: Int, val inMs: Int, val slides: Boolean)

    fun look(reducedMotion: Boolean, tv: Boolean): Look = when {
        tv -> Look(Motion.INFO_OUT, Motion.INFO_OUT, slides = false)
        reducedMotion -> Look(Motion.INFO_OUT, Motion.FADE, slides = false)
        else -> Look(Motion.INFO_OUT, Motion.FADE, slides = true)
    }
}

/**
 * The turn of a tab row's content (docs/DESIGN_SYSTEM.md L16, "Tab swipe"): the header shows the selected tab at once, the content
 * keeps [shown] (the tab it was drawn for) while it leaves and then takes the selected one, which comes in (Directional fade-through,
 * [TabSwipe.look]). A screen draws its tab's content, focus and help from [shown] and its header, L1 / R1 and taps from the tab it
 * selects; [rememberTabTurn] makes one, [tabSwipe] draws it and carries the swipe.
 */
@Stable
internal class TabTurn<T>(first: T) {
    /** The tab whose content is drawn: the selected one, or, while a turn leaves, the one before it. */
    var shown: T by mutableStateOf(first)
        private set

    internal var selected: T by mutableStateOf(first)

    /**
     * Whether the content drawn is the tab before, on its way out (the selected tab is another): it is drawn only, and neither the
     * focus nor a tap or a click reaches it; the selected tab's content takes the focus once it is in.
     */
    val leaving: Boolean get() = shown != selected
    internal val offset = Animatable(0f)
    internal val fade = Animatable(1f)

    /** The way the swipe let go turns (±1, [TabSwipe.travel]); 0 for L1 / R1 and a tap. */
    internal var hint = 0

    internal suspend fun turn(to: T, travel: Int, look: TabSwipe.Look, slidePx: Float) {
        if (to == shown) {
            // Back to the tab that is still leaving (L1 then R1 at once): it comes back where it is
            if (fade.value < 1f) coroutineScope {
                launch { fade.animateTo(1f, tween(look.inMs, easing = Motion.Ease)) }
                launch { offset.animateTo(0f, tween(Motion.TITLE_IN, easing = Motion.TitleEase)) }
            }
            return
        }
        val slide = if (look.slides) slidePx * travel else 0f
        // The old content leaves on from where it stands (where the finger let it go), against the travel
        coroutineScope {
            if (fade.value > 0f) launch { fade.animateTo(0f, tween(look.outMs, easing = Motion.Ease)) }
            if (slide != 0f) launch { offset.animateTo(offset.value - slide, tween(look.outMs, easing = Motion.TitleEase)) }
        }
        shown = to
        offset.snapTo(slide)
        coroutineScope {
            launch { fade.animateTo(1f, tween(look.inMs, easing = Motion.Ease)) }
            if (slide != 0f) launch { offset.animateTo(0f, tween(Motion.TITLE_IN, easing = Motion.TitleEase)) }
        }
    }
}

/**
 * The [TabTurn] of a tab row whose content shows [tab]: when it changes (L1 / R1, a tap, a swipe), the content turns, the way from
 * [place] (the tab's place in the row of [count]; [wraps]: the row's L1 / R1 go round). [depth]: how far inside the tab a view is, for a
 * tab with subpages: deeper comes in from the right. [tab] is not read by the screen: its old content, about to leave, is not composed again.
 */
@Composable
internal fun <T> rememberTabTurn(tab: () -> T, place: (T) -> Int, count: Int, wraps: Boolean = true, depth: (T) -> Int = { 0 }): TabTurn<T> {
    val turn = remember { TabTurn(Snapshot.withoutReadObservation(tab)) }
    TurnTo(turn, tab, place, count, wraps, depth)
    return turn
}

/** Turns [turn] to what [select] says ([rememberTabTurn]). */
@Composable
private fun <T> TurnTo(turn: TabTurn<T>, select: () -> T, place: (T) -> Int, count: Int, wraps: Boolean, depth: (T) -> Int) {
    val tab = select()
    SideEffect { turn.selected = tab }
    val reduced = LocalReducedMotion.current
    val slidePx = Motion.INFO_SLIDE * LocalStage.current.dpPerPx * LocalDensity.current.density
    val placeOf by rememberUpdatedState(place)
    val depthOf by rememberUpdatedState(depth)
    LaunchedEffect(turn, tab) {
        val from = placeOf(turn.shown)
        val to = placeOf(tab)
        val inside = if (from == to) depthOf(tab) - depthOf(turn.shown) else 0
        val travel = TabSwipe.travel(from, to, count, wraps, if (turn.hint != 0) turn.hint else inside)
        turn.hint = 0
        turn.turn(tab, travel, TabSwipe.look(reduced, TvLook.on), slidePx)
    }
}

/**
 * A tab row's content that turns with [turn] and that a horizontal swipe switches (docs/DESIGN_SYSTEM.md L16): the content follows
 * the finger, damped ([TabSwipe.FOLLOW]), and fades a little; past [TabSwipe.COMMIT] of its width or with a flick, [onStep] goes to the
 * neighbouring tab (−1 previous, +1 next; by default the screen's own L1 / R1 step, `shell.onShoulder`, with its sound and focus) and the
 * content leaves on the way the finger went while the new tab's comes in from the other side ([TabTurn]); a shorter drag springs back.
 * [canStep]: whether there is a tab that way (a row that does not wrap).
 *
 * The swipe is touch only and never on a TV (the turn is drawn everywhere). Read in the Final pass, after the content: a slider, a row
 * that scrolls sideways or the side menu's edge swipe that takes the drag first keeps it, and so does a vertical scroll once its drag is
 * more up and down than [TabSwipe.AXIS_RATIO] allows; once the swipe has the drag, it takes its moves first (Initial pass) so the list
 * under it does not start to scroll. Put it on the content's area only (under the header), so the tabs themselves stay tappable and
 * scrollable.
 */
@Composable
internal fun Modifier.tabSwipe(turn: TabTurn<*>, canStep: (Int) -> Boolean = { true }, onStep: ((Int) -> Unit)? = null): Modifier {
    val drawn = Modifier
        // The leaving content is drawn only: the D-pad, a keyboard's arrows and a tap never land on its rows
        .focusProperties { onEnter = { if (turn.leaving) cancelFocusChange() } }
        .focusGroup()
        .pointerInput(turn) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (turn.leaving) event.changes.forEach { it.consume() }
                }
            }
        }
        .graphicsLayer {
            translationX = turn.offset.value
            alpha = TabSwipe.alpha(turn.offset.value, size.width) * turn.fade.value
        }
    if (TvLook.on) return this.then(drawn)
    val shell = com.limelight.shell.LocalShell.current
    val scope = rememberCoroutineScope()
    val step by rememberUpdatedState(onStep ?: { dir: Int -> shell.onShoulder?.invoke(dir) })
    val can by rememberUpdatedState(canStep)
    val reduced by rememberUpdatedState(LocalReducedMotion.current)
    val offset = turn.offset
    return this.pointerInput(turn) {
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
                    // The turn takes the content on from where the finger let it go, the way the finger went
                    turn.hint = dir
                    step(dir)
                    withFrameNanos { }
                    withFrameNanos { }
                    if (turn.shown != turn.selected) return@launch
                    // The screen did not turn (nothing to go to after all): back in place
                    turn.hint = 0
                }
                val spec: AnimationSpec<Float> = if (reduced) tween(100, easing = Motion.Ease) else ViewerSpring
                offset.animateTo(0f, spec)
            }
        }
    }.then(drawn)
}
