// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.nvstream.jni.MoonBridge
import com.limelight.desktop.nativeapi.LinuxGl
import com.limelight.desktop.nativeapi.NativeVideoFrames
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.UpscalerMode
import org.junit.Assume.assumeTrue
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * DELOS Tide on the desktop's GL (offscreen, the kind of context the DELOS window draws with): the own motion's passes
 * ([LinuxTideMotion], the shared TideShaders) against their CPU reference ([TideFlow.Reference]), and a synthetic 30 fps pan on a
 * 120 Hz display through the DELOS output's schedule ([LinuxDelosOutput.render], [LinuxDelosOutput.nextDrawNanos]): Android's
 * TideOwnMotionInstrumentation on Linux. Needs Linux with an X display; elsewhere the tests are skipped.
 */
class LinuxTideGlTest {
    private var current = false

    private fun gl() {
        assumeTrue("Linux only", System.getProperty("os.name") == "Linux")
        current = NativeVideoFrames.makeOffscreenGlCurrent()
        assumeTrue("no X display for an offscreen GL", current)
        // The shaders need GLSL 4.10 (LinuxGlPrograms.desktopVersion); a software GL below that (a CI runner) skips
        val major = LinuxGl.glGetInteger(LinuxGl.GL_MAJOR_VERSION)
        assumeTrue("desktop GL below 4.1", major > 4 || (major == 4 && LinuxGl.glGetInteger(LinuxGl.GL_MINOR_VERSION) >= 1))
    }

    @AfterTest fun release() { if (current) NativeVideoFrames.releaseOffscreenGl() }

