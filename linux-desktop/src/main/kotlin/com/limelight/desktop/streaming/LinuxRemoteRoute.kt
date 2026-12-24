// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import java.io.File
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.NetworkInterface

/**
 * Whether the PC is reached through a VPN or a mobile connection, which Android always streams over as a remote connection
 * (NvConnection.java:183-193, detectServerConnectionType). Android asks for the active network's transport; Linux has the interface
 * its route to the PC leaves by, which also tells a VPN that carries only some addresses.
 */
internal object LinuxRemoteRoute {
    fun isRemote(address: String, port: Int): Boolean = interfaceTo(address, port)?.let { isRemote(it) } == true

    /** The interface the system routes [address] through; connecting a datagram socket looks the route up and sends nothing. */
    fun interfaceTo(address: String, port: Int): String? = runCatching {
        DatagramSocket().use { socket ->
            socket.connect(InetSocketAddress(address, port))
            NetworkInterface.getByInetAddress(socket.localAddress)?.name
        }
    }.getOrNull()

    /**
     * What the kernel says about interface [name] under [net]: a tun or tap device (OpenVPN, Tailscale, ZeroTier) has tun_flags,
     * WireGuard and mobile modems name their type, and PPP (L2TP, PPTP, older modems) has a link type of its own.
     */
    fun isRemote(name: String, net: File = File("/sys/class/net")): Boolean {
        val device = File(net, name)
        if (File(device, "tun_flags").exists()) return true
        val type = runCatching { File(device, "uevent").readLines() }.getOrDefault(emptyList())
            .firstOrNull { it.startsWith("DEVTYPE=") }?.substringAfter('=')
        if (type == "wireguard" || type == "wwan") return true
        return runCatching { File(device, "type").readText().trim() }.getOrNull() == ARPHRD_PPP
    }

    private const val ARPHRD_PPP = "512"
}
