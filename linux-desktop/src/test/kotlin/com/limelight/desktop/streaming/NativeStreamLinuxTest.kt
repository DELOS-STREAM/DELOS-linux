// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import com.limelight.DelosStreamActivity
import com.limelight.binding.video.LatencyStages
import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.nativeapi.NativeConnectionListener
import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import com.limelight.desktop.nativeapi.NativeMoonlightCore
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import com.limelight.desktop.protocol.LinuxPendingSession
import com.limelight.desktop.protocol.LinuxStreamRequest
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.StreamResult
import com.limelight.shell.StreamResultKind
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.shell.platform.ShellText
import kotlinx.coroutines.Dispatchers
import org.junit.Assume.assumeTrue
import java.awt.EventQueue
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The in-process engine's stream on Linux: its single end, and its video path from decoder to the window's drawing. */
class NativeStreamLinuxTest {
    private fun linux() {
        assumeTrue(System.getProperty("os.name") == "Linux")
        assertTrue(NativeMoonlightCore.load())
    }

    @Test fun aStreamEndsOnceWithTheFirstOutcome() {
        linux()
        val root = Files.createTempDirectory("delos-native-stream").toFile()
        try {
            val app = Context(root, root, ShellText("en"))
            val started = CopyOnWriteArrayList<Intent>()
            app.activityStarter = { started += it }
            val intent = Intent().setClassName(app, DelosStreamActivity::class.java.name)
                .putExtra(DelosStreamActivity.EXTRA_PC_UUID, "0E4A6D1C-2A3B-4C5D-8E9F-A0B1C2D3E4F5")
                .putExtra(DelosStreamActivity.EXTRA_PC_NAME, "Lees-Pc")
                .putExtra(DelosStreamActivity.EXTRA_APP_ID, 881448767)
                .putExtra(DelosStreamActivity.EXTRA_APP_NAME, "Desktop")
            val ended = AtomicInteger()
            val stream = NativeStream(app, intent) { ended.incrementAndGet() }
            // The PC closes the game, then the same connection's late failures arrive
            stream.onConnectionTerminated(MoonBridge.ML_ERROR_GRACEFUL_TERMINATION)
            stream.onConnectionTerminated(-1)
            stream.onStageFailed(3, -1)
            repeat(3) { EventQueue.invokeAndWait {} }
            assertTrue(stream.isFinishing)
            assertEquals(1, ended.get(), "the host is told once that the stream is over")
            assertEquals(1, started.size, "the shell gets one result")
            assertEquals(StreamResultKind.HOST_CLOSED, StreamResult.take(started.single())?.kind)
        } finally {
            root.deleteRecursively()
        }
    }

    /**
     * The decode-to-draw measurement of the in-window presentation: a 720p60 clip goes through the stream's own video path (the
     * native callbacks, FFmpeg, the renderer) at 60 frames per second, while a scene draws [StreamFrames] at a 60 Hz refresh as the
     * window does. Every decoded frame must become drawable, nearly every one must be drawn, and a frame must wait for its drawing
     * no longer than about one refresh (the latest-frame rule: no queue builds up).
     */
    @Test fun decodedFramesAreDrawnAtTheNextRefresh() {
        linux()
        val directory = Files.createTempDirectory("delos-pipeline-smoke")
        try {
            val sample = directory.resolve("clip.h264")
            val process = ProcessBuilder(
                "ffmpeg", "-hide_banner", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc2=size=1280x720:rate=60",
                "-frames:v", "240", "-an", "-pix_fmt", "yuv420p", "-c:v", "libx264", "-preset", "ultrafast", "-tune", "zerolatency",
                "-g", "60", "-bf", "0", "-f", "h264", sample.toString(),
            ).redirectErrorStream(true).start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertEquals(0, process.waitFor(), "clip generation failed: $output")

            val renderer = FfmpegVideoRenderer("pipeline-smoke")
            val scene = ImageComposeScene(1280, 800, coroutineContext = Dispatchers.Unconfined) {
                StreamFrames(renderer, PreferenceConfiguration.ScaleMode.FIT, Modifier.fillMaxSize())
            }
            val done = AtomicBoolean(false)
            var submitted = 0
            val feeder = thread(name = "pipeline smoke") {
                try {
                    submitted = NativeMoonlightCore.pipelineSmoke(SilentListener, renderer, NativeMoonlightConnection.VIDEO_FORMAT_H264,
                        Files.readAllBytes(sample), 60)
                } finally {
                    done.set(true)
                }
            }
            val refresh = 1_000_000_000L / 60
            var next = System.nanoTime()
            var drawTotal = 0L
            var draws = 0
            while (!done.get()) {
                val before = System.nanoTime()
                scene.render(before).close()
                drawTotal += System.nanoTime() - before
                draws++
                next += refresh
                LockSupport.parkNanos(next - System.nanoTime())
            }
            feeder.join()
            val video = videoStats()
            val latency = renderer.latency.summarize().stage(LatencyStages.AVAILABLE_TO_DRAW)
            val counters = renderer.renderCounters()
            scene.close()
            println(String.format(Locale.US,
                "PIPELINE: submitted=%d decoded-delivered=%d drawn=%d decode avg %.2f ms | available->drawn avg %.2f / p95 %.2f / max %.2f ms (n=%d) | scene render avg %.2f ms",
                submitted, counters.delivered, counters.composeDrawCallbacks,
                if (video.decodedUnits > 0) video.decodeNanos / video.decodedUnits / 1e6 else -1.0,
                latency?.avgMs ?: -1f, latency?.p95Ms ?: -1f, latency?.maxMs ?: -1f, latency?.count ?: 0, drawTotal / draws.coerceAtLeast(1) / 1e6))

            assertEquals(240, submitted)
            assertTrue(counters.delivered >= 236, "every decoded frame becomes drawable: ${counters.delivered}")
            assertTrue(counters.composeDrawCallbacks >= counters.delivered * 9 / 10, "nearly every frame is drawn: ${counters.composeDrawCallbacks} of ${counters.delivered}")
            assertTrue(latency != null && latency.p95Ms < 2 * 16.7f, "a frame waits about one refresh at most: p95 ${latency?.p95Ms} ms")
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    /** The decoder's own numbers (they live in the native bridge, read through any connection object). */
    private fun videoStats(): NativeMoonlightConnection.VideoStats = NativeMoonlightConnection(
        LinuxPendingSession(LinuxGameStreamTransport.GameStreamApp(1, 0, "Smoke", "", false), "launch", null, "7.1.431", null, 1,
            LinuxStreamRequest(), ByteArray(16), 0, ByteArray(16)),
        listener = SilentListener, renderer = FfmpegVideoRenderer("stats"),
    ).videoStats()

    private object SilentListener : NativeConnectionListener {
        override fun onStageStarting(stage: Int) = Unit
        override fun onStageComplete(stage: Int) = Unit
        override fun onStageFailed(stage: Int, errorCode: Int) = Unit
        override fun onConnectionStarted() = Unit
        override fun onConnectionTerminated(errorCode: Int) = Unit
        override fun onStatusUpdate(status: Int) = Unit
        override fun onRumble(controllerNumber: Int, lowFrequency: Int, highFrequency: Int) = Unit
        override fun onRumbleTriggers(controllerNumber: Int, left: Int, right: Int) = Unit
    }
}
