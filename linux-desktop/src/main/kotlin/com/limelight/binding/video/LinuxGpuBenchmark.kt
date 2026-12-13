// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.LimeLog
import com.limelight.desktop.nativeapi.LinuxGl
import com.limelight.desktop.nativeapi.NativeVideoFrames
import com.limelight.desktop.nativeapi.WindowPacingMode
import com.limelight.shell.platform.DesktopGpuBenchmark
import com.limelight.shell.settings.GpuDisplay

/**
 * DELOS for Linux's GPU benchmark behind [GpuFit] (Android GpuBenchmark.java): DELOS Pearl's and DELOS Tide's real passes
 * ([LinuxPearl], [LinuxTide]) on moving synthetic pictures, in an offscreen GL context of its own on the calling thread, at one
 * [GpuFit.Size]. Each time is the median wall time with the GPU drained around it: Pearl's picture from the stream to its internal
 * size with every step on, Tide's first frame of a pair and a further step at the display's size, and the presentation's copy to
 * the display. HDR streams add the HDR window's own cost, which streams measure (GpuFitStore.recordBase).
 */
internal object LinuxGpuBenchmark {
    private const val WARMUP = 4
    private const val FRAMES = 12
    private const val PAIRS = 10

    /** Gives Settings this benchmark and the display it measures for ([DesktopGpuBenchmark]). */
    fun install() {
        DesktopGpuBenchmark.run = ::run
        DesktopGpuBenchmark.display = ::display
    }

    /** The default screen in landscape at its refresh rate; null without one. */
    private fun display(): GpuDisplay? = runCatching {
        val mode = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode
        GpuDisplay(maxOf(mode.width, mode.height), minOf(mode.width, mode.height), WindowPacingMode.displayRefreshHz().toFloat())
    }.getOrNull()?.takeIf { it.width > 0 && it.height > 0 }

    /** The cost at [size], or null when the benchmark could not run (no offscreen GL, a pass failed). */
    fun run(size: GpuFit.Size): GpuFit.Cost? {
        if (!NativeVideoFrames.makeOffscreenGlCurrent()) return null
        return try {
            val start = System.nanoTime()
            measure(size).also {
                LimeLog.info("GPU benchmark ${size.key()} on ${LinuxGl.glGetString(LinuxGl.GL_RENDERER)}: $it in " +
                    "${(System.nanoTime() - start) / 1_000_000} ms")
            }
        } catch (e: Exception) {
            LimeLog.warning("GPU benchmark ${size.key()} failed: $e")
            null
        } finally {
            NativeVideoFrames.releaseOffscreenGl()
        }
    }

