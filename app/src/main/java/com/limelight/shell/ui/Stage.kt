package com.limelight.shell.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The new UI is laid out on a "stage" of 1920×1080 stage pixels at 16:9, like the prototype (docs/prototype/delos-gui.html),
 * so sizes can be taken from it 1:1. One stage pixel scales with the screen. Other window shapes get a stage that holds more
 * stage pixels along one axis, or fewer when the legibility floor applies: [StagePlanner] decides.
 */
@Immutable
data class StageMetrics(
    /** Dp per stage pixel. */
    val dpPerPx: Float,
    /** Width and height of the window in stage pixels (1920 × 1080 at 16:9 while nothing is floored). */
    val stageWidth: Float = StagePlanner.STAGE_WIDTH,
    val stageHeight: Float = StagePlanner.STAGE_HEIGHT,
    /** The layout family of this window shape. */
    val shape: StageShape = StageShape.STANDARD,
    /** The display cutout, at least a TV's [frame], in stage pixels on each edge; zero where the screen has none. */
    val safe: StageInsets = StageInsets.None,
    /** What the status bar of the screen in this stage can show, for its [contentArea] (the shell sets it per screen). */
    val barReach: BarReach = BarReach.PILLS,
    /**
     * A TV's title-safe frame alone ([StagePlan.frame]), zero on every other device: the side margins of what does not keep clear of a
     * handheld's cutout (Home, Game info, the settings family) grow by it, so nothing moves there.
     */
    val frame: StageInsets = StageInsets.None,
    /** The smallest text and icon size, dp ([StagePlan.minTextDp]). */
    val minTextDp: Float = 0f,
) {
    /** A text size as [tpx] draws it, stage pixels: what a layout counts for that text. */
    fun textPx(size: Float): Float = maxOf(size, minTextDp / dpPerPx)
}

val LocalStage = staticCompositionLocalOf { StageMetrics(dpPerPx = 1f) }

/**
 * Debug builds only: the display cutout (insets in pixels of the density in force, left/top/right/bottom) that [Stage] uses
 * instead of the window's own, for the shape simulator whose box is not the window. `null`: read the window.
 */
val LocalCutoutPx = staticCompositionLocalOf<IntRect?> { null }

/** Debug builds only: the simulated panel's millimetres per dp ([StageSizing.mmPerDp]) that [Stage] uses instead of the real panel's. */
class SimulatedPanel(val mmPerDp: Float?)

/** Debug builds only: [SimulatedPanel] of the shape simulator; `null`: read the panel ([rememberPanelMmPerDp]). */
val LocalSimulatedPanel = staticCompositionLocalOf<SimulatedPanel?> { null }

/** Stage pixels → Dp. */
val Number.px: Dp
    @Composable @ReadOnlyComposable
    get() = (toFloat() * LocalStage.current.dpPerPx).dp

/**
 * Stage pixels → text size. The system font scale is cancelled out: text size follows the stage (its physical sizing and the interface
 * size), so the layout stays identical to the prototype. Never under the device's smallest size ([StagePlan.minTextDp]), icons
 * included. Only for the size of a font: a line's height or a letter's spacing is a share of it (`em`), else that floor would raise it too.
 */
val Number.tpx: TextUnit
    @Composable @ReadOnlyComposable
    get() = LocalStage.current.let { maxOf(toFloat() * it.dpPerPx, it.minTextDp) / LocalDensity.current.fontScale }.sp

/**
 * [tpx] without the smallest size: for what has one fixed size whatever the screen, the glyphs inside a key's disc, the statistics (the
 * player chooses their size, StatsSize) and the stream menu's title and icons.
 */
val Number.fixedTpx: TextUnit
    @Composable @ReadOnlyComposable
    get() = (toFloat() * LocalStage.current.dpPerPx / LocalDensity.current.fontScale).sp

/** Stage pixels → raw pixels inside a draw scope. */
fun DrawScope.stagePx(value: Float, stage: StageMetrics): Float = value * stage.dpPerPx * density

/**
 * Fades the content out at the top and bottom edge ([top] / [bottom] stage pixels), like the
 * prototype's mask-image on scrolling lists.
 */
fun Modifier.fadeEdges(stage: StageMetrics, top: Float, bottom: Float, topShow: () -> Float = ShowWhole, bottomShow: () -> Float = ShowWhole): Modifier =
    fadeMask(stage, vertical = true, startClear = 0f, startSolid = top, endSolid = bottom, endClear = 0f, startShow = topShow, endShow = bottomShow)

