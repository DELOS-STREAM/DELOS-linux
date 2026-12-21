package com.limelight.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import com.limelight.shell.ui.GlassLook
import com.limelight.shell.ui.glassLook
import com.limelight.shell.ui.isTvDevice
import com.limelight.shell.ui.liveBlurAllowed
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlin.math.roundToInt

/**
 * What the stream menu's glass (docs/DESIGN_SYSTEM.md G1, "Over the stream's video") samples: null where it draws no live glass (a TV,
 * no live blur), so its tiles, camera pill, popover card and row pickers keep their plain look. The sources under it, lowest first:
 * [StreamGlassZ.PICTURE] the stream's picture ([StreamPictureSource]), [StreamGlassZ.BACKDROP] the menu's gradient and scrim,
 * [StreamGlassZ.DOCK] the dock and the popover (only a row picker over them samples it).
 */
internal val LocalStreamGlass = staticCompositionLocalOf<HazeState?> { null }

/** The stream menu's glass sources, bottom to top (Haze takes only the ones below an effect inside a source). */
internal object StreamGlassZ {
    const val PICTURE = 0f
    const val BACKDROP = 1f
    const val DOCK = 2f
}

/** The stream menu's glass state where live glass runs here ([LocalStreamGlass]), else null. */
@Composable
internal fun rememberStreamGlass(): HazeState? {
    val context = com.limelight.shell.platform.LocalContext.current
    val live = remember(context) { glassLook(isTvDevice(context), hasSource = true, live = liveBlurAllowed(context)) == GlassLook.GLASS }
    val state = remember { HazeState() }
    return if (live) state else null
}

/**
 * The stream's picture as a glass source that is recorded but never drawn (the window shows the real picture around the glass, blurred
 * by the compositor behind the menu's window): [backdrop]'s newest copy where the picture lies, blurred by [blur] window pixels, the
 * blur the window gives the picture now, so the glass lenses and tints what is seen around it. The copy is small
 * ([StreamPictureCopy]); it is blurred at its own size and then stretched, so the blur costs almost nothing. At least [PICTURE_COPY_MIN_BLUR] copy
 * pixels: with the picture sharp (the Upscaler page) the stretched copy would show its pixels through clear glass. No copy (another
 * platform, a picture the copy cannot read): nothing, and the glass is its tint, edge and bezel over the picture behind.
 */
@Composable
internal fun StreamPictureSource(state: HazeState, backdrop: LiveBackdrop?, blur: () -> Float) {
    val unseen = rememberGraphicsLayer()
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionInWindow() }
            // Haze records the source into its own layer for the glass; this draws that recording nowhere
            .drawWithContent { unseen.record { this@drawWithContent.drawContent() } }
            .hazeSource(state, zIndex = StreamGlassZ.PICTURE),
    ) {
        val frame = backdrop?.frame ?: return@Box
        val image = frame.image
        Box(
            Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(image.width, image.height))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place((frame.bounds.left - origin.x).roundToInt(), (frame.bounds.top - origin.y).roundToInt())
                    }
                }
                .graphicsLayer {
                    val sx = frame.bounds.width / image.width
                    val sy = frame.bounds.height / image.height
                    scaleX = sx
                    scaleY = sy
                    transformOrigin = TransformOrigin(0f, 0f)
                    val r = pictureCopyBlur(blur(), maxOf(sx, sy))
                    renderEffect = BlurEffect(r, r, TileMode.Clamp)
                }
                .drawBehind { drawImage(image) },
        )
    }
}

/**
 * The blur of the picture's copy, in its own pixels, that equals [windowBlur] window pixels once the copy is stretched [stretch] times
 * over the picture; at least [PICTURE_COPY_MIN_BLUR], so its pixels never show through clear glass.
 */
internal fun pictureCopyBlur(windowBlur: Float, stretch: Float): Float = maxOf(windowBlur / stretch, PICTURE_COPY_MIN_BLUR)

/** The least blur of the picture under the glass, in pixels of its copy (see [StreamPictureSource]). */
internal const val PICTURE_COPY_MIN_BLUR = 1.5f
