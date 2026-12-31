// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.discovery.DiscoveredGameStreamHosts
import com.limelight.desktop.discovery.GameStreamHostProbe
import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.discovery.LinuxMdnsNetworkTopology
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets

class GameStreamHostProbeTest {
    @Test fun probesCustomMdnHttpPortAndRequiresActualGameStreamIdentity() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val requests = mutableListOf<String>()
        server.createContext("/serverinfo") { exchange ->
            requests += exchange.requestURI.toString()
            val xml = serverInfo().toByteArray(StandardCharsets.UTF_8)
            exchange.sendResponseHeaders(200, xml.size.toLong())
            exchange.responseBody.use { it.write(xml) }
        }
        server.start()
        try {
            val details = GameStreamHostProbe().probe("127.0.0.1", server.address.port)
            assertEquals("host-uuid-01", details.serverId)
            assertEquals("GAME-PC", details.hostname)
            assertEquals("7.1.431", details.appVersion)
            assertEquals(47995, details.httpsPort)
            assertTrue(requests.single().startsWith("/serverinfo?"))
        } finally { server.stop(0) }
    }

    @Test fun rejectsOtherHttpServicesMalformedIdsAndFailedGameStreamStatus() {
        val probe = GameStreamHostProbe()
        assertThrows(IOException::class.java) { probe.parse("<html><body>router</body></html>") }
        assertThrows(IOException::class.java) { probe.parse(serverInfo(id = "../../other")) }
        assertThrows(IOException::class.java) { probe.parse(serverInfo(status = "404")) }
        assertThrows(IOException::class.java) { probe.parse(serverInfo(version = "Sunshine")) }
    }

    @Test fun acceptsPhysicalSunshineServerInfoFixture() {
        val details = GameStreamHostProbe().parse(SUNSHINE_SERVER_INFO)
        assertEquals("7B07F9D9-F6F6-FE2C-7310-325CCFC2A465", details.serverId)
        assertEquals("Lees-Pc", details.hostname)
        assertEquals("7.1.431.-1", details.appVersion)
        assertEquals(47984, details.httpsPort)
    }

    @Test fun mdnsInterfacePolicyKeepsReachableEthernetAndVpnButSkipsContainerBridges() {
        assertTrue(LinuxMdnsNetworkTopology.accepts("enp2s0", isUp = true, isLoopback = false))
        assertEquals(false, LinuxMdnsNetworkTopology.accepts("enp2s0", isUp = false, isLoopback = false))
        assertEquals(false, LinuxMdnsNetworkTopology.accepts("lo", isUp = true, isLoopback = true))
        assertEquals(false, LinuxMdnsNetworkTopology.accepts("docker0", isUp = true, isLoopback = false))
        assertEquals(false, LinuxMdnsNetworkTopology.accepts("veth14af3c", isUp = true, isLoopback = false))
        assertEquals(false, LinuxMdnsNetworkTopology.accepts("br-012345abcdef", isUp = true, isLoopback = false))
        assertTrue("Tailscale is a legitimate route for a remote host", LinuxMdnsNetworkTopology.accepts("tailscale0", isUp = true, isLoopback = false))
        assertTrue("WireGuard and other VPN paths remain discoverable", LinuxMdnsNetworkTopology.accepts("wg0", isUp = true, isLoopback = false))
        assertTrue("Generic Linux bridges are not assumed to be Docker", LinuxMdnsNetworkTopology.accepts("br-lan", isUp = true, isLoopback = false))
    }

    @Test fun deduplicatesServiceAliasesByHostIdAndRetainsRemainingServiceUntilLastRemoval() {
        val hosts = DiscoveredGameStreamHosts()
        val first = LinuxDiscoveredHost("alias-one", 47989, listOf("192.0.2.1"), serverId = "same-id", displayName = "GAME-PC")
        val second = first.copy(name = "alias-two", addresses = listOf("192.0.2.2"))
        assertEquals(1, hosts.update("alias-one._nvstream", first).size)
        val merged = hosts.update("alias-two._nvstream", second).single()
        assertEquals(listOf("192.0.2.1", "192.0.2.2"), merged.addresses)
        assertEquals(1, hosts.remove("alias-one._nvstream").size)
        assertEquals(emptyList<LinuxDiscoveredHost>(), hosts.remove("alias-two._nvstream"))
    }

    private fun serverInfo(id: String = "host-uuid-01", status: String = "200", version: String = "7.1.431"): String =
        "<root status_code=\"$status\"><hostname>GAME-PC</hostname><uniqueid>$id</uniqueid><appversion>$version</appversion><state>ONLINE</state><HttpsPort>47995</HttpsPort></root>"

    private companion object {
        const val SUNSHINE_SERVER_INFO = """<?xml version="1.0" encoding="utf-8"?>
<root status_code="200"><hostname>Lees-Pc</hostname><appversion>7.1.431.-1</appversion><GfeVersion>3.23.0.74</GfeVersion><uniqueid>7B07F9D9-F6F6-FE2C-7310-325CCFC2A465</uniqueid><HttpsPort>47984</HttpsPort><ExternalPort>47989</ExternalPort><MaxLumaPixelsHEVC>1869449984</MaxLumaPixelsHEVC><mac>00:00:00:00:00:00</mac><LocalIP>192.168.0.42</LocalIP><ServerCodecModeSupport>262913</ServerCodecModeSupport><PairStatus>0</PairStatus><currentgame>0</currentgame><state>SUNSHINE_SERVER_FREE</state></root>"""
    }
}
