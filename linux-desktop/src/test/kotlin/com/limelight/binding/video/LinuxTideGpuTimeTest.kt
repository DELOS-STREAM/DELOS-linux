// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.nvstream.jni.MoonBridge
import com.limelight.desktop.nativeapi.LinuxGl
import com.limelight.desktop.nativeapi.NativeVideoFrames
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.UpscalerMode
import org.junit.Assume.assumeTrue
import kotlin.test.Test

/**
 * DELOS Tide's GPU time on this machine (docs: GRAPHICS_ARCHITECTURE.md, DELOS Tide), as Android's TideTimingInstrumentation
 * measures it: a 30 fps synthetic pan on a 120 Hz plan with 4× (three generated steps per game frame). Per pair: the own motion
 * alone (two luma pyramids and the flow) and the first frame of the pair (the repeat test's grid, the luma, the motion, median, best
 * of nine, still mask, dense field and the frame); per further step: its dense field and frame. Medians of the timer queries over
 * 60 pairs, and the wall time with the GPU drained. A measurement, not a check: it runs only with DELOS_TIDE_BENCH=1 on Linux with an
 * X display.
 */
class LinuxTideGpuTimeTest {
    @Test fun measure() {
        assumeTrue(System.getenv("DELOS_TIDE_BENCH") == "1" && System.getProperty("os.name") == "Linux")
        assumeTrue("no X display for an offscreen GL", NativeVideoFrames.makeOffscreenGlCurrent())
        try {
            println("DELOS Tide GPU time on ${LinuxGl.glGetString(LinuxGl.GL_RENDERER)}, OpenGL ${LinuxGl.glGetString(LinuxGl.GL_VERSION)}")
            // The Steam Deck's panel and a 1080p stream; a slow pan, and a fast turn beyond the flow's reach (the fast camera search);
            // SDR (RGBA8) and HDR (the HDR window's RGBA16F PQ pictures)
            for (pq in listOf(false, true)) for ((w, h) in listOf(1280 to 800, 1920 to 1080))
                for ((pan, label) in listOf(12.0 to "slow pan", 96.0 to "fast turn")) measure(w, h, pan, label, pq)
            for (pq in listOf(false, true)) for ((w, h) in listOf(1280 to 800, 1920 to 1080))
                for ((pan, label) in listOf(12.0 to "slow pan", 96.0 to "fast turn")) chain(w, h, pan, label, pq)
        } finally {
            NativeVideoFrames.releaseOffscreenGl()
        }
    }

