// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.binding.video.LinuxDelosOutput
import com.limelight.binding.video.UpscalerStatus
import com.limelight.desktop.nativeapi.HdrDelosOutput
import com.limelight.desktop.nativeapi.HdrFramePacer
import com.limelight.desktop.nativeapi.HdrInterfaceRenderer
import com.limelight.desktop.nativeapi.NativeHdrPresentation
import com.limelight.desktop.nativeapi.WindowPacingMode
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.UpscalerMode
import org.jetbrains.skia.PictureRecorder
import org.jetbrains.skia.Rect
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * DELOS Pearl and DELOS Tide in the HDR stream window itself (DELOS-linux#29, #30): a 30 fps P010 BT.2020 PQ picture with a host's
 * HDR10 metadata, its ramp moving, reaches the window through the stream's own pacing ([HdrFramePacer]) and DELOS output
 * ([HdrDelosOutput]) for four seconds. Every presented frame is PQ, the upscaler runs, and the window shows twice the game's frames.
 * Needs the HDR window: runs only with `-PhdrSmokeWindow` (an HDR10 Wayland desktop or gamescope), as hdrSmoke's window part. In
 * gamescope the window presents into its HDR10 swapchain, but a program Steam did not start is not the focused app, so it is not
 * what the panel shows.
 */
class HdrStageWindowTest {
    @Test fun pearlAndTideRunInTheHdrWindow() {
        assumeTrue(System.getProperty("delos.hdrWindowTests") == "1")
        assumeTrue(NativeHdrPresentation.probe().hdr10)
        val prefs = PreferenceConfiguration().apply {
            upscalerEnabled = true
            upscalerMode = UpscalerMode.PEARL
            frameGenMultiplier = 2
        }
        val stage = LinuxDelosOutput(prefs) { println("[DELOS output] $it") }
        stage.startStream(WIDTH, HEIGHT, FPS, MoonBridge.VIDEO_FORMAT_H265_MAIN10)
        val renderer = HdrInterfaceRenderer()
        NativeHdrPresentation.setInterfaceRenderer(renderer)
        assertNotNull(NativeHdrPresentation.open(WIDTH, HEIGHT, FPS, 0, null), "the HDR window opens")
        val refresh = NativeHdrPresentation.stats()[NativeHdrPresentation.STAT_REFRESH_MILLIHZ].takeIf { it > 0 }?.let { (it / 1000).toInt() } ?: 60
        val pacer = HdrFramePacer(WindowPacingMode.LATENCY, refresh, FPS)
        NativeHdrPresentation.setFramePacer(pacer)
        pacer.stage = stage
        NativeHdrPresentation.setStage(HdrDelosOutput(stage, pacer))
        try {
            NativeHdrPresentation.setVisible(true)
            // An empty interface: the window shows its content once an interface picture is in it
            val recorder = PictureRecorder()
            recorder.beginRecording(Rect.makeWH(1f, 1f))
            renderer.publish(recorder.finishRecordingAsPicture())
            recorder.close()
            val frame = feed(pacer, 0, 1.0)
            val before = NativeHdrPresentation.stats()
            stage.takeFrameGenRates()
            feed(pacer, frame, 3.0)
            val rates = assertNotNull(stage.takeFrameGenRates(), "frame generation's rates")
            val after = NativeHdrPresentation.stats()
            val presented = after[NativeHdrPresentation.STAT_PRESENTED] - before[NativeHdrPresentation.STAT_PRESENTED]
            val pq = after[NativeHdrPresentation.STAT_HDR_FRAMES] - before[NativeHdrPresentation.STAT_HDR_FRAMES]
            println("[HDR stage window] ${refresh} Hz: ${stage.scaleDescription}, upscaler ${stage.upscalingStatus}, GPU ${"%.2f".format(stage.gpuTimeMs)} ms; " +
                "game ${"%.1f".format(rates[0])} fps, shown ${"%.1f".format(rates[1])} fps; presented $presented pictures, $pq of them PQ")
            assertEquals(UpscalerStatus.ON, stage.upscalingStatus)
            assertTrue(stage.frameGenRunning, "frame generation stopped")
            assertTrue(presented > 0 && pq == presented, "every presented picture is PQ ($pq of $presented)")
            assertTrue(rates[0] > FPS * 0.8f && rates[1] > rates[0] * 1.6f, "game ${rates[0]} fps, shown ${rates[1]} fps")
        } finally {
            NativeHdrPresentation.close()
            NativeHdrPresentation.setStage(null)
            NativeHdrPresentation.setFramePacer(null)
            pacer.stage = null
            pacer.close()
            NativeHdrPresentation.setInterfaceRenderer(null)
        }
    }

    /**
     * Hands the window a picture every 1/[FPS] s for [seconds] as the stream bridge does (a slot from the pacing, the frame, the
     * pacing told), pumping SDL's events in between; the ramp moves 4 pixels a picture. Returns the next picture's number.
     */
    private fun feed(pacer: HdrFramePacer, first: Int, seconds: Double): Int {
        var frame = first
        val start = System.nanoTime()
        while (System.nanoTime() - start < seconds * 1e9) {
            val due = start + ((frame - first) * 1e9 / FPS).toLong()
            while (System.nanoTime() < due) {
                NativeHdrPresentation.pumpEvents()
                Thread.sleep(2)
            }
            val slot = pacer.chooseSlot()
            if (slot >= 0 && NativeHdrPresentation.submitTestFrame(slot, WIDTH, HEIGHT, LEVELS, frame * 4)) {
                pacer.published(slot, frame * 1_000_000L / FPS)
                NativeHdrPresentation.framePublished()
            }
            frame++
        }
        return frame
    }

    private companion object {
        const val WIDTH = 960
        const val HEIGHT = 540
        const val FPS = 30
        /** SDR white at 203 nits on the left and 1000 nits on the right above a ramp across PQ 0.3-0.7. */
        val LEVELS = floatArrayOf(0.5806f, 0.7518f, 0.3f, 0.7f)
    }
}
