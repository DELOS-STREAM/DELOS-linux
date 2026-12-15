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
 * The Compact notch's backdrop blur on the desktop (Android: StatsCompactWindow.android.kt, the notch's own window with a
 * [StreamMenuLayout.STATS_COMPACT_BLUR] background blur). The desktop draws the stream's video in the same window, under the overlays,
 * so the notch blurs what that window has drawn under it: a Skia backdrop filter over the notch's shape, behind [content]'s plate, or,
 * where the video is in a layer of its own, [LocalBackdropBlur] blurs it. It slides with the notch down out of the top edge and
 * back ([grown], StatsPresence's pill, as the plate in StatsOverlay), so the blur never lies outside it.
 */
@Composable
internal fun CompactStatsGlass(grown: () -> Float, content: @Composable () -> Unit) {
    val stage = LocalStage.current
    val inset = StreamMenuLayout.STATS_EDGE_INSET
    // Skia's Gaussian for a blur radius as Android's window blur and Compose's BlurEffect take it
    val sigma = with(LocalDensity.current) { StreamMenuLayout.STATS_COMPACT_BLUR.px.toPx() } * 0.57735f + 0.5f
    val filter = remember(sigma) { ImageFilter.makeBlur(sigma, sigma, FilterTileMode.CLAMP) }
    val paint = remember { Paint() }
    val backdrop = LocalBackdropBlur.current
    val place = remember { mutableStateOf(Offset.Zero) }
    val corner = with(LocalDensity.current) { rememberCompactStatsFit().radius.px.toPx() }
    DisposableEffect(filter) { onDispose { filter.close() } }
    DisposableEffect(paint) { onDispose { paint.close() } }
    DisposableEffect(backdrop) { onDispose { backdrop?.report(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f) } }
    Box {
        // The notch's place in StatsOverlay: the parent's width less the side insets, hanging from the safe top
        Box(Modifier.matchParentSize().absolutePadding(
            left = (inset + stage.safe.left).px, right = (inset + stage.safe.right).px, top = stage.safe.top.px,
        ).onGloballyPositioned { place.value = it.positionInRoot() }.drawBehind {
            val presence = grown()
            if (presence <= 0f || size.width <= 0f || size.height <= 0f) {
                backdrop?.report(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f)
                return@drawBehind
            }
            // Slid up by what has not come in yet (StatsOverlay's plate: no overshoot past its place)
            val shift = -(1f - presence.coerceAtMost(1f)) * size.height
            val width = size.width
            val height = size.height
            // compactNotchShape: bottom corners half the height for one line, CompactStatsFit.radius for two. The rounded rectangle
            // reaches [radius] above the notch, off the window, so only its two bottom corners are round
            val radius = corner
            if (backdrop != null) {
                val at = place.value
                backdrop.report(at.x, at.y + shift - radius, width, height + radius, radius, radius, sigma, 1f)
                return@drawBehind
            }
            drawIntoCanvas {
                val canvas = it.nativeCanvas
                val saved = canvas.save()
                canvas.clipRRect(RRect.makeXYWH(0f, shift - radius, width, height + radius, radius, radius), ClipMode.INTERSECT, true)
                paint.alpha = 255
                canvas.saveLayer(Canvas.SaveLayerRec(Rect.makeXYWH(0f, shift, width, height), paint, filter))
                canvas.restoreToCount(saved)
            }
        })
        content()
    }
}
