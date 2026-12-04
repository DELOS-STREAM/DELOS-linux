package com.limelight.shell.link

import com.limelight.shell.platform.Context
import java.io.File

/**
 * The kind of network the PC is on right now: the interface of the default route (/proc/net/route) is Wi-Fi when the kernel
 * lists it as wireless, Ethernet when it is a physical Ethernet device; anything else (a VPN, a bridge, no route) is OTHER.
 */
internal fun currentTransport(@Suppress("UNUSED_PARAMETER") context: Context): LinkTransport {
    val iface = defaultRouteInterface() ?: return LinkTransport.OTHER
    val dir = File("/sys/class/net", iface)
    return when {
        File(dir, "wireless").exists() || File(dir, "phy80211").exists() -> LinkTransport.WIFI
        File(dir, "device").exists() && File(dir, "type").readTextOrNull()?.trim() == ARPHRD_ETHER -> LinkTransport.ETHERNET
        else -> LinkTransport.OTHER
    }
}

/** Runs the calling probe receiver thread at the JVM's highest priority (Android uses audio priority). */
internal fun raiseReceiverPriority() {
    Thread.currentThread().priority = Thread.MAX_PRIORITY
}

/** ARPHRD_ETHER, the kernel's device type of Ethernet (and of Wi-Fi, told apart by `wireless`). */
private const val ARPHRD_ETHER = "1"

/** The interface of the IPv4 default route with the lowest metric, or null without one. */
private fun defaultRouteInterface(): String? = File("/proc/net/route").readTextOrNull()?.lineSequence()?.drop(1)
    ?.map { it.trim().split(Regex("\\s+")) }
    ?.filter { it.size > 6 && it[1] == "00000000" }
    ?.minByOrNull { it[6].toIntOrNull() ?: Int.MAX_VALUE }
    ?.get(0)

private fun File.readTextOrNull(): String? = runCatching { readText() }.getOrNull()
