package com.limelight.shell.xbox

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import com.limelight.shell.settings.Appearance
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.TvLook
import com.limelight.shell.ui.inEffectFrames
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The wave's clock while the shell runs: it never starts over. Main thread. */
internal object XboxWaveState {
    var seconds = 0.0
}

/**
 * The XBOX side's background ([XboxWave]), at most about 30 times a second. A TV and reduced motion show one still picture of it, and so
 * does a device before Android 13, which has no shader for it: there it is worked out once off the main thread and only the base colour
 * shows until it is ready.
 */
@Composable
internal fun XboxBackground(appearance: Appearance, modifier: Modifier = Modifier) {
    val stage = LocalStage.current
    val state = XboxWaveState
    val drawn = remember { XboxWaveShader.available }
    val moves = drawn && !appearance.reducedMotion && !TvLook.on
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(moves) {
        if (!moves) return@LaunchedEffect
        inEffectFrames {
            var last = 0L
            var shown = 0L
            while (true) {
                withFrameNanos { now ->
                    if (last != 0L) state.seconds += min((now - last) / 1e9, .1) * XboxWave.PACE
                    last = now
                    if (now - shown >= XboxWave.FRAME_NANOS) {
                        shown = now
                        tick++
                    }
                }
            }
        }
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var picture by remember { mutableStateOf<ImageBitmap?>(null) }
    if (!drawn) LaunchedEffect(size, stage, appearance.dark) {
        if (size.width == 0 || size.height == 0) return@LaunchedEffect
        val aspect = size.height.toFloat() / size.width
        val wave = XboxWavePicture(stage.stageWidth, stage.stageWidth * aspect, XboxWave.STILL, appearance.dark)
        picture = withContext(Dispatchers.Default) { waveBitmap(wave.render(size.width, size.height), size.width, size.height) }
    }
    // A layer of its own: a frame of the interface between two ticks, and every glass over it, takes the finished picture, not the shader
    Canvas(modifier.fillMaxSize().onSizeChanged { size = it }
        .graphicsLayer { compositingStrategy = if (moves) CompositingStrategy.Offscreen else CompositingStrategy.Auto }) {
        // Subscribes the drawing to the throttled clock
        if (moves) tick
        val still = picture
        if (still != null) {
            drawImage(still)
            return@Canvas
        }
        val k = stage.dpPerPx * density
        if (drawn) scale(k, k, pivot = Offset.Zero) {
            XboxWaveShader.draw(this, this@Canvas.size.width / k, this@Canvas.size.height / k,
                if (moves) state.seconds.toFloat() else XboxWave.STILL, appearance.dark)
        } else drawRect(XboxWave.base(appearance.dark))
    }
}
