package com.limelight.shell.screens

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableStateOf
import com.limelight.shell.data.rememberSmallPicture
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.limelight.R
import com.limelight.binding.video.AmbientGeometry
import com.limelight.binding.video.AmbientGlow
import com.limelight.binding.video.AmbientSettings
import com.limelight.shell.LocalShell
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.GameArt
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.PlaceholderArt
import com.limelight.shell.ui.px
import com.limelight.shell.ui.textResources
import com.limelight.shell.ui.tpx
import kotlin.math.max
import kotlin.math.min

/** The source of the preview's Glow: this many pixels along the long edge of a 16:9 picture (4 per slice, as the stream's). */
private const val SOURCE_WIDTH = 256
private const val SOURCE_HEIGHT = 144

/** The picture's shape: a 16:9 stream. */
private const val PICTURE_ASPECT = 16f / 9f

/**
 * The live preview in the help of the Ambient mode rows (#174; DELOS for Apple `AmbientPreview.swift`, the approved prototype's
 * `makePreview`): a 16:9 game picture fitted on this screen's shape, with the ambient look in its bars, as [settings] are now. The
 * picture is the app background's game art (its placeholder without art); Blur shows it enlarged and blurred, Glow lights the bars
 * from its edges with the stream's own Glow math ([AmbientGlow]). With [reducedMotion] and on a TV the Glow holds still in its settled state.
 */
@Composable
internal fun AmbientPreview(settings: AmbientSettings, reducedMotion: Boolean) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val res = textResources()
    val hero = LocalShell.current.hero
    Column(Modifier.fillMaxWidth().height(334.px), horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(300.px), contentAlignment = Alignment.Center) {
            val screen = fitted(stage.stageWidth / max(stage.stageHeight, 1f), maxWidth.value, maxHeight.value)
            val picture = fitted(PICTURE_ASPECT, screen.width, screen.height)
            val shape = RoundedCornerShape(10.px)
            Box(Modifier.size(screen.width.dp, screen.height.dp).clip(shape).background(Color.Black)
                .border(2.px, Color.White.copy(alpha = .13f), shape)) {
                if (settings.enabled) {
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = settings.opacity / 100f }) {
                        when (settings.style) {
                            AmbientSettings.Style.BLUR -> BlurFill(hero, settings, screen, picture)
                            AmbientSettings.Style.GLOW -> GlowFill(hero, settings, screen, picture, reducedMotion || com.limelight.shell.ui.TvLook.on)
                        }
                    }
                }
                Box(Modifier.size(picture.width.dp, picture.height.dp)
                    .offset(((screen.width - picture.width) / 2).dp, ((screen.height - picture.height) / 2).dp).clipToBounds()) {
                    PictureArt(hero, Modifier.fillMaxSize())
                }
            }
        }
        val style = res.getString(if (settings.style == AmbientSettings.Style.GLOW) R.string.ambient_style_glow else R.string.ambient_style_blur)
        BasicText(res.getString(R.string.title_ambient_mode) + " · " + (if (settings.enabled) style else res.getString(R.string.common_off)), // l10n-ignore
            style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 20.tpx),
            modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

/** The game art (or its placeholder), cropped to fill [modifier]'s box. */
@Composable
private fun PictureArt(hero: GameArt?, modifier: Modifier, colorFilter: ColorFilter? = null) {
    var box by remember { mutableStateOf(IntSize.Zero) }
    val image = rememberSmallPicture(hero?.image, box)
    if (image != null) Image(image, null, modifier.onSizeChanged { box = it }, contentScale = ContentScale.Crop, colorFilter = colorFilter)
    else PlaceholderArt(hero?.hue ?: 210f, hero?.hue2 ?: 245f, hero?.icon ?: com.limelight.shell.ui.Symbols.SPORTS_ESPORTS, modifier, glyphSize = 100f)
}

