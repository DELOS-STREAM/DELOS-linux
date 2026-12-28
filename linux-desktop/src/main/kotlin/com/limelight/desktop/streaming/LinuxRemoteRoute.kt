// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import java.io.File
import java.io.IOException
import java.net.InetAddress
import com.limelight.nvstream.HostRoute
import com.limelight.nvstream.StreamConfiguration

internal object LinuxRemoteRoute {
    fun location(address: String, port: Int): Int = try {
        val host = InetAddress.getByName(address)
        val route = HostRoute.to(host, port)
        if (route == null) HostRoute.location(host, false, 0, false, false) else {
            val device = route.device
            HostRoute.location(host, true, device.mtu, device.isPointToPoint || isRemote(device.name), route.isOnLink(host))
        }
    } catch (e: IOException) {
        StreamConfiguration.STREAM_CFG_AUTO
    } catch (e: SecurityException) {
        StreamConfiguration.STREAM_CFG_AUTO
    }

    /**
     * What the kernel says about interface [name] under [net]: a tun or tap device (OpenVPN, Tailscale, ZeroTier) has tun_flags,
     * WireGuard and mobile modems name their type, and PPP (L2TP, PPTP, older modems) has a link type of its own.
     */
    fun isRemote(name: String, net: File = File("/sys/class/net")): Boolean {
        val device = File(net, name)
        if (HostRoute.isTunnelName(name) || name.startsWith("wwan") || File(device, "tun_flags").exists()) return true
        val type = runCatching { File(device, "uevent").readLines() }.getOrDefault(emptyList())
            .firstOrNull { it.startsWith("DEVTYPE=") }?.substringAfter('=')
        if (type == "wireguard" || type == "wwan") return true
        return runCatching { File(device, "type").readText().trim() }.getOrNull() == ARPHRD_PPP
    }

    private const val ARPHRD_PPP = "512"
}
