// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

enum class VideoDecoderBackend { VAAPI, NVDEC, VULKAN, DRM, FFMPEG_HARDWARE, SOFTWARE }
enum class VideoRendererBackend { SDL_ACCELERATED, VULKAN, OPENGL, OPENGL_ES, EGL, DMABUF, SOFTWARE, COMPOSE }
enum class CapabilityStage { NOT_COMPILED, ADVERTISED, DEVICE_AVAILABLE, INITIALIZED, BENCHMARKED, REJECTED, UNAVAILABLE }

data class GraphicsMeasurement(
    val fps: Double,
    val frameIntervalJitterMs: Double,
    val textureUploadMs: Double,
    val presentBlockingMs: Double,
    val endToEndLatencyMs: Double,
    val cpuPercent: Double,
    val stable: Boolean,
    val vsyncActive: Boolean? = null,
    val missedDeadlines: Int = 0,
)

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
    val compiledIn: Boolean = true,
    val advertised: Boolean = true,
    val deviceAvailable: Boolean? = null,
    val apiAvailable: Boolean? = null,
    val stage: CapabilityStage = if (initialized) CapabilityStage.INITIALIZED else CapabilityStage.ADVERTISED,
    /** Software formats that FFmpeg can transfer/map from the hardware surface. */
    val transferFormats: Set<String> = emptySet(),
    val transferFormatsValidated: Boolean = false,
    val measurement: GraphicsMeasurement? = null,
    val rejectionReason: String? = null,
    val profileSetKnown: Boolean = profiles.isNotEmpty(),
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
    val compiledIn: Boolean = true,
    val advertised: Boolean = true,
    val initialized: Boolean = false,
    val stage: CapabilityStage = if (initialized) CapabilityStage.INITIALIZED else CapabilityStage.ADVERTISED,
    val measurement: GraphicsMeasurement? = null,
    val rejectionReason: String? = null,
    val implementation: String = backend.name.lowercase(),
)

data class GraphicsRequest(val codec: String, val profile: String?, val width: Int, val height: Int, val targetFps: Int)
data class GraphicsBackendPair(
    val decoder: DecoderCapability,
    val renderer: RendererCapability,
    val estimatedCopies: Int,
    val conversionPath: List<String> = emptyList(),
    val eligibility: String = "unbenchmarked",
)

/** Capability-based ranking. It never gives Vulkan a blanket preference over GL or SDL. */
object LinuxGraphicsEngine {
    fun rank(
        request: GraphicsRequest,
        decoders: List<DecoderCapability>,
        renderers: List<RendererCapability>,
    ): List<GraphicsBackendPair> = decoders.flatMap { decoder ->
        renderers.mapNotNull { renderer ->
            if (!decoder.compiledIn || !decoder.advertised || !renderer.compiledIn || !renderer.advertised ||
                decoder.stage in setOf(CapabilityStage.REJECTED, CapabilityStage.UNAVAILABLE, CapabilityStage.NOT_COMPILED) ||
                renderer.stage in setOf(CapabilityStage.REJECTED, CapabilityStage.UNAVAILABLE, CapabilityStage.NOT_COMPILED) ||
                (decoder.backend != VideoDecoderBackend.SOFTWARE && decoder.deviceAvailable == false) ||
                request.codec !in decoder.codecs || (decoder.maxResolutionKnown && (request.width > decoder.maxWidth || request.height > decoder.maxHeight)) ||
                (request.profile != null && decoder.profiles.isNotEmpty() && request.profile !in decoder.profiles) ||
                !renderer.stable) return@mapNotNull null
            val sharedSurface = decoder.backend in renderer.surfaceInterop
            val path = conversionPath(decoder, renderer, sharedSurface) ?: return@mapNotNull null
            val copies = path.count { it.startsWith("copy:") }
            val measured = renderer.measurement
            val measuredFps = measured?.fps ?: renderer.measuredFps
            val measuredLatency = measured?.endToEndLatencyMs ?: renderer.measuredLatencyMs
            val eligibility = when {
                measured != null && !measured.stable -> "rejected:unstable-benchmark"
                measuredFps != null && measuredFps < request.targetFps * MIN_ACCEPTABLE_FPS -> "rejected:throughput"
                measuredLatency != null && measuredLatency > MAX_ACCEPTABLE_LATENCY_MS -> "rejected:latency"
                measuredFps == null -> "unbenchmarked"
                else -> "benchmarked:eligible"
            }
            if (eligibility.startsWith("rejected:")) return@mapNotNull null
            GraphicsBackendPair(decoder, renderer, copies, path, eligibility)
        }
    }.sortedWith(compareByDescending<GraphicsBackendPair> { pair ->
        // Sustained, measured performance always outweighs estimated copies.
        pair.renderer.measurement?.fps ?: pair.renderer.measuredFps ?: -1.0
    }.thenBy { pair ->
        pair.renderer.measurement?.endToEndLatencyMs ?: pair.renderer.measuredLatencyMs ?: Double.MAX_VALUE
    }.thenBy { pair -> pair.renderer.measurement?.frameIntervalJitterMs ?: Double.MAX_VALUE }
        .thenBy { pair -> pair.renderer.measurement?.cpuPercent ?: Double.MAX_VALUE }
        .thenByDescending { pair -> pair.decoder.backend != VideoDecoderBackend.SOFTWARE && pair.decoder.deviceAvailable == true }
        .thenByDescending { pair -> decoderValidationRank(pair.decoder) }
        .thenByDescending { pair -> rendererValidationRank(pair.renderer) }
        .thenByDescending { it.decoder.backend != VideoDecoderBackend.SOFTWARE }
        .thenByDescending { it.renderer.accelerated }
        .thenByDescending { it.renderer.vsync }
        .thenBy { it.estimatedCopies })

