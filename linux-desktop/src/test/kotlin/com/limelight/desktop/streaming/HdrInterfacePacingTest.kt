// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.text.TextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.limelight.desktop.nativeapi.HdrInterfaceRenderer
import com.limelight.desktop.nativeapi.NativeHdrPresentation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.swing.Swing
import org.junit.Assume.assumeTrue
import java.awt.EventQueue
import java.util.concurrent.atomic.AtomicLong
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.Rect
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The HDR stream window's interface keeps the display's pace (DELOS-linux#7): an animation like the stream menu's opening (a
 * scrim fading in, a blurred rounded panel of text scaling in), recorded on the UI thread by the interface's clock and replayed on
 * the GPU by the presenter's own thread, reaches nearly every refresh, the UI thread's part and the presenter's each well inside a
 * refresh. For comparison it is also drawn as before, on the CPU into a raster image read out for an upload, and the numbers are
 * printed. Needs the HDR window: runs only with `-PhdrSmokeWindow` (an HDR10 Wayland desktop or gamescope), as hdrSmoke's window part.
 */
class HdrInterfacePacingTest {
    @Test fun theInterfaceIsDrawnAtTheDisplaysRateOnTheGpu() {
        assumeTrue(System.getProperty("delos.hdrWindowTests") == "1")
        assumeTrue(NativeHdrPresentation.probe().hdr10)
        val renderer = HdrInterfaceRenderer()
        NativeHdrPresentation.setInterfaceRenderer(renderer)
        assertTrue(NativeHdrPresentation.open(1280, 800, 60, 0, null) != null, "the HDR window opens")
        try {
            NativeHdrPresentation.setVisible(true)
            val stats = NativeHdrPresentation.stats()
            val size = IntSize(stats[NativeHdrPresentation.STAT_DRAWABLE_WIDTH].toInt(), stats[NativeHdrPresentation.STAT_DRAWABLE_HEIGHT].toInt())
            val refresh = stats[NativeHdrPresentation.STAT_REFRESH_MILLIHZ].takeIf { it > 0 }?.let { it / 1000f } ?: 60f
            val recorder = PictureRecorder()
            val run = measure(seconds = 3.0) { scene, frames, nanos ->
                InterfaceClock(refresh) {
                    val started = System.nanoTime()
                    val canvas = recorder.beginRecording(Rect.makeWH(size.width.toFloat(), size.height.toFloat()))
                    scene.render(canvas, started)
                    renderer.publish(recorder.finishRecordingAsPicture())
                    nanos.addAndGet(System.nanoTime() - started)
                    frames.incrementAndGet()
                    NativeHdrPresentation.pumpEvents()
                }
            }
            recorder.close()
            val raster = rasterMs(size)
            println("[HDR interface pacing] display ${"%.0f".format(refresh)} Hz, ${size.width}x${size.height}: recorded " +
                "${"%.1f".format(run.recordedFps)} fps at ${"%.2f".format(run.recordMs)} ms (UI thread), drawn by the presenter " +
                "${"%.1f".format(run.drawnFps)} fps at ${"%.2f".format(run.drawMs)} ms (its thread); before (CPU raster and read-out) " +
                "${"%.2f".format(raster)} ms a drawing, at most ${"%.1f".format(1000.0 / raster)} fps")
            assertTrue(run.drawnFps >= 0.85 * refresh, "the interface keeps the display's pace (${run.drawnFps} fps at $refresh Hz)")
            assertTrue(run.recordMs < 1000.0 / refresh / 2, "a recording takes under half a refresh (${run.recordMs} ms)")
            assertTrue(run.drawMs < 1000.0 / refresh / 2, "a replay takes under half a refresh (${run.drawMs} ms)")
        } finally {
            NativeHdrPresentation.close()
            NativeHdrPresentation.setInterfaceRenderer(null)
        }
    }

    private class Run(val recordedFps: Double, val recordMs: Double, val drawnFps: Double, val drawMs: Double)

    /** Runs the animation for [seconds] with the clock [start] makes on the UI thread: its pace and the presenter's. */
    private fun measure(seconds: Double, start: (InterfaceScene, AtomicLong, AtomicLong) -> InterfaceClock): Run {
        val frames = AtomicLong()
        val nanos = AtomicLong()
        lateinit var scene: InterfaceScene
        lateinit var clock: InterfaceClock
        EventQueue.invokeAndWait {
            val stats = NativeHdrPresentation.stats()
            scene = InterfaceScene(IntSize(stats[NativeHdrPresentation.STAT_DRAWABLE_WIDTH].toInt(),
                stats[NativeHdrPresentation.STAT_DRAWABLE_HEIGHT].toInt()), Density(1f), Dispatchers.Swing) { MenuOpening() }
            clock = start(scene, frames, nanos).also { it.start() }
        }
        // The first second warms up (shaders, glyphs); the next ones count
        Thread.sleep(1000)
        val frames0 = frames.get()
        val nanos0 = nanos.get()
        val before = NativeHdrPresentation.stats()
        Thread.sleep((seconds * 1000).toLong())
        val after = NativeHdrPresentation.stats()
        val counted = frames.get() - frames0
        val spent = nanos.get() - nanos0
        EventQueue.invokeAndWait {
            clock.stop()
            scene.close()
        }
        val pictures = after[NativeHdrPresentation.STAT_INTERFACE_PICTURES] - before[NativeHdrPresentation.STAT_INTERFACE_PICTURES]
        val drawNanos = after[NativeHdrPresentation.STAT_INTERFACE_NANOS] - before[NativeHdrPresentation.STAT_INTERFACE_NANOS]
        return Run(counted / seconds, spent / counted.coerceAtLeast(1) / 1e6, pictures / seconds, drawNanos / pictures.coerceAtLeast(1) / 1e6)
    }

    /** The same animation drawn as the interface was before: on the CPU into a raster image, read out for the upload. */
    private fun rasterMs(size: IntSize): Double {
        var mean = 0.0
        EventQueue.invokeAndWait {
            ImageComposeScene(size.width, size.height, Density(1f), Dispatchers.Swing) { MenuOpening() }.use { scene ->
                val bytes = ByteArray(size.width * size.height * 4)
                repeat(10) { scene.render(it * 11_111_111L).close() }
                val started = System.nanoTime()
                repeat(FRAMES) { frame ->
                    scene.render(1_000_000_000L + frame * 11_111_111L).use { image ->
                        image.peekPixels()?.use { pixels -> pixels.buffer.bytes.copyInto(bytes) }
                    }
                }
                mean = (System.nanoTime() - started) / FRAMES / 1e6
            }
        }
        return mean
    }

    private inline fun <T> ImageComposeScene.use(block: (ImageComposeScene) -> T): T = try { block(this) } finally { close() }

    /** Like the stream menu opening: a scrim fading in, a blurred rounded panel of text scaling in, again and again. */
    @Composable
    private fun MenuOpening() {
        val transition = rememberInfiniteTransition()
        val opening by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse))
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f * opening))) {
            Box(Modifier.align(Alignment.Center).graphicsLayer {
                scaleX = 0.92f + 0.08f * opening
                scaleY = scaleX
                alpha = opening
                renderEffect = BlurEffect(8f * (1f - opening) + 0.1f, 8f * (1f - opening) + 0.1f, TileMode.Clamp)
            }.size(720.dp, 440.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xCC1A1F2B))) {
                Column {
                    repeat(8) { BasicText("Stream menu row $it", style = TextStyle(color = Color.White, fontSize = 24.sp)) }
                }
            }
        }
    }

    private companion object {
        const val FRAMES = 60
    }
}
