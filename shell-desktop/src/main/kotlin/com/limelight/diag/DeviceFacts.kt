package com.limelight.diag

import com.limelight.shell.platform.Context
import java.awt.DisplayMode
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.io.File
import java.util.Locale

/**
 * The Linux computer's facts for [DeviceInfoCollector]: the firmware's maker and model (/sys/class/dmi/id), the distribution
 * (/etc/os-release), the kernel, the CPU (/proc/cpuinfo), the GPUs (/sys/class/drm), the main screen (AWT) and the kind of
 * the network with the default route (/proc/net/route, /sys/class/net). Linux has no API level ([SystemFacts.sdk] 0) and no
 * security patch level.
 */
internal fun systemFacts(@Suppress("UNUSED_PARAMETER") app: Context): SystemFacts = SystemFacts(
    manufacturer = dmi("sys_vendor"),
    model = dmi("product_name"),
    device = dmi("board_name"),
    release = osRelease()["PRETTY_NAME"] ?: "unknown",
    sdk = 0,
    securityPatch = "",
    buildId = System.getProperty("os.version").orEmpty(),
    soc = cpuModel(),
    abi = System.getProperty("os.arch").orEmpty(),
    gpu = gpus(),
    screen = screen(),
    network = network(),
    system = "Linux",
)

/** The machine id (/etc/machine-id) and the computer's host name: what the scrubber removes like Android's id and device name. */
internal fun systemScrubValues(@Suppress("UNUSED_PARAMETER") app: Context): ScrubSystemValues = ScrubSystemValues(
    identifiers = listOfNotNull(read("/etc/machine-id")),
    names = listOfNotNull(read("/etc/hostname") ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()),
)

private fun read(path: String): String? = runCatching { File(path).readText().trim() }.getOrNull()?.takeIf { it.isNotEmpty() }

private fun dmi(name: String): String = read("/sys/class/dmi/id/$name").orEmpty()

/** The `KEY=value` lines of /etc/os-release (or /usr/lib/os-release), quotes removed. */
private fun osRelease(): Map<String, String> {
    val text = read("/etc/os-release") ?: read("/usr/lib/os-release") ?: return emptyMap()
    return text.lines().mapNotNull { line ->
        val at = line.indexOf('=')
        if (at <= 0 || line.startsWith("#")) null else line.substring(0, at) to line.substring(at + 1).trim().removeSurrounding("\"")
    }.toMap()
}

/** The CPU's model name (x86 `model name`, ARM `Hardware` or `Model`), else the architecture. */
private fun cpuModel(): String {
    val lines = runCatching { File("/proc/cpuinfo").readLines() }.getOrDefault(emptyList())
    fun field(name: String) = lines.firstOrNull { it.substringBefore(':').trim() == name }?.substringAfter(':')?.trim()?.takeIf { it.isNotEmpty() }
    return field("model name") ?: field("Hardware") ?: field("Model") ?: System.getProperty("os.arch").orEmpty()
}

/** Every GPU the kernel's DRM lists (`card0`, `card1`): vendor, PCI ids and driver, e.g. "AMD 1002:73bf (amdgpu)". */
private fun gpus(): String {
    val cards = File("/sys/class/drm").listFiles { f -> f.name.matches(Regex("card\\d+")) }.orEmpty().sortedBy { it.name }
    return cards.mapNotNull { card ->
        val device = File(card, "device")
        val vendor = read("${device.path}/vendor")?.removePrefix("0x") ?: return@mapNotNull null
        val product = read("${device.path}/device")?.removePrefix("0x").orEmpty()
        val driver = runCatching { File(device, "driver").canonicalFile.name }.getOrNull()
        val maker = when (vendor.lowercase(Locale.ROOT)) {
            "1002" -> "AMD "
            "10de" -> "NVIDIA "
            "8086" -> "Intel "
            else -> ""
        }
        "$maker$vendor:$product" + (driver?.let { " ($it)" } ?: "")
    }.distinct().joinToString(", ").ifEmpty { "unknown" }
}

/** The main screen's mode: size, refresh rate and density, as AWT sees it. */
private fun screen(): String = runCatching {
    if (GraphicsEnvironment.isHeadless()) return@runCatching "unknown"
    val mode = GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode
    val dpi = Toolkit.getDefaultToolkit().screenResolution
    if (mode.refreshRate == DisplayMode.REFRESH_RATE_UNKNOWN) String.format(Locale.ROOT, "%dx%d, %d dpi", mode.width, mode.height, dpi)
    else String.format(Locale.ROOT, "%dx%d at %.1f Hz, %d dpi", mode.width, mode.height, mode.refreshRate.toFloat(), dpi)
}.getOrDefault("unknown")

/** The kind of the interface with the default route; never its name or the Wi-Fi name (personal data). */
private fun network(): String {
    // /proc/net/route: Iface Destination Gateway ...; the default route has the destination 00000000
    val iface = runCatching { File("/proc/net/route").readLines().drop(1) }.getOrDefault(emptyList())
        .map { it.trim().split(Regex("\\s+")) }.firstOrNull { it.size > 1 && it[1] == "00000000" }?.get(0) ?: return "none"
    val dir = File("/sys/class/net", iface)
    return when {
        File(dir, "wireless").exists() || File(dir, "phy80211").exists() -> "Wi-Fi"
        iface.startsWith("tun") || iface.startsWith("wg") || iface.startsWith("tap") || iface.startsWith("ppp") -> "VPN"
        iface.startsWith("ww") -> "Cellular"
        File(dir, "device").exists() -> "Ethernet"
        else -> "other"
    }
}
