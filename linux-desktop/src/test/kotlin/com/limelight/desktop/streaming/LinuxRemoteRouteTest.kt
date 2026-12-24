// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import java.io.File
import java.net.InetAddress
import java.net.NetworkInterface
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class LinuxRemoteRouteTest {
    @Test fun vpnAndMobileInterfacesAreRemote() {
        val net = Files.createTempDirectory("delos-sys-class-net").toFile()
        fun device(name: String, type: String, uevent: String = "INTERFACE=$name\n", tun: Boolean = false) = File(net, name).run {
            mkdirs()
            File(this, "type").writeText("$type\n")
            File(this, "uevent").writeText(uevent)
            if (tun) File(this, "tun_flags").writeText("0x1001\n")
        }
        try {
            device("enp5s0", "1")
            device("wlan0", "1", "DEVTYPE=wlan\nINTERFACE=wlan0\n")
            device("br0", "1", "DEVTYPE=bridge\nINTERFACE=br0\n")
            // The names are the user's to choose: what the kernel says decides
            device("home", "65534", "DEVTYPE=wireguard\nINTERFACE=home\n")
            device("tailscale0", "65534", tun = true)
            device("ztabc", "1", tun = true)
            device("ppp0", "512")
            device("wwan0", "65534", "DEVTYPE=wwan\nINTERFACE=wwan0\n")
            val remote = net.list().orEmpty().filter { LinuxRemoteRoute.isRemote(it, net) }.toSet()
            assertEquals(setOf("home", "tailscale0", "ztabc", "ppp0", "wwan0"), remote)
            assertEquals(false, LinuxRemoteRoute.isRemote("gone", net))
        } finally {
            net.deleteRecursively()
        }
    }

    @Test fun theRouteToAnAddressNamesItsInterface() {
        val loopback = NetworkInterface.getByInetAddress(InetAddress.getByName("127.0.0.1")).name
        assertEquals(loopback, LinuxRemoteRoute.interfaceTo("127.0.0.1", 47989))
        assertEquals(null, LinuxRemoteRoute.interfaceTo("no such host.invalid", 47989))
    }
}
