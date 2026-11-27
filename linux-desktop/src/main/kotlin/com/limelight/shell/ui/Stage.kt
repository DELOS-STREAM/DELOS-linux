// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.shell.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*

/** Desktop window adapter for the original StagePlanner and stage pixel units. */
@Immutable
data class StageMetrics(
    val dpPerPx: Float,
    val textScale: Float = 1f,
    val stageWidth: Float = StagePlanner.STAGE_WIDTH,
    val stageHeight: Float = StagePlanner.STAGE_HEIGHT,
    val shape: StageShape = StageShape.STANDARD,
    val safe: StageInsets = StageInsets.None,
)

val LocalStage = staticCompositionLocalOf { StageMetrics(1f) }
val LocalReducedMotion = staticCompositionLocalOf { false }

val Number.px: Dp
    @Composable @ReadOnlyComposable
    get() = (toFloat() * LocalStage.current.dpPerPx).dp

val Number.tpx: TextUnit
    @Composable @ReadOnlyComposable
    get() = (toFloat() * LocalStage.current.dpPerPx * LocalStage.current.textScale / LocalDensity.current.fontScale).sp

@Composable
fun stageUnit(): Float = LocalStage.current.dpPerPx * LocalDensity.current.density

@Composable
fun Stage(textScale: Float = 1f, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val plan = StagePlanner.plan(maxWidth.value, maxHeight.value)
        CompositionLocalProvider(
            LocalStage provides StageMetrics(plan.dpPerPx, textScale, plan.stageWidth, plan.stageHeight, plan.shape),
            content = content,
        )
    }
}
