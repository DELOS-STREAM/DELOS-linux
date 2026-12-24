package com.limelight.shell.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow

/**
 * [isTvDevice] for drawing code that has no composition (set by ShellActivity): a TV draws no blurred glows or box shadows
 * (`setShadowLayer`, shadow painters, the round glow's gradient), each a blur its Mali GPU paid for on every frame (docs/gui/PERFORMANCE.md).
 */
object TvLook {
    @Volatile @JvmField var on = false

    /** Debug builds: every device takes the light look, for its review without a TV (`--ez preview_tv true`). */
    @Volatile @JvmField var preview = false
}

/** The game background's blur on a TV, fixed (owner, 2026-11-30): blurred it is one small cached picture; sharp it is a full-size draw. */
const val TV_HERO_BLUR = 10

/**
 * The soft black shadow under a text on artwork: opacity [alpha], [offsetY] below it and blurred by [blur], both stage px at [k] pixels each.
 * A TV draws it sharp and close under the text (at most [TV_TEXT_SHADOW_DROP]): the text stays legible without a blur for each of its
 * glyphs (docs/gui/PERFORMANCE.md).
 */
fun textShadow(alpha: Float, offsetY: Float, blur: Float, k: Float): Shadow =
    if (TvLook.on) Shadow(Color.Black.copy(alpha = alpha), Offset(0f, minOf(offsetY, TV_TEXT_SHADOW_DROP) * k), 0f)
    else Shadow(Color.Black.copy(alpha = alpha), Offset(0f, offsetY * k), blur * k)

private const val TV_TEXT_SHADOW_DROP = 2f

/** [effect] in the full look alone: a TV's light look leaves this element as it is (docs/gui/PERFORMANCE.md, "The light look"). */
fun Modifier.fullLook(effect: Modifier.() -> Modifier): Modifier = if (TvLook.on) this else effect()