    private fun measure(size: GpuFit.Size): GpuFit.Cost {
        val stream = IntArray(2) { picture(size.streamWidth, size.streamHeight, it * 24, size.tenBit) }
        val shown = IntArray(3) { picture(size.outputWidth, size.outputHeight, it * 16, size.tenBit) }
        val internal = picture(size.internalWidth, size.internalHeight, -1, size.tenBit)
        val output = picture(size.outputWidth, size.outputHeight, -1, size.tenBit)
        val framebuffer = LinuxGl.glGenFramebuffer()
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, framebuffer)
        LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, internal, 0)
        try {
            val pearl = pearl(size, stream, framebuffer)
            val tide = tide(size, shown)
            val present = timed(FRAMES) {
                LinuxGl.glCopyImageSubData(shown[0], LinuxGl.GL_TEXTURE_2D, output, LinuxGl.GL_TEXTURE_2D, size.outputWidth, size.outputHeight)
            }
            check(LinuxGl.glGetError() == 0) { "GL error" }
            return GpuFit.Cost(pearl, tide[0], tide[1], present)
        } finally {
            LinuxGl.glDeleteFramebuffer(framebuffer)
            for (t in stream + shown + intArrayOf(internal, output)) LinuxGl.glDeleteTexture(t)
        }
    }

    /** Pearl's picture with every step on (the carry of a stream with Tide), the pictures alternating. */
    private fun pearl(size: GpuFit.Size, stream: IntArray, framebuffer: Int): Float {
        val pearl = LinuxPearl(size.tenBit)
        val frame = LinuxPearl.Frame()
        var index = 0
        try {
            return timed(FRAMES) {
                frame.clear()
                frame.meanQstep = 16f
                frame.qstep = 16f
                frame.tide = true
                frame.samePicture = index % 2 == 1
                pearl.render(stream[index++ % stream.size], size.streamWidth, size.streamHeight, false, framebuffer, size.internalWidth,
                    size.internalHeight, 0f, size.tenBit, PearlQuality.normalised(0.16f), frame)
            }
        } finally {
            pearl.release()
        }
    }

    /** Tide's first frame of a pair and a further step at the display's size (a 30 fps game on 120 Hz at 4×). */
    private fun tide(size: GpuFit.Size, shown: IntArray): FloatArray {
        val tide = LinuxTide(4)
        val first = ArrayList<Float>()
        val step = ArrayList<Float>()
        var clock = 1_000_000_000L
        try {
            for (i in 0 until PAIRS + WARMUP) {
                clock += 33_333_333L
                LinuxGl.glFinish()
                var started = System.nanoTime()
                val picture = shown[i % shown.size]
                tide.onRealFrame(tide.classify(picture), picture, size.outputWidth, size.outputHeight, clock, 8_333_333L)
                val interpolates = tide.interpolates()
                if (interpolates) tide.generateAnchor()
                LinuxGl.glFinish()
                if (i >= WARMUP && interpolates) first += (System.nanoTime() - started) / 1e6f
                while (tide.hasStep()) {
                    LinuxGl.glFinish()
                    started = System.nanoTime()
                    tide.generate()
                    LinuxGl.glFinish()
                    if (i >= WARMUP && !tide.stepWasPicture()) step += (System.nanoTime() - started) / 1e6f
                }
            }
        } finally {
            tide.close()
        }
        if (first.isEmpty() || step.isEmpty()) return floatArrayOf(-1f, -1f)
        return floatArrayOf(median(first), median(step))
    }

    private inline fun timed(frames: Int, pass: () -> Unit): Float {
        val ms = ArrayList<Float>(frames)
        repeat(WARMUP + frames) {
            LinuxGl.glFinish()
            val started = System.nanoTime()
            pass()
            LinuxGl.glFinish()
            if (it >= WARMUP) ms += (System.nanoTime() - started) / 1e6f
        }
        return median(ms)
    }

    private fun median(values: List<Float>): Float = values.sorted()[values.size / 2]

    /** A textured picture shifted by [dx] px (blocks motion estimation can match); [dx] < 0: an empty target. */
    private fun picture(w: Int, h: Int, dx: Int, tenBit: Boolean): Int {
        val texture = LinuxGl.glGenTexture()
        LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, texture)
        LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MIN_FILTER, LinuxGl.GL_LINEAR)
        LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MAG_FILTER, LinuxGl.GL_LINEAR)
        if (tenBit) LinuxGl.glTexStorage2D(LinuxGl.GL_TEXTURE_2D, 1, LinuxGl.GL_RGBA16F, w, h)
        else LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGBA8, w, h, LinuxGl.GL_RGBA, LinuxGl.GL_UNSIGNED_BYTE)
        if (dx >= 0) {
            val pixels = FloatArray(w * h * 4)
            for (y in 0 until h) for (x in 0 until w) {
                val u = x + dx
                val v = ((u / 7) * 73 + (y / 5) * 151 + ((u * y) shr 9) and 255) / 255f
                val o = (y * w + x) * 4
                pixels[o] = v; pixels[o + 1] = (v * 3f) % 1f; pixels[o + 2] = 1f - v; pixels[o + 3] = 1f
            }
            LinuxGl.glTexSubImage2DFloat(LinuxGl.GL_TEXTURE_2D, 0, 0, 0, w, h, LinuxGl.GL_RGBA, pixels)
        }
        return texture
    }
}
