// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.limelight.binding.video.LatencyStages
import com.limelight.desktop.nativeapi.DisplayVBlank
import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.nativeapi.NativeConnectionListener
import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import com.limelight.desktop.nativeapi.NativeMoonlightCore
import com.limelight.desktop.nativeapi.NativeStreamRenderer
import com.limelight.preferences.PreferenceConfiguration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.awt.GraphicsEnvironment
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * The pacing smoke in a real window (DELOS-STREAM/DELOS-linux#6): a synthetic 1280×800 H.264 clip goes through the engine's video
 * path (VA-API where there is one) into a plain Compose window drawn by Skiko like the DELOS window, and the frames' wait
 * (available → draw start), their window frame (draw start → swap returned) and their phase to the display's vblank are printed.
 * Arguments: seconds, `hardware`|`software`, the stream's fps (one below the display's sweeps the frames across every point of the
 * refresh), and the network's jitter in ms (each frame reaches the window up to that much later, at random).
 * No host, no stream, no DELOS shell. `./gradlew windowPacingSmoke -PsmokeSeconds=10 -PsmokeFps=90 -PsmokeJitterMs=3` on a Linux desktop.
 */
fun main(args: Array<String>) {
    val seconds = args.getOrNull(0)?.toIntOrNull() ?: 10
    val hardware = args.getOrNull(1) != "software"
    FPS = args.getOrNull(2)?.toIntOrNull() ?: 90
    val jitterNanos = ((args.getOrNull(3)?.toDoubleOrNull() ?: 0.0) * 1e6).toLong()
    // `animate`: a never-ending animation over the video (as the menu's or a toast's), whose frames the pacing must keep to the refresh
    val animate = args.getOrNull(4) == "animate"
    val overlayDraws = ConcurrentLinkedQueue<Long>()
    // `arrival`: the launch tunnel's end over the video as the loader drives it, with one frame of it saved as a PNG
    val arrival = args.getOrNull(5) == "arrival"
    val arrivalReport = java.util.concurrent.atomic.AtomicReference("")
    val directory = Files.createTempDirectory("delos-window-pacing")
    val sample = directory.resolve("clip.h264")
    val process = ProcessBuilder(
        "ffmpeg", "-hide_banner", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc2=size=${WIDTH}x$HEIGHT:rate=$FPS",
        "-frames:v", "${FPS * seconds}", "-an", "-pix_fmt", "yuv420p", "-c:v", "libx264", "-preset", "ultrafast", "-tune", "zerolatency",
        "-g", "$FPS", "-bf", "0", "-f", "h264", sample.toString(),
    ).redirectErrorStream(true).start()
    val output = process.inputStream.bufferedReader().use { it.readText() }
    check(process.waitFor() == 0) { "clip generation failed: $output" }
    val clip = Files.readAllBytes(sample)
    directory.toFile().deleteRecursively()

    val renderer = FfmpegVideoRenderer("window-pacing-smoke")
    val source = Jittered(renderer, jitterNanos)
    val draws = ConcurrentLinkedQueue<LongArray>()
    renderer.drawTrace = { frame, drawn, swapped -> draws += longArrayOf(frame.availableNanos, drawn, swapped) }
    // Whatever happens, the window goes: a run that does not end in time ends the process
    Thread {
        Thread.sleep((seconds + 30) * 1000L)
        System.err.println("window pacing smoke: no end after ${seconds + 30} s, exiting")
        Runtime.getRuntime().halt(2)
    }.apply { isDaemon = true; start() }
    application {
        Window(onCloseRequest = ::exitApplication, title = "DELOS pacing smoke", state = rememberWindowState(width = WIDTH.dp, height = HEIGHT.dp)) {
            StreamFrames(renderer, PreferenceConfiguration.ScaleMode.FIT, { com.limelight.binding.video.AmbientSettings() }, Modifier.fillMaxSize())
            if (animate) {
                val angle by rememberInfiniteTransition().animateFloat(0f, 360f, infiniteRepeatable(tween(1000)))
                androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().drawBehind {
                    overlayDraws += System.nanoTime()
                    rotate(angle) { drawRect(androidx.compose.ui.graphics.Color.White, topLeft = center, size = androidx.compose.ui.geometry.Size(80f, 8f)) }
                })
            }
            if (arrival) LaunchedEffect(Unit) {
                while (!renderer.hasDrawnFrame) delay(16)
                delay(1000)
                // StreamLoader: linear from ACTIVATE_AT to 1 over the rest of the 2.2 s opening, then 1
                val start = System.nanoTime()
                val span = (com.limelight.shell.ui.HyperspaceConfig.OPENING_MS * (1f - com.limelight.binding.video.LaunchArrival.ACTIVATE_AT) * 1e6).toLong()
                var readyAt = -1f
                var captured = false
                while (true) {
                    val now = androidx.compose.runtime.withFrameNanos { it }
                    val value = com.limelight.binding.video.LaunchArrival.ACTIVATE_AT +
                        (1f - com.limelight.binding.video.LaunchArrival.ACTIVATE_AT) * ((now - start) / span.toFloat()).coerceIn(0f, 1f)
                    if (value >= 1f) break
                    renderer.arrival.setProgress(value)
                    if (readyAt < 0f && renderer.arrival.ready) readyAt = value
                    if (!captured && value >= .75f) {
                        captured = true
                        // The frame as the window draws it now, into a texture of the window's GL (a screen capture is black under XWayland)
                        val frame = renderer.frame.value
                        val context = renderer.gpuContext()
                        if (frame != null && context != null) org.jetbrains.skia.Surface.makeRenderTarget(context, false,
                            org.jetbrains.skia.ImageInfo.makeN32Premul(WIDTH, HEIGHT)).use { surface ->
                            renderer.drawFrame(surface.canvas, frame, org.jetbrains.skia.Rect.makeWH(WIDTH.toFloat(), HEIGHT.toFloat()))
                            org.jetbrains.skia.Bitmap().use { bitmap ->
                                bitmap.allocN32Pixels(WIDTH, HEIGHT)
                                surface.readPixels(bitmap, 0, 0)
                                org.jetbrains.skia.Image.makeFromBitmap(bitmap).use { image ->
                                    image.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)?.bytes?.let { java.io.File("/tmp/delos-arrival.png").writeBytes(it) }
                                }
                            }
                        }
                    }
                }
                renderer.arrival.setProgress(1f)
                val end = System.nanoTime()
                while (!renderer.arrival.complete && renderer.arrival.error == null && System.nanoTime() - end < 1_000_000_000L) delay(16)
                val during = draws.filter { it[1] in start..end }
                arrivalReport.set(String.format(Locale.US,
                    "  arrival: ready at %.3f, complete=%b, error=%s, %d frames in %.0f ms, draw->swap avg %.2f ms (%s)",
                    readyAt, renderer.arrival.complete, renderer.arrival.error, during.size, (end - start) / 1e6,
                    during.map { (it[2] - it[1]) / 1e6 }.average(), "/tmp/delos-arrival.png at 0.75"))
            }
            LaunchedEffect(Unit) { try {
                delay(500)
                val refresh = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode.refreshRate
                val vblank = DisplayVBlank.start(refresh)
                val vblanks = ConcurrentLinkedQueue<Long>()
                val recorder = vblank?.let { clock ->
                    Thread {
                        var last = 0L
                        while (clock.alive) {
                            val tick = clock.lastNanos
                            if (tick != last) {
                                vblanks += tick
                                last = tick
                            }
                            Thread.sleep(1)
                        }
                    }.apply { isDaemon = true; start() }
                }
                // How long the UI thread takes to run a task posted at each point of the refresh: where it is blocked
                val probes = ConcurrentLinkedQueue<LongArray>()
                val probing = java.util.concurrent.atomic.AtomicBoolean(true)
                val prober = Thread {
                    while (probing.get()) {
                        val posted = System.nanoTime()
                        java.awt.EventQueue.invokeLater { probes += longArrayOf(posted, System.nanoTime()) }
                        Thread.sleep(0, 700_000)
                    }
                }.apply { isDaemon = true; start() }
                val submitted = withContext(Dispatchers.IO) {
                    NativeMoonlightCore.pipelineSmoke(Silent, source, NativeMoonlightConnection.VIDEO_FORMAT_H264, clip, WIDTH, HEIGHT, FPS, hardware)
                }
                probing.set(false)
                prober.join()
                val videoEnd = System.nanoTime()
                // Without video: the animation alone, at most once a refresh
                delay(if (animate) 2000 else 300)
                vblank?.stop()
                recorder?.join(100)
                println(report(renderer, submitted, refresh, draws.toList(), vblanks.toList(), vblank?.periodNanos ?: 0L, probes.toList()))
                if (animate) {
                    val all = overlayDraws.toList()
                    val first = draws.firstOrNull()?.get(1) ?: videoEnd
                    val during = all.count { it in first..videoEnd } / ((videoEnd - first) / 1e9)
                    val after = all.count { it > videoEnd + 200_000_000L } / 1.8
                    println(String.format(Locale.US, "  animation frames/s: %.1f with video, %.1f without video", during, after))
                }
                if (arrival) println(arrivalReport.get().ifEmpty { "  arrival: did not run" })
            } finally {
                exitApplication()
            } }
        }
    }
}

