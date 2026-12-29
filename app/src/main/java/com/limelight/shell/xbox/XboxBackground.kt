package com.limelight.shell.xbox

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.EffectPace
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.TvLook
import com.limelight.shell.ui.inEffectFrames
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The most columns of the picture worked out without the shader. */
private const val STILL_COLUMNS = 960

/** The wave's clock while the shell runs: it never starts over. Main thread. */
internal object XboxWaveState {
    var seconds = 0.0

    /** The last still picture of the side worked out without the shader; one is kept, so coming back to the side costs nothing. */
    var still: StillWave? = null
}

internal class StillWave(val columns: Int, val rows: Int, val greens: XboxWave.Greens, val image: ImageBitmap)

/** What the Game Pass library and its Game info ask of the background: the focused game's picture over the wave ([XboxCloudTint]). Main thread. */
internal object XboxCloudBackdrop {
    var shown by mutableStateOf(false)

    /** The focused game's picture; null: the wave alone. */
    var picture by mutableStateOf<CloudTinted?>(null)

    /** It comes and goes with the page over this time, and turns to another game's over that. */
    const val COMES = 700
    const val TURNS = 900
}

/**
 * The XBOX side's background ([XboxWave]), at most about 30 times a second. A TV and reduced motion show one still picture of it, and so
 * does a device before Android 13, which has no shader for it: there it is worked out once off the main thread and only the base colour
 * shows until it is ready. In the Game Pass library the focused game's picture lies over it ([XboxCloudBackdrop]).
 */
@Composable
internal fun XboxBackground(appearance: Appearance, modifier: Modifier = Modifier) {
    val stage = LocalStage.current
    val state = XboxWaveState
    val drawn = remember { XboxWaveShader.available }
    val still = appearance.reducedMotion || TvLook.on
    val moves = drawn && !still
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(moves) {
        if (!moves) return@LaunchedEffect
        inEffectFrames(EffectPace.slow::draws) {
            var last = 0L
            while (true) {
                withFrameNanos { now ->
                    if (last != 0L) state.seconds += min((now - last) / 1e9, .1) * XboxWave.PACE
                    last = now
                    tick++
                }
            }
        }
    }
    val greens = XboxWave.greens(appearance.dark)
    var size by remember { mutableStateOf(IntSize.Zero) }
    var picture by remember { mutableStateOf(state.still?.takeIf { it.greens === greens }?.image) }
    if (!drawn) LaunchedEffect(size, stage, greens) {
        if (size.width == 0 || size.height == 0) return@LaunchedEffect
        // Soft shapes and lines: half the screen's lines, and never more than a Full HD screen's half, stretched over it
        val columns = min(size.width / 2, STILL_COLUMNS).coerceAtLeast(1)
        val rows = (columns.toLong() * size.height / size.width).toInt().coerceAtLeast(1)
        state.still?.takeIf { it.columns == columns && it.rows == rows && it.greens === greens }?.let {
            picture = it.image
            return@LaunchedEffect
        }
        val width = stage.stageWidth
        val wave = XboxWavePicture(width, width * size.height / size.width, XboxWave.STILL, greens, finest = width / columns)
        val made = withContext(Dispatchers.Default) { waveBitmap(wave.render(columns, rows), columns, rows) }
        state.still = StillWave(columns, rows, greens, made)
        picture = made
    }
    Box(modifier.fillMaxSize()) {
        // A layer of its own: a frame of the interface between two ticks, and every glass over it, takes the finished picture, not the shader
        Canvas(Modifier.fillMaxSize().onSizeChanged { size = it }
            .graphicsLayer { compositingStrategy = if (drawn && !TvLook.on) CompositingStrategy.Offscreen else CompositingStrategy.Auto }) {
            // Subscribes the drawing to the throttled clock
            if (moves) tick
            val ready = picture
            if (ready != null) {
                drawImage(ready, dstSize = IntSize(this.size.width.toInt(), this.size.height.toInt()), filterQuality = FilterQuality.Low)
                return@Canvas
            }
            val k = stage.dpPerPx * density
            if (drawn) scale(k, k, pivot = Offset.Zero) {
                XboxWaveShader.draw(this, this@Canvas.size.width / k, this@Canvas.size.height / k, if (moves) state.seconds.toFloat() else XboxWave.STILL, greens)
            } else drawRect(greens.base)
        }
        CloudPictures(appearance)
    }
}

/** A picture on its way in or out. */
private class Passing(val picture: CloudTinted) {
    val share = Animatable(0f)
}

/** The focused game's picture over the wave, and the one before while it leaves; in the wave's own frames, so it costs no frame of its own. */
@Composable
private fun CloudPictures(appearance: Appearance) {
    val shown = XboxCloudBackdrop.shown
    val here = remember { Animatable(if (shown) 1f else 0f) }
    LaunchedEffect(shown) {
        val to = if (shown) 1f else 0f
        if (TvLook.on) here.snapTo(to) else inEffectFrames(EffectPace.slow::draws) { here.animateTo(to, tween(XboxCloudBackdrop.COMES)) }
    }
    val pictures = remember { mutableStateListOf<Passing>() }
    val now = XboxCloudBackdrop.picture
    LaunchedEffect(now) {
        // The one that comes, and what is still on its way: each goes on from where it is
        val next = now?.let { picture -> pictures.firstOrNull { it.picture === picture } ?: Passing(picture).also(pictures::add) }
        if (TvLook.on) pictures.forEach { it.share.snapTo(if (it === next) 1f else 0f) }
        else inEffectFrames(EffectPace.slow::draws) { coroutineScope { pictures.toList().forEach { launch { it.share.animateTo(if (it === next) 1f else 0f, tween(XboxCloudBackdrop.TURNS)) } } } }
        pictures.removeAll { it !== next }
    }
    if (pictures.isEmpty()) return
    val stage = LocalStage.current
    Canvas(Modifier.fillMaxSize()) {
        val k = stage.dpPerPx * density
        for (passing in pictures) {
            val picture = passing.picture
            val strength = XboxCloudTint.STRENGTH * here.value * passing.share.value
            // One of the other theme waits for its own
            if (strength <= 0f || picture.dark != appearance.dark) continue
            val width = picture.area.width * k
            val height = picture.area.height * k
            drawImage(picture.image, dstOffset = IntOffset(((size.width - width) / 2f).roundToInt(), ((size.height - height) / 2f).roundToInt()), dstSize = IntSize(width.roundToInt(), height.roundToInt()),
                alpha = strength, blendMode = if (picture.dark) BlendMode.Screen else BlendMode.Multiply, filterQuality = FilterQuality.Low)
        }
    }
}
