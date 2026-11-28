// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.storage

import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest
import java.util.Base64
import java.util.Properties

/** Cache of real host `/applist` responses, scoped to a stable GameStream host identity. */
class LinuxHostAppCache(
    cacheDirectory: Path = defaultCacheDirectory(),
) {
    private val directory = cacheDirectory.toAbsolutePath().normalize().resolve("apps")

    fun load(host: LinuxDiscoveredHost): List<LinuxGameStreamTransport.GameStreamApp>? {
        val file = file(host)
        if (!Files.isRegularFile(file)) return null
        val values = Properties().also { props -> Files.newInputStream(file).use(props::load) }
        require(values.getProperty("version") == "1") { "Unsupported cached game-library version" }
        require(decode(values, "host") == host.key) { "Cached game library belongs to another host" }
        val count = values.getProperty("count")?.toIntOrNull()?.takeIf { it in 0..MAX_APPS }
            ?: error("Cached game-library count is invalid")
        return (0 until count).map { index ->
            val appId = values.getProperty("$index.id")?.toIntOrNull() ?: error("Cached game id is invalid")
            val appIndex = values.getProperty("$index.index")?.toIntOrNull() ?: error("Cached game index is invalid")
            val name = decode(values, "$index.name")
            val uuid = decode(values, "$index.uuid")
            val hdr = values.getProperty("$index.hdr")?.toBooleanStrictOrNull() ?: error("Cached HDR flag is invalid")
            require(name.length <= MAX_FIELD_LENGTH && uuid.length <= MAX_FIELD_LENGTH) { "Cached game-library field is too long" }
            LinuxGameStreamTransport.GameStreamApp(appId, appIndex, name, uuid, hdr)
        }
    }

    fun save(host: LinuxDiscoveredHost, apps: List<LinuxGameStreamTransport.GameStreamApp>) {
        require(apps.size <= MAX_APPS) { "Host returned too many applications to cache" }
        require(apps.all { it.name.length <= MAX_FIELD_LENGTH && it.uuid.length <= MAX_FIELD_LENGTH }) {
            "Host returned an application field that is too long to cache"
        }
        Files.createDirectories(directory)
        restrict(directory, DIRECTORY_PERMISSIONS)
        val values = Properties().apply {
            setProperty("version", "1")
            setProperty("host", encode(host.key))
            setProperty("count", apps.size.toString())
            apps.forEachIndexed { index, app ->
                setProperty("$index.id", app.id.toString())
                setProperty("$index.index", app.index.toString())
                setProperty("$index.name", encode(app.name))
                setProperty("$index.uuid", encode(app.uuid))
                setProperty("$index.hdr", app.hdr.toString())
            }
        }
        val bytes = ByteArrayOutputStream().also { values.store(it, "DELOS cached GameStream application list") }.toByteArray()
        val destination = file(host)
        val temporary = Files.createTempFile(directory, ".delos-library-", ".tmp")
        try {
            restrict(temporary, FILE_PERMISSIONS)
            FileChannel.open(temporary, WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            try { Files.move(temporary, destination, ATOMIC_MOVE, REPLACE_EXISTING) }
            catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(temporary, destination, REPLACE_EXISTING) }
            restrict(destination, FILE_PERMISSIONS)
        } finally { Files.deleteIfExists(temporary) }
    }

    private fun file(host: LinuxDiscoveredHost): Path = directory.resolve("${digest(host.key)}.properties")
    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    private fun encode(value: String): String = Base64.getUrlEncoder().withoutPadding().encodeToString(value.toByteArray(Charsets.UTF_8))
    private fun decode(values: Properties, key: String): String = runCatching {
        String(Base64.getUrlDecoder().decode(values.getProperty(key)), Charsets.UTF_8)
    }.getOrElse { error("Cached game-library field is malformed") }

    private fun restrict(path: Path, permissions: Set<PosixFilePermission>) {
        runCatching { Files.setPosixFilePermissions(path, permissions) }
    }

    companion object {
        private const val MAX_APPS = 2048
        private const val MAX_FIELD_LENGTH = 4096
        private val DIRECTORY_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
        private val FILE_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)

        private fun defaultCacheDirectory(): Path = Path.of(
            System.getenv("XDG_CACHE_HOME")?.takeIf(String::isNotBlank)
                ?: Path.of(System.getProperty("user.home"), ".cache").toString(),
            "delos",
        )
    }
}
