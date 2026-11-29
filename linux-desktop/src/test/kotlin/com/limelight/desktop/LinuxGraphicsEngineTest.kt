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
            renderer|name=opengl|flags=0x6|formats=SDL_PIXELFORMAT_BGRA8888,SDL_PIXELFORMAT_NV12|initialized=true|benchmark_fps=60|jitter_ms=1.2|upload_ms=2.3|present_ms=3.4|latency_ms=8.0|cpu_percent=30|vsync_active=true|missed_deadlines=0|stable=true
        """.trimIndent())
        assertEquals("wayland", inventory.displayServer)
        assertEquals(60, inventory.refreshHz)
        assertTrue(inventory.decoders.any { it.backend == VideoDecoderBackend.NVDEC && "h264" in it.codecs })
        assertTrue(inventory.decoders.any { it.backend == VideoDecoderBackend.VAAPI && "hevc" in it.codecs })
        assertTrue(inventory.renderers.any { it.backend == VideoRendererBackend.OPENGL && it.accelerated && it.vsync && "nv12" in it.pixelFormats })
        val gl = inventory.renderers.single { it.backend == VideoRendererBackend.OPENGL }
        assertEquals(CapabilityStage.BENCHMARKED, gl.stage)
        assertEquals(60.0, gl.measurement?.fps ?: 0.0, 0.0)
        assertEquals(2.3, gl.measurement?.textureUploadMs ?: 0.0, 0.0)
        assertEquals(true, gl.measurement?.vsyncActive)
        assertTrue(inventory.renderers.any { it.backend == VideoRendererBackend.COMPOSE })
        assertTrue(inventory.decoders.filter { it.backend != VideoDecoderBackend.SOFTWARE }.all { !it.maxResolutionKnown })
    }

    @Test fun parsesNative0xHardwareDeviceMethodsInsteadOfDroppingAdvertisedDecoder() {
        val inventory = NativeGraphicsProbe.parse("""
            decoder|codec=h264|api=vaapi|profiles=high|pixel_formats=vaapi|device_available=true|methods=0x2|max_resolution=unknown
            hardware_device_apis|vaapi,cuda
            renderer|name=opengl|flags=0x6|formats=SDL_PIXELFORMAT_BGRA8888
        """.trimIndent())
        val vaapi = inventory.decoders.single { it.backend == VideoDecoderBackend.VAAPI }
        assertTrue("FFmpeg's 0x-prefixed HW_DEVICE_CTX method must be parsed", vaapi.advertised)
        assertTrue(vaapi.compiledIn)
        assertTrue(vaapi.apiAvailable == true)
        assertTrue(vaapi.deviceAvailable == true)
        assertEquals(CapabilityStage.DEVICE_AVAILABLE, vaapi.stage)
        assertTrue("Hardware candidates must remain in the compatible plan", NativeGraphicsProbe.plan(inventory, request).any { it.decoder.backend == VideoDecoderBackend.VAAPI })
    }

    @Test fun createsTransferAndConversionRoutesForHardwareSurfaceToYuvAndBgra() {
        val hw = DecoderCapability(
            VideoDecoderBackend.VAAPI, setOf("h264"), setOf("high"), hardwareSurfaceFormats = setOf("vaapi"),
            deviceAvailable = true, stage = CapabilityStage.DEVICE_AVAILABLE,
            transferFormats = setOf("nv12", "yuv420p", "bgra"),
        )
        val renderers = listOf(
            RendererCapability(VideoRendererBackend.OPENGL, setOf("nv12"), true, true),
            RendererCapability(VideoRendererBackend.SDL_ACCELERATED, setOf("yuv420p"), true, true),
            RendererCapability(VideoRendererBackend.COMPOSE, setOf("bgra"), false, true),
        )
        val plan = LinuxGraphicsEngine.rank(request, listOf(hw), renderers)
        assertTrue(plan.any { it.conversionPath.contains("copy:hardware-surface->nv12") })
        assertTrue(plan.any { it.conversionPath.contains("copy:hardware-surface->yuv420p") })
        assertTrue(plan.any { it.conversionPath.any { step -> step.startsWith("route:hardware-surface->bgra") } })
    }

    @Test fun measuredThroughputAndLatencyOutrankCopyEstimatesAndSoftwareDoesNotWinByZeroCopies() {
        val hw = DecoderCapability(VideoDecoderBackend.VAAPI, setOf("h264"), setOf("high"),
            hardwareSurfaceFormats = setOf("vaapi"), deviceAvailable = true, stage = CapabilityStage.DEVICE_AVAILABLE,
            transferFormats = setOf("bgra"))
        val fast = GraphicsMeasurement(60.0, 1.0, 2.0, 3.0, 8.0, 30.0, true)
        val slow = GraphicsMeasurement(19.7, 25.0, 18.0, 15.0, 70.0, 90.0, true)
        val accelerated = RendererCapability(VideoRendererBackend.OPENGL, setOf("bgra"), true, true,
            measurement = fast, stage = CapabilityStage.BENCHMARKED)
        val softwareRenderer = RendererCapability(VideoRendererBackend.SOFTWARE, setOf("bgra"), false, false,
            measurement = slow, stage = CapabilityStage.BENCHMARKED)
        val candidates = LinuxGraphicsEngine.rank(request, listOf(software, hw), listOf(accelerated, softwareRenderer))
        assertEquals(VideoDecoderBackend.VAAPI, candidates.first().decoder.backend)
        assertEquals(VideoRendererBackend.OPENGL, candidates.first().renderer.backend)
        assertTrue(candidates.none { it.renderer.backend == VideoRendererBackend.SOFTWARE })
    }

    @Test fun selectorPrefersDeviceAvailableHardwareButFallsBackToSoftwareWhenDeviceMissing() {
        val hw = DecoderCapability(VideoDecoderBackend.VAAPI, setOf("h264"), setOf("high"),
            hardwareSurfaceFormats = setOf("vaapi"), deviceAvailable = true, stage = CapabilityStage.DEVICE_AVAILABLE,
            transferFormats = setOf("bgra"))
        val compose = RendererCapability(VideoRendererBackend.COMPOSE, setOf("bgra"), false, true, initialized = true,
            stage = CapabilityStage.INITIALIZED)
        val available = GraphicsInventory("wayland", 60, listOf(60), listOf(software, hw), listOf(compose), "")
        assertEquals(VideoDecoderBackend.VAAPI, NativeGraphicsProbe.select(available, request)?.decoder?.backend)
        val unavailable = available.copy(decoders = listOf(software, hw.copy(deviceAvailable = false)))
        assertEquals(VideoDecoderBackend.SOFTWARE, NativeGraphicsProbe.select(unavailable, request)?.decoder?.backend)
    }

    @Test fun selectsInitializedVaapiEglDmabufPathAheadOfUnmeasuredComposeFallback() {
        val vaapi = DecoderCapability(VideoDecoderBackend.VAAPI, setOf("h264"), setOf("high"),
            hardwareSurfaceFormats = setOf("vaapi"), deviceAvailable = true,
            stage = CapabilityStage.DEVICE_AVAILABLE, transferFormats = setOf("nv12"))
        val egl = RendererCapability(VideoRendererBackend.EGL, setOf("nv12"), accelerated = true, vsync = true,
            surfaceInterop = setOf(VideoDecoderBackend.VAAPI), initialized = true,
            stage = CapabilityStage.INITIALIZED, implementation = "egl_dmabuf")
        val compose = RendererCapability(VideoRendererBackend.COMPOSE, setOf("bgra"), accelerated = false,
            vsync = true, initialized = true, stage = CapabilityStage.INITIALIZED)
        val inventory = GraphicsInventory("wayland", 60, listOf(60), listOf(software, vaapi), listOf(egl, compose), "")
        val selected = NativeGraphicsProbe.select(inventory, request)
        assertEquals(VideoDecoderBackend.VAAPI, selected?.decoder?.backend)
        assertEquals(VideoRendererBackend.EGL, selected?.renderer?.backend)
        assertTrue(selected?.conversionPath?.any { it.startsWith("share:") } == true)
    }

    @Test fun rejectedEglImportPathFallsBackToCompatibleComposeWithoutChangingDecoderCapability() {
        val vaapi = DecoderCapability(VideoDecoderBackend.VAAPI, setOf("h264"), setOf("high"),
            hardwareSurfaceFormats = setOf("vaapi"), deviceAvailable = true,
            stage = CapabilityStage.DEVICE_AVAILABLE, transferFormats = setOf("nv12"))
        val rejectedEgl = RendererCapability(VideoRendererBackend.EGL, setOf("nv12"), accelerated = true,
            vsync = true, surfaceInterop = setOf(VideoDecoderBackend.VAAPI),
            stage = CapabilityStage.REJECTED, rejectionReason = "EGL import failed")
        val compose = RendererCapability(VideoRendererBackend.COMPOSE, setOf("bgra"), accelerated = false,
            vsync = true, initialized = true, stage = CapabilityStage.INITIALIZED)
        val inventory = GraphicsInventory("wayland", 60, listOf(60), listOf(software, vaapi), listOf(rejectedEgl, compose), "")
        val selected = NativeGraphicsProbe.select(inventory, request)
        assertEquals(VideoDecoderBackend.VAAPI, selected?.decoder?.backend)
        assertEquals(VideoRendererBackend.COMPOSE, selected?.renderer?.backend)
        assertTrue(inventory.renderers.single { it.backend == VideoRendererBackend.EGL }.rejectionReason!!.contains("EGL import"))
    }

    @Test fun diagnosticsAndLiveSelectionChooseTheSameEglPathWithOrWithoutSdlBenchmarkCache() {
        val inventoryText = """
            software|codec=h264|profiles=baseline,high|pixel_formats=bgra
            decoder|codec=h264|api=vaapi|profiles=high|pixel_formats=vaapi|device_available=true|methods=0xb
            hardware_device_apis|vaapi
            renderer|name=egl_dmabuf|flags=0x6|formats=nv12|initialized=true|interop=vaapi
            renderer|name=compose|flags=0x4|formats=bgra|initialized=true
        """.trimIndent()
        val sdlBenchmark = "renderer|name=opengl|flags=0x6|formats=SDL_PIXELFORMAT_BGRA8888|initialized=true|benchmark_fps=60|jitter_ms=1|upload_ms=2|present_ms=2|latency_ms=5|cpu_percent=10|vsync_active=true|stable=true"
        val startupSelection = NativeGraphicsProbe.select(NativeGraphicsProbe.parse(inventoryText), request)
        val liveSelection = NativeGraphicsProbe.select(NativeGraphicsProbe.parse("$inventoryText\n$sdlBenchmark"), request)
        assertEquals(VideoRendererBackend.EGL, startupSelection?.renderer?.backend)
        assertEquals(startupSelection?.decoder?.backend, liveSelection?.decoder?.backend)
        assertEquals(startupSelection?.renderer?.backend, liveSelection?.renderer?.backend)
        assertEquals("egl", NativeGraphicsProbe.presentationFor(startupSelection))
        assertEquals("egl", NativeGraphicsProbe.presentationFor(liveSelection))
        assertEquals("compose", NativeGraphicsProbe.presentationFor(liveSelection, "compose"))
    }
}
