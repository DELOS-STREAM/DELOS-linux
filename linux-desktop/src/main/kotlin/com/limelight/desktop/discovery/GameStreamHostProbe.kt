// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.discovery

import java.io.IOException
import java.net.Proxy
import java.net.URI
import java.net.HttpURLConnection
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

data class GameStreamServerDetails(val serverId: String, val hostname: String, val appVersion: String, val httpsPort: Int)

/** Validates an mDNS candidate against the GameStream HTTP `/serverinfo` contract used by Android DELOS. */
class GameStreamHostProbe(
    private val connectTimeoutMs: Int = 1200,
    private val readTimeoutMs: Int = 1800,
) {
    private val activeConnections = ConcurrentHashMap.newKeySet<HttpURLConnection>()

    fun probe(address: String, httpPort: Int): GameStreamServerDetails {
        require(httpPort in 1..65535)
        val query = "devicename=DELOS+Linux&uniqueid=${UUID.randomUUID()}&uuid=${UUID.randomUUID()}"
        val uri = URI("http", null, address, httpPort, "/serverinfo", query, null)
        val connection = uri.toURL().openConnection(Proxy.NO_PROXY) as HttpURLConnection
        connection.connectTimeout = connectTimeoutMs
        connection.readTimeout = readTimeoutMs
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Connection", "close")
        activeConnections += connection
        try {
            if (connection.responseCode != 200) throw IOException("GameStream serverinfo returned HTTP ${connection.responseCode}")
            val body = connection.inputStream.use { input ->
                val bytes = input.readNBytes(MAX_RESPONSE_BYTES + 1)
                if (bytes.size > MAX_RESPONSE_BYTES) throw IOException("GameStream serverinfo response is too large")
                bytes.toString(StandardCharsets.UTF_8)
            }
            return parse(body)
        } finally {
            activeConnections.remove(connection)
            connection.disconnect()
        }
    }

    /** Aborts discovery-only serverinfo requests so they cannot contend with session control. */
    fun cancelInFlight() = activeConnections.toList().forEach { runCatching { it.disconnect() } }

    fun parse(xml: String): GameStreamServerDetails {
        val factory = DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isXIncludeAware = false
            isExpandEntityReferences = false
            setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
            setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        }
        val root = factory.newDocumentBuilder().parse(xml.byteInputStream(StandardCharsets.UTF_8)).documentElement
        if (root.tagName != "root" || root.getAttribute("status_code") != "200") {
            throw IOException("Response is not a successful GameStream serverinfo document")
        }
        fun field(name: String): String = root.getElementsByTagName(name).item(0)?.textContent?.trim().orEmpty()
        val id = field("uniqueid")
        if (!HOST_ID.matches(id)) {
            throw IOException("GameStream serverinfo has an invalid host id")
        }
        val appVersion = field("appversion")
        // Android DELOS consumes the major version and accepts host builds such as
        // Sunshine's "7.1.431.-1". The final -1 is a valid unknown patch/build value.
        if (!APP_VERSION.matches(appVersion)) throw IOException("GameStream serverinfo has an invalid app version: ${appVersion.take(64)}")
        val httpsPort = field("HttpsPort").toIntOrNull()?.takeIf { it in 1..65535 } ?: DEFAULT_HTTPS_PORT
        val hostname = field("hostname").ifBlank { id }
        if (hostname.length > 255 || hostname.any(Char::isISOControl) || field("state").isBlank()) {
            throw IOException("GameStream serverinfo is missing valid host identity fields")
        }
        return GameStreamServerDetails(id, hostname, appVersion, httpsPort)
    }

    companion object {
        private const val MAX_RESPONSE_BYTES = 256 * 1024
        private const val DEFAULT_HTTPS_PORT = 47984
        private val APP_VERSION = Regex("[0-9]+(?:\\.-?[0-9]+){1,3}")
        private val HOST_ID = Regex("[A-Za-z0-9-]{1,64}")
    }
}

/** Tracks mDNS instance lifetimes while collapsing multiple records for one GameStream host id. */
class DiscoveredGameStreamHosts {
    private val services = linkedMapOf<String, LinuxDiscoveredHost>()

    @Synchronized fun update(serviceInstance: String, host: LinuxDiscoveredHost): List<LinuxDiscoveredHost> {
        services[serviceInstance] = host
        return snapshot()
    }

    @Synchronized fun remove(serviceInstance: String): List<LinuxDiscoveredHost> {
        services.remove(serviceInstance)
        return snapshot()
    }

    @Synchronized fun clear(): List<LinuxDiscoveredHost> {
        services.clear()
        return emptyList()
    }

    private fun snapshot(): List<LinuxDiscoveredHost> = services.values
        .groupBy { it.key }
        .values
        .map { sameHost ->
            val first = sameHost.first()
            first.copy(addresses = sameHost.flatMap { it.addresses }.distinct().sorted())
        }
        .sortedBy { it.displayName.lowercase() }
}

/** Shows only verified online hosts plus previously paired known hosts that are currently offline. */
fun combineGameStreamHosts(
    onlineHosts: List<LinuxDiscoveredHost>,
    knownHosts: List<LinuxDiscoveredHost>,
    isPaired: (LinuxDiscoveredHost) -> Boolean,
): List<LinuxDiscoveredHost> {
    val result = onlineHosts.distinctBy { it.key }.map { host -> host.copy(online = true, paired = isPaired(host)) }.toMutableList()
    for (known in knownHosts) {
        val paired = isPaired(known)
        val index = result.indexOfFirst { online ->
            if (online.serverId != null && known.serverId != null) online.serverId.equals(known.serverId, true)
            else online.key == known.key || (online.port == known.port && online.addresses.any(known.addresses::contains))
        }
        if (index >= 0) {
            val online = result[index]
            result[index] = online.copy(
                paired = online.paired || paired,
                addresses = (online.addresses + known.addresses).distinct(),
            )
        } else if (paired) {
            result += known.copy(online = false, paired = true)
        }
    }
    return result
}
