// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.LimeLog
import com.limelight.desktop.nativeapi.LinuxGl
import com.limelight.desktop.nativeapi.NativeVideoFrames
import com.limelight.desktop.nativeapi.WindowPacingMode
import com.limelight.shell.platform.DesktopDeviceDetails
import com.limelight.shell.platform.DesktopGpuBenchmark
import com.limelight.shell.settings.DesktopDecoders
import com.limelight.shell.settings.GpuDisplay

/**
 * DELOS for Linux's GPU benchmark behind [GpuFit] (Android GpuBenchmark.java, 594fc86e1): DELOS Pearl's and DELOS Tide's real passes
 * ([LinuxPearl], [LinuxTide]) on moving synthetic pictures under full load, in one offscreen GL context of its own on the calling
 * thread for the whole run. Pearl runs flat out for [WARMUP_NS] first (GpuBenchmark.java:31) so the clocks are up as in a stream;
 * then each pass runs back to back for [PASS_NS] ([PRESENT_NS] for the presentation) and costs the wall time per pass
 * (GpuBenchmark.java:257-280). A run of several sizes ([runAll]) measures Pearl at the first size again at the end; a chip more than
 * [HEAT_NOISE] slower then has every cost scaled by that ([GpuFit.Result.heat]). HDR streams add the HDR window's own cost, which
 * streams measure (GpuFitStore.recordBase).
 *
 * Linux limit: LinuxGl has no fence sync, so Android's "at most IN_FLIGHT = 2 in flight" (GpuBenchmark.java:32) becomes a `glFinish()`
 * every [FINISH_EVERY] passes (and one at the end of each window): the chip stays busy between them and the queue stays bounded.
 */
internal object LinuxGpuBenchmark {
    // GpuBenchmark.java:31-34
    private const val WARMUP_NS = 3_000_000_000L
    private const val PASS_NS = 1_000_000_000L
    private const val PRESENT_NS = 500_000_000L
    private const val MIN_PASSES = 8
    private const val HEAT_NOISE = 1.05f
    /** Linux limit (no fence sync): the GPU is drained every this many passes instead of keeping two in flight. */
    private const val FINISH_EVERY = 4

    /** The process's one offscreen GL context (NativeVideoFrames keeps a single one): a benchmark or the GL strings' read at a time. */
    private val offscreen = Any()

    /**
     * Gives Settings and the device benchmark this benchmark and the display it measures for ([DesktopGpuBenchmark]), and Device details
     * the GL strings ([DesktopDeviceDetails]), read once in the background.
     */
    fun install() {
        DesktopGpuBenchmark.runAll = ::runAll
        DesktopGpuBenchmark.display = ::display
        Thread(::readGlStrings, "DELOS GL strings").apply { isDaemon = true }.start()
    }

    /**
     * GL_RENDERER and GL_VERSION of the offscreen GL the benchmark measures with (the driver the stream draws with: "AMD Custom GPU 0932
     * (radeonsi, vangogh, …)", "4.6 (Compatibility Profile) Mesa 26.1.2"), once per process; nothing without an X display.
     */
    private fun readGlStrings() = synchronized(offscreen) {
        if (!NativeVideoFrames.makeOffscreenGlCurrent()) return@synchronized
        try {
            DesktopDeviceDetails.glVersion = LinuxGl.glGetString(LinuxGl.GL_VERSION)
            DesktopDeviceDetails.glRenderer = LinuxGl.glGetString(LinuxGl.GL_RENDERER)
        } finally {
            NativeVideoFrames.releaseOffscreenGl()
        }
    }

    /**
     * The default screen in landscape at its refresh rate; null without one. HDR when the HDR stream window shows HDR10 here (the
     * start's probe, DesktopDecoders.hdr10; Android: the display's HDR capability).
     */
    private fun display(): GpuDisplay? = runCatching {
        val mode = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode
        GpuDisplay(maxOf(mode.width, mode.height), minOf(mode.width, mode.height), WindowPacingMode.displayRefreshHz().toFloat(),
            DesktopDecoders.hdr10)
    }.getOrNull()?.takeIf { it.width > 0 && it.height > 0 }

    /** [progress] said stop (GpuBenchmark.java:49). */
    private class Stopped : RuntimeException()

    private fun step(progress: GpuFit.Progress?, step: GpuFit.Step, size: GpuFit.Size, index: Int, count: Int) {
        if (progress != null && !progress.onStep(step, size, index, count)) throw Stopped()
    }

