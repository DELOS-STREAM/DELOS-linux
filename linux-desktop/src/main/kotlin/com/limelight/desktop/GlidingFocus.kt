// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.limelight.shell.ui.*
import kotlinx.coroutines.launch

/** Desktop draw adapter of Android RowGlide: one ring, shared motion, draw-time values. */
internal class GlideTarget {
    var bounds by mutableStateOf<Rect?>(null)
    var visible by mutableStateOf(false)
    var circle by mutableStateOf(false)
}
internal val LocalGlideTarget = staticCompositionLocalOf<GlideTarget?> { null }

@Composable
internal fun GlideFocusHost(modifier: Modifier, content: @Composable () -> Unit) {
    val target = remember { GlideTarget() }
    val x = remember { Animatable(0f) }; val y = remember { Animatable(0f) }
    val w = remember { Animatable(0f) }; val h = remember { Animatable(0f) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var placed by remember { mutableStateOf(false) }
    val reduced = LocalReducedMotion.current
    val c = LocalDelosColors.current
    val k = stageUnit()
    LaunchedEffect(target.bounds, reduced) {
        val r = target.bounds ?: return@LaunchedEffect
        val values = listOf(x to r.left, y to r.top, w to r.width, h to r.height)
        if (!placed || reduced) { values.forEach { (a, v) -> a.snapTo(v) }; placed = true }
        else values.forEach { (a, v) -> launch { a.animateTo(v, tween(Motion.ROW_FOCUS, easing = Motion.Glide)) } }
    }
    Box(modifier.onGloballyPositioned { origin = it.boundsInRoot().topLeft }.drawWithContent {
        drawContent()
        if (placed && target.visible) drawRoundRect(c.accent,
            topLeft = Offset(x.value, y.value) - origin, size = Size(w.value, h.value),
            cornerRadius = CornerRadius(if (target.circle) h.value / 2f else 24f * k), style = Stroke(3f * k))
    }) { CompositionLocalProvider(LocalGlideTarget provides target, content = content) }
}

@Composable
internal fun Modifier.glideFocusTarget(focused: Boolean, circle: Boolean = false): Modifier {
    val target = LocalGlideTarget.current ?: return this
    var rect by remember { mutableStateOf<Rect?>(null) }
    LaunchedEffect(focused) {
        if (focused) { target.bounds = rect; target.visible = true; target.circle = circle }
        else if (target.bounds == rect) target.visible = false
    }
    return onGloballyPositioned {
        rect = it.boundsInRoot()
        if (focused) { target.bounds = rect; target.visible = true; target.circle = circle }
    }
}
