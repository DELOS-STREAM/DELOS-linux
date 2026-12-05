package com.limelight.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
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
 * Who blurs the video under the Compact capsule when the layer the capsule is drawn in has no video under it: the Linux HDR stream
 * window draws the interface into a transparent layer over its own HDR video, so the presenter blurs that video itself. It gets
 * the capsule's rounded rectangle at [report]'s [left], [top] ([width] × [height], corner radii [radiusX], [radiusY], the scene's
 * pixels from its top left), the Gaussian's [sigma] in those pixels and the opacity [alpha] (0: none). Null (the default): the
 * video is under the capsule in the same layer, and Skia's backdrop filter blurs it.
 */
fun interface BackdropBlur {
    fun report(left: Float, top: Float, width: Float, height: Float, radiusX: Float, radiusY: Float, sigma: Float, alpha: Float)
}

val LocalBackdropBlur = staticCompositionLocalOf<BackdropBlur?> { null }

/**
 * The Compact capsule's backdrop blur on the desktop (Android: StatsCompactWindow.android.kt, the capsule's own window with a 20 px
 * background blur). The desktop draws the stream's video in the same window, under the overlays, so the capsule blurs what that
 * window has drawn under it: a Skia backdrop filter over the pill's rounded shape, behind [content]'s plate, or, where the video is
 * in a layer of its own, [LocalBackdropBlur] blurs it. It follows the pill as it grows and shrinks ([grown], StatsPresence's pill:
 * the same scale about its centre and the same fade as the plate in StatsOverlay), so the blur never lies outside the pill.
 */
@Composable
internal fun CompactStatsGlass(top: Boolean, grown: () -> Float, content: @Composable () -> Unit) {
    val stage = LocalStage.current
    val inset = StreamMenuLayout.STATS_EDGE_INSET
    // Skia's Gaussian for a blur radius as Android's window blur and Compose's BlurEffect take it
    val sigma = with(LocalDensity.current) { BLUR_RADIUS.px.toPx() } * 0.57735f + 0.5f
    val filter = remember(sigma) { ImageFilter.makeBlur(sigma, sigma, FilterTileMode.CLAMP) }
    val paint = remember { Paint() }
    val backdrop = LocalBackdropBlur.current
    val place = remember { mutableStateOf(Offset.Zero) }
    DisposableEffect(filter) { onDispose { filter.close() } }
    DisposableEffect(paint) { onDispose { paint.close() } }
    DisposableEffect(backdrop) { onDispose { backdrop?.report(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f) } }
    Box {
        // The pill's place in StatsOverlay: the parent's width less the edge insets, the capsule's height
        Box(Modifier.matchParentSize().absolutePadding(
            left = (inset + stage.safe.left).px, right = (inset + stage.safe.right).px,
            top = if (top) (inset + stage.safe.top).px else 0.px, bottom = if (top) 0.px else (inset + stage.safe.bottom).px,
        ).onGloballyPositioned { place.value = it.positionInRoot() }.drawBehind {
            val presence = grown()
            val alpha = presence.coerceIn(0f, 1f)
            val width = size.width * (Motion.POP_FROM_PILL + (1f - Motion.POP_FROM_PILL) * presence)
            val height = size.height * (Motion.POP_FROM_SCALE + (1f - Motion.POP_FROM_SCALE) * presence)
            if (alpha <= 0f || width <= 0f || height <= 0f) {
                backdrop?.report(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
                return@drawBehind
            }
            val left = (size.width - width) / 2f
            val top = (size.height - height) / 2f
            // RoundedCornerShape(50) scaled like the plate: half the unscaled height, stretched by each axis' scale
            val radius = size.height / 2f
            val rx = radius * width / size.width
            val ry = radius * height / size.height
            if (backdrop != null) {
                val at = place.value
                backdrop.report(at.x + left, at.y + top, width, height, rx, ry, sigma, alpha)
                return@drawBehind
            }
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