/**
 * A CSS-like mask-image gradient along one axis, distances in stage pixels from each edge: transparent
 * up to [startClear], opaque from [startSolid] until [endSolid] before the end, transparent again from
 * [endClear] before the end. The faded content dissolves ([EdgeDissolve]) unless [dissolve] is false: a whole-screen scroll or a picture fading into the page (inside elements yes, whole-screen scroll no).
 * An edge that comes and goes passes how far it is shown as [startShow] / [endShow] ([edgeShows], read while drawing), never its distances pre-multiplied:
 * its blur scales with it too, so fade and blur thin out and return together with the scroll, never with a jump.
 */
fun Modifier.fadeMask(
    stage: StageMetrics, vertical: Boolean, startClear: Float, startSolid: Float, endSolid: Float, endClear: Float, dissolve: Boolean = true,
    startShow: () -> Float = ShowWhole, endShow: () -> Float = ShowWhole,
): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .edgeFade(stage, vertical, FadeSpec.Fixed(startClear, startSolid, endSolid, endClear, startShow, endShow), dissolve)

/**
 * The plain fade of a whole-screen scroll for a TV: the same look as [fadeMask] without its offscreen copy of the whole screen. Only the
 * two fading strips are drawn into layers of their own; the opaque middle is drawn straight and the clear ends not at all.
 */
internal fun Modifier.pageEdgeFade(stage: StageMetrics, spec: FadeSpec.Fixed): Modifier = drawWithContent {
    val content = this
    val top = stagePx(spec.startSolid, stage)
    val bottom = size.height - stagePx(spec.endSolid, stage)
    clipRect(top = top, bottom = bottom) { content.drawContent() }
    fun strip(from: Float, to: Float, colors: List<Color>) {
        if (to <= from) return
        val area = Rect(0f, from, size.width, to)
        drawContext.canvas.saveLayer(area, Paint())
        clipRect(top = from, bottom = to) { content.drawContent() }
        drawRect(Brush.verticalGradient(colors, startY = from, endY = to), area.topLeft, area.size, blendMode = BlendMode.DstIn)
        drawContext.canvas.restore()
    }
    strip(stagePx(spec.startClear, stage), top, listOf(Color.Transparent, Color.Black))
    strip(bottom, size.height - stagePx(spec.endClear, stage), listOf(Color.Black, Color.Transparent))
}

/**
 * Makes what follows (a scroll area, a layer with a fade) [horizontal] and [vertical] larger than its place on each side without moving
 * anything: it is measured that much larger, placed that far up and left and reported at its place's size. Pad its content by the same
 * amounts and the content lies exactly where it would without this, but a focused item's glow, ring and scale-up that reach outside the
 * place are no longer cut (a scroll container and an offscreen layer clip at their own bounds).
 */
fun Modifier.overdraw(horizontal: Dp, vertical: Dp): Modifier = layout { measurable, constraints ->
    val h = horizontal.roundToPx()
    val v = vertical.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(
            minWidth = if (constraints.hasBoundedWidth) constraints.minWidth + 2 * h else constraints.minWidth,
            maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + 2 * h else constraints.maxWidth,
            minHeight = if (constraints.hasBoundedHeight) constraints.minHeight + 2 * v else constraints.minHeight,
            maxHeight = if (constraints.hasBoundedHeight) constraints.maxHeight + 2 * v else constraints.maxHeight,
        ),
    )
    layout((placeable.width - 2 * h).coerceAtLeast(0), (placeable.height - 2 * v).coerceAtLeast(0)) { placeable.place(-h, -v) }
}

/**
 * [fadeEdges] of a scrolling area whose edges fade only as far as content continues behind them, so the focus ring and glow of an item
 * resting at the very start or end are not dimmed. [topPx] / [bottomPx] get the full fade in raw pixels and return how much of it shows
 * (0: nothing behind that edge); they are read while drawing. The layer still ends at the element's bounds: give the items room inside it
 * ([focusRoom]).
 */
fun Modifier.fadeEdges(stage: StageMetrics, top: Float, bottom: Float, topPx: (Float) -> Float, bottomPx: (Float) -> Float): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .edgeFade(stage, vertical = true, FadeSpec.Live(top, bottom, topPx, bottomPx))