    private fun decoderValidationRank(decoder: DecoderCapability): Int = when {
        decoder.measurement?.stable == true -> 5
        decoder.stage == CapabilityStage.BENCHMARKED -> 4
        decoder.stage == CapabilityStage.INITIALIZED || decoder.initialized -> 3
        decoder.deviceAvailable == true || decoder.stage == CapabilityStage.DEVICE_AVAILABLE -> 2
        decoder.stage == CapabilityStage.ADVERTISED && decoder.backend != VideoDecoderBackend.SOFTWARE -> 1
        else -> 0
    }

    private fun rendererValidationRank(renderer: RendererCapability): Int = when {
        renderer.measurement?.stable == true -> 5
        renderer.stage == CapabilityStage.BENCHMARKED -> 4
        renderer.stage == CapabilityStage.INITIALIZED || renderer.initialized -> 3
        renderer.advertised -> 1
        else -> 0
    }

    /** Models supported FFmpeg transfer, color conversion, texture upload and shared-surface routes. */
    private fun conversionPath(decoder: DecoderCapability, renderer: RendererCapability, shared: Boolean): List<String>? {
        if (shared) return listOf("share:${decoder.backend}")
        val nativeTarget = listOf("nv12", "yuv420p", "bgra").firstOrNull { it in renderer.pixelFormats }
        if (decoder.backend != VideoDecoderBackend.SOFTWARE && decoder.hardwareSurfaceFormats.isNotEmpty() && nativeTarget != null) {
            val transferFormats = decoder.transferFormats.ifEmpty { setOf("nv12", "yuv420p") }
            val transferFormat = transferFormats.firstOrNull { it in setOf("nv12", "yuv420p") } ?: "nv12"
            return buildList {
                if (nativeTarget == "bgra") {
                    add("route:hardware-surface->bgra(via $transferFormat+swscale)")
                    add("copy:hardware-surface->$transferFormat")
                    add("copy:$transferFormat->bgra:swscale")
                } else if (nativeTarget in transferFormats) {
                    add("route:hardware-surface->$nativeTarget")
                    add("copy:hardware-surface->$nativeTarget")
                } else {
                    add("route:hardware-surface->$nativeTarget(via $transferFormat+swscale)")
                    add("copy:hardware-surface->$transferFormat")
                    add("copy:$transferFormat->$nativeTarget:swscale")
                }
                if (renderer.backend !in setOf(VideoRendererBackend.SOFTWARE, VideoRendererBackend.COMPOSE))
                    add("copy:$nativeTarget->native-texture-upload")
                if (renderer.backend == VideoRendererBackend.COMPOSE) add("copy:bgra->compose-image")
            }
        }
        // FFmpeg swscale can convert software decoder output among its advertised
        // CPU formats and the renderer's native texture format.
        val source = decoder.pixelFormats.firstOrNull() ?: return null
        if (nativeTarget != null) return buildList {
            if (source != nativeTarget) add("copy:$source->$nativeTarget:swscale")
            if (renderer.backend !in setOf(VideoRendererBackend.SOFTWARE, VideoRendererBackend.COMPOSE))
                add("copy:$nativeTarget->native-texture-upload")
            if (renderer.backend == VideoRendererBackend.COMPOSE && nativeTarget != "bgra") {
                add("copy:$nativeTarget->bgra:swscale")
                add("copy:bgra->compose-image")
            } else if (renderer.backend == VideoRendererBackend.COMPOSE) add("copy:bgra->compose-image")
        }
        return null
    }

