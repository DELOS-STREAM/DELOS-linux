// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import java.nio.file.Files
import java.nio.file.Path

/** Read-only graphics inventory. Reports devices and session hints without selecting by vendor ID. */
object LinuxGraphicsDiagnostics {
    fun report(
        drmClass: Path = Path.of("/sys/class/drm"),
        deviceDirectory: Path = Path.of("/dev/dri"),
        osRelease: Path = Path.of("/etc/os-release"),
        environment: Map<String, String> = System.getenv(),
        properties: Map<String, String> = System.getProperties().entries.associate { it.key.toString() to it.value.toString() },
        width: Int = 1920,
        height: Int = 1080,
        fps: Int = 60,
    ): String {
        val os = runCatching { Files.readAllLines(osRelease).firstOrNull { it.startsWith("PRETTY_NAME=") } }
            .getOrNull()?.substringAfter('=')?.trim('"') ?: "unknown"
        val drmDevices = runCatching {
            Files.list(drmClass).use { paths ->
                paths.filter { it.fileName.toString().matches(Regex("card\\d+")) }
                    .map { card ->
                        val device = card.resolve("device")
                        val vendor = read(device.resolve("vendor"))
                        val model = read(device.resolve("device"))
                        val driver = runCatching { Files.readSymbolicLink(device.resolve("driver")).fileName.toString() }.getOrNull()
                        "${card.fileName}: vendor=${vendor ?: "unknown"} device=${model ?: "unknown"} driver=${driver ?: "unknown"}"
                    }.toList().sorted()
            }
        }.getOrDefault(emptyList())
        val nodes = runCatching {
            Files.list(deviceDirectory).use { paths -> paths.map { it.fileName.toString() }.sorted().toList() }
        }.getOrDefault(emptyList())
        val session = environment["XDG_SESSION_TYPE"] ?: when {
            !environment["WAYLAND_DISPLAY"].isNullOrBlank() -> "wayland (inferred)"
            !environment["DISPLAY"].isNullOrBlank() -> "x11 (inferred)"
            else -> "unknown/headless"
        }
        val renderApi = environment["SKIKO_RENDER_API"] ?: properties["skiko.renderApi"] ?: "Skiko automatic"
        val advertisedInventory = NativeGraphicsProbe.inventory()
        val initialInventory = NativeGraphicsProbe.parse(advertisedInventory)
        val request = GraphicsRequest("h264", null, width, height, fps)
        val benchmark = NativeGraphicsProbe.benchmark(request, advertisedInventory)
        val nativeInventory = "$advertisedInventory\n$benchmark"
        val inventory = NativeGraphicsProbe.parse(nativeInventory)
        val plan = NativeGraphicsProbe.plan(inventory, request)
        val selected = NativeGraphicsProbe.select(inventory, request)
        return buildString {
            appendLine("distribution=$os")
            appendLine("kernel=${System.getProperty("os.version", "unknown")}")
            appendLine("session=$session")
            appendLine("nativeDisplayServer=${inventory.displayServer} monitorRefreshRatesHz=${inventory.monitorRefreshRatesHz.ifEmpty { listOf(-1) }}")
            appendLine("Skiko requested rendering API=$renderApi (actual presentation device not exposed by Compose diagnostics)")
            appendLine("DRM nodes=${nodes.ifEmpty { listOf("unavailable") }.joinToString()}")
            appendLine("DRM devices=${drmDevices.ifEmpty { listOf("unavailable") }.joinToString("; ")}")
            appendLine("Native runtime graphics inventory=${nativeInventory.replace("\n", "; ")}")
            appendLine("SDL moving-frame benchmark result=${benchmark.lineSequence().joinToString("; ")}")
            appendLine("Decoder capability states=${inventory.decoders.joinToString { decoder ->
                "${decoder.backend}(compiled=${decoder.compiledIn},codecAdvertised=${decoder.advertised},apiAvailable=${decoder.apiAvailable ?: "unknown"},deviceAvailable=${decoder.deviceAvailable ?: "unknown"},init=${decoder.stage},profilesKnown=${decoder.profileSetKnown},transferFormats=${decoder.transferFormats.ifEmpty { setOf("unknown") }}:${if (decoder.transferFormatsValidated) "validated" else "potential"},rejection=${decoder.rejectionReason ?: "none"})"
            }.ifEmpty { "none" }}")
            appendLine("Renderer capability states=${inventory.renderers.joinToString { renderer ->
                "${renderer.implementation}(advertised=${renderer.advertised},initialized=${renderer.initialized},benchmark=${renderer.measurement?.let { "fps=${"%.1f".format(it.fps)},jitter=${"%.2f".format(it.frameIntervalJitterMs)}ms,upload=${"%.2f".format(it.textureUploadMs)}ms,presentBlock=${"%.2f".format(it.presentBlockingMs)}ms,latency=${"%.2f".format(it.endToEndLatencyMs)}ms,cpu=${"%.1f".format(it.cpuPercent)}%,missedDeadlines=${it.missedDeadlines},vsync=${it.vsyncActive}" } ?: "not-run"},rejection=${renderer.rejectionReason ?: "none"})"
            }.ifEmpty { "none" }}")
            appendLine("Selected automatic candidate=${selected?.let { "${it.decoder.backend}+${it.renderer.implementation} state=${it.eligibility} path=${it.conversionPath.joinToString("->")}" } ?: "software/Compose unavailable"}")
            append("Compatible candidate ranking=${plan.joinToString { pair ->
                "${pair.decoder.backend}+${pair.renderer.implementation}(decoder=${pair.decoder.stage},renderer=${pair.renderer.stage},fps=${pair.renderer.measurement?.fps?.let { "%.1f".format(it) } ?: "unbenchmarked"},latency=${pair.renderer.measurement?.endToEndLatencyMs?.let { "%.1f".format(it) } ?: "unmeasured"}ms,copies=${pair.estimatedCopies},path=${pair.conversionPath.joinToString("->")})"
            }.ifEmpty { "no compatible advertised path" }}")
        }
    }

    private fun read(path: Path): String? = runCatching { Files.readString(path).trim() }.getOrNull()
}