    /**
     * Every size of [sizes] in one context (GpuBenchmark.java:63-94): the warm-up, each size's passes, and with more than one size the
     * heat check; null when no offscreen GL could be made or [progress] stopped it. A size whose passes failed is missing.
     */
    fun runAll(sizes: List<GpuFit.Size>, progress: GpuFit.Progress?): GpuFit.Result? = synchronized(offscreen) {
        if (sizes.isEmpty()) return GpuFit.Result(HashMap(), 1f)
        if (!NativeVideoFrames.makeOffscreenGlCurrent()) return null
        try {
            measureAll(sizes, progress)
        } catch (e: Stopped) {
            LimeLog.info("GPU benchmark stopped")
            null
        } catch (e: Exception) {
            LimeLog.warning("GPU benchmark failed: $e")
            null
        } finally {
            NativeVideoFrames.releaseOffscreenGl()
        }
    }

    /** GpuBenchmark.java:96-148. */
    private fun measureAll(sizes: List<GpuFit.Size>, progress: GpuFit.Progress?): GpuFit.Result {
        val started = System.nanoTime()
        val renderer = LinuxGl.glGetString(LinuxGl.GL_RENDERER)
        val costs = HashMap<String, GpuFit.Cost>()
        val shownPictures = HashMap<String, IntArray>()
        val framebuffer = LinuxGl.glGenFramebuffer()
        try {
            val first = sizes[0]
            var firstPearl: Float? = null
            for ((i, size) in sizes.withIndex()) {
                if (costs.containsKey(size.key())) continue
                // Per size and format: the presentation copies them into a target of the size's format (glCopyImageSubData
                // needs matching formats, unlike Android's draw)
                val shown = shownPictures.getOrPut("${size.outputWidth}x${size.outputHeight}-${size.tenBit}") {
                    IntArray(3) { picture(size.outputWidth, size.outputHeight, it * 16, size.tenBit) }
                }
                try {
                    val cost = measure(size, shown, framebuffer, i == 0, i, sizes.size, progress)
                    costs[size.key()] = cost
                    if (i == 0) firstPearl = cost.pearlMs
                    LimeLog.info("GPU benchmark ${size.key()} on $renderer: $cost")
                } catch (e: Stopped) {
                    throw e
                } catch (e: Exception) {
                    LimeLog.warning("GPU benchmark ${size.key()} failed: $e")
                }
            }
            var heat = 1f
            val startPearl = firstPearl
            if (sizes.size > 1 && startPearl != null) {
                step(progress, GpuFit.Step.HEAT, first, sizes.size - 1, sizes.size)
                val again = pearlAgain(first, framebuffer)
                val ratio = again / startPearl
                if (ratio > HEAT_NOISE) heat = ratio
                LimeLog.info("GPU benchmark heat check: Pearl $startPearl ms at the start, $again ms warm")
            }
            if (heat > 1f) for (e in costs.entries) e.setValue(GpuFit.slower(e.value, heat))
            LimeLog.info("GPU benchmark of ${sizes.size} sizes in ${(System.nanoTime() - started) / 1_000_000} ms")
            return GpuFit.Result(costs, heat)
        } finally {
            LinuxGl.glDeleteFramebuffer(framebuffer)
            for (shown in shownPictures.values) for (t in shown) LinuxGl.glDeleteTexture(t)
        }
    }

    /** GpuBenchmark.java:150-176. */
    private fun measure(size: GpuFit.Size, shown: IntArray, framebuffer: Int, warmUp: Boolean, index: Int, count: Int,
                        progress: GpuFit.Progress?): GpuFit.Cost {
        val stream = IntArray(2) { picture(size.streamWidth, size.streamHeight, it * 24, size.tenBit) }
        val internal = picture(size.internalWidth, size.internalHeight, -1, size.tenBit)
        val output = picture(size.outputWidth, size.outputHeight, -1, size.tenBit)
        try {
            attach(framebuffer, internal)
            if (warmUp) {
                step(progress, GpuFit.Step.WARMUP, size, index, count)
                pearlAt(size, stream, framebuffer, WARMUP_NS)
            }
            step(progress, GpuFit.Step.PEARL, size, index, count)
            val pearl = pearlAt(size, stream, framebuffer, PASS_NS)
            step(progress, GpuFit.Step.TIDE, size, index, count)
            val tide = tide(size, shown)
            step(progress, GpuFit.Step.PRESENT, size, index, count)
            val present = sustained(PRESENT_NS) {
                LinuxGl.glCopyImageSubData(shown[0], LinuxGl.GL_TEXTURE_2D, output, LinuxGl.GL_TEXTURE_2D, size.outputWidth, size.outputHeight)
            }
            check(LinuxGl.glGetError() == 0) { "GL error" }
            return GpuFit.Cost(pearl, tide[0], tide[1], present)
        } finally {
            for (t in stream + intArrayOf(internal, output)) LinuxGl.glDeleteTexture(t)
        }
    }