    private const val MIN_ACCEPTABLE_FPS = 0.85
    private const val MAX_ACCEPTABLE_LATENCY_MS = 50.0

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

    fun benchmark(request: GraphicsRequest, inventorySnapshot: String): String {
        val measured = if (NativeMoonlightCore.load()) runCatching {
            nativeBenchmark(request.width, request.height, request.targetFps, (request.targetFps * 3).coerceIn(60, 600))
        }.getOrElse { "benchmark|rejected=${it.javaClass.simpleName}:${it.message}" }
        else "benchmark|rejected=DELOS-bridge-unavailable"
        runCatching {
            val file = benchmarkCachePath(request, inventorySnapshot)
            Files.createDirectories(file.parent)
            Files.writeString(file, measured)
        }
        return measured
    }

    fun cachedBenchmark(request: GraphicsRequest, inventorySnapshot: String): String? = runCatching {
        val file = benchmarkCachePath(request, inventorySnapshot)
        if (Files.isRegularFile(file)) Files.readString(file) else null
    }.getOrNull()

    private fun benchmarkCachePath(request: GraphicsRequest, inventorySnapshot: String): Path {
        val cacheHome = System.getenv("XDG_CACHE_HOME")?.takeIf(String::isNotBlank)
            ?: Path.of(System.getProperty("user.home"), ".cache").toString()
        val key = "${request.codec}|${request.width}|${request.height}|${request.targetFps}|$inventorySnapshot"
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
            .joinToString("") { "%02x".format(it) }
        return Path.of(cacheHome, "delos-linux-preview", "graphics", "$digest.txt")
    }

