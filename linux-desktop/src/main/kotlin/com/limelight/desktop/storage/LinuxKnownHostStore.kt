// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.storage

import com.limelight.desktop.discovery.LinuxDiscoveredHost
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.PosixFilePermission
import java.util.Base64
import java.util.Properties

/** Persistent known-host addresses; authentication material remains in LinuxHostCertificateStore. */
class LinuxKnownHostStore(configDirectory: Path = LinuxProfileStore.defaultConfigDirectory()) {
    private val directory = configDirectory.toAbsolutePath().normalize()
    private val file = directory.resolve("known-hosts.properties")
    private val lock = Any()

    fun load(): List<LinuxDiscoveredHost> = synchronized(lock) {
        if (!Files.isRegularFile(file)) return@synchronized emptyList()
        val values = Properties().also { Files.newInputStream(file).use(it::load) }
        val version = values.getProperty("version")?.toIntOrNull() ?: error("Known-host file version is missing")
        require(version in setOf(1, 2, 3)) { "Unsupported known-host file version" }
        val count = values.getProperty("count")?.toIntOrNull() ?: error("Known-host count is missing")
        require(count in 0..MAX_HOSTS) { "Known-host count is outside the supported range" }
        (0 until count).map { index ->
            val name = decode(values, "$index.name")
            val displayName = if (version >= 2) decode(values, "$index.displayName") else name
            val serverId = if (version >= 2) values.getProperty("$index.serverId")?.let { decode(values, "$index.serverId") } else null
            require(displayName.isNotBlank() && displayName.length <= 253 && displayName.none(Char::isISOControl)) { "Known-host display name is invalid" }
            val port = values.getProperty("$index.port")?.toIntOrNull()?.takeIf { it in 1..65535 }
                ?: error("Known-host port is invalid")
            val httpsPort = if (version >= 3) values.getProperty("$index.httpsPort")?.toIntOrNull()?.takeIf { it in 1..65535 }
                ?: error("Known-host HTTPS port is invalid") else 47984
            val addressCount = values.getProperty("$index.addressCount")?.toIntOrNull()?.takeIf { it in 1..8 }
                ?: error("Known-host address count is invalid")
            val addresses = (0 until addressCount).map { decode(values, "$index.address.$it") }
            validateHost(name, port, httpsPort, addresses, displayName, serverId)
            LinuxDiscoveredHost(name, port, addresses, serverId = serverId, displayName = displayName, online = false, httpsPort = httpsPort)
        }
    }

    fun add(host: LinuxDiscoveredHost) = synchronized(lock) {
        validateHost(host.name, host.port, host.httpsPort, host.addresses, host.displayName, host.serverId)
        val hosts = load().filterNot { existing -> sameIdentity(existing, host) } + host.copy(addresses = host.addresses.distinct(), online = false)
        require(hosts.size <= MAX_HOSTS) { "At most $MAX_HOSTS known hosts can be saved" }
        write(hosts)
    }

    fun remove(key: String) = synchronized(lock) { write(load().filterNot { it.key == key }) }

    private fun write(hosts: List<LinuxDiscoveredHost>) {
        val values = Properties().apply {
            setProperty("version", "3")
            setProperty("count", hosts.size.toString())
            hosts.forEachIndexed { index, host ->
                setProperty("$index.name", encode(host.name))
                setProperty("$index.displayName", encode(host.displayName))
                host.serverId?.let { setProperty("$index.serverId", encode(it)) }
                setProperty("$index.port", host.port.toString())
                setProperty("$index.httpsPort", host.httpsPort.toString())
                val addresses = host.addresses.distinct()
                setProperty("$index.addressCount", addresses.size.toString())
                addresses.forEachIndexed { addressIndex, address -> setProperty("$index.address.$addressIndex", encode(address)) }
            }
        }
        Files.createDirectories(directory)
        runCatching { Files.setPosixFilePermissions(directory, DIRECTORY_PERMISSIONS) }
        val bytes = ByteArrayOutputStream().also { values.store(it, "DELOS Linux known hosts") }.toByteArray()
        val temporary = Files.createTempFile(directory, ".delos-hosts-", ".tmp")
        try {
            runCatching { Files.setPosixFilePermissions(temporary, FILE_PERMISSIONS) }
            FileChannel.open(temporary, WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            try { Files.move(temporary, file, ATOMIC_MOVE, REPLACE_EXISTING) }
            catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(temporary, file, REPLACE_EXISTING) }
            runCatching { Files.setPosixFilePermissions(file, FILE_PERMISSIONS) }
        } finally { Files.deleteIfExists(temporary) }
    }

    private fun decode(values: Properties, key: String): String =
        runCatching { String(Base64.getUrlDecoder().decode(values.getProperty(key)), Charsets.UTF_8) }
            .getOrElse { error("Known-host field is malformed") }

    private fun encode(value: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))

    private fun validateHost(name: String, port: Int, httpsPort: Int, addresses: List<String>, displayName: String, serverId: String?) {
        require(name.isNotBlank() && name.length <= 253 && name.none(Char::isISOControl)) { "Host name is invalid" }
        require(displayName.isNotBlank() && displayName.length <= 253 && displayName.none(Char::isISOControl)) { "Host display name is invalid" }
        require(serverId == null || serverId.matches(Regex("[A-Za-z0-9-]{1,64}"))) { "Known-host server id is invalid" }
        require(port in 1..65535 && httpsPort in 1..65535 && addresses.size in 1..8) { "Host port or address list is invalid" }
        require(addresses.all { it.isNotBlank() && it.length <= 253 && it.none(Char::isISOControl) }) { "Host address is invalid" }
    }

    private fun sameIdentity(left: LinuxDiscoveredHost, right: LinuxDiscoveredHost): Boolean =
        if (left.serverId != null && right.serverId != null) left.serverId.equals(right.serverId, ignoreCase = true)
        else left.name.equals(right.name, ignoreCase = true) && left.port == right.port

    private companion object {
        const val MAX_HOSTS = 64
        val DIRECTORY_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
        val FILE_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
    }
}
