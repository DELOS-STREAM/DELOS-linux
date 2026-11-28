// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.discovery.DiscoveredGameStreamHosts
import com.limelight.desktop.discovery.GameStreamHostProbe
import com.limelight.desktop.discovery.LinuxDiscoveredHost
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
}