/** [fadeEdges] following [scroll]: each fade grows with the first pixels scrolled away behind its edge and is gone at that end of the content. */
fun Modifier.fadeEdges(stage: StageMetrics, scroll: ScrollState, top: Float, bottom: Float): Modifier =
    fadeEdges(
        stage, top, bottom,
        topPx = { scroll.value.toFloat() },
        bottomPx = { full -> if (scroll.maxValue == Int.MAX_VALUE) full else (scroll.maxValue - scroll.value).toFloat() },
    )

/**
 * Makes the element's own box [horizontal] / [vertical] larger on each side without moving it or its neighbours: room inside a viewport
 * that clips or fades (a scrolling list, row or grid) for the focus scale, ring and glow of the items at its edges. Pad the content
 * inside by the same amount and it stays where it was.
 */
fun Modifier.focusRoom(horizontal: Dp = 0.dp, vertical: Dp = 0.dp): Modifier = layout { measurable, constraints ->
    val h = horizontal.roundToPx()
    val v = vertical.roundToPx()
    val placeable = measurable.measure(constraints.offset(2 * h, 2 * v))
    layout((placeable.width - 2 * h).coerceAtLeast(0), (placeable.height - 2 * v).coerceAtLeast(0)) { placeable.place(-h, -v) }
}

/**
 * Brings the focused element into view with a margin of [before] / [after] pixels, so it never sits in a faded edge
 * (see [fadeEdges]), and only when it would leave that safe area. With [toEnds] (the settings lists) a scroll that would stop
 * less than its margin short of the list's start or end goes on to it ([toEnds]): nothing is left behind that edge, so its
 * fade is gone and the first or last row's plate and glow show whole.
 *
 * The animation is driven here, not by the framework: Foundation 1.12 deprecated `BringIntoViewSpec.scrollAnimationSpec`
 * ("customization is no longer supported") and on the device a custom spec had no visible effect, the scroll stayed a
 * ~150 ms default spring. So this spec only *measures*: [calculateScrollDistance] receives the focused element's bounds,
 * hands the needed distance to a [FocusScroller] and returns 0, which leaves the framework nothing to scroll (like
 * `NoAutoScroll`). Create it with [rememberMarginBringIntoView].
 */
@OptIn(ExperimentalFoundationApi::class)
class MarginBringIntoView internal constructor(
    private val room: Float,
    private val after: Float,
    private val scroller: FocusScroller,
    private val toEnds: Boolean = false,
    /** What the focused element needs besides over it: a heading that belongs to it. */
    private val over: () -> Float = { 0f },
) : BringIntoViewSpec {
    private val before get() = room + over()

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        // Where the element will be once the running scroll has arrived, so a retarget is measured against its destination.
        // While the pointer is the input it owns the scrolling: a focus it moved stays where it is (PointerFocus)
        val at = offset - scroller.remaining
        val distance = PointerFocus.scrollFor(distance(at, size, containerSize, before, after))
        if (distance != 0f) scroller.request(distance, if (toEnds) Ends(before, after, at - distance, at - distance + size, containerSize) else null)
        return 0f
    }

    /** Glides on to the scroll [target] from [current] with the running glide's velocity (a row's fixed start or end). */
    fun glideTo(target: Float, current: Float) {
        val distance = target - (current + scroller.remaining)
        if (distance != 0f) scroller.request(distance)
    }

    companion object {
        /** How far to scroll forward (negative: back) so an element at [offset] of [size] sits inside the margins; 0 when it already does. */
        fun distance(offset: Float, size: Float, containerSize: Float, before: Float, after: Float): Float {
            val start = offset - before
            val end = offset + size + after - containerSize
            return when {
                start < 0f -> start
                end > 0f -> minOf(end, start)
                else -> 0f
            }
        }

        /**
         * [distance] from [at], the scroll's destination in a list that scrolls from 0 to [max], carried on to the start when it
         * would stop less than [Ends.before] short of it going back, or to the end when less than [Ends.after] short of it going
         * forward, as long as the row keeps its margins there (owner, 2026-12-13: the last row's glow sat in the bottom fade, the
         * list stopping 30 px short of its end). Only toward the edge it travels to.
         */
        fun toEnds(distance: Float, at: Float, max: Float, ends: Ends): Float {
            val next = at + distance
            return when {
                distance < 0f && next < ends.before && ends.rowEnd + next <= ends.container - ends.after -> -at
                distance > 0f && max - next < ends.after && ends.rowStart - (max - next) >= ends.before -> max - at
                else -> distance
            }
        }
    }

    /** The margins of a settings list and where the focused row will be in its viewport once [distance] is scrolled. */
    data class Ends(val before: Float, val after: Float, val rowStart: Float, val rowEnd: Float, val container: Float)
}