    @Test fun theOwnMotionOnTheDesktopGlFollowsTheCpuReference() {
        gl()
        val w = 240
        val h = 136
        val vertexArray = LinuxGl.glGenVertexArray()
        val motion = LinuxTideMotion(w, h, vertexArray)
        val older = motion.pyramid()
        val newer = motion.pyramid()
        val field = LinuxGl.glGenTexture()
        LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, field)
        LinuxGl.glTexStorage2D(LinuxGl.GL_TEXTURE_2D, 1, LinuxGl.GL_RGBA16F, motion.motionWidth, motion.motionHeight)
        try {
            for ((dx, dy) in listOf(2.5 to -1.25, 13.0 to 6.0, -20.0 to 9.0)) {
                val a = FloatArray(w * h) { TideFlow.Reference.r8(scene((it % w).toDouble(), (it / w).toDouble())) }
                val b = FloatArray(w * h) { TideFlow.Reference.r8(scene(it % w - dx, it / w - dy)) }
                val cpu = TideFlow.Reference.estimate(TideFlow.Reference.pyramid(b, w, h), TideFlow.Reference.pyramid(a, w, h), w, h)
                val lumaA = luma(a, w, h)
                val lumaB = luma(b, w, h)
                motion.build(lumaA, older)
                motion.build(lumaB, newer)
                motion.estimate(newer, older, field)
                assertEquals(LinuxGl.GL_NO_ERROR, LinuxGl.glGetError())
                val gpu = readField(field, motion.motionWidth, motion.motionHeight)
                LinuxGl.glDeleteTexture(lumaA)
                LinuxGl.glDeleteTexture(lumaB)
                val cw = motion.motionWidth
                val ch = motion.motionHeight
                var inner = 0
                var far = 0
                var truth = 0
                var sum = 0.0
                for (cy in 3 until ch - 3) for (cx in 3 until cw - 3) {
                    val i = cy * cw + cx
                    val e = hypot((gpu[i * 2] - cpu[i * 2]).toDouble(), (gpu[i * 2 + 1] - cpu[i * 2 + 1]).toDouble())
                    inner++
                    sum += e
                    if (e > 0.25) far++
                    if (hypot(gpu[i * 2] * TideFlow.SIGN - dx, gpu[i * 2 + 1] * TideFlow.SIGN - dy) < 0.5) truth++
                }
                println("DELOS Tide own motion GL vs CPU, motion $dx,$dy: inner cells mean ${"%.3f".format(sum / inner)} luma px, " +
                    "over 0.25 px $far of $inner; within 0.5 px of the truth $truth of $inner")
                // A GPU's bilinear weights are coarser than the CPU's: a few cells settle elsewhere in a flat cost valley (the Mac's GL
                // and the Android emulator: 0-1.5 % of the inner cells)
                assertTrue(far <= inner / 20, "motion $dx,$dy: $far of $inner inner cells over 0.25 luma px from the CPU reference")
            }
        } finally {
            LinuxGl.glDeleteTexture(field)
            older.close()
            newer.close()
            motion.close()
            LinuxGl.glDeleteVertexArray(vertexArray)
        }
    }

    @Test fun aPanAt30FpsOn120HzShowsTheFrameHalfwayAndPlansTheNextDraw() {
        gl()
        val w = 480
        val h = 272
        val pan = 9.0
        val period = 8_333_333L
        val prefs = PreferenceConfiguration().apply {
            upscalerEnabled = false
            frameGenMultiplier = 2
        }
        val stage = LinuxDelosOutput(prefs) {}
        val pictures = IntArray(8) { picture(w, h, it * pan) }
        val truths = IntArray(8) { if (it == 0) 0 else picture(w, h, (it - 0.5) * pan) }
        val context = NativeVideoFrames.currentGlContext()
        try {
            var present = 1_000_000_000L
            for (k in pictures.indices) {
                // A new picture every fourth refresh (30 fps on 120 Hz), its timestamp on the game's grid
                val output = assertNotNull(stage.render(pictures[k], w, h, false, w, h, k + 1L, context, k * 33_333_333L, present, period))
                assertEquals(LinuxGl.GL_NO_ERROR, LinuxGl.glGetError())
                if (k >= 2) {
                    // Interpolation: the picture's refresh shows the frame halfway to the picture before (2×: one step per game frame)
                    assertNotEquals(pictures[k], output.texture)
                    val got = read(output.texture, w, h)
                    val want = read(truths[k], w, h)
                    val held = read(pictures[k], w, h)
                    val error = meanError(got, want, w, h)
                    val holding = meanError(held, want, w, h)
                    println("DELOS Tide 30 fps pan on 120 Hz, picture $k: halfway frame ${"%.2f".format(error)} of 255 off (holding ${"%.2f".format(holding)})")
                    assertTrue(error < holding * 0.5, "picture $k: halfway frame $error, holding $holding")
                    // The picture itself is the plan's second step, two refreshes later: the window draws again just after the first
                    assertEquals(present + period + 1_000_000L, stage.nextDrawNanos())
                    assertTrue(stage.stepDue(present + period + 1_000_000L))
                    val step = assertNotNull(stage.render(pictures[k], w, h, false, w, h, k + 1L, context, k * 33_333_333L, present + 2 * period, period))
                    assertEquals(read(pictures[k], w, h).toList(), read(step.texture, w, h).toList())
                    assertEquals(0L, stage.nextDrawNanos())
                }
                present += 4 * period
            }
        } finally {
            stage.release()
            for (t in pictures + truths) if (t != 0) LinuxGl.glDeleteTexture(t)
        }
    }

    /**
     * A picture a refresh early (a PS5 game at 30 fps whose frame the network delivered sooner) waits for its slot on the game's grid
     * (TideDecisions.pictureRefreshNs): its anchor shows on the slot, two refreshes after the previous picture's step as every
     * other one, not a refresh early.
     */
    @Test fun anEarlyPictureAt30FpsOn120HzWaitsForItsSlotOnTheGamesGrid() {
        gl()
        val w = 480
        val h = 272
        val pan = 9.0
        val period = 8_333_333L
        val prefs = PreferenceConfiguration().apply {
            upscalerEnabled = false
            frameGenMultiplier = 2
        }
        val stage = LinuxDelosOutput(prefs) {}
        val pictures = IntArray(5) { picture(w, h, it * pan) }
        val truth = picture(w, h, 3.5 * pan)
        val context = NativeVideoFrames.currentGlContext()
        try {
            // Refreshes ahead of the draws, so each draw has an estimate of its refresh (the HDR presenter's)
            val base = System.nanoTime() + 1_000_000_000L
            var before: LinuxDelosOutput.Output? = null
            for (k in 0 until 4) {
                before = assertNotNull(stage.render(pictures[k], w, h, false, w, h, k + 1L, context, k * 33_333_333L, base + k * 4 * period, period))
            }
            val slot = base + 16 * period
            val early = assertNotNull(stage.render(pictures[4], w, h, false, w, h, 5L, context, 4 * 33_333_333L, slot - period, period))
            assertEquals(LinuxGl.GL_NO_ERROR, LinuxGl.glGetError())
            // Nothing new on the early refresh; the window draws again for the slot
            assertEquals(before!!.version, early.version)
            assertEquals(slot - period + 1_000_000L, stage.nextDrawNanos())
            val anchor = assertNotNull(stage.render(pictures[4], w, h, false, w, h, 5L, context, 4 * 33_333_333L, slot, period))
            assertNotEquals(early.version, anchor.version)
            assertTrue(meanError(read(anchor.texture, w, h), read(truth, w, h), w, h) < meanError(read(pictures[4], w, h), read(truth, w, h), w, h) * 0.5)
            // The picture itself two refreshes after its anchor
            assertEquals(slot + period + 1_000_000L, stage.nextDrawNanos())
            val step = assertNotNull(stage.render(pictures[4], w, h, false, w, h, 5L, context, 4 * 33_333_333L, slot + 2 * period, period))
            assertEquals(read(pictures[4], w, h).toList(), read(step.texture, w, h).toList())
        } finally {
            stage.release()
            for (t in pictures + truth) LinuxGl.glDeleteTexture(t)
        }
    }

    /** A stream twice the window's size (1080p on the Steam Deck's 1280 × 800, scaled down): Tide works on, and shows, the window's size. */
    @Test fun aStreamLargerThanTheWindowRunsTideAtTheWindowsSize() {
        gl()
        val w = 480
        val h = 272
        val period = 8_333_333L
        val prefs = PreferenceConfiguration().apply {
            upscalerEnabled = false
            frameGenMultiplier = 2
        }
        val stage = LinuxDelosOutput(prefs) {}
        val pictures = IntArray(4) { picture(w * 2, h * 2, it * 18.0) }
        val context = NativeVideoFrames.currentGlContext()
        try {
            var present = 1_000_000_000L
            for (k in pictures.indices) {
                val output = assertNotNull(stage.render(pictures[k], w * 2, h * 2, false, w, h, k + 1L, context, k * 33_333_333L, present, period))
                assertEquals(LinuxGl.GL_NO_ERROR, LinuxGl.glGetError())
                assertEquals(w to h, output.width to output.height)
                assertNotEquals(pictures[k], output.texture)
                present += 4 * period
            }
        } finally {
            stage.release()
            for (t in pictures) LinuxGl.glDeleteTexture(t)
        }
    }

    @Test fun anHdrPanKeepsItsPqCodeValuesInTheHalfwayFrame() {
        gl()
        val w = 480
        val h = 272
        val pan = 9.0
        val period = 8_333_333L
        val prefs = PreferenceConfiguration().apply {
            upscalerEnabled = false
            frameGenMultiplier = 2
        }
        val stage = LinuxDelosOutput(prefs) {}
        // The HDR window's stream copy: RGBA16F, ten-bit PQ code values
        val pictures = IntArray(6) { picture(w, h, it * pan, pq = true) }
        val truths = IntArray(6) { if (it == 0) 0 else picture(w, h, (it - 0.5) * pan, pq = true) }
        val context = NativeVideoFrames.currentGlContext()
        try {
            var present = 1_000_000_000L
            for (k in pictures.indices) {
                val output = assertNotNull(stage.render(pictures[k], w, h, false, w, h, k + 1L, context, k * 33_333_333L, present, period,
                    tenBit = true, hdr = true))
                assertEquals(LinuxGl.GL_NO_ERROR, LinuxGl.glGetError())
                if (k >= 2) {
                    LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, output.texture)
                    // Tide's frames keep the picture's half floats (Tide.java's source format), never 8 bits
                    assertEquals(LinuxGl.GL_RGBA16F, LinuxGl.glGetTexLevelParameteri(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_TEXTURE_INTERNAL_FORMAT))
                    val got = readFloats(output.texture, w, h)
                    val want = readFloats(truths[k], w, h)
                    val held = readFloats(pictures[k], w, h)
                    val error = meanCodes(got, want, w, h)
                    val holding = meanCodes(held, want, w, h)
                    println("DELOS Tide HDR 30 fps pan on 120 Hz, picture $k: halfway frame ${"%.2f".format(error)} of 1023 PQ codes off " +
                        "(holding ${"%.2f".format(holding)})")
                    assertTrue(error < holding * 0.5, "picture $k: halfway frame $error, holding $holding")
                    assertTrue(got.all { it in -0.001f..1.001f }, "picture $k: a PQ code value left 0..1")
                    // The picture itself two refreshes later, exactly as it came
                    val step = assertNotNull(stage.render(pictures[k], w, h, false, w, h, k + 1L, context, k * 33_333_333L,
                        present + 2 * period, period, tenBit = true, hdr = true))
                    assertEquals(held.toList(), readFloats(step.texture, w, h).toList())
                }
                present += 4 * period
            }
        } finally {
            stage.release()
            for (t in pictures + truths) if (t != 0) LinuxGl.glDeleteTexture(t)
        }
    }

    @Test fun theRepeatTestOnTheDecodedFrameFindsAnExactRepeatAndANewPicture() {
        gl()
        val w = 480
        val h = 272
        val tide = LinuxTide(2)
        val first = picture(w, h, 0.0)
        val copy = picture(w, h, 0.0)
        val moved = picture(w, h, 9.0)
        try {
            assertEquals(LinuxTide.NEW_PICTURE, tide.classify(first))
            assertEquals(LinuxTide.NEW_PICTURE, tide.onRealFrame(LinuxTide.NEW_PICTURE, first, w, h, 0L, 16_666_667L))
            // The same picture decoded again (another texture): nothing to draw for it
            assertEquals(LinuxTide.REPEAT, tide.classify(copy))
            assertEquals(LinuxTide.NEW_PICTURE, tide.classify(moved))
            assertEquals(LinuxGl.GL_NO_ERROR, LinuxGl.glGetError())
        } finally {
            tide.close()
            for (t in intArrayOf(first, copy, moved)) LinuxGl.glDeleteTexture(t)
        }
    }

    @Test fun withSupersamplingTideWorksAtTheDisplaySizeAndARepeatKeepsThePicture() {
        gl()
        val prefs = PreferenceConfiguration().apply {
            upscalerEnabled = true
            upscalerMode = UpscalerMode.PEARL
            supersamplingLevel = 1
            frameGenMultiplier = 2
        }
        val stage = LinuxDelosOutput(prefs) {}
        stage.startStream(128, 72, 60, MoonBridge.VIDEO_FORMAT_H265)
        val period = 8_333_333L
        val pictures = IntArray(3) { picture(128, 72, it * 6.0) }
        val context = NativeVideoFrames.currentGlContext()
        try {
            var present = 1_000_000_000L
            var number = 1L
            for (k in pictures.indices) {
                // A 30 fps game in a 60 fps stream: each picture decoded twice, on a 120 Hz display
                for (copy in 0..1) {
                    val output = assertNotNull(stage.render(pictures[k], 128, 72, false, 128, 72, number, context,
                        (number - 1) * 16_666_667L, present, period))
                    assertEquals(LinuxGl.GL_NO_ERROR, LinuxGl.glGetError())
                    // Supersampled at 4/3 inside, but Tide's pictures and frames are the display's (shown unscaled)
                    assertEquals(128 to 72, output.width to output.height)
                    assertTrue(stage.isSupersamplingMode())
                    number++
                    present += 2 * period
                }
            }
            // A repeat after a Sharpness change is drawn again (an update of the newest picture), at the display's size
            stage.setUpscalingSharpness(100)
            val updated = assertNotNull(stage.render(pictures.last(), 128, 72, false, 128, 72, number, context,
                (number - 1) * 16_666_667L, present, period))
            assertEquals(128 to 72, updated.width to updated.height)
            assertTrue(stage.frameGenRunning, "frame generation stopped")
        } finally {
            stage.release()
            for (t in pictures) LinuxGl.glDeleteTexture(t)
        }
    }

    /** Mean |a − b| over the inner pixels' colour, in ten-bit code values. */
    private fun meanCodes(a: FloatArray, b: FloatArray, w: Int, h: Int): Double {
        var sum = 0.0
        var n = 0L
        for (y in 32 until h - 32) for (x in 32 until w - 32) for (c in 0 until 3) {
            val i = (y * w + x) * 4 + c
            sum += abs(a[i] - b[i]) * 1023.0
            n++
        }
        return sum / n
    }

    private fun readFloats(texture: Int, w: Int, h: Int): FloatArray {
        val framebuffer = LinuxGl.glGenFramebuffer()
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, framebuffer)
        LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, texture, 0)
        val out = FloatArray(w * h * 4)
        LinuxGl.glReadPixelsFloat(0, 0, w, h, LinuxGl.GL_RGBA, out)
        LinuxGl.glDeleteFramebuffer(framebuffer)
        return out
    }

    private fun meanError(a: ByteArray, b: ByteArray, w: Int, h: Int): Double {
        // Inner pixels: the picture's edges have no content to bring in
        var sum = 0L
        var n = 0L
        for (y in 32 until h - 32) for (x in 32 until w - 32) for (c in 0 until 3) {
            val i = (y * w + x) * 4 + c
            sum += abs((a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF))
            n++
        }
        return sum / n.toDouble()
    }

    private fun read(texture: Int, w: Int, h: Int): ByteArray {
        val framebuffer = LinuxGl.glGenFramebuffer()
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, framebuffer)
        LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, texture, 0)
        val out = ByteArray(w * h * 4)
        LinuxGl.glReadPixelsBytes(0, 0, w, h, LinuxGl.GL_RGBA, out)
        LinuxGl.glDeleteFramebuffer(framebuffer)
        return out
    }

    private fun readField(texture: Int, w: Int, h: Int): FloatArray {
        val framebuffer = LinuxGl.glGenFramebuffer()
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, framebuffer)
        LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, texture, 0)
        val pixels = FloatArray(w * h * 4)
        LinuxGl.glReadPixelsFloat(0, 0, w, h, LinuxGl.GL_RGBA, pixels)
        LinuxGl.glDeleteFramebuffer(framebuffer)
        return FloatArray(w * h * 2) { pixels[(it / 2) * 4 + it % 2] }
    }

    companion object {
        /** An R8 luma texture (rows from the first texture row). */
        internal fun luma(values: FloatArray, w: Int, h: Int): Int {
            val texture = LinuxGl.glGenTexture()
            LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, texture)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MIN_FILTER, LinuxGl.GL_LINEAR)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MAG_FILTER, LinuxGl.GL_LINEAR)
            LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_R8, w, h, LinuxGl.GL_RED, LinuxGl.GL_UNSIGNED_BYTE)
            LinuxGl.glTexSubImage2DFloat(LinuxGl.GL_TEXTURE_2D, 0, 0, 0, w, h, LinuxGl.GL_RED, values)
            return texture
        }

        /**
         * An RGBA8 picture of the scene moved right by [dx] picture px (the luma scene at twice its size, tinted); with [pq] an RGBA16F
         * picture of ten-bit PQ code values (an HDR stream's copy: 0.15-0.75, SDR white to 1000 nits).
         */
        internal fun picture(w: Int, h: Int, dx: Double, pq: Boolean = false): Int {
            val steps = if (pq) 1023f else 255f
            val data = FloatArray(w * h * 4)
            for (y in 0 until h) for (x in 0 until w) {
                val v = scene((x - dx) / 2.0, y / 2.0)
                val rgb = floatArrayOf(v, (v * 200f + 30f) / 255f, 1f - v)
                val i = (y * w + x) * 4
                for (c in 0 until 3) data[i + c] = Math.round((if (pq) 0.15f + 0.6f * rgb[c] else rgb[c]) * steps) / steps
                data[i + 3] = 1f
            }
            val texture = LinuxGl.glGenTexture()
            LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, texture)
            for ((name, value) in listOf(LinuxGl.GL_TEXTURE_MIN_FILTER to LinuxGl.GL_LINEAR, LinuxGl.GL_TEXTURE_MAG_FILTER to LinuxGl.GL_LINEAR,
                    LinuxGl.GL_TEXTURE_WRAP_S to LinuxGl.GL_CLAMP_TO_EDGE, LinuxGl.GL_TEXTURE_WRAP_T to LinuxGl.GL_CLAMP_TO_EDGE)) {
                LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, name, value)
            }
            if (pq) LinuxGl.glTexStorage2D(LinuxGl.GL_TEXTURE_2D, 1, LinuxGl.GL_RGBA16F, w, h)
            else LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGBA8, w, h, LinuxGl.GL_RGBA, LinuxGl.GL_UNSIGNED_BYTE)
            LinuxGl.glTexSubImage2DFloat(LinuxGl.GL_TEXTURE_2D, 0, 0, 0, w, h, LinuxGl.GL_RGBA, data)
            return texture
        }

        /** Smooth value noise at three scales (TideFlowTest's scene). */
        internal fun scene(x: Double, y: Double): Float =
            0.15f + 0.45f * noise(x, y, 9, 1) + 0.3f * noise(x, y, 4, 2) + 0.1f * noise(x, y, 23, 3)

        private fun noise(x: Double, y: Double, cell: Int, seed: Int): Float {
            val fx = x / cell
            val fy = y / cell
            val ix = floor(fx).toInt()
            val iy = floor(fy).toInt()
            var tx = fx - ix
            var ty = fy - iy
            tx = tx * tx * (3 - 2 * tx)
            ty = ty * ty * (3 - 2 * ty)
            return ((hash(ix, iy, seed) * (1 - tx) + hash(ix + 1, iy, seed) * tx) * (1 - ty) +
                (hash(ix, iy + 1, seed) * (1 - tx) + hash(ix + 1, iy + 1, seed) * tx) * ty).toFloat()
        }

        private fun hash(x: Int, y: Int, seed: Int): Double {
            var n = x * 374761393 + y * 668265263 + seed * 1442695041
            n = (n xor (n ushr 13)) * 1274126177
            n = n xor (n ushr 16)
            return (n and 1023) / 1023.0
        }
    }
}
