package com.limelight.shell.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.takeOrElse

/**
 * The colours of texts that stand on the side's background itself, without a card or a pill behind them (docs/DESIGN_SYSTEM.md, "Text on the
 * wave"): a side whose background is a bright moving picture gives them a stronger second or third text; every other side's are the theme's own.
 */
@Composable @ReadOnlyComposable
fun onBackdrop(): DelosColors = LocalDelosColors.current.let {
    if (it.backdropText3.isSpecified) it.copy(text2 = it.backdropText.takeOrElse { it.text2 }, text3 = it.backdropText3) else it
}

/** The disc behind a page's face or warning and its edge: a tint of the accent, or on a side with its own fill colour that fill's. */
val DelosColors.faceFill: Color get() = if (fill == accent) accent.copy(alpha = .16f) else fill.copy(alpha = .34f)
val DelosColors.faceLine: Color get() = if (fill == accent) accent.copy(alpha = .42f) else accent2.copy(alpha = .5f)

/** The edge of a glass pill at rest: the theme's [DelosColors.line], and on a TV, which draws no [restShadow], a stronger one in the shadow's place. */
val DelosColors.pillLine: Color get() = if (TvLook.on && restShadow.alpha > 0f) text.copy(alpha = .26f) else line

/** The fine shadow of the letters of those texts; null where the side has none. */
@Composable
fun DelosColors.backdropInk(): Shadow? {
    if (backdropShadow.alpha == 0f) return null
    val k = stageUnit()
    // A TV gets the sharp edge alone (docs/gui/PERFORMANCE.md)
    return Shadow(backdropShadow, Offset(0f, k), if (TvLook.on) 2f * k else 5f * k)
}
