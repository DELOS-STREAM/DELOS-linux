// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

enum class VideoDecoderBackend { VAAPI, NVDEC, VULKAN, DRM, FFMPEG_HARDWARE, SOFTWARE }
enum class VideoRendererBackend { SDL_ACCELERATED, VULKAN, OPENGL, OPENGL_ES, EGL, DMABUF, SOFTWARE, COMPOSE }

data class DecoderCapability(
    val backend: VideoDecoderBackend,
    val codecs: Set<String>,
    val profiles: Set<String> = emptySet(),
    val pixelFormats: Set<String> = emptySet(),
    val maxWidth: Int = Int.MAX_VALUE,
    val maxHeight: Int = Int.MAX_VALUE,
    val maxResolutionKnown: Boolean = false,
    val hardwareSurfaceFormats: Set<String> = emptySet(),
    val initialized: Boolean = false,
)

data class RendererCapability(
    val backend: VideoRendererBackend,
    val pixelFormats: Set<String>,
    val accelerated: Boolean,
    val vsync: Boolean,
    val surfaceInterop: Set<VideoDecoderBackend> = emptySet(),
    val measuredFps: Double? = null,
    val measuredLatencyMs: Double? = null,
    val stable: Boolean = true,
)

data class GraphicsRequest(val codec: String, val profile: String?, val width: Int, val height: Int, val targetFps: Int)
data class GraphicsBackendPair(val decoder: DecoderCapability, val renderer: RendererCapability, val estimatedCopies: Int)

/** Capability-based ranking. It never gives Vulkan a blanket preference over GL or SDL. */
object LinuxGraphicsEngine {
    fun rank(
        request: GraphicsRequest,
        decoders: List<DecoderCapability>,
        renderers: List<RendererCapability>,
    ): List<GraphicsBackendPair> = decoders.flatMap { decoder ->
        renderers.mapNotNull { renderer ->
            if (request.codec !in decoder.codecs || (decoder.maxResolutionKnown && (request.width > decoder.maxWidth || request.height > decoder.maxHeight)) ||
                (request.profile != null && decoder.profiles.isNotEmpty() && request.profile !in decoder.profiles) ||
                !renderer.stable) return@mapNotNull null
            val sharedSurface = decoder.backend in renderer.surfaceInterop
            if (!sharedSurface && decoder.pixelFormats.intersect(renderer.pixelFormats).isEmpty()) return@mapNotNull null
            val copies = when {
                sharedSurface -> 0
                decoder.backend == VideoDecoderBackend.SOFTWARE && renderer.backend == VideoRendererBackend.SOFTWARE -> 0
                else -> 1
            }
            GraphicsBackendPair(decoder, renderer, copies)
        }
    }.sortedWith(compareByDescending<GraphicsBackendPair> { pair ->
        // Prefer known-good measured throughput/latency; an unknown renderer is
        // not assumed slower or faster solely from its API name.
        val fps = pair.renderer.measuredFps
        if (fps == null) 0.0 else (fps / request.targetFps).coerceAtMost(1.5) * 100.0
    }.thenByDescending { it.decoder.initialized }
        .thenBy { it.estimatedCopies }
        .thenByDescending { it.renderer.accelerated }
        .thenByDescending { it.renderer.vsync })

    /** Return the next not-yet-attempted candidate; failure never loops to an earlier backend. */
    fun nextUnattempted(plan: List<GraphicsBackendPair>, attempted: Set<Pair<VideoDecoderBackend, VideoRendererBackend>>): GraphicsBackendPair? =
        plan.firstOrNull { (it.decoder.backend to it.renderer.backend) !in attempted }

    /** Require three consecutive bad windows; caller must perform any change at a safe session boundary. */
    fun performanceRecommendation(
        targetFps: Int,
        observedFpsWindows: List<Double>,
        observedLatencyWindowsMs: List<Double>,
    ): Boolean {
        if (observedFpsWindows.size < 3 || observedLatencyWindowsMs.size < 3) return false
        val fpsBad = observedFpsWindows.takeLast(3).all { it < targetFps * 0.85 }
        val latencyBad = observedLatencyWindowsMs.takeLast(3).all { it > 50.0 }
        return fpsBad || latencyBad
    }
}

/** Native inventory only reports APIs/configurations actually enumerated at runtime. */
object NativeGraphicsProbe {
    fun inventory(): String = if (NativeMoonlightCore.load()) runCatching { nativeInventory() }.getOrElse {
        "native graphics probe failed: ${it.javaClass.simpleName}: ${it.message}"
    } else "native graphics probe unavailable: DELOS bridge did not load"

