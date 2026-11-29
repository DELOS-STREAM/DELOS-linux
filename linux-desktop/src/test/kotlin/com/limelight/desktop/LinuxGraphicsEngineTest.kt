// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.*
import org.junit.Assert.*
import org.junit.Test

class LinuxGraphicsEngineTest {
    private val request = GraphicsRequest("h264", "high", 1920, 1080, 60)
    private val software = DecoderCapability(VideoDecoderBackend.SOFTWARE, setOf("h264", "hevc"), pixelFormats = setOf("bgra"), initialized = true)

    @Test fun ranksMeasuredCompatiblePathAheadWithoutGivingVulkanAnApiNameBonus() {
        val hw = DecoderCapability(VideoDecoderBackend.VAAPI, setOf("h264"), setOf("high"), setOf("nv12"), initialized = true)
        val options = LinuxGraphicsEngine.rank(request, listOf(software, hw), listOf(
            RendererCapability(VideoRendererBackend.VULKAN, setOf("nv12"), true, true, setOf(VideoDecoderBackend.VAAPI), measuredFps = 20.0),
            RendererCapability(VideoRendererBackend.OPENGL, setOf("nv12"), true, true, setOf(VideoDecoderBackend.VAAPI), measuredFps = 60.0),
        ))
        assertEquals(VideoRendererBackend.OPENGL, options.first().renderer.backend)
        assertEquals(VideoDecoderBackend.VAAPI, options.first().decoder.backend)
    }

    @Test fun rejectsUnsupportedCodecProfileResolutionAndUnstableRenderer() {
        val decoder = DecoderCapability(VideoDecoderBackend.VAAPI, setOf("h264"), setOf("baseline"), maxWidth = 1280)
        val renderer = RendererCapability(VideoRendererBackend.SDL_ACCELERATED, setOf("nv12"), true, true, stable = false)
        assertTrue(LinuxGraphicsEngine.rank(request, listOf(decoder), listOf(renderer)).isEmpty())
    }

    @Test fun avoidsCopiesOnlyForDeclaredInteropAndSoftwareToSoftware() {
        val hw = DecoderCapability(VideoDecoderBackend.VAAPI, setOf("h264"), pixelFormats = setOf("bgra"))
        val gl = RendererCapability(VideoRendererBackend.OPENGL, setOf("bgra"), true, true)
        val softwareRenderer = RendererCapability(VideoRendererBackend.SOFTWARE, setOf("bgra"), false, false)
        assertEquals(1, LinuxGraphicsEngine.rank(request, listOf(hw), listOf(gl)).single().estimatedCopies)
        assertEquals(0, LinuxGraphicsEngine.rank(request, listOf(software), listOf(softwareRenderer)).single().estimatedCopies)
    }

    @Test fun failureProgressesOnceAndNeverRepeatsAnAttemptedBackendPair() {
        val decoders = listOf(software)
        val renderers = listOf(
            RendererCapability(VideoRendererBackend.VULKAN, setOf("bgra"), true, true),
            RendererCapability(VideoRendererBackend.COMPOSE, setOf("bgra"), false, true),
        )
        val plan = LinuxGraphicsEngine.rank(request, decoders, renderers)
        val attempted = setOf(VideoDecoderBackend.SOFTWARE to VideoRendererBackend.VULKAN)
        assertEquals(VideoRendererBackend.COMPOSE, LinuxGraphicsEngine.nextUnattempted(plan, attempted)?.renderer?.backend)
        assertNull(LinuxGraphicsEngine.nextUnattempted(plan, plan.map { it.decoder.backend to it.renderer.backend }.toSet()))
    }

    @Test fun degradationRequiresThreeConsecutiveWindowsAndOnlyRecommendsSafeReselection() {
        assertFalse(LinuxGraphicsEngine.performanceRecommendation(60, listOf(20.0, 20.0), listOf(10.0, 10.0)))
        assertTrue(LinuxGraphicsEngine.performanceRecommendation(60, listOf(60.0, 20.0, 20.0, 20.0), listOf(5.0, 5.0, 5.0, 5.0)))
        assertTrue(LinuxGraphicsEngine.performanceRecommendation(60, listOf(60.0, 60.0, 60.0), listOf(60.0, 60.0, 60.0)))
    }

    @Test fun parsesRuntimeCodecProfilesSdlRenderersAndDisplayRefreshWithoutVendorAssumptions() {
        val inventory = NativeGraphicsProbe.parse("""
            software|codec=h264|profiles=baseline,high|pixel_formats=bgra
            decoder|codec=h264|api=cuda|profiles=high|pixel_formats=cuda|methods=0x2|max_resolution=unknown
            decoder|codec=hevc|api=vaapi|profiles=main|pixel_formats=vaapi|methods=0x2|max_resolution=unknown
            display|server=wayland|count=2|refresh_hz=60
            renderer|name=opengl|flags=0x6|formats=SDL_PIXELFORMAT_BGRA8888,SDL_PIXELFORMAT_NV12
        """.trimIndent())
        assertEquals("wayland", inventory.displayServer)
        assertEquals(60, inventory.refreshHz)
        assertTrue(inventory.decoders.any { it.backend == VideoDecoderBackend.NVDEC && "h264" in it.codecs })
        assertTrue(inventory.decoders.any { it.backend == VideoDecoderBackend.VAAPI && "hevc" in it.codecs })
        assertTrue(inventory.renderers.any { it.backend == VideoRendererBackend.OPENGL && it.accelerated && it.vsync && "nv12" in it.pixelFormats })
        assertTrue(inventory.renderers.any { it.backend == VideoRendererBackend.COMPOSE })
        assertTrue(inventory.decoders.filter { it.backend != VideoDecoderBackend.SOFTWARE }.all { !it.maxResolutionKnown })
    }
}
