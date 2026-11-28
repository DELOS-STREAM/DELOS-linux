// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.storage

import com.limelight.desktop.discovery.LinuxDiscoveredHost
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest

/** XDG cache for actual box-art bytes returned by the paired GameStream host. */
class LinuxHostArtworkStore(cacheDirectory: Path = defaultCacheDirectory()) {
    private val directory = cacheDirectory.toAbsolutePath().normalize().resolve("artwork")

    fun load(host: LinuxDiscoveredHost, appId: Int): ByteArray? {
        require(appId > 0)
        val file = file(host, appId)
        if (!Files.isRegularFile(file)) return null
        val size = Files.size(file)
        require(size in 1..MAX_ART_BYTES.toLong()) { "Cached host artwork has an invalid size" }
        return Files.readAllBytes(file)
    }

    fun save(host: LinuxDiscoveredHost, appId: Int, bytes: ByteArray) {
        require(appId > 0 && bytes.size in 1..MAX_ART_BYTES) { "Host artwork is empty or exceeds the cache limit" }
        Files.createDirectories(directory)
        restrict(directory, DIRECTORY_PERMISSIONS)
        val destination = file(host, appId)
        val temporary = Files.createTempFile(directory, ".delos-artwork-", ".tmp")
        try {
            restrict(temporary, FILE_PERMISSIONS)
            Files.write(temporary, bytes)
            try { Files.move(temporary, destination, ATOMIC_MOVE, REPLACE_EXISTING) }
            catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(temporary, destination, REPLACE_EXISTING) }
            restrict(destination, FILE_PERMISSIONS)
        } finally { Files.deleteIfExists(temporary) }
    }

    private fun file(host: LinuxDiscoveredHost, appId: Int): Path = directory.resolve("${digest(host.key)}-$appId.img")
    private fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private fun restrict(path: Path, permissions: Set<PosixFilePermission>) {
        runCatching { Files.setPosixFilePermissions(path, permissions) }
    }

    companion object {
        private const val MAX_ART_BYTES = 16 * 1024 * 1024
        private val DIRECTORY_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
        private val FILE_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)

        private fun defaultCacheDirectory(): Path = Path.of(
            System.getenv("XDG_CACHE_HOME")?.takeIf(String::isNotBlank)
                ?: Path.of(System.getProperty("user.home"), ".cache").toString(),
            "delos",
        )
    }
}
