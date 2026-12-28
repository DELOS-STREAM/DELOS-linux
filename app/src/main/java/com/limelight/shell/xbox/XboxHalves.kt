package com.limelight.shell.xbox

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import com.limelight.R
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.stringResource
import com.limelight.shell.screens.ShoulderLabel
import com.limelight.shell.screens.StartFit
import com.limelight.shell.screens.StartItem
import com.limelight.shell.screens.StartPlan
import com.limelight.shell.ui.*
import kotlin.math.floor
import kotlin.math.roundToInt

/** The two halves of the XBOX side: the player's consoles and the cloud. Kept while the app runs, as the focus of the start screen is. */
internal object XboxHalves {
    var cloud by mutableStateOf(false)

    /** The console (or "Add console") the focus was on last: the consoles' half comes back to it. */
    var console: String? = null

    fun reset() {
        cloud = false
        console = null
    }
}

/** Where the switch stands: in the middle between the greeting's letters and a focused circle's reach, with at least [AIR] on both sides. Stage px. */
internal object XboxSwitchFit {
    /** Its segments: 46 instead of the shared 54, so that the greeting and the circles stay where the other sides have them. */
    const val SEGMENT = 46f
    const val AIR = 20f
    /** The track around its segments: 5 of padding above and under, and its line. */
    const val TRACK = 12f

    /** The segments' height in [room] stage px, never lower than their [text] with a little air. */
    fun segment(room: Float, text: Float): Float = floor(room - TRACK - 2f * AIR).coerceAtMost(SEGMENT).coerceAtLeast(text + 4f)
}

/**
 * The greeting of the XBOX side, as high as the other sides' whatever stands in it ([StartPlan.parts], rounded to pixels part by part as
 * theirs). With [halves] their switch takes the place of the note [sub]; it reaches into the gap over the circles, above their touch area.
 */
@Composable
internal fun XboxHeading(title: String, sub: String, plan: StartPlan, halves: (@Composable (segment: Float) -> Unit)?) {
    val stage = LocalStage.current
    val line = stage.textPx(22f) * 1.2f
    SubcomposeLayout(Modifier.zIndex(1f)) { constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val k = stage.dpPerPx * density
        val height = plan.parts.heading.dpOn(stage).roundToPx() + StartFit.STATUS_GAP.dpOn(stage).roundToPx() + plan.fit.statusRoom.dpOn(stage).roundToPx()
        val heading = subcompose(0) { Heading(title, if (halves == null) sub else null, small = true) }.single().measure(loose)
        if (halves == null) return@SubcomposeLayout layout(heading.width, height) { heading.place(0, 0) }
        val row = XboxRow.of(this, stage, plan)
        val circle = height + (plan.fit.gapTop * k).roundToInt() + if (plan.fit.beside) (row.height - (plan.fit.side * k).roundToInt()) / 2 else row.top
        val end = circle - (CircleRowLayout.LOOK.reach(plan.fit.side) * k).roundToInt()
        val switch = subcompose(1) { halves(XboxSwitchFit.segment((end - heading.height) / k, line)) }.single().measure(loose)
        val width = maxOf(heading.width, switch.width)
        layout(width, height) {
            heading.place((width - heading.width) / 2, 0)
            switch.place((width - switch.width) / 2, (heading.height + end - switch.height) / 2)
        }
    }
}

/** The switch between the halves: L2 and R2 beside it, or on a TV, whose remote has neither, segments that take the focus ([target]). */
@Composable
internal fun XboxHalfSwitch(cloud: Boolean, segment: Float, target: (Int) -> Modifier, onPick: (cloud: Boolean) -> Unit) {
    val context = LocalContext.current
    val tv = remember(context) { isTvDevice(context) }
    fun badge(role: GlyphRole): (@Composable () -> Unit)? = if (tv) null else ({ ShoulderLabel(role) })
    SegmentedSwitch(listOf(stringResource(R.string.xbox_side_consoles), stringResource(R.string.xbox_side_cloud)), if (cloud) 1 else 0, { onPick(it == 1) },
        Modifier.staggerEntrance(), segment = segment, leading = badge(GlyphRole.LEFT_TRIGGER), trailing = badge(GlyphRole.RIGHT_TRIGGER), target = target.takeIf { tv })
}

/** Stage px as [px] gives them, outside of composition. */
internal fun Float.dpOn(stage: StageMetrics) = Dp(this * stage.dpPerPx)

/** The row of either half: as high as the PC and PlayStation sides' circles, whatever stands in it, its content [top] pixels under its start. */
internal class XboxRow private constructor(val height: Int, val top: Int) {
    companion object {
        fun of(density: Density, stage: StageMetrics, plan: StartPlan): XboxRow = with(density) {
            val fit = plan.fit
            // A compact stage's column keeps air above and under circles with their labels under them ([Circles])
            val air = (if (stage.compact && !fit.beside) CircleRowLayout.RING_AIR else 0f).dpOn(stage).roundToPx()
            val texts = ((if (fit.beside) plan.parts.beside else plan.parts.below) * stage.dpPerPx * this.density).roundToInt()
            val side = fit.side.dpOn(stage).roundToPx()
            XboxRow(if (fit.beside) maxOf(side, texts) else side + CircleRowLayout.labelGap(fit.side).dpOn(stage).roundToPx() + texts + 2 * air, air)
        }

        /** Over the whole stage: a compact stage's column keeps a margin that the row reaches over. */
        @Composable
        fun place(plan: StartPlan): Modifier = (if (LocalStage.current.compact) Modifier.overdraw(Compact.MARGIN.px, 0.px) else Modifier).fillMaxWidth()

        /** Whether an item [width] wide at [left] shows whole on a [stage] wide with content from [edge] to [edgeEnd] before its end: a label at a cut edge is not shown. */
        fun whole(left: Float, width: Float, stage: Float, edge: Float, edgeEnd: Float): Boolean = left >= edge - 1f && left + width <= stage - edgeEnd + SPILL

        /** A lit status line may reach a little over its item. */
        private const val SPILL = 9f
    }
}

