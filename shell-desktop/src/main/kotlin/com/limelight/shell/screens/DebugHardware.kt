package com.limelight.shell.screens

import com.limelight.R
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.ShellText
import com.limelight.shell.ui.Symbols
import java.io.File

/** A connected game controller as the debug screen lists it: a Linux joystick device (/proc/bus/input/devices). */
internal class DebugPad(val id: Int, val name: String, val vendorId: Int, val productId: Int, private val handlers: String) {
    override fun toString(): String = "$name\nvendor ${"%04x".format(vendorId)}, product ${"%04x".format(productId)}\nhandlers: $handlers" // l10n-ignore
}

/**
 * A vibration motor the debug screen tests. DELOS for Linux has no motor in the computer and drives no pad's rumble from the shell,
 * so none is ever made and every vibration row says there is no motor.
 */
internal class DebugVibrator private constructor() {
    fun hasVibrator(): Boolean = false
    fun cancel() = Unit
}

/**
 * The system's version for the debug screen's first row: the distribution's name and release (/etc/os-release PRETTY_NAME, e.g.
 * "SteamOS 3.7.13"; the kernel has its own row), else the operating system's name and kernel release.
 */
internal fun systemVersionLine(): String = osReleaseName(File("/etc/os-release"))
    ?: "${System.getProperty("os.name")} ${System.getProperty("os.version")}" // l10n-ignore

/** PRETTY_NAME of an os-release file, quotes removed; null when the file or the field is missing. */
internal fun osReleaseName(file: File): String? = runCatching { file.readLines() }.getOrNull().orEmpty()
    .firstOrNull { it.startsWith("PRETTY_NAME=") }?.substringAfter('=')?.trim()?.removeSurrounding("\"")?.removeSurrounding("'")
    ?.takeIf { it.isNotBlank() }

/** The debug screen's first row: the system's [name] (a brand, never translated), its [icon] and what the row tells ([description]). */
internal class SystemRow(val name: String, val icon: String, val description: Int)

/** The desktop's operating system (Linux) as the row's name, a computer as its icon, and a text that names no platform. */
internal fun systemRow(): SystemRow = SystemRow(System.getProperty("os.name").orEmpty(), Symbols.DESKTOP_WINDOWS, R.string.debug_system_description)

/** The maker, model, board, hardware, chip ([soc] null when the system does not say) and build of the computer. */
internal class BuildFacts(val maker: String, val model: String, val board: String, val hardware: String, val soc: String?, val display: String)

/** The firmware's names (/sys/class/dmi/id), the CPU architecture, the CPU's model (/proc/cpuinfo) and the kernel build. */
internal fun buildFacts(): BuildFacts = BuildFacts(
    dmi("sys_vendor"), dmi("product_name"), dmi("board_name"), System.getProperty("os.arch").orEmpty(),
    runCatching { File("/proc/cpuinfo").readLines() }.getOrNull().orEmpty().firstOrNull { it.startsWith("model name") }?.substringAfter(':')?.trim(),
    runCatching { File("/proc/sys/kernel/version").readText().trim() }.getOrNull().orEmpty(),
)

private fun dmi(name: String): String = runCatching { File("/sys/class/dmi/id/$name").readText().trim() }.getOrNull().orEmpty()

/** Displays coming and going are not reported on the desktop (AWT has no listener for it): the list is read when the screen opens. */
internal fun watchDisplays(@Suppress("UNUSED_PARAMETER") context: Context, @Suppress("UNUSED_PARAMETER") onChange: () -> Unit): () -> Unit = {}

/** Input devices coming and going are not reported to the shell on the desktop: the list is read when the screen opens. */
internal fun watchInputDevices(@Suppress("UNUSED_PARAMETER") context: Context, @Suppress("UNUSED_PARAMETER") onChange: () -> Unit): () -> Unit = {}

/** Connected game controllers: the kernel's input devices that have a joystick handler (jsN), in the kernel's order. */
internal fun gamepads(): List<DebugPad> {
    val lines = runCatching { File("/proc/bus/input/devices").readLines() }.getOrNull() ?: return emptyList()
    val pads = mutableListOf<DebugPad>()
    var ids = ""
    var name = ""
    for (line in lines) when {
        line.startsWith("I:") -> ids = line
        line.startsWith("N: Name=") -> name = line.removePrefix("N: Name=").trim('"')
        line.startsWith("H: Handlers=") -> {
            val handlers = line.removePrefix("H: Handlers=").trim()
            val js = Regex("\\bjs(\\d+)\\b").find(handlers) ?: continue
            fun hex(key: String) = Regex("$key=([0-9a-fA-F]+)").find(ids)?.groupValues?.get(1)?.toInt(16) ?: 0
            pads += DebugPad(js.groupValues[1].toInt(), name, hex("Vendor"), hex("Product"), handlers)
        }
    }
    return pads
}

/** Which motion sensors [dev] has: unknown, the kernel lists a pad's motion sensors as a separate device. */
internal fun sensors(res: ShellText, @Suppress("UNUSED_PARAMETER") dev: DebugPad): String = res.getString(R.string.debug_sensors_unknown)

/** Never called on the desktop: there is no [DebugVibrator]. */
internal fun rumble(@Suppress("UNUSED_PARAMETER") vibrator: DebugVibrator, @Suppress("UNUSED_PARAMETER") strength: Int) = Unit

/**
 * A Razer Kishi as the rumble laboratory drives it. The shell drives no pad's rumble on the desktop (the stream does, with the
 * Kishi's haptics included), so none is ever made: [openRazer] finds none.
 */
internal class DebugRazer private constructor() {
    val ready: Boolean get() = false
    fun drives(@Suppress("UNUSED_PARAMETER") pad: DebugPad): Boolean = false
    fun hold(@Suppress("UNUSED_PARAMETER") playback: com.limelight.utils.RumblePlayback, @Suppress("UNUSED_PARAMETER") raw: Short) = Unit
    fun level(@Suppress("UNUSED_PARAMETER") strength: Int) = Unit
    fun close() = Unit
}

/** No Kishi output in the desktop shell (see [DebugRazer]). */
internal fun openRazer(@Suppress("UNUSED_PARAMETER") context: Context, @Suppress("UNUSED_PARAMETER") onChange: () -> Unit): DebugRazer? = null
