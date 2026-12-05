package com.limelight.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.px
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ClipMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect

/**
 * The Compact capsule's backdrop blur on the desktop (Android: StatsCompactWindow.android.kt, the capsule's own window with a 20 px
 * background blur). The desktop draws the stream's video in the same window, under the overlays, so the capsule blurs what that
 * window has drawn under it: a Skia backdrop filter over the pill's rounded shape, behind [content]'s plate. It follows the pill as
 * it grows and shrinks ([grown], StatsPresence's pill: the same scale about its centre and the same fade as the plate in
 * StatsOverlay), so the blur never lies outside the pill.
 */
@Composable
internal fun CompactStatsGlass(top: Boolean, grown: () -> Float, content: @Composable () -> Unit) {
    val stage = LocalStage.current
    val inset = StreamMenuLayout.STATS_EDGE_INSET
    // Skia's Gaussian for a blur radius as Android's window blur and Compose's BlurEffect take it
    val sigma = with(LocalDensity.current) { BLUR_RADIUS.px.toPx() } * 0.57735f + 0.5f
    val filter = remember(sigma) { ImageFilter.makeBlur(sigma, sigma, FilterTileMode.CLAMP) }
    val paint = remember { Paint() }
    DisposableEffect(filter) { onDispose { filter.close() } }
    DisposableEffect(paint) { onDispose { paint.close() } }
    Box {
        // The pill's place in StatsOverlay: the parent's width less the edge insets, the capsule's height
        Box(Modifier.matchParentSize().absolutePadding(
            left = (inset + stage.safe.left).px, right = (inset + stage.safe.right).px,
            top = if (top) (inset + stage.safe.top).px else 0.px, bottom = if (top) 0.px else (inset + stage.safe.bottom).px,
        ).drawBehind {
            val presence = grown()
            val alpha = presence.coerceIn(0f, 1f)
            if (alpha <= 0f) return@drawBehind
            val width = size.width * (Motion.POP_FROM_PILL + (1f - Motion.POP_FROM_PILL) * presence)
            val height = size.height * (Motion.POP_FROM_SCALE + (1f - Motion.POP_FROM_SCALE) * presence)
            if (width <= 0f || height <= 0f) return@drawBehind
            val left = (size.width - width) / 2f
            val top = (size.height - height) / 2f
            // RoundedCornerShape(50) scaled like the plate: half the unscaled height, stretched by each axis' scale
            val radius = size.height / 2f
            val rx = radius * width / size.width
            val ry = radius * height / size.height
            drawIntoCanvas {
                val canvas = it.nativeCanvas
                val saved = canvas.save()
                canvas.clipRRect(RRect.makeXYWH(left, top, width, height, rx, ry), ClipMode.INTERSECT, true)
                paint.alpha = (alpha * 255f).toInt()
                canvas.saveLayer(Canvas.SaveLayerRec(Rect.makeXYWH(left, top, width, height), paint, filter))
                canvas.restoreToCount(saved)
            }
        })
        content()
    }
}

/** The capsule's blur radius in stage pixels (StatsCompactWindow.android.kt: `20.px`). */
private const val BLUR_RADIUS = 20f
