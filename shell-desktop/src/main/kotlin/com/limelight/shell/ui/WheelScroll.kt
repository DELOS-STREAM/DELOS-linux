package com.limelight.shell.ui

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.round

/**
 * Smooth mouse-wheel scrolling on the desktop (owner, 2026-12-14; the Mac's `WheelScroll.swift`, the DELOS website's inertial
 * wheel): a wheel moves a list in steps, so each notch instead adds [Motion.WHEEL_LINE] stage pixels to a target the content follows
 * on a [WheelSpring]; notches that come fast add up and grow ([WheelBoost]), so a fast spin runs further and faster. Put on every
 * scroll container of the shell, before its `verticalScroll` / `horizontalScroll` (or on a lazy list's modifier): the container
 * nearest the pointer that scrolls along the wheel takes the notch, and a plain wheel over a row that only scrolls sideways and is
 * at least half the window wide (the home screen's covers) scrolls it sideways (a mouse has no sideways wheel). Android leaves the
 * wheel to the platform (`WheelScroll.android.kt`).
 *
 * What stays the platform's ([WheelScroller.notch]): a touchpad's smooth scrolling and its momentum, a scroll with Ctrl, Alt or
 * Meta held, and every scroll with reduced motion.
 */
fun Modifier.smoothWheelScrolling(state: ScrollableState, vertical: Boolean = true): Modifier = composed {
    val container = remember(state, vertical) { WheelContainer(state, vertical) }
    container.scale = LocalStage.current.dpPerPx * LocalDensity.current.density
    container.reduced = LocalReducedMotion.current
    container.scope = rememberCoroutineScope()
    DisposableEffect(container) { onDispose { WheelScroller.release(container) } }
    onPlaced { container.wide = it.size.width * 2 >= it.findRootCoordinates().size.width }
        .pointerInput(container) {
            awaitPointerEventScope {
                while (true) {
                    // The Initial pass runs from the window down: each container that takes the notch claims it over the ones around
                    // it, so the nearest one keeps it, and takes it from Compose's own wheel scrolling
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val notch = WheelScroller.notch(event) ?: continue
                    if (!container.takes(notch)) continue
                    val change = event.changes.first()
                    if (change.isConsumed && WheelScroller.claimed !== notch) continue
                    WheelScroller.claim(notch, container)
                    change.consume()
                    awaitPointerEvent(PointerEventPass.Main)
                    if (WheelScroller.claimed === notch && WheelScroller.owner === container) WheelScroller.push(container, notch)
                }
            }
        }
}

/** A wheel notch: [lines] along its main axis ([sideways] or not; positive towards the content's end) at [time] seconds. */
internal class WheelNotch(val time: Long, val id: Long, val sideways: Boolean, val lines: Double)

/** One scroll container of [smoothWheelScrolling]: its state, its axis and what the window around it says. Window thread. */
internal class WheelContainer(val state: ScrollableState, val vertical: Boolean) {
    /** Pixels per stage pixel. */
    var scale = 1f
    var reduced = false
    /** At least half the window wide: a plain wheel may scroll it sideways. */
    var wide = false
    lateinit var scope: CoroutineScope

    /** The content scrolls along the axis at all (`WheelScroll.swift:167`, a limit over half a point). */
    private fun scrolls(): Boolean =
        if (state is ScrollState) state.maxValue > 0 else state.canScrollForward || state.canScrollBackward

    /** Whether [notch] is this one's: one along its axis, or a plain one over a wide row that scrolls only sideways. */
    fun takes(notch: WheelNotch): Boolean =
        !reduced && (if (notch.sideways) !vertical else vertical || wide) && scrolls()

    /** Pixels back to the content's start; [FAR] when a lazy list does not know yet. */
    fun back(): Float = when {
        !state.canScrollBackward -> 0f
        state is ScrollState -> state.value.toFloat()
        state is LazyListState -> if (state.firstVisibleItemIndex == 0) state.firstVisibleItemScrollOffset.toFloat() else FAR
        state is LazyGridState -> if (state.firstVisibleItemIndex == 0) state.firstVisibleItemScrollOffset.toFloat() else FAR
        else -> FAR
    }

    /** Pixels on to the content's end; [FAR] when a lazy list does not know yet. */
    fun forward(): Float = when {
        !state.canScrollForward -> 0f
        state is ScrollState -> (state.maxValue - state.value).toFloat()
        state is LazyListState -> state.layoutInfo.let { info ->
            val last = info.visibleItemsInfo.lastOrNull()
            if (last == null || last.index != info.totalItemsCount - 1) FAR
            else maxOf(0, last.offset + last.size + info.afterContentPadding - info.viewportEndOffset).toFloat()
        }
        state is LazyGridState -> state.layoutInfo.let { info ->
            val items = info.visibleItemsInfo
            if (items.isEmpty() || items.last().index != info.totalItemsCount - 1) FAR
            else maxOf(0, items.maxOf { if (vertical) it.offset.y + it.size.height else it.offset.x + it.size.width } +
                info.afterContentPadding - info.viewportEndOffset).toFloat()
        }
        else -> FAR
    }

    companion object {
        /** An end further than any list reaches: not known yet. */
        const val FAR = 1e7f
    }
}

