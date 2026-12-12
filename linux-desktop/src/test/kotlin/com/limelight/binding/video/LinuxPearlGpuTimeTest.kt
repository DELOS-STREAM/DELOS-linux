// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.desktop.nativeapi.LinuxGl
import com.limelight.desktop.nativeapi.NativeVideoFrames
import org.junit.Assume.assumeTrue
import kotlin.test.Test

/**
 * DELOS Pearl's GPU time on this machine (docs: GRAPHICS_ARCHITECTURE.md, DELOS output), as Android's PearlGpuInstrumentation and
 * check_glsl.py --time measure it: the median of 200 frames' timer queries for the whole stage and for each pass, and the wall time of
 * a frame with the GPU drained after it. A measurement, not a check: it runs only with DELOS_PEARL_BENCH=1 on Linux with an X display.
 */
class LinuxPearlGpuTimeTest {
    @Test fun measure() {
        assumeTrue(System.getenv("DELOS_PEARL_BENCH") == "1" && System.getProperty("os.name") == "Linux")
        assumeTrue("no X display for an offscreen GL", NativeVideoFrames.makeOffscreenGlCurrent())
        try {
            println("DELOS Pearl GPU time on ${LinuxGl.glGetString(LinuxGl.GL_RENDERER)}, OpenGL ${LinuxGl.glGetString(LinuxGl.GL_VERSION)}")
            // The Steam Deck's 1280x800 panel: a 720p stream filled to its height (1422x800), shown at its own size (supersampled 4/3 by
            // DelosOutputDimensions: 1706x960) and a 1080p stream shown at 1280x720 / 1422x800; then the Odin's cases of docs/PEARL.md
            for ((stream, output) in listOf(
                (1280 to 720) to (1422 to 800), (1280 to 720) to (1706 to 960), (1920 to 1080) to (1280 to 720), (1920 to 1080) to (1422 to 800),
                (1280 to 720) to (1920 to 1080), (1920 to 1080) to (2752 to 1548))) {
                for (steps in listOf(false, true)) measure(stream.first, stream.second, output.first, output.second, false, steps)
            }
            // HDR: the HDR window's RGBA16F PQ pictures (Pearl's stream-size pictures in half floats) on the Deck's panel and at 1080p
            for ((stream, output) in listOf((1280 to 720) to (1422 to 800), (1920 to 1080) to (1422 to 800), (1280 to 720) to (1920 to 1080),
                (1920 to 1080) to (1920 to 1080))) {
                for (steps in listOf(false, true)) measure(stream.first, stream.second, output.first, output.second, true, steps)
            }
        } finally {
            NativeVideoFrames.releaseOffscreenGl()
        }
    }

    /**
     * [steps]: every step around the net on as Android's check_glsl.py --time runs them (the stream's quantiser known, DELOS Tide's
     * carry without motion on every frame); else the net and its passes alone (the quantiser unknown).
     */
    private fun measure(w: Int, h: Int, ow: Int, oh: Int, hdr: Boolean, steps: Boolean) {
        val pearl = LinuxPearl(hdr)
        val frame = LinuxPearl.Frame()
        if (steps) {
            frame.meanQstep = 20f
            frame.qstep = 20f
            frame.tide = true
            frame.samePicture = true
        }
        val random = java.util.Random(1)
        val source = texture(w, h, FloatArray(w * h * 4) { random.nextFloat() }, hdr)
        val target = texture(ow, oh, null, hdr)
        val framebuffer = LinuxGl.glGenFramebuffer()
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, framebuffer)
        LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, target, 0)
        val whole = ArrayList<Double>()
        val wall = ArrayList<Double>()
        val passes = LinkedHashMap<String, ArrayList<Double>>()
        val query = LinuxGl.glGenQuery()
        val passQueries = HashMap<String, Int>()
        try {
            repeat(FRAMES + WARM_UP) { index ->
                // The whole stage
                LinuxGl.glFinish()
                val started = System.nanoTime()
                LinuxGl.glBeginQuery(LinuxGl.GL_TIME_ELAPSED, query)
                pearl.render(source, w, h, false, framebuffer, ow, oh, 0f, PearlNet.strength(h, oh), hdr, PearlQuality.normalised(0.16f), frame)
                LinuxGl.glEndQuery(LinuxGl.GL_TIME_ELAPSED)
                LinuxGl.glFinish()
                val ended = System.nanoTime()
                if (index >= WARM_UP) {
                    whole += LinuxGl.glQueryResult(query) / 1e6
                    wall += (ended - started) / 1e6
                }
                // Each pass on its own query, in a separate frame
                var open: String? = null
                pearl.marks = { name ->
                    if (open != null) LinuxGl.glEndQuery(LinuxGl.GL_TIME_ELAPSED)
                    open = name
                    if (name != null) LinuxGl.glBeginQuery(LinuxGl.GL_TIME_ELAPSED, passQueries.getOrPut(name) { LinuxGl.glGenQuery() })
                }
                pearl.render(source, w, h, false, framebuffer, ow, oh, 0f, PearlNet.strength(h, oh), hdr, PearlQuality.normalised(0.16f), frame)
                pearl.marks = null
                LinuxGl.glFinish()
                if (index >= WARM_UP) for ((name, id) in passQueries) passes.getOrPut(name) { ArrayList() } += LinuxGl.glQueryResult(id) / 1e6
            }
            val each = passes.entries.joinToString(", ") { (name, times) -> "$name ${"%.3f".format(median(times))}" }
            println("DELOS Pearl ${w}x$h -> ${ow}x$oh${if (hdr) " HDR" else ""}${if (steps) " with the steps" else ""}: GPU ${"%.3f".format(median(whole))} ms, latency (wall, GPU drained) " +
                "${"%.3f".format(median(wall))} ms; per pass: $each")
        } finally {
            LinuxGl.glDeleteQuery(query)
            for (id in passQueries.values) LinuxGl.glDeleteQuery(id)
            LinuxGl.glDeleteFramebuffer(framebuffer)
            LinuxGl.glDeleteTexture(target)
            LinuxGl.glDeleteTexture(source)
            pearl.release()
        }
    }

    private fun texture(w: Int, h: Int, pixels: FloatArray?, hdr: Boolean): Int {
        val texture = LinuxGl.glGenTexture()
        LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, texture)
        LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MIN_FILTER, LinuxGl.GL_LINEAR)
        LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MAG_FILTER, LinuxGl.GL_LINEAR)
        if (hdr) LinuxGl.glTexStorage2D(LinuxGl.GL_TEXTURE_2D, 1, LinuxGl.GL_RGBA16F, w, h)
        else LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGBA8, w, h, LinuxGl.GL_RGBA, LinuxGl.GL_UNSIGNED_BYTE)
        if (pixels != null) LinuxGl.glTexSubImage2DFloat(LinuxGl.GL_TEXTURE_2D, 0, 0, 0, w, h, LinuxGl.GL_RGBA, pixels)
        return texture
    }

    private fun median(values: List<Double>): Double = values.sorted()[values.size / 2]

    private companion object {
        const val FRAMES = 200
        const val WARM_UP = 20
    }
}
