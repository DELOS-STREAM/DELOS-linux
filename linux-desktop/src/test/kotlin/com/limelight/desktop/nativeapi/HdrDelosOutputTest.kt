// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.binding.video.LinuxDelosOutput
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.UpscalerMode
import org.junit.Assume.assumeTrue
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The DELOS output in an HDR stream's window (DELOS-linux#29), end to end without a window: a P010 BT.2020 PQ frame with a host's
 * HDR10 metadata goes through the HDR presenter's plain path and through the stream's very stage calls (the stream copy lent to the
 * bridge's own GL, DELOS Pearl there, the result lent back and drawn with the frame's colour) into BT.2020 PQ targets. The stage's
 * picture keeps the plain path's levels, ten-bit steps and range. Needs Linux with an X display, a Vulkan device and the presenter
 * library; elsewhere it is skipped.
 */
class HdrDelosOutputTest {
    @Test fun pearlInTheHdrWindowKeepsThePlainPathsPqLevels() {
        assumeTrue("Linux only", System.getProperty("os.name") == "Linux")
        assumeTrue("no X display for the stage's GL", System.getenv("DISPLAY") != null)
        assumeTrue("no HDR presenter library", NativeHdrPresentation.load())
        val prefs = PreferenceConfiguration().apply { upscalerEnabled = true; upscalerMode = UpscalerMode.PEARL; upscalerSharpness = 100 }
        val logged = mutableListOf<String>()
        val stage = LinuxDelosOutput(prefs) { logged += it }
        stage.startStream(WIDTH, HEIGHT, 60, MoonBridge.VIDEO_FORMAT_H265_MAIN10)
        val check = assertNotNull(NativeHdrPresentation.stageCheck(HdrDelosOutput(stage, null), WIDTH, HEIGHT,
            floatArrayOf(GREY, BRIGHT, RAMP_FROM, RAMP_TO), TARGET_WIDTH, TARGET_HEIGHT))
        println("DELOS output in the HDR window: ${check.result}|${check.report}")
        assumeTrue("no Vulkan device: ${check.report}", check.result != 0)
        assertEquals(1, check.result, "${check.report}; ${logged.joinToString("; ")}")
        assertEquals("Upscaled to: $TARGET_WIDTH × $TARGET_HEIGHT", stage.scaleDescription)
        // The flat patches: SDR white at 203 nits and 1000 nits as the plain path shows them (inner pixels, away from the edges)
        var greyOff = 0f
        var brightOff = 0f
        for (y in 16 until TARGET_HEIGHT / 2 - 16) for (x in 16 until TARGET_WIDTH / 2 - 16) for (c in 0 until 3) {
            greyOff = maxOf(greyOff, abs(value(check.staged, x, y, c) - value(check.plain, x, y, c)))
            val right = x + TARGET_WIDTH / 2
            brightOff = maxOf(brightOff, abs(value(check.staged, right, y, c) - value(check.plain, right, y, c)))
        }
        // The ramp keeps its ten-bit steps (8 bits would leave about 100 levels across it)
        val row = TARGET_HEIGHT * 3 / 4
        val stagedLevels = (0 until TARGET_WIDTH).map { Math.round(value(check.staged, it, row, 1) * 1023) }.toSet().size
        val plainLevels = (0 until TARGET_WIDTH).map { Math.round(value(check.plain, it, row, 1) * 1023) }.toSet().size
        println("DELOS output in the HDR window: 203 nits ${"%.2f".format(greyOff * 1023)}, 1000 nits ${"%.2f".format(brightOff * 1023)} " +
            "ten-bit codes from the plain path at most; ramp $stagedLevels ten-bit levels (plain $plainLevels); " +
            "plain 203 nits at ${"%.4f".format(value(check.plain, 40, 40, 1))}, 1000 nits at " +
            "${"%.4f".format(value(check.plain, TARGET_WIDTH - 40, 40, 1))}")
        assertTrue(abs(value(check.plain, 40, 40, 1) - GREY) < 0.004f, "the plain path's 203 nits: ${value(check.plain, 40, 40, 1)}")
        assertTrue(greyOff * 1023 <= 2f, "203 nits moved by ${greyOff * 1023} ten-bit codes")
        assertTrue(brightOff * 1023 <= 2f, "1000 nits moved by ${brightOff * 1023} ten-bit codes")
        assertTrue(stagedLevels >= plainLevels * 9 / 10, "the ramp has $stagedLevels ten-bit levels, the plain path $plainLevels")
    }

    private fun value(pixels: ShortArray, x: Int, y: Int, channel: Int): Float =
        (pixels[(y * TARGET_WIDTH + x) * 4 + channel].toInt() and 0xFFFF) / 65535f

    private companion object {
        const val WIDTH = 256
        const val HEIGHT = 144
        const val TARGET_WIDTH = 384
        const val TARGET_HEIGHT = 216
        /** PQ code values of 203 nits (BT.2408 SDR white) and 1000 nits, and the ramp's ends. */
        const val GREY = 0.5806f
        const val BRIGHT = 0.7518f
        const val RAMP_FROM = 0.3f
        const val RAMP_TO = 0.7f
    }
}
