// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.NativeMoonlightCore
import com.limelight.nvstream.jni.MoonBridge
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * PyroWave's decoder on this computer (pyrowave_video.h): a synthetic picture encoded by the vendored encoder, cut into packets as the
 * host sends them, decoded on the GPU into the RGB slots the window's GL reads and through the CPU planes, against the source. Skipped
 * without the native bridge or a Vulkan device that decodes PyroWave.
 */
class PyroWaveSmokeTest {
    private fun smoke(width: Int, height: Int, chroma444: Boolean): String {
        assumeTrue(System.getProperty("os.name") == "Linux" && NativeMoonlightCore.load())
        val result = NativeMoonlightCore.pyroWaveSmoke(width, height, chroma444)
        println("[PyroWave smoke] $result")
        assumeTrue(result, !result.startsWith("SKIP"))
        return result
    }

    @Test fun a420StreamDecodesToTheSourcePicture() {
        val result = smoke(1280, 720, chroma444 = false)
        assertTrue(result.startsWith("PASS"), result)
    }

    @Test fun a444StreamDecodesToTheSourcePicture() {
        val result = smoke(640, 360, chroma444 = true)
        assertTrue(result.startsWith("PASS"), result)
    }

    @Test fun theWindowsGlReadsPyroWavesVulkanImages() {
        smoke(64, 64, chroma444 = false)
        assumeTrue("no X display for an offscreen GL", com.limelight.desktop.nativeapi.NativeVideoFrames.makeOffscreenGlCurrent())
        try {
            val result = com.limelight.desktop.nativeapi.NativeVideoFrames.pyroWaveImportSmoke(256, 144)
            assertTrue(result > 0, "PyroWave's import check in the window's kind of GL returned $result")
        } finally {
            com.limelight.desktop.nativeapi.NativeVideoFrames.releaseOffscreenGl()
        }
    }

    @Test fun pyroWaveIsOfferedExactlyWhereItDecodesItsHdr10In420Only() {
        assumeTrue(System.getProperty("os.name") == "Linux" && NativeMoonlightCore.load())
        val decodes = NativeMoonlightCore.pyroWaveSmoke(64, 64, false).startsWith("PASS")
        assertEquals(decodes, NativeMoonlightCore.canDecode(MoonBridge.VIDEO_FORMAT_PYROWAVE))
        // HDR10 (16-bit planes into the HDR stream window) wherever 4:2:0 decodes; never 4:4:4 HDR10, as Android's PyroWaveFormats
        assertEquals(decodes, NativeMoonlightCore.canDecode(MoonBridge.VIDEO_FORMAT_PYROWAVE_HDR10))
        assertEquals(false, NativeMoonlightCore.canDecode(MoonBridge.VIDEO_FORMAT_PYROWAVE_HDR10_444))
    }
}