    fun parse(raw: String): GraphicsInventory {
        val decoders = mutableListOf<DecoderCapability>()
        val renderers = mutableListOf<RendererCapability>()
        var displayServer = "unknown"
        val refreshRates = mutableListOf<Int>()
        val installedHardwareApis = raw.lineSequence().firstOrNull { it.startsWith("hardware_device_apis|") }
            ?.substringAfter('|')?.split(',')?.toSet().orEmpty()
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
                    pixelFormats = parsePixelFormats(values["pixel_formats"]), initialized = false,
                    stage = CapabilityStage.ADVERTISED)
                "decoder" -> {
                    val api = values["api"]?.lowercase() ?: return@forEach
                    val backend = when (api) {
                        "vaapi" -> VideoDecoderBackend.VAAPI
                        "cuda" -> VideoDecoderBackend.NVDEC
                        "vulkan" -> VideoDecoderBackend.VULKAN
                        "drm" -> VideoDecoderBackend.DRM
                        else -> VideoDecoderBackend.FFMPEG_HARDWARE
                    }
                    val surfaceFormats = parsePixelFormats(values["pixel_formats"])
                    // Conversion possibilities are candidate paths only. Device initialization
                    // and first-frame transfer determine actual support at runtime.
                    decoders += DecoderCapability(backend, codecs, profileSetKnown = false, pixelFormats = emptySet(),
                        hardwareSurfaceFormats = surfaceFormats, compiledIn = api in installedHardwareApis,
                        advertised = values["methods"]?.removePrefix("0x")?.toLongOrNull(16)?.and(0x2L) == 0x2L,
                        deviceAvailable = values["device_available"]?.toBooleanStrictOrNull(),
                        apiAvailable = api in installedHardwareApis,
                        stage = when {
                            values["device_available"] == "true" -> CapabilityStage.DEVICE_AVAILABLE
                            values["device_available"] == "false" -> CapabilityStage.ADVERTISED
                            else -> CapabilityStage.ADVERTISED
                        },
                        transferFormats = setOf("nv12", "yuv420p"), transferFormatsValidated = false)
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
                    val measuredFps = values["benchmark_fps"]?.toDoubleOrNull()
                    val measurement = if (measuredFps != null) GraphicsMeasurement(
                        fps = measuredFps,
                        frameIntervalJitterMs = values["jitter_ms"]?.toDoubleOrNull() ?: Double.MAX_VALUE,
                        textureUploadMs = values["upload_ms"]?.toDoubleOrNull() ?: Double.MAX_VALUE,
                        presentBlockingMs = values["present_ms"]?.toDoubleOrNull() ?: Double.MAX_VALUE,
                        endToEndLatencyMs = values["latency_ms"]?.toDoubleOrNull() ?: Double.MAX_VALUE,
                        cpuPercent = values["cpu_percent"]?.toDoubleOrNull() ?: -1.0,
                        stable = values["stable"] != "false",
                        vsyncActive = values["vsync_active"]?.toBooleanStrictOrNull(),
                        missedDeadlines = values["missed_deadlines"]?.toIntOrNull() ?: 0,
                    ) else null
                    renderers += RendererCapability(backend, parsePixelFormats(values["formats"]),
                        accelerated = flags and 0x2L != 0L, vsync = flags and 0x4L != 0L,
                        surfaceInterop = values["interop"]?.split(',')?.mapNotNull { api ->
                            when (api.lowercase()) {
                                "vaapi" -> VideoDecoderBackend.VAAPI
                                "cuda", "nvdec" -> VideoDecoderBackend.NVDEC
                                "vulkan" -> VideoDecoderBackend.VULKAN
                                else -> null
                            }
                        }?.toSet().orEmpty(),
                        stable = values["stable"] != "false",
                        initialized = values["initialized"] == "true",
                        stage = when {
                            values["rejected"] != null -> CapabilityStage.REJECTED
                            measurement != null -> CapabilityStage.BENCHMARKED
                            values["initialized"] == "true" -> CapabilityStage.INITIALIZED
                            else -> CapabilityStage.ADVERTISED
                        }, measurement = measurement, rejectionReason = values["rejected"], implementation = name)
                }
                "display_server" -> displayServer = values["server"] ?: displayServer
                "monitor" -> values["refresh_hz"]?.toIntOrNull()?.let(refreshRates::add)
                "display" -> {
                    displayServer = values["server"] ?: displayServer
                    values["refresh_hz"]?.toIntOrNull()?.let(refreshRates::add)
                }
            }
        }
        // Compose is an initialized-compatible BGRA path until a renderer is
        // actively initialized and benchmarked for this display/session.
        if (renderers.none { it.backend == VideoRendererBackend.COMPOSE }) {
            renderers += RendererCapability(VideoRendererBackend.COMPOSE, setOf("bgra"), accelerated = false, vsync = true,
                initialized = true, stage = CapabilityStage.INITIALIZED)
        }
        val mergedDecoders = decoders.groupBy { it.backend to it.codecs }.values.map { configs ->
            val first = configs.first()
            first.copy(
                profiles = configs.flatMap { it.profiles }.toSet(),
                pixelFormats = configs.flatMap { it.pixelFormats }.toSet(),
                hardwareSurfaceFormats = configs.flatMap { it.hardwareSurfaceFormats }.toSet(),
                initialized = configs.any { it.initialized },
                compiledIn = configs.any { it.compiledIn },
                advertised = configs.any { it.advertised },
                deviceAvailable = when {
                    configs.any { it.deviceAvailable == true } -> true
                    configs.all { it.deviceAvailable == false } -> false
                    else -> null
                },
                apiAvailable = when {
                    configs.any { it.apiAvailable == true } -> true
                    configs.all { it.apiAvailable == false } -> false
                    else -> null
                },
                stage = when {
                    configs.any { it.stage == CapabilityStage.INITIALIZED } -> CapabilityStage.INITIALIZED
                    configs.any { it.deviceAvailable == true } -> CapabilityStage.DEVICE_AVAILABLE
                    else -> first.stage
                },
                transferFormats = configs.flatMap { it.transferFormats }.toSet(),
                transferFormatsValidated = configs.all { it.transferFormatsValidated },
                profileSetKnown = configs.any { it.profileSetKnown },
                rejectionReason = configs.firstNotNullOfOrNull { it.rejectionReason },
            )
        }
        val mergedRenderers = renderers.groupBy { it.implementation }.values.map { candidates ->
            val primary = candidates.firstOrNull { it.measurement != null }
                ?: candidates.firstOrNull { it.stage == CapabilityStage.REJECTED }
                ?: candidates.first()
            primary.copy(
                pixelFormats = candidates.flatMap { it.pixelFormats }.toSet(),
                accelerated = candidates.any { it.accelerated },
                vsync = candidates.any { it.vsync },
                rejectionReason = candidates.firstNotNullOfOrNull { it.rejectionReason },
            )
        }
        return GraphicsInventory(displayServer, refreshRates.firstOrNull(), refreshRates, mergedDecoders, mergedRenderers, raw)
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

    /** Single mapping shared by live renderer construction and JNI configuration. */
    fun presentationFor(selection: GraphicsBackendPair?, override: String? = null): String {
        if (override in setOf("compose", "egl", "sdl", "compare")) return checkNotNull(override)
        return when (selection?.renderer?.backend) {
            VideoRendererBackend.EGL, VideoRendererBackend.DMABUF -> "egl"
            VideoRendererBackend.COMPOSE, null -> "compose"
            else -> "sdl"
        }
    }

    /** Pick only a decoder with a present device; the native decoder still validates init and first-frame output. */
    fun select(inventory: GraphicsInventory, request: GraphicsRequest, allowHardware: Boolean = true): GraphicsBackendPair? {
        val candidates = plan(inventory, request).filter { allowHardware || it.decoder.backend == VideoDecoderBackend.SOFTWARE }
        // A capability-tested EGL/DMA-BUF NV12 pair is selected for VA-API only
        // while no performance measurement exists for that direct path. Generic
        // SDL BGRA upload measurements are not comparable to direct YUV import.
        // Actual surface export/import is validated per stream and falls back if
        // it fails; once EGL has a matching measurement normal ranking applies.
        candidates.firstOrNull { candidate ->
            candidate.decoder.backend == VideoDecoderBackend.VAAPI && candidate.decoder.deviceAvailable == true &&
                candidate.renderer.backend == VideoRendererBackend.EGL && candidate.renderer.initialized &&
                VideoDecoderBackend.VAAPI in candidate.renderer.surfaceInterop && candidate.renderer.measurement == null
        }?.let { return it }
        return candidates.firstOrNull { candidate ->
            candidate.renderer.backend == VideoRendererBackend.COMPOSE || candidate.renderer.measurement != null ||
                (candidate.renderer.initialized && candidate.renderer.accelerated)
        }?.takeIf { candidate ->
            candidate.decoder.backend == VideoDecoderBackend.SOFTWARE || candidate.decoder.deviceAvailable == true
        } ?: candidates.firstOrNull { it.decoder.backend == VideoDecoderBackend.SOFTWARE && it.renderer.backend == VideoRendererBackend.COMPOSE }
    }

    private external fun nativeInventory(): String
    private external fun nativeBenchmark(width: Int, height: Int, fps: Int, frames: Int): String
}

data class GraphicsInventory(
    val displayServer: String,
    val refreshHz: Int?,
    val monitorRefreshRatesHz: List<Int>,
    val decoders: List<DecoderCapability>,
    val renderers: List<RendererCapability>,
    val rawDiagnostic: String,
)
