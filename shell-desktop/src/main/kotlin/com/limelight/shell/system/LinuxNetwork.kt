package com.limelight.shell.system

import java.io.File

/**
 * What DELOS for Linux reads about the device from the kernel's files: the battery (/sys/class/power_supply) and the default
 * network (/proc/net/route, /sys/class/net, /proc/net/wireless). Plain file reads of a few bytes, cheap enough to repeat.
 * Elsewhere (no such files) everything is unknown.
 */
internal object LinuxSystem {
    /**
     * The first battery of the computer itself: its level and charging state; null without one (a desktop, a TV box). A supply whose
     * scope is Device is a controller's or a mouse's (a DualSense, an Xbox pad through xpadneo), never the computer's.
     */
    fun battery(root: File = ROOT): BatteryStatus? {
        val supplies = File(root, "sys/class/power_supply").listFiles() ?: return null
        val battery = supplies.sortedBy { it.name }.firstOrNull {
            read(it, "type") == "Battery" && read(it, "present") != "0" && read(it, "scope") != "Device"
        } ?: return null
        val capacity = read(battery, "capacity")?.toIntOrNull() ?: return null
        val status = read(battery, "status")
        return BatteryStatus(capacity.coerceIn(0, 100) / 100f, status == "Charging" || status == "Full")
    }

    /** The interface of the default route (the one a stream would go over); null without one. */
    fun defaultInterface(root: File = ROOT): String? = runCatching {
        File(root, "proc/net/route").readLines().drop(1).map { it.trim().split(Regex("\\s+")) }
            .filter { it.size > 7 && it[1] == "00000000" && it[7] == "00000000" }
            .minByOrNull { it[6].toIntOrNull() ?: Int.MAX_VALUE }?.get(0)
    }.getOrNull()

    /** Whether [iface] is a Wi-Fi interface. */
    fun isWireless(iface: String, root: File = ROOT): Boolean =
        File(root, "sys/class/net/$iface/wireless").exists() || File(root, "sys/class/net/$iface/phy80211").exists()

    /** The RSSI of [iface] in dBm from /proc/net/wireless; null when unknown. */
    fun rssi(iface: String, root: File = ROOT): Int? = runCatching {
        File(root, "proc/net/wireless").readLines().drop(2).map { it.trim() }.firstOrNull { it.startsWith("$iface:") }
            ?.substringAfter(':')?.trim()?.split(Regex("\\s+"))?.getOrNull(2)?.trimEnd('.')?.toFloatOrNull()?.toInt()
            ?.takeIf { it < 0 }
    }.getOrNull()

    /** RSSI → 0–4 bars, Android's WifiManager.calculateSignalLevel(rssi, 5) (−100 dBm none, −55 dBm full); unknown is full, as on Android. */
    fun bars(rssi: Int?): Int {
        if (rssi == null) return 4
        return when {
            rssi <= MIN_LEVEL_RSSI -> 0
            rssi >= MAX_LEVEL_RSSI -> 4
            else -> ((rssi - MIN_LEVEL_RSSI) * 4f / (MAX_LEVEL_RSSI - MIN_LEVEL_RSSI)).toInt()
        }
    }

    private fun read(dir: File, name: String): String? = runCatching { File(dir, name).readText().trim() }.getOrNull()

    /** The file system the kernel files are read from (tests give another one). */
    private val ROOT = File("/")

    private const val MIN_LEVEL_RSSI = -100
    private const val MAX_LEVEL_RSSI = -55
}
