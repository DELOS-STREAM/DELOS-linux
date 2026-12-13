// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import com.limelight.nvstream.jni.MoonBridge
import com.limelight.desktop.nativeapi.LinuxGl
import com.limelight.desktop.nativeapi.NativeVideoFrames
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.UpscalerMode
import org.junit.Assume.assumeTrue
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * DELOS Pearl and Sharpen only on the desktop's GL (the kind of context the DELOS window draws with, offscreen) against their CPU
 * references, PearlFilter and SharpenOnly, which Android's tests hold to the PyTorch Pearl, and against the PyTorch Pearl's own golden
 * pictures of Nacre and gq1 (NacreNetTest's): `tools/pearl/check_glsl.py`'s check,
 * on Linux with the app's own passes and storage (RGBA8 stream pictures, RGB10_A2 deblock mix, half-float net textures).
 * Needs Linux with an X display; elsewhere the tests are skipped.
 */
class LinuxPearlGlTest {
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

    @Test fun pearlOnTheDesktopGlFollowsTheCpuReference() {
        gl()
        val net = LinuxPearl.load(LinuxPearlNetSwitch.NACRE)
        val pearl = LinuxPearl(false)
        try {
            for ((size, sharpness) in listOf(intArrayOf(256, 144, 384, 216) to 0f, intArrayOf(256, 144, 512, 288) to 1f)) {
                val (w, h, ow, oh) = size
                val stream = synthetic(w, h)
                for (bpp in floatArrayOf(0.01f, 0.16f, 0.3f)) {
                    val qn = PearlQuality.normalised(bpp)
                    val expected = PearlFilter.run(stream, ow, oh, sharpness, net.strength(h, oh), net, false, qn)
                    for (upsideDown in listOf(false, true)) {
                        val got = runPearl(pearl, stream, ow, oh, sharpness, qn, upsideDown)
                        val (mean, max) = difference(expected, got)
                        val case = "${w}x$h -> ${ow}x$oh S${(sharpness * 100).toInt()} $bpp bpp${if (upsideDown) " upside down" else ""}"
                        println("DELOS Pearl GL vs CPU $case: mean ${"%.3f".format(mean * 255)} max ${"%.2f".format(max * 255)} code values")
                        // The app's storage rounds the stream-size pictures to 8 bits and the net to half floats: a quarter code value on
                        // average (0.24-0.26 measured on the Steam Deck), up to 9-13 code values at single edge pixels
                        assertTrue(mean * 255 < 0.6f, "$case: mean difference ${mean * 255} code values")
                        assertTrue(max * 255 < 16f, "$case: largest difference ${max * 255} code values")
                    }
                }
            }
        } finally {
            pearl.release()
        }
    }

    @Test fun sharpenOnlyAtTheStreamSizeFollowsTheCpuReference() {
        gl()
        val prefs = PreferenceConfiguration().apply {
            upscalerEnabled = true
            upscalerMode = UpscalerMode.SHARPEN_ONLY
            upscalerSharpness = 100
        }
        val stage = LinuxDelosOutput(prefs) {}
        val stream = synthetic(96, 64)
        val source = upload(stream, false)
        try {
            val output = assertNotNull(stage.render(source, 96, 64, false, 192, 128, 1L, NativeVideoFrames.currentGlContext()))
            // Sharpen only never scales: the stream's size, the window resamples it
            assertEquals(96 to 64, output.width to output.height)
            val got = read(output.texture, 96, 64)
            // Settings Sharpness 100 draws Sharpen only at 100 % (50 + 100 / 2)
            val strength = LinuxDelosOutput.effectiveSharpness(true, UpscalerMode.SHARPEN_ONLY, 100) / 100f
            var max = 0f
            for (c in 0 until 3) for (y in 0 until 64) for (x in 0 until 96) {
                val expected = SharpenOnly.channel(stream.at(c, x, y), stream.at(c, x, y - 1), stream.at(c, x - 1, y), stream.at(c, x + 1, y),
                    stream.at(c, x, y + 1), strength)
                max = maxOf(max, abs(expected - got.at(c, x, y)))
            }
            assertTrue(max * 255 <= 1.01f, "Sharpen only differs by ${max * 255} code values")
            assertEquals(UpscalerStatus.ON, stage.upscalingStatus)
            assertEquals("Sharpen only: 192 × 128", stage.scaleDescription)
        } finally {
            stage.release()
            LinuxGl.glDeleteTexture(source)
        }
    }

    @Test fun pearlUpscalesToThePlannedSizeAndSupersamplesANativePicture() {
        gl()
        val prefs = PreferenceConfiguration().apply { upscalerEnabled = true; upscalerMode = UpscalerMode.PEARL; supersamplingLevel = 1 }
        val stage = LinuxDelosOutput(prefs) {}
        stage.startStream(128, 72, 60, MoonBridge.VIDEO_FORMAT_H265)
        val source = upload(synthetic(128, 72), false)
        try {
            val context = NativeVideoFrames.currentGlContext()
            val upscaled = assertNotNull(stage.render(source, 128, 72, false, 256, 144, 1L, context))
            assertEquals(256 to 144, upscaled.width to upscaled.height)
            assertEquals("Upscaled to: 256 × 144", stage.scaleDescription)
            // Shown at its own size: supersampled at 4/3 (DelosOutputDimensions), the window's draw is the downscale
            val native = assertNotNull(stage.render(source, 128, 72, false, 128, 72, 2L, context))
            assertEquals(170 to 96, native.width to native.height)
            assertTrue(stage.isSupersamplingMode())
            // The same picture at the same place is not drawn again
            assertEquals(native, stage.render(source, 128, 72, false, 128, 72, 2L, context))
        } finally {
            stage.release()
            LinuxGl.glDeleteTexture(source)
        }
    }

    @Test fun pearlOnTenBitPqFollowsTheCpuReference() {
        gl()
        val net = LinuxPearl.load(LinuxPearlNetSwitch.NACRE)
        // The HDR window's stream copy: RGBA16F with ten-bit PQ code values, Pearl's pictures in half floats (Pearl.java's tenBit)
        val pearl = LinuxPearl(true)
        try {
            for ((size, sharpness) in listOf(intArrayOf(256, 144, 384, 216) to 0f, intArrayOf(256, 144, 512, 288) to 1f)) {
                val (w, h, ow, oh) = size
                val stream = synthetic(w, h, pq = true)
                for (bpp in floatArrayOf(0.01f, 0.16f)) {
                    val qn = PearlQuality.normalised(bpp)
                    val expected = PearlFilter.run(stream, ow, oh, sharpness, net.strength(h, oh), net, true, qn)
                    val got = runPearl(pearl, stream, ow, oh, sharpness, qn, false, tenBit = true)
                    val (mean, max) = difference(expected, got)
                    // Values more than 16 ten-bit codes (4 of 255) off: single pixels, as the SDR case's largest differences are
                    val outliers = (0 until 3).sumOf { c -> expected.planes[c].indices.count { abs(expected.planes[c][it] - got.planes[c][it]) * 1023 > 16f } }
                    val share = outliers.toFloat() / (3 * expected.planes[0].size)
                    val case = "${w}x$h -> ${ow}x$oh S${(sharpness * 100).toInt()} $bpp bpp PQ"
                    println("DELOS Pearl GL vs CPU $case: mean ${"%.3f".format(mean * 1023)} max ${"%.2f".format(max * 1023)} ten-bit codes, " +
                        "${"%.3f".format(share * 100)} % over 16")
                    // Half floats instead of 8 bits: on average under one ten-bit code (half the SDR case's 8-bit rounding, 0.48-0.57
                    // measured on the Steam Deck); single pixels up to 85 ten-bit codes off there (0.083; SDR 0.055), 0.09-0.15 % over 16
                    assertTrue(mean * 1023 < 1f, "$case: mean difference ${mean * 1023} ten-bit codes")
                    assertTrue(share < 0.005f, "$case: ${share * 100} % of the values more than 16 ten-bit codes off")
                    assertTrue(max * 1023 < 128f, "$case: largest difference ${max * 1023} ten-bit codes")
                    assertTrue(got.planes.all { plane -> plane.all { it in -0.001f..1.001f } }, "$case: a PQ code value left 0..1")
                }
            }
        } finally {
            pearl.release()
        }
    }

    @Test fun theHdrStageKeepsPqLevelsAndTenBitSteps() {
        gl()
        val prefs = PreferenceConfiguration().apply { upscalerEnabled = true; upscalerMode = UpscalerMode.PEARL; upscalerSharpness = 100 }
        val stage = LinuxDelosOutput(prefs) {}
        stage.startStream(256, 144, 60, MoonBridge.VIDEO_FORMAT_H265_MAIN10)
        // SDR white at 203 nits and 1000 nits (BT.2408), and below them a ramp over 409 ten-bit codes
        val grey = Math.round(PQ_203_NITS * 1023) / 1023f
        val bright = Math.round(PQ_1000_NITS * 1023) / 1023f
        val picture = PearlFilter.Picture(256, 144)
        for (y in 0 until 144) for (x in 0 until 256) for (c in 0 until 3) {
            picture.set(c, x, y, if (y < 72) (if (x < 128) grey else bright) else Math.round((0.3f + 0.4f * x / 255f) * 1023) / 1023f)
        }
        val source = upload(picture, false, tenBit = true)
        try {
            val output = assertNotNull(stage.render(source, 256, 144, false, 384, 216, 1L, NativeVideoFrames.currentGlContext(),
                tenBit = true, hdr = true))
            assertEquals(384 to 216, output.width to output.height)
            LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, output.texture)
            assertEquals(LinuxGl.GL_RGBA16F, LinuxGl.glGetTexLevelParameteri(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_TEXTURE_INTERNAL_FORMAT))
            val got = read(output.texture, 384, 216)
            // The flat patches keep their level (inner pixels: no edge within Pearl's reach)
            var greyOff = 0f
            var brightOff = 0f
            for (y in 16 until 92) for (x in 16 until 176) for (c in 0 until 3) {
                greyOff = maxOf(greyOff, abs(got.at(c, x, y) - grey))
                brightOff = maxOf(brightOff, abs(got.at(c, x + 192, y) - bright))
            }
            // The ramp keeps ten-bit steps: as many distinct ten-bit levels across it as the stream has (8 bits would leave 102)
            val row = 162
            val levels = (0 until 384).map { Math.round(got.at(1, it, row) * 1023) }.toSet().size
            val streamLevels = (0 until 256).map { Math.round(picture.at(1, it, 108) * 1023) }.toSet().size
            println("DELOS Pearl HDR stage: 203 nits ${"%.2f".format(greyOff * 1023)}, 1000 nits ${"%.2f".format(brightOff * 1023)} " +
                "ten-bit codes off at most; ramp $levels ten-bit levels (stream $streamLevels)")
            assertTrue(greyOff * 1023 <= 1.5f, "203 nits moved by ${greyOff * 1023} ten-bit codes")
            assertTrue(brightOff * 1023 <= 1.5f, "1000 nits moved by ${brightOff * 1023} ten-bit codes")
            assertTrue(levels >= streamLevels * 9 / 10, "the ramp has $levels ten-bit levels, the stream $streamLevels")
            assertTrue(got.planes.all { plane -> plane.all { it in -0.001f..1.001f } }, "a PQ code value left 0..1")
        } finally {
            stage.release()
            LinuxGl.glDeleteTexture(source)
        }
    }

    /**
     * check_glsl.py's steps check on the desktop's GL: three pictures in a row (a picture; the same with its right half moved 3 px
     * right, which DELOS Tide's motion field says; a refinement of that one, Tide's same picture) with the stream's quantiser and Tide
     * on, so the CDEF smoothing, the still blend and the detail carry all run, against PearlSteps.frame (the CPU reference, which
     * PearlStepsTest holds to the PyTorch steps within 2e-6), SDR and HDR, upright and upside down, with the app's storage.
     */
    @Test fun pearlsStepsOnTheDesktopGlFollowTheCpuReference() {
        gl()
        val net = LinuxPearl.load(LinuxPearlNetSwitch.NACRE)
        val w = 256
        val h = 144
        val ow = 384
        val oh = 216
        val qn = PearlQuality.normalised(0.16f)
        val strength = net.strength(h, oh)
        for ((hdr, sharpness) in listOf(false to 0f, true to 1f)) {
            val a = synthetic(w, h, pq = hdr)
            val b = PearlFilter.Picture(w, h)
            for (c in 0 until 3) for (y in 0 until h) for (x in 0 until w) b.set(c, x, y, a.at(c, if (x >= w / 2) x - 3 else x, y))
            val random = java.util.Random(7)
            val steps = if (hdr) 1023.0 else 255.0
            val c = PearlFilter.Picture(w, h)
            for (ch in 0 until 3) for (y in 0 until h) for (x in 0 until w) {
                val v = (b.at(ch, x, y) + random.nextGaussian() / steps).coerceIn(0.0, 1.0)
                c.set(ch, x, y, (Math.round(v * steps) / steps).toFloat())
            }
            // The right half's content was 3 px to the left: per pixel for the reference, per 8 x 8 cell in the field
            val vx = IntArray(w * h) { if (it % w >= w / 2) -3 else 0 }
            val none = IntArray(w * h)
            for (upsideDown in listOf(false, true)) {
                val pearl = LinuxPearl(hdr)
                val field = motionField(w / 8, h / 8)
                val history = PearlSteps.History()
                try {
                    for ((k, picture) in listOf(a to 20f, b to 28f, c to 14f).withIndex()) {
                        val (stream, qstep) = picture
                        val frame = LinuxPearl.Frame().apply {
                            meanQstep = 20f
                            this.qstep = qstep
                            tide = true
                            samePicture = k == 2
                            if (k == 1) {
                                motion = field
                                motionScaleX = 1f
                                motionScaleY = 1f
                            }
                        }
                        val expected = PearlSteps.frame(stream, ow, oh, sharpness, strength, net, hdr, qn, 20f, qstep, history,
                            if (k == 0) null else if (k == 1) vx else none, if (k == 0) null else none, k, PearlSteps.Tuning())
                        val got = runPearl(pearl, stream, ow, oh, sharpness, qn, upsideDown, tenBit = hdr, frame = frame)
                        val (mean, max) = difference(expected, got)
                        val (stepsMean, _) = difference(expected, PearlFilter.run(stream, ow, oh, sharpness, strength, net, hdr, qn))
                        val codes = if (hdr) 1023 else 255
                        val case = "${if (hdr) "HDR S100" else "SDR"} picture $k${if (upsideDown) " upside down" else ""}"
                        println("DELOS Pearl steps GL vs CPU $case: mean ${"%.3f".format(mean * codes)} max ${"%.2f".format(max * codes)} " +
                            "${if (hdr) "ten-bit codes" else "code values"} (the steps changed it by ${"%.3f".format(stepsMean * codes)} on average)")
                        if (k > 0) assertTrue(stepsMean * codes > 0.2f, "$case: the steps did not run")
                        if (hdr) {
                            // As pearlOnTenBitPqFollowsTheCpuReference: half floats, single edge pixels further off
                            assertTrue(mean * 1023 < 1f, "$case: mean difference ${mean * 1023} ten-bit codes")
                            assertTrue(max * 1023 < 128f, "$case: largest difference ${max * 1023} ten-bit codes")
                        } else {
                            // The app's storage against the float reference: Android's check measured 0.40-0.65 code values on average
                            assertTrue(mean * 255 < 1f, "$case: mean difference ${mean * 255} code values")
                            assertTrue(max * 255 < 20f, "$case: largest difference ${max * 255} code values")
                        }
                    }
                } finally {
                    pearl.release()
                    LinuxGl.glDeleteTexture(field)
                }
            }
        }
    }

    /** DELOS Tide's field as the carry reads it: [cw] × [ch] cells, x −3 in the right half, y 0 (the same either way up). */
    private fun motionField(cw: Int, ch: Int): Int {
        val data = FloatArray(cw * ch * 4)
        for (y in 0 until ch) for (x in 0 until cw) if (x >= cw / 2) data[(y * cw + x) * 4] = -3f
        val texture = LinuxGl.glGenTexture()
        LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, texture)
        LinuxGl.glTexStorage2D(LinuxGl.GL_TEXTURE_2D, 1, LinuxGl.GL_RGBA16F, cw, ch)
        LinuxGl.glTexSubImage2DFloat(LinuxGl.GL_TEXTURE_2D, 0, 0, 0, cw, ch, LinuxGl.GL_RGBA, data)
        return texture
    }

    /**
     * NacreNetTest's golden pictures on the desktop's GL: the PyTorch Pearl (export_weights.py through pearlnet.py) with Nacre at each
     * case's bit rate, scale and output height (the output-height input folded into layer 1's bias from Pearl's own output height), and
     * gq1, the debug comparison switch's old net, against its own; the net at full strength as the PyTorch Pearl runs it.
     */
    @Test fun pearlOnTheDesktopGlFollowsThePyTorchGoldenPictures() {
        gl()
        val nets = listOf(LinuxPearl.load(LinuxPearlNetSwitch.NACRE) to "nacre_golden.json",
            NacreNet.parse(java.io.File("../app/src/debug/assets/" + NacreNet.FAITHFUL_WEIGHTS).readText()) to "nacre_faithful_golden.json",
            NacreNet.parse(java.io.File("../app/src/debug/assets/" + NacreNet.OLD_WEIGHTS).readText()) to "pearl_gq1_golden.json")
        for ((net, file) in nets) {
            val golden = com.google.gson.Gson().fromJson(java.io.File("../app/src/test/resources/$file").readText(), Golden::class.java)
            assertEquals(net.name, golden.net)
            for (c in golden.cases) {
                val stream = PearlFilter.Picture(c.width, c.height)
                for (i in 0 until c.width * c.height) for (ch in 0 until 3) stream.planes[ch][i] = c.input[i * 3 + ch] / 255f
                val expected = PearlFilter.Picture(c.outWidth, c.outHeight)
                for (i in 0 until c.outWidth * c.outHeight) for (ch in 0 until 3) expected.planes[ch][i] = c.output[i * 3 + ch]
                for (tenBit in listOf(false, true)) {
                    val pearl = LinuxPearl(tenBit, net)
                    try {
                        val source = upload(stream, false, tenBit)
                        val target = LinuxGl.glGenTexture()
                        LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, target)
                        LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGBA32F, c.outWidth, c.outHeight, LinuxGl.GL_RGBA, LinuxGl.GL_FLOAT)
                        val framebuffer = LinuxGl.glGenFramebuffer()
                        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, framebuffer)
                        LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, target, 0)
                        pearl.render(source, c.width, c.height, false, framebuffer, c.outWidth, c.outHeight, c.sharpness, 1f, c.hdr,
                            NacreNet.qn(c.bpp), LinuxPearl.Frame())
                        assertEquals(LinuxGl.GL_NO_ERROR, LinuxGl.glGetError())
                        val got = read(target, c.outWidth, c.outHeight)
                        LinuxGl.glDeleteFramebuffer(framebuffer)
                        LinuxGl.glDeleteTexture(target)
                        LinuxGl.glDeleteTexture(source)
                        val (mean, max) = difference(expected, got)
                        val case = "${golden.net} ${c.name}${if (tenBit) " ten-bit" else ""}"
                        println("DELOS Pearl GL vs PyTorch $case: mean ${"%.3f".format(mean * 255)} max ${"%.2f".format(max * 255)} code values")
                        // The app's storage (8-bit or half-float stream pictures, half-float net) against PyTorch's float picture, as
                        // against the CPU reference above
                        assertTrue(mean * 255 < 0.6f, "$case: mean difference ${mean * 255} code values")
                        assertTrue(max * 255 < 16f, "$case: largest difference ${max * 255} code values")
                    } finally {
                        pearl.release()
                    }
                }
            }
        }
    }

    // NacreNetTest's golden file: the PyTorch Pearl's pictures (interleaved RGB; the input in 8-bit code values)
    private class Golden(val net: String, val cases: Array<GoldenCase>)
    private class GoldenCase(val name: String, val width: Int, val height: Int, val outWidth: Int, val outHeight: Int, val hdr: Boolean,
                             val sharpness: Float, val bpp: Float, val input: IntArray, val output: FloatArray)

    // ---- helpers ----

    /**
     * Pearl into an RGBA32F target of [ow] × [oh], read back top row first; [upsideDown] stores the stream's top row last. [tenBit]:
     * the stream is an RGBA16F picture of PQ code values (HDR video).
     */
    private fun runPearl(pearl: LinuxPearl, stream: PearlFilter.Picture, ow: Int, oh: Int, sharpness: Float, qn: Float,
                         upsideDown: Boolean, tenBit: Boolean = false, frame: LinuxPearl.Frame = LinuxPearl.Frame()): PearlFilter.Picture {
        val source = upload(stream, upsideDown, tenBit)
        val target = LinuxGl.glGenTexture()
        LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, target)
        LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGBA32F, ow, oh, LinuxGl.GL_RGBA, LinuxGl.GL_FLOAT)
        val framebuffer = LinuxGl.glGenFramebuffer()
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, framebuffer)
        LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, target, 0)
        try {
            pearl.render(source, stream.width, stream.height, upsideDown, framebuffer, ow, oh, sharpness,
                pearl.strength(stream.height, oh), tenBit, qn, frame)
            assertEquals(LinuxGl.GL_NO_ERROR, LinuxGl.glGetError())
            val out = read(target, ow, oh)
            return if (upsideDown) flipped(out) else out
        } finally {
            LinuxGl.glDeleteFramebuffer(framebuffer)
            LinuxGl.glDeleteTexture(target)
            LinuxGl.glDeleteTexture(source)
        }
    }

    /** An RGBA8 texture of [picture] (as a GPU slot is), RGBA16F when [tenBit], its first row the picture's top unless [upsideDown]. */
    private fun upload(picture: PearlFilter.Picture, upsideDown: Boolean, tenBit: Boolean = false): Int {
        val w = picture.width
        val h = picture.height
        val data = FloatArray(w * h * 4)
        for (y in 0 until h) for (x in 0 until w) {
            val row = if (upsideDown) h - 1 - y else y
            for (c in 0 until 3) data[(row * w + x) * 4 + c] = picture.at(c, x, y)
            data[(row * w + x) * 4 + 3] = 1f
        }
        val texture = LinuxGl.glGenTexture()
        LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, texture)
        for ((name, value) in listOf(LinuxGl.GL_TEXTURE_MIN_FILTER to LinuxGl.GL_LINEAR, LinuxGl.GL_TEXTURE_MAG_FILTER to LinuxGl.GL_LINEAR,
                LinuxGl.GL_TEXTURE_WRAP_S to LinuxGl.GL_CLAMP_TO_EDGE, LinuxGl.GL_TEXTURE_WRAP_T to LinuxGl.GL_CLAMP_TO_EDGE)) {
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, name, value)
        }
        if (tenBit) LinuxGl.glTexStorage2D(LinuxGl.GL_TEXTURE_2D, 1, LinuxGl.GL_RGBA16F, w, h)
        else LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGBA8, w, h, LinuxGl.GL_RGBA, LinuxGl.GL_UNSIGNED_BYTE)
        LinuxGl.glTexSubImage2DFloat(LinuxGl.GL_TEXTURE_2D, 0, 0, 0, w, h, LinuxGl.GL_RGBA, data)
        return texture
    }

    private fun read(texture: Int, w: Int, h: Int): PearlFilter.Picture {
        val framebuffer = LinuxGl.glGenFramebuffer()
        LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, framebuffer)
        LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, texture, 0)
        val pixels = FloatArray(w * h * 4)
        LinuxGl.glReadPixelsFloat(0, 0, w, h, LinuxGl.GL_RGBA, pixels)
        LinuxGl.glDeleteFramebuffer(framebuffer)
        val picture = PearlFilter.Picture(w, h)
        for (y in 0 until h) for (x in 0 until w) for (c in 0 until 3) picture.set(c, x, y, pixels[(y * w + x) * 4 + c])
        return picture
    }

    private fun flipped(picture: PearlFilter.Picture): PearlFilter.Picture {
        val out = PearlFilter.Picture(picture.width, picture.height)
        for (y in 0 until picture.height) for (x in 0 until picture.width) for (c in 0 until 3) {
            out.set(c, x, y, picture.at(c, x, picture.height - 1 - y))
        }
        return out
    }

    /** Mean and largest |a − b| over every channel and pixel. */
    private fun difference(a: PearlFilter.Picture, b: PearlFilter.Picture): Pair<Float, Float> {
        var sum = 0.0
        var max = 0f
        for (c in 0 until 3) for (i in a.planes[c].indices) {
            val d = abs(a.planes[c][i] - b.planes[c][i])
            sum += d
            max = maxOf(max, d)
        }
        return (sum / (3.0 * a.planes[0].size)).toFloat() to max
    }

    private companion object {
        /** PQ code values of 203 nits (BT.2408 SDR white) and 1000 nits. */
        const val PQ_203_NITS = 0.5806f
        const val PQ_1000_NITS = 0.7518f

        /**
         * check_glsl.py's synthetic picture: a soft pattern with an 8 px chequer of 0.08 (the decoder's block grid), a dark box with a
         * hard border and a little noise, in 8-bit steps; with [pq] the same pattern as ten-bit PQ code values (0.1 to 0.8).
         */
        fun synthetic(w: Int, h: Int, seed: Long = 116, pq: Boolean = false): PearlFilter.Picture {
            val random = java.util.Random(seed)
            val picture = PearlFilter.Picture(w, h)
            val steps = if (pq) 1023.0 else 255.0
            for (y in 0 until h) for (x in 0 until w) {
                var base = 0.45 + 0.2 * sin(x / 7.0) * cos(y / 11.0) + 0.08 * ((x / 8 + y / 8) % 2)
                if (x > w / 2.0 && y < h / 3.0) base = 0.05
                val rgb = doubleArrayOf(base, base * 0.9 + 0.05, base * 0.8)
                for (c in 0 until 3) {
                    var value = (rgb[c] + random.nextGaussian() * 2 / 255).coerceIn(0.0, 1.0)
                    if (pq) value = 0.1 + 0.7 * value
                    picture.set(c, x, y, (Math.round(value * steps) / steps).toFloat())
                }
            }
            return picture
        }
    }
}