private enum class RowSlot { UNDER, SHORT, BESIDE, ROW }

/**
 * The consoles' half: the [circles] centred as the PC side's, or, where they do not fit, one row that scrolls under the focus. [items]: the
 * circles' texts, measured as drawn. A name takes two lines only where the row's height has room for them. A circle's texts show only while
 * the circle is whole ([XboxRow.whole]); [loading]: two circles' places instead.
 */
@Composable
internal fun XboxConsoles(plan: StartPlan, items: List<StartItem>, loading: Boolean, circles: @Composable (wrap: Boolean, textAlpha: @Composable (Int) -> () -> Float) -> Unit) {
    val stage = LocalStage.current
    val c = CircleRowLayout
    val fit = plan.fit
    val label = c.labelGap(fit.side)
    val quiet = remember { EntranceStagger(enabled = false) }
    val scroll = rememberScrollState()
    GlideRingHost(FocusRing(c.LOOK.band, c.LOOK.outset), corner = 999f, focusScale = c.LOOK.scale) {
        SubcomposeLayout(XboxRow.place(plan)) { constraints ->
            val k = stage.dpPerPx * density
            val place = XboxRow.of(this, stage, plan)
            fun top(height: Int) = if (fit.beside) (place.height - height) / 2 else place.top
            if (loading) {
                val ghosts = subcompose(RowSlot.ROW) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) { Row(horizontalArrangement = Arrangement.spacedBy(c.GAP.gap.px)) { repeat(2) { GhostCircle(fit.side, plan.item, fit.beside) } } }
                }.single().measure(Constraints(maxWidth = constraints.maxWidth))
                return@SubcomposeLayout layout(constraints.maxWidth, place.height) { ghosts.place(0, top(ghosts.height)) }
            }
            val fixed = if (fit.beside) null else plan.item ?: if (stage.compact) null else c.ITEM_WIDTH
            fun texts(slot: RowSlot, wrap: Boolean) = subcompose(slot) {
                CompositionLocalProvider(LocalEntranceStagger provides quiet) { items.forEach { CircleItemText(it.label, it.meta, null, true, fixed, fit.beside, it.status, wrap) { 1f } } }
            }.map { it.measure(Constraints(maxWidth = if (fixed == null) constraints.maxWidth else (fixed * k).toInt())) }
            var wrap = !stage.compact
            var parts = texts(if (fit.beside) RowSlot.BESIDE else RowSlot.UNDER, wrap)
            if (!fit.beside && wrap && fit.side + label + parts.maxOf { it.height } / k > place.height / k + 1f) {
                wrap = false
                parts = texts(RowSlot.SHORT, wrap)
            }
            val widths = parts.map { if (fit.beside) fit.side + label + it.width / k else fixed ?: maxOf(fit.side, it.width / k) }
            val start = c.logoStart(stage.safe.left, fit.side)
            val gap = c.GAP.gap
            val lefts = widths.runningFold(start) { x, w -> x + w + gap }
            val row = subcompose(RowSlot.ROW) {
                LogoRow(start, c.logoStart(stage.safe.right, fit.side), gap, scroll = scroll, verticalAlignment = if (fit.beside) Alignment.CenterVertically else Alignment.Top, endSolid = FADE) {
                    circles(wrap) { i -> textAlpha(lefts.getOrElse(i) { start }, widths.getOrElse(i) { 0f }, { scroll.value / k }, { scroll.maxValue > 0 }) }
                }
            }.single().measure(Constraints(maxWidth = constraints.maxWidth))
            layout(constraints.maxWidth, place.height) { row.place(0, top(row.height)) }
        }
    }
}

/** The end of a scrolling row fades from here: a circle that peeks in still shows that there is more. */
private const val FADE = 90f

/** 1 while an item stands whole on the stage, 0 while it only peeks in: faded, and read while drawing. */
@Composable
private fun textAlpha(left: Float, width: Float, scrolled: () -> Float, scrolls: () -> Boolean): () -> Float {
    val stage = LocalStage.current
    val whole by remember(left, width, stage) {
        derivedStateOf { !scrolls() || XboxRow.whole(left - scrolled(), width, stage.stageWidth, StatusBarLayout.edge(stage.safe.left), StatusBarLayout.edge(stage.safe.right)) }
    }
    val alpha = animateFloatAsState(if (whole) 1f else 0f, tween(Motion.FADE, easing = Motion.Ease), label = "peekingText")
    return { alpha.value }
}