/**
 * Runs the scrolls of a [MarginBringIntoView] on [state]: one [ListScrollDriver] spring per list, started by the first
 * request and fed by later ones (a new focus move adds its distance to what is left and keeps the velocity, so there is
 * no restart and holding the D-pad glides). A drag or any other scroll of [state] takes over and ends it.
 * With [reducedMotion] the scroll is applied at once. [aim]: see [ListScrollDriver.run].
 */
class FocusScroller(
    private val state: ScrollableState,
    private val scope: CoroutineScope,
    stagePx: Float,
    private val reducedMotion: Boolean,
    private val aim: (() -> Float?)? = null,
) {
    private val driver = ListScrollDriver(stagePx)
    private var running = false

    /** Pixels the running scroll still has to go. */
    val remaining: Float get() = driver.remaining

    /** Scrolls [requested] pixels more; a scroll area with known ends and [ends] goes on to its start or end ([MarginBringIntoView.toEnds]). */
    fun request(requested: Float, ends: MarginBringIntoView.Ends? = null) {
        // A scroll area with known ends never aims beyond them (a margin larger than the room before the first item): what cannot be
        // scrolled would stay "remaining" and skew the next request
        val distance = if (state is androidx.compose.foundation.ScrollState && state.maxValue != Int.MAX_VALUE) {
            val at = state.value + driver.remaining
            val max = state.maxValue.toFloat()
            (at + (ends?.let { MarginBringIntoView.toEnds(requested, at, max, it) } ?: requested)).coerceIn(0f, max) - at
        } else requested
        if (distance == 0f) return
        if (reducedMotion) {
            state.dispatchRawDelta(distance)
            return
        }
        driver.retarget(distance)
        if (running) return
        running = true
        scope.launch {
            try {
                state.scroll { driver.run({ scrollBy(it) }, { withFrameNanos { it } }, aim) }
            } finally {
                driver.stop()
                running = false
            }
        }
    }
}

/** A [MarginBringIntoView] for the scrollable [state]; provide it as `LocalBringIntoViewSpec`. [over]: pixels the focused element needs besides over it, asked when it is focused. [toEnds]: see [MarginBringIntoView]. */
@Composable
fun rememberMarginBringIntoView(state: ScrollableState, before: Float, after: Float, stagePx: Float, toEnds: Boolean = false, over: () -> Float = { 0f }): MarginBringIntoView {
    val nowOver by rememberUpdatedState(over)
    val reducedMotion = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    return remember(state, before, after, stagePx, reducedMotion, toEnds) {
        MarginBringIntoView(before, after, FocusScroller(state, scope, stagePx, reducedMotion), toEnds) { nowOver() }
    }
}

/**
 * Plans the stage for the available space, the panel's physical size and the interface [size] ([StagePlanner]; 1: Automatic) and
 * provides [LocalStage]; the window's system sounds go off ([NoSystemSounds]).
 */
@Composable
fun Stage(size: Float, content: @Composable () -> Unit) {
    NoSystemSounds()
    val simulated = LocalSimulatedPanel.current
    val mmPerDp = if (simulated != null) simulated.mmPerDp else rememberPanelMmPerDp()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val plan = StagePlanner.plan(maxWidth.value, maxHeight.value, StageSizing(mmPerDp, size))
        val density = LocalDensity.current
        val direction = LocalLayoutDirection.current
        val cutout = LocalCutoutPx.current
        val cutoutInsets = WindowInsets.displayCutout
        fun toStage(pixels: Int) = StagePlanner.insetToStage(pixels, density.density, plan.dpPerPx)
        val safe = if (cutout != null) {
            StageInsets(toStage(cutout.left), toStage(cutout.top), toStage(cutout.right), toStage(cutout.bottom))
        } else {
            StageInsets(
                toStage(cutoutInsets.getLeft(density, direction)), toStage(cutoutInsets.getTop(density)),
                toStage(cutoutInsets.getRight(density, direction)), toStage(cutoutInsets.getBottom(density)),
            )
        }
        val metrics = plan.metrics(safe)
        CompositionLocalProvider(LocalStage provides metrics) {
            content()
        }
    }
}