private fun report(renderer: FfmpegVideoRenderer, submitted: Int, refresh: Int, draws: List<LongArray>, vblanks: List<Long>, period: Long,
                   probes: List<LongArray>): String {
    val summary = renderer.latency.summarize()
    val wait = summary.stage(LatencyStages.AVAILABLE_TO_DRAW)
    val frame = summary.stage(LatencyStages.DRAW)
    val counters = renderer.renderCounters()
    val lines = mutableListOf(String.format(Locale.US,
        "WINDOW PACING %dx%d@%d on a %d Hz display: submitted=%d delivered=%d (GPU %d) drawn=%d skipped=%d dropped=%d 1%% low %.1f fps | available->draw avg %.2f / p95 %.2f / max %.2f ms | draw->swap avg %.2f / p95 %.2f / max %.2f ms",
        WIDTH, HEIGHT, FPS, refresh, submitted, counters.delivered, counters.gpuDelivered, counters.composeDrawCallbacks,
        counters.skippedComposeFrames, counters.dropped, renderer.drawnFrameTimes.onePercentLowFps(),
        wait?.avgMs ?: -1f, wait?.p95Ms ?: -1f, wait?.maxMs ?: -1f, frame?.avgMs ?: -1f, frame?.p95Ms ?: -1f, frame?.maxMs ?: -1f))
    if (vblanks.size > 2 && period > 0) {
        // Each time as its phase after the vblank before it, in ms: where in the refresh frames arrive, are drawn and swapped
        fun phase(time: Long): Double? {
            val before = vblanks.lastOrNull { it <= time } ?: return null
            return (time - before) / 1e6
        }
        fun histogram(name: String, values: List<Double>) {
            val bins = IntArray(12)
            values.forEach { bins[(it / (period / 1e6) * 12).toInt().coerceIn(0, 11)]++ }
            lines += String.format(Locale.US, "  phase %-9s avg %5.2f ms | %s", name, values.average(), bins.joinToString(" "))
        }
        histogram("available", draws.mapNotNull { phase(it[0]) })
        histogram("draw", draws.mapNotNull { phase(it[1]) })
        histogram("swapped", draws.mapNotNull { phase(it[2]) })
        // The UI thread's delay for a task posted in each twelfth of the refresh, average ms
        val delays = Array(12) { mutableListOf<Double>() }
        for ((posted, ran) in probes.map { it[0] to it[1] }) {
            val at = phase(posted) ?: continue
            delays[(at / (period / 1e6) * 12).toInt().coerceIn(0, 11)] += (ran - posted) / 1e6
        }
        lines += "  UI thread delay by post phase (ms): " + delays.joinToString(" ") { String.format(Locale.US, "%.1f", it.average().takeIf { v -> !v.isNaN() } ?: -1.0) }
        lines += String.format(Locale.US, "  vblank period %.3f ms, %d vblanks", period / 1e6, vblanks.size)
    } else lines += "  no vblank source"
    return lines.joinToString("\n")
}