/**
 * The window's wheel: which notches are a mouse wheel's ([notch]), the container that took the current one, and the one spring and
 * acceleration it runs (the Mac's monitor, `WheelScroll.swift:99`). Window thread.
 */
internal object WheelScroller {
    /** The notch being dispatched and the container nearest the pointer that took it so far. */
    var claimed: WheelNotch? = null
        private set
    var owner: WheelContainer? = null
        private set

    private var active: WheelContainer? = null
    private var job: Job? = null
    private var spring = WheelSpring(0.0)
    private var boost = WheelBoost()
    /** When the last scroll with a fraction of a notch came (a touchpad's), uptime milliseconds. */
    private var fractionAt = Long.MIN_VALUE / 2

    /**
     * [event] as a mouse wheel's notch, or null when it stays the platform's. The touchpad rule (owner, 2026-12-14): X11, XWayland
     * and Wayland do not say which device scrolls, so a scroll whose deltas are whole notches is a wheel, and one with a fraction of
     * a notch (a touchpad's smooth scrolling and its momentum, a high-resolution wheel through a precise toolkit) is a touchpad's;
     * [TOUCHPAD_HOLD_MS] after a fraction even a whole one stays the touchpad's, and so does everything while the Steam Deck's wheel
     * trackpad reports its finger ([WheelFinger]). A scroll with Ctrl, Alt or Meta held is never a notch.
     */
    fun notch(event: PointerEvent): WheelNotch? {
        if (event.type != PointerEventType.Scroll) return null
        val change = event.changes.firstOrNull() ?: return null
        claimed?.let { if (it.time == change.uptimeMillis && it.id == change.id.value) return it }
        val modifiers = event.keyboardModifiers
        if (modifiers.isCtrlPressed || modifiers.isAltPressed || modifiers.isMetaPressed) return null
        val (dx, dy) = change.scrollDelta
        if (dx == 0f && dy == 0f) return null
        if (!whole(dx) || !whole(dy)) {
            fractionAt = change.uptimeMillis
            return null
        }
        if (WheelFinger.held || WheelFinger.coasting || change.uptimeMillis - fractionAt < TOUCHPAD_HOLD_MS) return null
        // The event's main axis (Shift turns a wheel sideways, `WheelScroll.swift:158`); down and right are positive
        val sideways = abs(dx) > abs(dy)
        return WheelNotch(change.uptimeMillis, change.id.value, sideways, (if (sideways) dx else dy).toDouble())
    }

    private fun whole(delta: Float): Boolean = abs(delta - round(delta)) < .001f

    fun claim(notch: WheelNotch, container: WheelContainer) {
        claimed = notch
        owner = container
    }

    /** [notch] moves [container]'s spring on, a new spring when another container or nothing was moving (`WheelScroll.swift:183`). */
    fun push(container: WheelContainer, notch: WheelNotch) {
        if (active !== container || job?.isActive != true) begin(container)
        val limit = spring.position + container.forward() / container.scale
        spring.add(notch.lines * boost.notch(notch.lines, notch.time / 1000.0), limit)
    }

    private fun begin(container: WheelContainer) {
        job?.cancel()
        active = container
        spring = WheelSpring((container.back() / container.scale).toDouble())
        job = container.scope.launch { glide(container) }
    }

    /**
     * Moves [container] on the spring each frame until it settles. A scroll still running (a touchpad's) stops for the notch; anything
     * else that scrolls the list meanwhile (a touchpad, the focus's own glide, a drag) takes over and ends this one
     * (`WheelScroll.swift:208`).
     */
    private suspend fun glide(container: WheelContainer) {
        val state = container.state
        if (state.isScrollInProgress) state.stopScroll(MutatePriority.UserInput)
        state.scroll(MutatePriority.Default) {
            var last = 0L
            while (true) {
                val now = withFrameNanos { it }
                if (container.reduced) return@scroll
                val dt = if (last == 0L) 1.0 / 60 else (now - last) / 1e9
                last = now
                val scale = container.scale
                // A lazy list learns where its start is once its first item shows: the spring moves with it
                val back = container.back()
                if (back < WheelContainer.FAR && abs(back - spring.position * scale) > 1.5f) spring.shift(back / scale - spring.position)
                val before = spring.position
                val settled = spring.step(dt, before + container.forward() / scale)
                val want = ((spring.position - before) * scale).toFloat()
                val moved = scrollBy(want)
                if (abs(moved - want) > .5f) {
                    spring.stop(before + moved / scale)
                    return@scroll
                }
                if (settled) return@scroll
            }
        }
    }

    /** [container] leaves the window: its glide ends. */
    fun release(container: WheelContainer) {
        if (owner === container) owner = null
        if (active !== container) return
        job?.cancel()
        job = null
        active = null
    }

    /** Test hook: a clean window. */
    internal fun reset() {
        active?.let(::release)
        claimed = null
        owner = null
        fractionAt = Long.MIN_VALUE / 2
        boost = WheelBoost()
    }

    /** After a scroll with a fraction of a notch, whole ones stay the touchpad's this long, milliseconds. */
    const val TOUCHPAD_HOLD_MS = 250L
}
