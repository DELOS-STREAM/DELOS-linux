package com.limelight.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.LocalContext
import com.limelight.shell.platform.ShellText
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.StageInsets
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.StagePlanner
import com.limelight.shell.ui.delosColors
import com.limelight.shell.settings.Appearance
import java.lang.management.ManagementFactory
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * What the statistics overlay costs on the desktop renderer: a 1920 × 1080 scene drawn in real time at [HZ] on Skia's CPU renderer,
 * with nothing, Full, Compact (with its backdrop blur, [CompactStatsGlass]) or Compact without the blur over a stand-in video, and
 * readings that change once a second. By default the video changes at every frame and the scene draws every frame (DELOS for
 * Linux's SDR stream window, where the video is drawn in the same scene under the overlays); `DELOS_STATS_BENCH_STATIC` keeps
 * the picture still and draws only when the scene has changes (the HDR stream window's interface layer). Prints the drawing
 * thread's CPU time a second and the scene's frames a second; the overlay's cost is the difference to "none". Nothing is asserted.
 *
 * A harness, not part of the normal run: `DELOS_STATS_BENCH=1 ./gradlew -p shell-desktop test --tests '*StatsOverlayCostBench*'`
 * (`DELOS_STATS_BENCH_VARIANTS=none,full,compact,compact-noblur`, `DELOS_STATS_BENCH_SECONDS`).
 */
class StatsOverlayCostBench {
    @Test
    fun overlayCost() {
        assumeTrue(System.getenv("DELOS_STATS_BENCH") != null)
        val seconds = System.getenv("DELOS_STATS_BENCH_SECONDS")?.toDoubleOrNull() ?: 6.0
        for (round in 1..2) for (variant in (System.getenv("DELOS_STATS_BENCH_VARIANTS") ?: "none,full,compact").split(",")) {
            val (perSecond, drawn) = run(variant, seconds)
            println(String.format("StatsBench r%d %s: %.1f ms/s, %.1f scene frames/s", round, variant, perSecond, drawn))
        }
    }

    /**
     * [variant] for [seconds]: the drawing thread's CPU time a second and the scene's frames a second. With `DELOS_STATS_BENCH_STATIC`
     * the picture stands and the scene draws only when it has changes (the HDR stream window's interface layer, which lies over a
     * video the presenter draws itself); otherwise the picture moves and the scene draws at every frame.
     */
    private fun run(variant: String, seconds: Double): Pair<Double, Double> {
        val still = System.getenv("DELOS_STATS_BENCH_STATIC") != null
        val plan = StagePlanner.plan(1920f, 1080f)
        val stage = StageMetrics(plan.dpPerPx, 1f, plan.stageWidth, plan.stageHeight, plan.shape, StageInsets())
        val colors = delosColors(Appearance(), null)
        val content = StreamStatsContent(StatsPosition.TOP_LEFT, compact = variant.startsWith("compact"), colors)
        content.stats.value = stats(0)
        val video = mutableLongStateOf(0L)
        val home = kotlin.io.path.createTempDirectory("statsbench").toFile()
        val context = Context(home, home, ShellText("en"))
        val scene = ImageComposeScene(1920, 1080, Density(1f)) {
            CompositionLocalProvider(LocalContext provides context, LocalStage provides stage, LocalDelosColors provides colors) {
                Box(Modifier.fillMaxSize()) {
                    // The stand-in video: bright bands that move at every frame
                    Box(Modifier.fillMaxSize().drawBehind {
                        val at = video.longValue
                        drawRect(Color(0xFF141828))
                        for (i in 0 until 16) {
                            val x = ((i * size.width / 16f) + at * 7f) % (size.width + 120f) - 60f
                            drawRect(Color.hsv((i * 22.5f + at) % 360f, .8f, .9f), Offset(x, 0f), Size(60f, size.height))
                        }
                    })
                    when (variant) {
                        "full" -> content.Content()
                        "compact" -> CompactStatsGlass({ content.presence.pill.value }) { content.Content() }
                        // The notch without its backdrop blur: what the blur itself costs
                        "compact-noblur" -> content.Content()
                    }
                }
            }
        }
        val threads = ManagementFactory.getThreadMXBean()
        val period = 1_000_000_000L / HZ
        try {
            // Warm up: the overlay's entrance and the JIT
            var next = System.nanoTime()
            var drawn = 0
            fun frame(index: Long) {
                if (!still) video.longValue = index
                if (index % HZ == 0L) content.stats.value = stats(index / HZ)
                if (!still || scene.hasInvalidations()) {
                    scene.render(System.nanoTime())
                    drawn++
                }
                next += period
                val wait = next - System.nanoTime()
                if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
            }
            var index = 0L
            while (index < HZ * 2) frame(index++)
            val cpu = threads.currentThreadCpuTime
            val started = System.nanoTime()
            drawn = 0
            val frames = (HZ * seconds).toLong()
            repeat(frames.toInt()) { frame(index++) }
            val elapsed = (System.nanoTime() - started) / 1e9
            val used = (threads.currentThreadCpuTime - cpu) / 1e6
            return used / elapsed to drawn / elapsed
        } finally {
            scene.close()
        }
    }

    private fun stats(second: Long) = StreamStats(
        width = 1920, height = 1080, fps = 60f, incomingFps = 59.9f - second % 7 * .3f, renderingFps = 59.8f - second % 7 * .3f,
        codec = "HEVC", hdr = false, decoder = "vaapi", scaleDescription = null, lossPercent = .12f * (second % 3),
        networkMs = 11 + (second % 4).toInt(), networkVarianceMs = 3, decodeMs = 4.2f, processingMs = 1.4f, hostMinMs = 3.1f,
        hostMaxMs = 9.8f, hostMs = 5.4f, bandwidthKb = 9800f, onePercentLowFps = 57f,
    ).apply {
        measurements = StreamMeasurements(59.9f, 4.1f, 1.2f, .4f, 7.5f, 57f, 38.2f, .8f, 60f,
            FloatArray(42) { 16.67f + 2f * kotlin.math.sin((it + second) * .7f) }, .5f, 1.1f, .9f)
    }

    private companion object {
        const val HZ = 120L
    }
}