    /** Pearl at [size] once more with targets of its own: the heat check (GpuBenchmark.java:178-189). */
    private fun pearlAgain(size: GpuFit.Size, framebuffer: Int): Float {
        val stream = IntArray(2) { picture(size.streamWidth, size.streamHeight, it * 24, size.tenBit) }
        val internal = picture(size.internalWidth, size.internalHeight, -1, size.tenBit)
        try {
            attach(framebuffer, internal)
            return pearlAt(size, stream, framebuffer, PASS_NS)
        } finally {
            for (t in stream + internal) LinuxGl.glDeleteTexture(t)
        }
    }

    private fun attach(framebuffer: Int, texture: Int) {
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, framebuffer)
        LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, texture, 0)
    }

    /**
     * Pearl's picture at [size] under full load for [windowNs] with every step on (the carry of a stream with Tide), the two [stream]
     * pictures alternating, into [framebuffer] (GpuBenchmark.java:190-212).
     */
    private fun pearlAt(size: GpuFit.Size, stream: IntArray, framebuffer: Int, windowNs: Long): Float {
        val pearl = LinuxPearl(size.tenBit)
        val frame = LinuxPearl.Frame()
        try {
            return sustained(windowNs) { i ->
                frame.clear()
                frame.meanQstep = 16f
                frame.qstep = 16f
                frame.tide = true
                frame.samePicture = i % 2 == 1
                pearl.render(stream[i % stream.size], size.streamWidth, size.streamHeight, false, framebuffer, size.internalWidth,
                    size.internalHeight, 0f, size.tenBit, PearlQuality.normalised(0.16f), frame)
            }
        } finally {
            pearl.release()
        }
    }

    /**
     * Tide's first frame of a pair (the new picture, motion estimation and the frame) and a further step at the display's size, each
     * under full load (GpuBenchmark.java:214-232; a 30 fps game on 120 Hz at 4×); -1 each when Tide cannot run here. LinuxTide has no
     * bench hooks to repeat one step, so the further step is the wall time of whole pairs (the new picture, its first frame and every
     * step) less the first frames, per interpolated step.
     */
    private fun tide(size: GpuFit.Size, shown: IntArray): FloatArray {
        val tide = LinuxTide(4)
        val clock = longArrayOf(1_000_000_000L)
        try {
            for (i in 0 until 2) realFrame(tide, size, shown, i, clock)
            if (!tide.interpolates()) return floatArrayOf(-1f, -1f)
            val first = sustained(PASS_NS) { i ->
                realFrame(tide, size, shown, i, clock)
                tide.prepareAnchor()
            }
            var steps = 0
            var pairs = 0
            val pair = sustained(PASS_NS) { i ->
                realFrame(tide, size, shown, i, clock)
                tide.prepareAnchor()
                pairs++
                while (tide.hasStep()) {
                    tide.generate()
                    if (!tide.stepWasPicture() && !tide.stepWasAnchor()) steps++
                }
            }
            if (steps == 0) return floatArrayOf(-1f, -1f)
            val step = ((pair - first) * pairs / steps).coerceAtLeast(0.01f)
            return floatArrayOf(first, step)
        } finally {
            tide.close()
        }
    }

    private fun realFrame(tide: LinuxTide, size: GpuFit.Size, shown: IntArray, i: Int, clock: LongArray) {
        clock[0] += 33_333_333L
        val picture = shown[i % shown.size]
        tide.onRealFrame(tide.classify(picture), picture, size.outputWidth, size.outputHeight, clock[0], 8_333_333L)
    }

    /**
     * [pass] back to back for at least [windowNs] and [MIN_PASSES] times: the wall time per pass in ms (GpuBenchmark.java:257-280).
     * Linux limit: a `glFinish()` every [FINISH_EVERY] passes instead of a fence keeping two in flight.
     */
    private inline fun sustained(windowNs: Long, pass: (Int) -> Unit): Float {
        LinuxGl.glFinish()
        val start = System.nanoTime()
        var n = 0
        while (n < MIN_PASSES || System.nanoTime() - start < windowNs) {
            pass(n++)
            if (n % FINISH_EVERY == 0) LinuxGl.glFinish()
        }
        LinuxGl.glFinish()
        return (System.nanoTime() - start) / 1e6f / n
    }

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
