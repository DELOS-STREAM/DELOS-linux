package com.limelight.shell.platform

import com.limelight.shell.settings.DeviceDetails
import com.limelight.shell.settings.GpuDisplay
import java.awt.DisplayMode
import java.awt.GraphicsEnvironment
import java.io.File

/**
 * The desktop's graphics facts for [DeviceDetails] (Android: DeviceDetails.android.kt reads them from its own EGL context): the host
 * sets GL_RENDERER and GL_VERSION once its stream presenter has a context. Unset, the graphics rows are left out.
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
        device = deviceName(),
        platform = platform(),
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

private fun deviceName(): String? {
    val vendor = read("/sys/class/dmi/id/sys_vendor")?.takeIf { it.lowercase() !in PLACEHOLDERS }
    val product = read("/sys/class/dmi/id/product_name")?.takeIf { it.lowercase() !in PLACEHOLDERS }
    if (vendor.equals("Valve", ignoreCase = true)) product?.let { DECKS[it.lowercase()] }?.let { return it }
    return DeviceDetails.deviceName(vendor, product)
}

/** The distribution's name ("SteamOS", "Ubuntu 24.04.1 LTS"), with Linux after it when the name does not say it. */
private fun platform(): String {
    val text = read("/etc/os-release") ?: read("/usr/lib/os-release")
    val pretty = text?.lines()?.firstOrNull { it.startsWith("PRETTY_NAME=") }?.substringAfter('=')?.trim()?.removeSurrounding("\"")?.takeIf { it.isNotEmpty() }
    return when {
        pretty == null -> "Linux" // l10n-ignore: the system's name
        pretty.contains("Linux", ignoreCase = true) -> pretty
        else -> pretty + DeviceDetails.SEPARATOR + "Linux" // l10n-ignore: the system's name
    }
}

/** AWT's main screen when the host set no display: its mode, no HDR known. */
private fun screen(): GpuDisplay? = runCatching {
    if (GraphicsEnvironment.isHeadless()) return@runCatching null
    val mode = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode
    val hz = if (mode.refreshRate == DisplayMode.REFRESH_RATE_UNKNOWN) 0f else mode.refreshRate.toFloat()
    GpuDisplay(maxOf(mode.width, mode.height), minOf(mode.width, mode.height), hz)
}.getOrNull()
