// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.shell.StreamBrightness
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The built-in panel's backlight for the stream menu's brightness slider (Android: StreamMenu.android.kt:287 brightnessPercent and
 * :298 applyBrightness, the stream window's brightness). A desktop window has no brightness of its own, so this sets the panel's
 * backlight (`/sys/class/backlight`) through logind's `Session.SetBrightness`, which an active session may do without root, and
 * gives the panel its own brightness back when the stream ends ([restore]). [open] is null without a backlight (an external monitor,
 * a TV) or where logind refuses: the menu then hides the row.
 */
internal class LinuxBacklight private constructor(
    private val name: String,
    private val max: Int,
    private val original: Int,
    private val write: (name: String, value: Int) -> Boolean,
) : StreamBrightness {
    /** The stream's brightness in percent, -1 = the panel's own (Android's brightness field). */
    @Volatile private var chosen = -1

    override val percent: Int get() = if (chosen >= 0) chosen else systemPercent(original, max)

    override fun set(percent: Int) {
        chosen = percent
        write(name, value(percent, max))
    }

    /** The panel's own brightness again, once the stream ends; nothing when the slider was never moved. */
    fun restore() {
        if (chosen >= 0) write(name, original)
        chosen = -1
    }

    companion object {
        private const val ROOT = "/sys/class/backlight"

        /**
         * The panel's backlight: of several, the one of [preferredTypes]' first type (the firmware's and the platform's drive the panel
         * more directly than a raw one; the Steam Deck has one raw); null when none is there or logind does not let this session set
         * it (checked by writing the current value, which changes nothing).
         */
        fun open(root: File = File(ROOT), write: (String, Int) -> Boolean = ::setBrightness): LinuxBacklight? {
            val device = pick(root) ?: return null
            val max = read(File(device, "max_brightness")) ?: return null
            val current = read(File(device, "brightness")) ?: return null
            if (max <= 0 || !write(device.name, current)) return null
            return LinuxBacklight(device.name, max, current, write)
        }

        private val preferredTypes = listOf("firmware", "platform", "raw")

        internal fun pick(root: File): File? {
            val devices = root.listFiles()?.filter { read(File(it, "max_brightness")) != null }.orEmpty().sortedBy { it.name }
            return devices.minByOrNull { device ->
                preferredTypes.indexOf(runCatching { File(device, "type").readText().trim() }.getOrDefault("")).let { if (it < 0) preferredTypes.size else it }
            }
        }

        private fun read(file: File): Int? = runCatching { file.readText().trim().toInt() }.getOrNull()

        /** Android's brightnessPercent of the system's brightness: rounded down to 5 %, between 5 and 100. */
        internal fun systemPercent(value: Int, max: Int): Int = (value.toLong() * 100 / max).toInt().coerceIn(5, 100) / 5 * 5

        /** The backlight value of [percent] (Android's screenBrightness = percent / 100), never fully dark. */
        internal fun value(percent: Int, max: Int): Int = (max.toLong() * percent.coerceIn(0, 100) / 100).toInt().coerceIn(1, max)

        /** logind's SetBrightness for this process's session; false on any failure or after a second. */
        private fun setBrightness(name: String, value: Int): Boolean = runCatching {
            val process = ProcessBuilder("gdbus", "call", "--system", "--dest", "org.freedesktop.login1",
                "--object-path", "/org/freedesktop/login1/session/auto", "--method", "org.freedesktop.login1.Session.SetBrightness",
                "backlight", name, value.toString())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            try {
                process.waitFor(1, TimeUnit.SECONDS) && process.exitValue() == 0
            } finally {
                if (process.isAlive) process.destroyForcibly()
            }
        }.getOrDefault(false)
    }
}