/** [renderer], each decoded frame handed to it up to [jitterNanos] later at random (the decoder thread sleeps, as a late packet would delay it). */
private class Jittered(private val renderer: FfmpegVideoRenderer, private val jitterNanos: Long) : NativeStreamRenderer by renderer {
    private val random = java.util.Random(6)

    private fun delay() {
        if (jitterNanos > 0) java.util.concurrent.locks.LockSupport.parkNanos((random.nextDouble() * jitterNanos).toLong())
    }

    override fun onVideoFramePresented(slot: Int, width: Int, height: Int, frameNumber: Int, presentationTimeUs: Long, hdr: Boolean,
                                       colorSpace: Int, fullRange: Boolean): Boolean {
        delay()
        return renderer.onVideoFramePresented(slot, width, height, frameNumber, presentationTimeUs, hdr, colorSpace, fullRange)
    }

    override fun onGpuFramePresented(slot: Int, generation: Long, width: Int, height: Int, frameNumber: Int, presentationTimeUs: Long): Boolean {
        delay()
        return renderer.onGpuFramePresented(slot, generation, width, height, frameNumber, presentationTimeUs)
    }
}

private object Silent : NativeConnectionListener {
    override fun onStageStarting(stage: Int) = Unit
    override fun onStageComplete(stage: Int) = Unit
    override fun onStageFailed(stage: Int, errorCode: Int) = Unit
    override fun onConnectionStarted() = Unit
    override fun onConnectionTerminated(errorCode: Int) = Unit
    override fun onStatusUpdate(status: Int) = Unit
    override fun onRumble(controllerNumber: Int, lowFrequency: Int, highFrequency: Int) = Unit
    override fun onRumbleTriggers(controllerNumber: Int, left: Int, right: Int) = Unit
}

private const val WIDTH = 1280
private const val HEIGHT = 800
private var FPS = 90