    private fun measure(w: Int, h: Int, pan: Double, label: String, pq: Boolean) {
        val pictures = IntArray(4) { LinuxTideGlTest.picture(w, h, it * pan, pq) }
        val tide = LinuxTide(4)
        val query = LinuxGl.glGenQuery()
        val motionGpu = ArrayList<Double>()
        val pairGpu = ArrayList<Double>()
        val pairWall = ArrayList<Double>()
        val stepGpu = ArrayList<Double>()
        val stepWall = ArrayList<Double>()
        // The own motion on its own, at this picture's luma size
        val lw = TideFlow.lumaWidth(w)
        val lh = TideFlow.lumaHeight(h)
        val vertexArray = LinuxGl.glGenVertexArray()
        val motion = LinuxTideMotion(lw, lh, vertexArray)
        val older = motion.pyramid()
        val newer = motion.pyramid()
        val lumaA = LinuxTideGlTest.luma(FloatArray(lw * lh) { LinuxTideGlTest.scene((it % lw).toDouble(), (it / lw).toDouble()) }, lw, lh)
        val lumaB = LinuxTideGlTest.luma(FloatArray(lw * lh) { LinuxTideGlTest.scene(it % lw - pan / 2, (it / lw).toDouble()) }, lw, lh)
        val field = LinuxGl.glGenTexture()
        LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, field)
        LinuxGl.glTexStorage2D(LinuxGl.GL_TEXTURE_2D, 1, LinuxGl.GL_RGBA16F, motion.motionWidth, motion.motionHeight)
        try {
            var clock = 1_000_000_000L
            for (i in 0 until PAIRS + WARM_UP) {
                LinuxGl.glFinish()
                LinuxGl.glBeginQuery(LinuxGl.GL_TIME_ELAPSED, query)
                motion.build(lumaA, older)
                motion.build(lumaB, newer)
                motion.estimate(newer, older, field)
                LinuxGl.glEndQuery(LinuxGl.GL_TIME_ELAPSED)
                LinuxGl.glFinish()
                if (i >= WARM_UP) motionGpu += LinuxGl.glQueryResult(query) / 1e6

                clock += 33_333_333L
                LinuxGl.glFinish()
                var started = System.nanoTime()
                LinuxGl.glBeginQuery(LinuxGl.GL_TIME_ELAPSED, query)
                val texture = pictures[i % pictures.size]
                val kind = tide.onRealFrame(tide.classify(texture), texture, w, h, clock, PERIOD_NS)
                check(kind == LinuxTide.NEW_PICTURE) { "picture $i not taken as new" }
                val interpolates = tide.interpolates()
                if (interpolates) tide.generateAnchor()
                LinuxGl.glEndQuery(LinuxGl.GL_TIME_ELAPSED)
                LinuxGl.glFinish()
                if (i >= WARM_UP && interpolates) {
                    pairWall += (System.nanoTime() - started) / 1e6
                    pairGpu += LinuxGl.glQueryResult(query) / 1e6
                }
                while (tide.hasStep()) {
                    LinuxGl.glFinish()
                    started = System.nanoTime()
                    LinuxGl.glBeginQuery(LinuxGl.GL_TIME_ELAPSED, query)
                    tide.generate()
                    LinuxGl.glEndQuery(LinuxGl.GL_TIME_ELAPSED)
                    LinuxGl.glFinish()
                    if (i >= WARM_UP && !tide.stepWasPicture()) {
                        stepWall += (System.nanoTime() - started) / 1e6
                        stepGpu += LinuxGl.glQueryResult(query) / 1e6
                    }
                }
            }
            println("DELOS Tide ${w}x$h${if (pq) " HDR" else ""}, $label (luma ${lw}x$lh): own motion GPU ${ms(motionGpu)}; first frame of a pair GPU ${ms(pairGpu)} " +
                "(wall ${ms(pairWall)}); further step GPU ${ms(stepGpu)} (wall ${ms(stepWall)}); ${tide.summary()}")
        } finally {
            LinuxGl.glDeleteQuery(query)
            LinuxGl.glDeleteTexture(field)
            LinuxGl.glDeleteTexture(lumaA)
            LinuxGl.glDeleteTexture(lumaB)
            older.close()
            newer.close()
            motion.close()
            LinuxGl.glDeleteVertexArray(vertexArray)
            tide.close()
            for (t in pictures) LinuxGl.glDeleteTexture(t)
        }
    }

    /**
     * The whole draw chain (Android's TideTimingInstrumentation chain bench): a 30 fps game in a 60 fps stream (every picture decoded
     * twice) at the display's size with DELOS Pearl supersampling and Tide 2× on a 120 Hz display, through [LinuxDelosOutput.render]
     * as the window calls it. Wall time with the GPU drained per event: a new picture (repeat test, Pearl, the display-size copy and
     * Tide's anchor), its repeat (the repeat test only) and the draw for the refresh between them; the budget is one refresh.
     */
    private fun chain(w: Int, h: Int, pan: Double, label: String, pq: Boolean) {
        val prefs = PreferenceConfiguration().apply {
            upscalerEnabled = true
            upscalerMode = UpscalerMode.PEARL
            supersamplingLevel = 1
            frameGenMultiplier = 2
        }
        val stage = LinuxDelosOutput(prefs) {}
        stage.startStream(w, h, 60, if (pq) MoonBridge.VIDEO_FORMAT_H265_MAIN10 else MoonBridge.VIDEO_FORMAT_H265)
        val pictures = IntArray(4) { LinuxTideGlTest.picture(w, h, it * pan, pq) }
        val context = NativeVideoFrames.currentGlContext()
        val fresh = ArrayList<Double>()
        val repeat = ArrayList<Double>()
        val step = ArrayList<Double>()
        try {
            var present = 1_000_000_000L
            for (i in 0 until 2 * (PAIRS + WARM_UP)) {
                val number = i + 1L
                LinuxGl.glFinish()
                var started = System.nanoTime()
                checkNotNull(stage.render(pictures[(i / 2) % pictures.size], w, h, false, w, h, number, context, i * STREAM_NS, present,
                    PERIOD_NS, tenBit = pq, hdr = pq))
                LinuxGl.glFinish()
                if (i >= 2 * WARM_UP) (if (i % 2 == 0) fresh else repeat) += (System.nanoTime() - started) / 1e6
                // The step planned for the refresh between two decoded frames
                val next = stage.nextDrawNanos()
                if (next != 0L && next < present + 2 * PERIOD_NS) {
                    started = System.nanoTime()
                    checkNotNull(stage.render(pictures[(i / 2) % pictures.size], w, h, false, w, h, number, context, i * STREAM_NS,
                        present + PERIOD_NS, PERIOD_NS, tenBit = pq, hdr = pq))
                    LinuxGl.glFinish()
                    if (i >= 2 * WARM_UP) step += (System.nanoTime() - started) / 1e6
                }
                present += 2 * PERIOD_NS
            }
            check(stage.frameGenRunning) { "frame generation stopped" }
            println("DELOS chain ${w}x$h${if (pq) " HDR" else ""}, $label (Pearl supersampling, Tide 2x, 30-in-60 on 120 Hz): new picture ${ms(fresh)}; " +
                "repeat ${ms(repeat)}; draw between decoded frames ${ms(step)}; budget %.2f ms".format(PERIOD_NS / 1e6))
        } finally {
            stage.release()
            for (t in pictures) LinuxGl.glDeleteTexture(t)
        }
    }

    /** Median and 95th percentile in ms. */
    private fun ms(values: List<Double>): String {
        if (values.isEmpty()) return "n/a"
        val sorted = values.sorted()
        return "%.2f ms (p95 %.2f)".format(sorted[sorted.size / 2], sorted[sorted.size * 95 / 100])
    }

    private companion object {
        const val PAIRS = 60
        const val WARM_UP = 6
        const val PERIOD_NS = 8_333_333L
        const val STREAM_NS = 16_666_667L
    }
}
