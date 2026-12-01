// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.discovery.DiscoveredGameStreamHosts
import com.limelight.desktop.discovery.GameStreamHostProbe
import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.discovery.LinuxMdnsNetworkTopology
import com.limelight.desktop.discovery.combineGameStreamHosts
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

    @Test fun canCancelAnInFlightDiscoveryRequestBeforeSessionSetup() {
        val requestStarted = java.util.concurrent.CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/serverinfo") { exchange ->
            requestStarted.countDown()
            try {
                Thread.sleep(5000)
                val body = serverInfo().toByteArray(StandardCharsets.UTF_8)
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            } catch (_: Exception) { }
        }
        server.start()
        val probe = GameStreamHostProbe(connectTimeoutMs = 1000, readTimeoutMs = 7000)
        val failure = java.util.concurrent.atomic.AtomicReference<Throwable?>()
        val worker = Thread {
            try { probe.probe("127.0.0.1", server.address.port) }
            catch (caught: Throwable) { failure.set(caught) }
        }
        try {
            worker.start()
            assertTrue(requestStarted.await(2, java.util.concurrent.TimeUnit.SECONDS))
            probe.cancelInFlight()
            worker.join(2000)
            assertTrue("Discovery probe cancellation unblocks the pending serverinfo request", !worker.isAlive)
            assertTrue(failure.get() is IOException)
        } finally {
            probe.cancelInFlight()
            server.stop(0)
        }
    }

    @Test fun acceptsPhysicalSunshineServerInfoFixtureAndLeavesUnpairedOnlineHostVisible() {
        val details = GameStreamHostProbe().parse(SUNSHINE_SERVER_INFO)
        assertEquals("7B07F9D9-F6F6-FE2C-7310-325CCFC2A465", details.serverId)
        assertEquals("Lees-Pc", details.hostname)
        assertEquals("7.1.431.-1", details.appVersion)
        assertEquals(47984, details.httpsPort)
        val online = LinuxDiscoveredHost(
            "Lees-Pc._nvstream._tcp.local.", 47989, listOf("192.168.0.42"),
            serverId = details.serverId, displayName = details.hostname,
        )
        val visible = combineGameStreamHosts(listOf(online), emptyList()) { false }
        assertEquals(1, visible.size)
        assertTrue(visible.single().online)
        assertEquals(false, visible.single().paired)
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

    @Test fun offlineKnownHostsAreShownOnlyWhenPairedAndOnlineAliasGetsPairedStatus() {
        val pairedOffline = LinuxDiscoveredHost("paired-service", 47989, listOf("192.0.2.60"), serverId = "paired-id", displayName = "PAIRED PC")
        val staleManual = LinuxDiscoveredHost("old-manual", 47989, listOf("192.0.2.61"), displayName = "OLD PC")
        val onlineAlias = LinuxDiscoveredHost("current-service", 48000, listOf("192.0.2.62"), serverId = "paired-id", displayName = "PAIRED PC")
        val visible = combineGameStreamHosts(listOf(onlineAlias), listOf(pairedOffline, staleManual)) { it.serverId == "paired-id" }
        assertEquals(1, visible.size)
        assertEquals("PAIRED PC", visible.single().displayName)
        assertTrue(visible.single().online)
        assertTrue(visible.single().paired)

        val offline = combineGameStreamHosts(emptyList(), listOf(pairedOffline, staleManual)) { it.serverId == "paired-id" }
        assertEquals(listOf(pairedOffline.copy(online = false, paired = true)), offline)
    }

    private fun serverInfo(id: String = "host-uuid-01", status: String = "200", version: String = "7.1.431"): String =
        "<root status_code=\"$status\"><hostname>GAME-PC</hostname><uniqueid>$id</uniqueid><appversion>$version</appversion><state>ONLINE</state><HttpsPort>47995</HttpsPort></root>"

    private companion object {
        const val SUNSHINE_SERVER_INFO = """<?xml version="1.0" encoding="utf-8"?>
<root status_code="200"><hostname>Lees-Pc</hostname><appversion>7.1.431.-1</appversion><GfeVersion>3.23.0.74</GfeVersion><uniqueid>7B07F9D9-F6F6-FE2C-7310-325CCFC2A465</uniqueid><HttpsPort>47984</HttpsPort><ExternalPort>47989</ExternalPort><MaxLumaPixelsHEVC>1869449984</MaxLumaPixelsHEVC><mac>00:00:00:00:00:00</mac><LocalIP>192.168.0.42</LocalIP><ServerCodecModeSupport>262913</ServerCodecModeSupport><PairStatus>0</PairStatus><currentgame>0</currentgame><state>SUNSHINE_SERVER_FREE</state></root>"""
    }
}
