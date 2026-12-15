package com.limelight.shell.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** The inset group's measures, stage pixels (owner's variant D of the DELOS Pearl popover, 2026-12-14). */
object InsetGroupLayout {
    /** The rows' distance from the group's sides, and from its top and bottom edges. */
    const val PADDING_X = 8f
    const val PADDING_Y = 6f

    /** The gap between the group's rows. */
    const val GAP = 4f
    const val RADIUS = 34f

    /** The hairline around the group. */
    const val LINE = 1f

    /** The group's fill and hairline are whole once it is this share open. */
    const val FILL_FROM = .25f

    /** The open group's height with [rows] rows [rowHeight] high. */
    fun height(rows: Int, rowHeight: Float): Float = if (rows <= 0) 0f else 2 * PADDING_Y + rows * rowHeight + (rows - 1) * GAP
}

/**
 * Whether an [InsetGroup] is open, and its motion. [progress] is its opening (0 closed, 1 open) on the geometry spring
 * ([Motion.GEO_STIFFNESS], [Motion.GEO_DAMPING]), so it passes 1 or 0 a little before it settles; a card that holds the group can
 * size itself from it.
 */
@Stable
class InsetGroupState(open: Boolean) {
    val progress = Animatable(if (open) 1f else 0f)

    /** True while the group is opening or open (its rows fade in), false while it is closing or closed. */
    var open by mutableStateOf(open)
        private set

    /** Whether the group's rows are composed: while it is open, and until it has closed. */
    val present: Boolean by derivedStateOf { this.open || progress.value > 0f }

    /** Where a row that is composed now starts: shown in a group that already stands open, else hidden (it fades in). */
    internal fun rowStart(): Float = Snapshot.withoutReadObservation { if (open && progress.value >= 1f) 1f else 0f }

    /**
     * Opens or closes the group. Opening starts at once; closing lets the rows fade first and starts [Motion.INSET_CLOSE_DELAY] later.
     * A change half way continues from where the group is, with its speed. [reduced] motion snaps the group (closing, once its rows
     * have faded).
     */
    suspend fun show(open: Boolean, reduced: Boolean) {
        val target = if (open) 1f else 0f
        if (this.open == open && progress.value == target && !progress.isRunning) return
        this.open = open
        if (!open) delay((if (reduced) Motion.INSET_ROW_OUT else Motion.INSET_CLOSE_DELAY).toLong())
        if (reduced) progress.snapTo(target)
        else progress.animateTo(target, spring(Motion.GEO_DAMPING, Motion.GEO_STIFFNESS, visibilityThreshold = .001f))
    }
}

/**
 * An inset group: rows that belong to the row above them, on a faint sub-card inside a card's list (the stream menu's DELOS Pearl
 * rows under Mode). The open group is the rows [InsetGroupLayout.GAP] apart, [InsetGroupLayout.PADDING_X] / [InsetGroupLayout.PADDING_Y]
 * inside a [InsetGroupLayout.RADIUS] rounded box with the [insetFill] and a [DelosColors.line] hairline. It opens and closes with
 * [state]: its height is its rows' times [InsetGroupState.progress], the list's [gapAfter] (stage pixels) opening with it (so the row
 * after it belongs right under it, not in the list's spacing); its rows ([insetRow]) are clipped to it while it moves, a TV card
 * drawing its content unclipped.
 */
@Composable
fun InsetGroup(state: InsetGroupState, modifier: Modifier = Modifier, gapAfter: Float = 0f, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalDelosColors.current
    val k = stageUnit()
    val fill = colors.insetFill
    val line = colors.line
    Layout(
        content = {
            if (state.present) Column(
                Modifier.fillMaxWidth().padding(horizontal = InsetGroupLayout.PADDING_X.px, vertical = InsetGroupLayout.PADDING_Y.px),
                verticalArrangement = Arrangement.spacedBy(InsetGroupLayout.GAP.px),
                content = content,
            )
        },
        modifier = modifier.drawWithContent {
            val open = state.progress.value.coerceAtLeast(0f)
            val height = size.height - gapAfter * k * open
            if (height <= 0f) return@drawWithContent
            val a = (open / InsetGroupLayout.FILL_FROM).coerceIn(0f, 1f)
            val radius = CornerRadius(minOf(InsetGroupLayout.RADIUS * k, height / 2f))
            drawRoundRect(fill.fade(a), size = Size(size.width, height), cornerRadius = radius)
            val stroke = InsetGroupLayout.LINE * k
            drawRoundRect(line.fade(a), Offset(stroke / 2f, stroke / 2f), Size(size.width - stroke, height - stroke),
                CornerRadius((radius.x - stroke / 2f).coerceAtLeast(0f)), style = Stroke(stroke))
            if (open < 1f) clipRect(bottom = height) { this@drawWithContent.drawContent() } else drawContent()
        },
    ) { measurables, constraints ->
        val placeable = measurables.firstOrNull()?.measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        val open = state.progress.value.coerceAtLeast(0f)
        val height = if (placeable == null) 0 else ((placeable.height + gapAfter * k) * open).roundToInt()
        layout(placeable?.width ?: constraints.minWidth, height) { placeable?.place(0, 0) }
    }
}

/**
 * A row of an [InsetGroup]: it rises [Motion.INSET_RISE] and fades in ([Motion.INSET_ROW_IN]) [Motion.INSET_ROW_DELAY] plus [index]
 * times [Motion.STAGGER_ROW] ms after the group starts opening, and fades out ([Motion.INSET_ROW_OUT]) as soon as it starts closing.
 * Reduced motion only fades. Put it before the row's focus modifiers, so the focus follows the row as it rises.
 */
@Composable
fun Modifier.insetRow(state: InsetGroupState, index: Int): Modifier {
    val reduced = LocalReducedMotion.current
    val shown = remember(state) { Animatable(state.rowStart()) }
    val open = state.open
    LaunchedEffect(state, open) {
        if (open) shown.animateTo(1f, tween(Motion.INSET_ROW_IN, Motion.staggerDelay(index, Motion.INSET_ROW_DELAY, Motion.STAGGER_ROW), EaseOut))
        else shown.animateTo(0f, tween(Motion.INSET_ROW_OUT, easing = Motion.In))
    }
    val k = stageUnit()
    return graphicsLayer {
        alpha = shown.value
        translationY = Motion.rise(Motion.INSET_RISE, shown.value, reduced) * k
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}