/** Blur: the picture covers the screen and the margin around it (twice the blur plus 40 px of the 1920-pixel stage), blurred. */
@Composable
private fun BlurFill(hero: GameArt?, settings: AmbientSettings, screen: Size, picture: Size) {
    val scale = max(screen.width, screen.height) / 1920f
    val margin = AmbientGlow.margin(settings.blur, scale)
    val cover = max((screen.width + 2 * margin) / picture.width, (screen.height + 2 * margin) / picture.height)
    val saturate = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(AmbientSettings.BLUR_SATURATION) }) }
    Box(Modifier.fillMaxSize().clipToBounds().blur((settings.blur * scale).dp), contentAlignment = Alignment.Center) {
        PictureArt(hero, Modifier.requiredSize((picture.width * cover).dp, (picture.height * cover).dp), saturate)
    }
}

/** Glow: the light field (the prototype's `renderGlow` steps 5–6), one lobe per slice, additive over black, stepped per frame. */
@Composable
private fun GlowFill(hero: GameArt?, settings: AmbientSettings, screen: Size, picture: Size, reducedMotion: Boolean) {
    val topAndBottom = screen.height - picture.height >= screen.width - picture.width
    val slices = AmbientGlow.slices(topAndBottom)
    val pixels by produceState<IntArray?>(null, hero?.id, hero?.image) {
        value = withContext(Dispatchers.Default) { sourcePixels(hero) }
    }
    val source = pixels ?: return
    val glow = remember(source, slices) { PreviewGlow(AmbientGeometry.boxProfiles(source, SOURCE_WIDTH, SOURCE_HEIGHT, slices, topAndBottom)) }
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(glow, reducedMotion) {
        if (reducedMotion) {
            // Held still: the light as it settles after a few seconds
            glow.settle()
            frame++
            return@LaunchedEffect
        }
        var last = 0L
        while (true) withFrameNanos { now ->
            glow.advance(if (last == 0L) 0f else (now - last) / 1e9f)
            last = now
            frame++
        }
    }
    val density = LocalDensity.current.density
    val scale = max(screen.width, screen.height) / 1920f
    Canvas(Modifier.fillMaxSize().blur((AmbientGlow.SOFTNESS * settings.blur * scale).dp)) {
        @Suppress("UNUSED_EXPRESSION") frame // redrawn every step
        drawRect(Color.Black)
        val k = density
        val origin = Offset((screen.width - picture.width) / 2 * k, (screen.height - picture.height) / 2 * k)
        val pw = picture.width * k
        val ph = picture.height * k
        val slice = (if (topAndBottom) pw else ph) / slices
        val bar = if (topAndBottom) origin.y else origin.x
        if (bar <= 0f) return@Canvas
        val margin = AmbientGlow.margin(settings.blur, scale * k)
        for (e in 0..1) {
            val edge = glow.state.edges[e]
            val seed = if (e == 0) AmbientGlow.SEED_FIRST else AmbientGlow.SEED_SECOND
            val line = if (topAndBottom) (if (e == 0) origin.y else origin.y + ph) else (if (e == 0) origin.x else origin.x + pw)
            // Each edge lights only its own half of the screen, as the stream's glow shader
            val middle = if (topAndBottom) origin.y + ph / 2 else origin.x + pw / 2
            val half = if (topAndBottom) Rect(0f, if (e == 0) 0f else middle, size.width, if (e == 0) middle else size.height)
                else Rect(if (e == 0) 0f else middle, 0f, if (e == 0) middle else size.width, size.height)
            clipRect(half.left, half.top, half.right, half.bottom) {
                for (i in 0 until slices) {
                    val strength = edge.envelope[i]
                    if (strength < AmbientGlow.VISIBLE) continue
                    val lobe = AmbientGlow.lobe(i, strength, edge.flare[i], glow.time, seed, slice, bar + margin)
                    val along = (i + .5f) * slice + (if (topAndBottom) origin.x else origin.y)
                    val colour = Color(edge.colour[3 * i].coerceIn(0f, 1f), edge.colour[3 * i + 1].coerceIn(0f, 1f), edge.colour[3 * i + 2].coerceIn(0f, 1f))
                    val stops = Array(AmbientGlow.FALLOFF_STOPS.size / 2) { s ->
                        AmbientGlow.FALLOFF_STOPS[2 * s] to colour.copy(alpha = (lobe.intensity * AmbientGlow.FALLOFF_STOPS[2 * s + 1]).coerceIn(0f, 1f))
                    }
                    val squeeze = lobe.halfWidth / lobe.reach
                    withTransform({
                        translate(if (topAndBottom) along else line, if (topAndBottom) line else along)
                        rotate(Math.toDegrees(lobe.tilt.toDouble()).toFloat(), Offset.Zero)
                        scale(if (topAndBottom) squeeze else 1f, if (topAndBottom) 1f else squeeze, Offset.Zero)
                    }) {
                        drawCircle(Brush.radialGradient(*stops, center = Offset.Zero, radius = lobe.reach), lobe.reach, Offset.Zero,
                            blendMode = BlendMode.Plus)
                    }
                }
            }
        }
    }
}

