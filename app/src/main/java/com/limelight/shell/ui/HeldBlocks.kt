package com.limelight.shell.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity

/** One rounded bar of [heldBlocks], stage px from the start and the vertical middle of its place; [y]: its own middle. */
class HeldBar(val x: Float, val y: Float, val width: Float, val height: Float, val radius: Float = height / 2f)

/**
 * Quiet bars in place of an element's content while the focus runs past it ([shown]; owner, 2026-12-24): the content keeps its place and
 * is not drawn. The bars are cut to the element's width. They breathe in the full look and stand still with [reduced] motion and on a TV,
 * where nothing decorative animates.
 */
fun Modifier.heldBlocks(shown: Boolean, bars: List<HeldBar>, reduced: Boolean): Modifier = composed {
    if (!shown) return@composed this
    val colors = LocalDelosColors.current
    val k = LocalStage.current.dpPerPx * LocalDensity.current.density
    val still = reduced || TvLook.on
    val breath = remember { Animatable(1f) }
    if (!still) LaunchedEffect(Unit) {
        breath.animateTo(HELD_LOW, infiniteRepeatable(tween(HELD_BREATH_MS, easing = LinearEasing), RepeatMode.Reverse))
    }
    drawWithContent {
        val room = maxOf(size.width, bars.maxOf { it.x + it.width } * k * (if (size.width <= 1f) 1f else 0f))
        for (bar in bars) {
            val left = bar.x * k
            val width = minOf(bar.width * k, room - left)
            if (width <= 0f) continue
            drawRoundRect(
                colors.text.copy(alpha = HELD_ALPHA * breath.value), Offset(left, size.height / 2f + (bar.y - bar.height / 2f) * k),
                Size(width, bar.height * k), CornerRadius(bar.radius * k),
            )
        }
    }
}

private const val HELD_ALPHA = .14f
private const val HELD_LOW = .55f
private const val HELD_BREATH_MS = 700
