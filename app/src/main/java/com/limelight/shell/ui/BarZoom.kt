package com.limelight.shell.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/**
 * The status bar and the hint bars are drawn larger than the rest of the stage (owner, 2026-12-18): at the reference size the rows and
 * the layouts read well, but the bars (the logo, the top navigation, the status icons, the button hints) were too small. The whole bar
 * is zoomed by [factor], the prototype's CSS zoom: its stage has as many stage pixels across as the zoomed bar really has room for, and
 * the content area (`ScreenInsets`) counts the zoomed height, so every layout keeps its gaps to the bars.
 */
object BarZoom {
    /** The bars' zoom at every interface scale. */
    const val DEFAULT = 1.15f

    /** Debug builds only: `--ef preview_bar_zoom <f>` sets it for a launch ([com.limelight.shell.ShellActivity]); otherwise [DEFAULT]. */
    @Volatile
    var factor: Float = DEFAULT
}

/** Draws [content] (a status bar or a hint bar) zoomed by [BarZoom.factor]. */
@Composable
fun ZoomedBar(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalStage provides LocalStage.current.zoomed(BarZoom.factor), content = content)
}

/**
 * The same window as a stage whose pixel is [zoom] times as big: what is laid out on it is drawn [zoom] times as large and still fills
 * the window (the bars' zoom, the statistics overlay's size).
 */
fun StageMetrics.zoomed(zoom: Float): StageMetrics = if (zoom == 1f) this else copy(
    dpPerPx = dpPerPx * zoom, safe = safe.dividedBy(zoom), frame = frame.dividedBy(zoom),
    stageWidth = stageWidth / zoom, stageHeight = stageHeight / zoom,
)