/** The preview's Glow state: the picture's edge profile and the smoothed slices, stepped by the display's frames. */
private class PreviewGlow(private val profiles: List<FloatArray>) {
    val state = AmbientGlow(profiles.first().size / 3)
    var time = 0f
        private set

    fun advance(dt: Float) {
        time += min(AmbientGlow.MAXIMUM_STEP, max(0f, dt))
        state.step(profiles, dt)
    }

    /** Three seconds at once: the light as it stands once the smoothing has settled. */
    fun settle() = repeat((3f / AmbientGlow.MAXIMUM_STEP).toInt()) { advance(AmbientGlow.MAXIMUM_STEP) }
}

/**
 * The game art as the preview's picture: its 16:9 middle, [SOURCE_WIDTH] × [SOURCE_HEIGHT] (`0xAARRGGBB`, rows from the top); the
 * placeholder's two hues as a gradient without art.
 */
private fun sourcePixels(hero: GameArt?): IntArray {
    val image = hero?.image
    if (image != null) {
        val fill = max(SOURCE_WIDTH / image.width.toFloat(), SOURCE_HEIGHT / image.height.toFloat())
        val w = image.width * fill
        val h = image.height * fill
        var pixels = IntArray(0)
        com.limelight.shell.ui.HeroDraw.stretched(image, SOURCE_WIDTH, SOURCE_HEIGHT, (SOURCE_WIDTH - w) / 2, (SOURCE_HEIGHT - h) / 2,
            (SOURCE_WIDTH + w) / 2, (SOURCE_HEIGHT + h) / 2) { pixels = it.copyOf() }
        return pixels
    }
    // From the top left corner to the bottom right one, as the placeholder's two colours
    val from = AmbientGlow.rgb((hero?.hue ?: 210f) / 360f, .7f, .85f)
    val to = AmbientGlow.rgb((hero?.hue2 ?: 245f) / 360f, .7f, .85f)
    val length = (SOURCE_WIDTH * SOURCE_WIDTH + SOURCE_HEIGHT * SOURCE_HEIGHT).toFloat()
    return IntArray(SOURCE_WIDTH * SOURCE_HEIGHT) { p ->
        val x = p % SOURCE_WIDTH + .5f
        val y = p / SOURCE_WIDTH + .5f
        val t = ((x * SOURCE_WIDTH + y * SOURCE_HEIGHT) / length).coerceIn(0f, 1f)
        fun channel(c: Int) = ((from[c] + (to[c] - from[c]) * t) * 255f).toInt().coerceIn(0, 255)
        (0xFF shl 24) or (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
    }
}

/** The largest size of [aspect] that fits [width] × [height]. */
private fun fitted(aspect: Float, width: Float, height: Float): Size =
    if (width <= 0f || height <= 0f || aspect <= 0f) Size.Zero
    else if (width / height > aspect) Size(height * aspect, height) else Size(width, width / aspect)
