package com.limelight.shell.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

/** Whether the interface avoids movement (the Animations setting); provided by every window that draws Delos UI. */
val LocalReducedMotion = staticCompositionLocalOf { false }

/**
 * Whether decorative motion that loops while nothing happens may run (the focused cover's pulse, bobbing chevrons, the play
 * sweep, a breathing ring, a beating dot): off with the Animations setting and on Android TV devices, where each loop keeps a
 * static screen redrawing on slow cores and a Mali GPU (docs/gui/PERFORMANCE.md). Transitions are not affected.
 */
val LocalAmbientMotion = staticCompositionLocalOf { true }

/**
 * Passive help: pause at either end, travel at a constant reading speed, and restart on selection. A finger can scroll it at
 * any time; when it lets go the text rests a moment and then travels on from where it was (owner, 2026-11-23). With reduced
 * motion it never travels: it pages ([HelpPaging]), jumping a view at a time after as long a rest as the travel over it would take, and
 * back to the top after the end, so a controller (which never focuses the help) reaches all of it without movement.
 *
 * [edgeFade] (stage px) is the compact dock's and the description panel's look: no padding above or below, and each edge fades only as far
 * as the content continues behind it (nothing at rest at the top, growing with the first pixels scrolled), so the area is clipped clean at
 * both ends.
 */
@Composable
fun AutoScrollingHelp(
    identity: Any?,
    modifier: Modifier = Modifier,
    /** The padding above and below the text, which is also the width of the fades at both ends (stage px). */
    inset: Float = 24f,
    /** The room between the paragraphs (stage px). */
    spacing: Float = 18f,
    edgeFade: Float? = null,
    /** The rest before the first travel: the compact dock's long one (time to read it whole, nothing half-cut under its header), else 3 s. */
    firstPause: Long = if (edgeFade != null) 8000L else 3000L,
    /** Its scroll, for a caller that reads how far the text overflows. */
    scroll: androidx.compose.foundation.ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val reducedMotion = LocalReducedMotion.current
    val stage = LocalStage.current
    val pixelsPerStagePixel = stage.dpPerPx * LocalDensity.current.density
    val maximum = scroll.maxValue
    val overflow = maximum in 1 until Int.MAX_VALUE
    val dragged by scroll.interactionSource.collectIsDraggedAsState()
    // A new text starts at the top and has not been touched yet
    val touched = remember(identity) { booleanArrayOf(false) }
    LaunchedEffect(identity) { scroll.scrollTo(0) }
    LaunchedEffect(identity, maximum, pixelsPerStagePixel, reducedMotion, dragged, firstPause) {
        if (dragged) { touched[0] = true; return@LaunchedEffect }
        if (!overflow) return@LaunchedEffect
        if (reducedMotion) {
            // A page is the view less both fades, so the line that rested under the lower fade shows whole on the next page
            val fade = (edgeFade ?: inset) * pixelsPerStagePixel
            val page = (scroll.viewportSize - 2f * fade).roundToInt()
            var rest = if (touched[0]) 2500L else firstPause
            while (isActive) {
                delay(maxOf(rest, HelpPaging.rest(minOf(page, maximum), pixelsPerStagePixel)))
                val next = HelpPaging.next(scroll.value, maximum, page)
                rest = if (next == 0) 3000L else 2500L
                scroll.scrollTo(next)
            }
            return@LaunchedEffect
        }
        fun travel(to: Int) = HelpPaging.travelMs(kotlin.math.abs(to - scroll.value), pixelsPerStagePixel)
        // After a finger let go, 2.5 s
        var pause = if (touched[0]) 2500L else firstPause
        // Down first, unless the finger left it at the bottom
        var down = scroll.value < maximum
        while (isActive) {
            delay(pause)
            pause = if (down) 2500L else 3000L
            val target = if (down) maximum else 0
            scroll.animateScrollTo(target, tween(travel(target), easing = LinearEasing))
            down = !down
        }
    }
    Column(modifier.focusProperties { canFocus = false }
        .then(
            if (edgeFade != null) Modifier.fadeEdges(stage, scroll, top = edgeFade, bottom = edgeFade)
            else Modifier.fadeEdges(stage, top = if (overflow) inset else 0f, bottom = if (overflow) inset else 0f)
        )
        .smoothWheelScrolling(scroll)
        .verticalScroll(scroll)
        // The first and last lines can rest fully outside the fades at the two endpoints.
        .padding(vertical = (if (edgeFade != null) 0f else inset).px), verticalArrangement = Arrangement.spacedBy(spacing.px), content = content)
}

/**
 * The reading pace of [AutoScrollingHelp]: the animated help travels at 20 stage px a second; with reduced motion it pages instead,
 * each page resting as long as that travel would take. Pixels are the window's ([pixelsPerStagePixel] to a stage pixel).
 */
internal object HelpPaging {
    /** Stage px a second: the help's reading speed. */
    const val SPEED = 20f

    /** The time the animated help takes to travel [distance] px (at least 300 ms, at most two minutes). */
    fun travelMs(distance: Int, pixelsPerStagePixel: Float): Int =
        (distance * 1000f / (SPEED * pixelsPerStagePixel)).roundToInt().coerceIn(300, 120000)

    /** How long a page of [page] px rests before the next: as long as the travel over it would take. */
    fun rest(page: Int, pixelsPerStagePixel: Float): Long = travelMs(page, pixelsPerStagePixel).toLong()

    /** The position after [value] in a text whose scroll ends at [max]: a [page] further, the end at most; from the end back to the top. */
    fun next(value: Int, max: Int, page: Int): Int = if (value >= max) 0 else minOf(value + page.coerceAtLeast(1), max)
}
