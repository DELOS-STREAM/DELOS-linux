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
        return buildString {
            appendLine("distribution=$os")
            appendLine("kernel=${System.getProperty("os.version", "unknown")}")
            appendLine("session=$session")
            appendLine("Skiko requested rendering API=$renderApi (actual presentation device not exposed by Compose diagnostics)")
            appendLine("DRM nodes=${nodes.ifEmpty { listOf("unavailable") }.joinToString()}")
            append("DRM devices=${drmDevices.ifEmpty { listOf("unavailable") }.joinToString("; ")}")
        }
    }

    private fun read(path: Path): String? = runCatching { Files.readString(path).trim() }.getOrNull()
}
