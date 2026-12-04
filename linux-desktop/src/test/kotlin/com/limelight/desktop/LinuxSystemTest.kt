// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.shell.system

import java.io.File
import java.nio.file.Files
import kotlin.test.*

class LinuxSystemTest {
    private fun withRoot(body: (File) -> Unit) {
        val root = Files.createTempDirectory("delos-sys").toFile()
        try { body(root) } finally { root.deleteRecursively() }
    }

    private fun File.put(path: String, text: String = "") = File(this, path).apply { parentFile.mkdirs(); writeText(text) }

    private val route = """
        Iface	Destination	Gateway 	Flags	RefCnt	Use	Metric	Mask		MTU	Window	IRTT
        wlan0	00000000	0100A8C0	0003	0	0	600	00000000	0	0	0
        enp3s0	00000000	0100A8C0	0003	0	0	100	00000000	0	0	0
        enp3s0	0000A8C0	00000000	0001	0	0	100	00FFFFFF	0	0	0
    """.trimIndent()

    @Test fun theDefaultRouteWithTheLowestMetricIsTheNetwork() = withRoot { root ->
        root.put("proc/net/route", route)
        root.put("sys/class/net/enp3s0/address")
        root.put("sys/class/net/wlan0/wireless/.keep")
        assertEquals("enp3s0", LinuxSystem.defaultInterface(root))
        assertFalse(LinuxSystem.isWireless("enp3s0", root))
        assertTrue(LinuxSystem.isWireless("wlan0", root))
    }

    @Test fun wifiAloneIsWifiWithItsSignal() = withRoot { root ->
        root.put("proc/net/route", route.lines().filterNot { it.startsWith("enp3s0") }.joinToString("\n"))
        root.put("sys/class/net/wlan0/phy80211/.keep")
        root.put("proc/net/wireless", """
            Inter-| sta-|   Quality        |   Discarded packets               | Missed | WE
             face | tus | link level noise |  nwid  crypt   frag  retry   misc | beacon | 22
             wlan0: 0000   54.  -56.  -256        0      0      0      0      0        0
        """.trimIndent())
        val iface = LinuxSystem.defaultInterface(root)
        assertEquals("wlan0", iface)
        assertTrue(LinuxSystem.isWireless(iface!!, root))
        assertEquals(-56, LinuxSystem.rssi(iface, root))
        assertEquals(3, LinuxSystem.bars(-56))
    }

    @Test fun noDefaultRouteOrNoKernelFilesIsNoNetwork() = withRoot { root ->
        assertNull(LinuxSystem.defaultInterface(root))
        root.put("proc/net/route", route.lines().first())
        assertNull(LinuxSystem.defaultInterface(root))
    }

    @Test fun theBatteryIsReadFromPowerSupply() = withRoot { root ->
        root.put("sys/class/power_supply/AC/type", "Mains\n")
        root.put("sys/class/power_supply/BAT1/type", "Battery\n")
        root.put("sys/class/power_supply/BAT1/present", "1\n")
        root.put("sys/class/power_supply/BAT1/capacity", "73\n")
        root.put("sys/class/power_supply/BAT1/status", "Charging\n")
        assertEquals(BatteryStatus(.73f, true), LinuxSystem.battery(root))
    }
}
