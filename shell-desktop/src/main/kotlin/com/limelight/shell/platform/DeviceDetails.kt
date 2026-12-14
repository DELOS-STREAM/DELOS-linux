package com.limelight.shell.platform

import com.limelight.shell.settings.DeviceDetails
import com.limelight.shell.settings.GpuDisplay
import java.awt.DisplayMode
import java.awt.GraphicsEnvironment
import java.io.File

/**
 * The desktop's graphics facts for [DeviceDetails] (Android: DeviceDetails.android.kt reads them from its own EGL context): the host
 * sets GL_RENDERER and GL_VERSION once it has read them from a GL context of its own (DELOS for Linux: at start, in the background,
 * LinuxGpuBenchmark). Unset, the graphics rows are left out.
 */
object DesktopDeviceDetails {
    @Volatile var glRenderer: String? = null
    @Volatile var glVersion: String? = null
}

/**
 * The Linux computer's [DeviceDetails]: the firmware's maker and model (/sys/class/dmi/id; the Steam Deck by its board name), the
 * distribution (/etc/os-release), the CPU (/proc/cpuinfo), the host's GL strings ([DesktopDeviceDetails]), the display (the host's,
 * else AWT's main screen) and the memory (/proc/meminfo). What cannot be read is left out.
 */
internal fun platformDeviceDetails(context: Context): DeviceDetails {
    val cpu = runCatching { File("/proc/cpuinfo").readLines() }.getOrDefault(emptyList())
    fun field(name: String) = cpu.firstOrNull { it.substringBefore(':').trim() == name }?.substringAfter(':')?.trim()?.takeIf { it.isNotEmpty() }
    val memoryKb = runCatching { File("/proc/meminfo").readLines() }.getOrDefault(emptyList())
        .firstOrNull { it.startsWith("MemTotal:") }?.split(Regex("\\s+"))?.getOrNull(1)?.toLongOrNull()
    return DeviceDetails(
        device = computerName(read("/sys/class/dmi/id/sys_vendor"), read("/sys/class/dmi/id/product_name")),
        platform = platformName(read("/etc/os-release") ?: read("/usr/lib/os-release")),
        processor = field("model name") ?: field("Hardware") ?: field("Model"),
        cores = field("cpu cores")?.toIntOrNull() ?: Runtime.getRuntime().availableProcessors(),
        graphicsChip = DeviceDetails.graphicsChip(DesktopDeviceDetails.glRenderer),
        graphicsDriver = DeviceDetails.graphicsDriver(DesktopDeviceDetails.glVersion),
        display = runCatching { platformGpuDisplay(context) }.getOrNull() ?: screen(),
        memoryGb = memoryKb?.let { DeviceDetails.memoryGb(it * 1024L) },
    )
}

private fun read(path: String): String? = runCatching { File(path).readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

/** Firmware placeholders that name no product. */
private val PLACEHOLDERS = setOf("to be filled by o.e.m.", "system product name", "default string", "not specified", "none")

/** The Steam Deck's board names: Jupiter is the LCD model, Galileo the OLED one. */
private val DECKS = mapOf("jupiter" to "Steam Deck", "galileo" to "Steam Deck OLED") // l10n-ignore: device names

/** The computer's name from the firmware's [vendor] and [product] (/sys/class/dmi/id); a Steam Deck by its board name. */
internal fun computerName(vendor: String?, product: String?): String? {
    val maker = vendor?.takeIf { it.lowercase() !in PLACEHOLDERS }
    val model = product?.takeIf { it.lowercase() !in PLACEHOLDERS }
    if (maker.equals("Valve", ignoreCase = true)) model?.let { DECKS[it.lowercase()] }?.let { return it }
    return DeviceDetails.deviceName(maker, model)
}

/**
 * The distribution's name from [osRelease] (/etc/os-release: "Ubuntu 24.04.1 LTS"), with its VERSION_ID when the name has no number
 * (SteamOS names itself "SteamOS": "SteamOS 3.7.13"), and Linux after it when the name does not say it.
 */
internal fun platformName(osRelease: String?): String {
    val fields = osRelease?.lines().orEmpty().mapNotNull { line ->
        line.substringBefore('=', "").trim().takeIf { it.isNotEmpty() }?.let { it to line.substringAfter('=').trim().removeSurrounding("\"").trim() }
    }.toMap()
    val pretty = (fields["PRETTY_NAME"] ?: fields["NAME"])?.takeIf { it.isNotEmpty() }
    val version = fields["VERSION_ID"]?.takeIf { it.isNotEmpty() && pretty != null && pretty.none(Char::isDigit) }
    val name = listOfNotNull(pretty, version).joinToString(" ")
    return when {
        pretty == null -> "Linux" // l10n-ignore: the system's name
        name.contains("Linux", ignoreCase = true) -> name
        else -> name + DeviceDetails.SEPARATOR + "Linux" // l10n-ignore: the system's name
    }
}

/** AWT's main screen when the host set no display: its mode, no HDR known. */
private fun screen(): GpuDisplay? = runCatching {
    if (GraphicsEnvironment.isHeadless()) return@runCatching null
    val mode = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode
    val hz = if (mode.refreshRate == DisplayMode.REFRESH_RATE_UNKNOWN) 0f else mode.refreshRate.toFloat()
    GpuDisplay(maxOf(mode.width, mode.height), minOf(mode.width, mode.height), hz)
}.getOrNull()