    fun parse(raw: String): GraphicsInventory {
        val decoders = mutableListOf<DecoderCapability>()
        val renderers = mutableListOf<RendererCapability>()
        var displayServer = "unknown"
        val refreshRates = mutableListOf<Int>()
        raw.lineSequence().forEach { line ->
            val parts = line.split('|')
            val values = parts.drop(1).mapNotNull { part ->
                val pair = part.split('=', limit = 2)
                if (pair.size == 2) pair[0] to pair[1] else null
            }.toMap()
            val codecs = values["codec"]?.split(',')?.filter(String::isNotBlank)?.toSet().orEmpty()
            val profiles = values["profiles"]?.split(',')?.filter(String::isNotBlank)?.toSet().orEmpty()
            when (parts.firstOrNull()) {
                "software" -> decoders += DecoderCapability(VideoDecoderBackend.SOFTWARE, codecs, profiles,
                    pixelFormats = parsePixelFormats(values["pixel_formats"]), initialized = true)
                "decoder" -> {
                    val api = values["api"]?.lowercase() ?: return@forEach
                    val backend = when (api) {
                        "vaapi" -> VideoDecoderBackend.VAAPI
                        "cuda" -> VideoDecoderBackend.NVDEC
                        "vulkan" -> VideoDecoderBackend.VULKAN
                        "drm" -> VideoDecoderBackend.DRM
                        else -> VideoDecoderBackend.FFMPEG_HARDWARE
                    }
                    // The current bridge maps/transfers hardware frames and converts
                    // to BGRA; native-surface interoperability is not claimed.
                    decoders += DecoderCapability(backend, codecs, profiles, pixelFormats = setOf("bgra"),
                        hardwareSurfaceFormats = parsePixelFormats(values["pixel_formats"]))
                }
                "renderer" -> {
                    val name = values["name"]?.lowercase() ?: return@forEach
                    val flags = values["flags"]?.removePrefix("0x")?.toLongOrNull(16) ?: 0L
                    val backend = when {
                        "vulkan" in name -> VideoRendererBackend.VULKAN
                        "opengles" in name || "gles" in name -> VideoRendererBackend.OPENGL_ES
                        "opengl" in name -> VideoRendererBackend.OPENGL
                        "egl" in name -> VideoRendererBackend.EGL
                        name == "software" -> VideoRendererBackend.SOFTWARE
                        else -> VideoRendererBackend.SDL_ACCELERATED
                    }
                    renderers += RendererCapability(backend, parsePixelFormats(values["formats"]),
                        accelerated = flags and 0x2L != 0L, vsync = flags and 0x4L != 0L)
                }
                "display_server" -> displayServer = values["server"] ?: displayServer
                "monitor" -> values["refresh_hz"]?.toIntOrNull()?.let(refreshRates::add)
                "display" -> {
                    displayServer = values["server"] ?: displayServer
                    values["refresh_hz"]?.toIntOrNull()?.let(refreshRates::add)
                }
            }
        }
        // Compose is the safe compatibility presentation path and remains the
        // only default until native playback passes sustained hardware checks.
        if (renderers.none { it.backend == VideoRendererBackend.COMPOSE }) {
            renderers += RendererCapability(VideoRendererBackend.COMPOSE, setOf("bgra"), accelerated = false, vsync = true)
        }
        return GraphicsInventory(displayServer, refreshRates.firstOrNull(), refreshRates, decoders, renderers, raw)
    }

    private fun parsePixelFormats(raw: String?): Set<String> = raw.orEmpty().split(',', '|').mapNotNull { format ->
        when {
            format.contains("BGRA", ignoreCase = true) || format.contains("ARGB", ignoreCase = true) || format.equals("bgra", true) -> "bgra"
            format.contains("NV12", ignoreCase = true) -> "nv12"
            format.contains("YV12", ignoreCase = true) || format.contains("IYUV", ignoreCase = true) || format.contains("YUV420", ignoreCase = true) -> "yuv420p"
            format.isNotBlank() && !format.equals("unknown", true) -> format.lowercase()
            else -> null
        }
    }.toSet()

    fun plan(inventory: GraphicsInventory, request: GraphicsRequest): List<GraphicsBackendPair> =
        LinuxGraphicsEngine.rank(request, inventory.decoders, inventory.renderers)

    private external fun nativeInventory(): String
}

data class GraphicsInventory(
    val displayServer: String,
    val refreshHz: Int?,
    val monitorRefreshRatesHz: List<Int>,
    val decoders: List<DecoderCapability>,
    val renderers: List<RendererCapability>,
    val rawDiagnostic: String,
)
