// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.attribute.PosixFilePermission

/** Extracts redistributable DELOS native libraries from the application JAR into an XDG cache. */
object NativeLibraryBundle {
    private val allowed = setOf(
        "libmoonlight-common-c.so",
        "libdelos-core-bridge.so",
        "libdelos-sdl-controller.so",
        "libdelos-trailer.so",
        "libdelos-volume.so",
        "libdelos-hdr.so",
    )

    @Synchronized
    fun extract(name: String, cacheHome: Path = defaultCacheHome()): Path? {
        require(name in allowed) { "Unknown DELOS native library resource" }
        val bytes = NativeLibraryBundle::class.java.getResourceAsStream("/native/linux-x86_64/$name")
            ?.use { input -> input.readNBytes(MAX_LIBRARY_BYTES + 1) } ?: return null
        require(bytes.size in 1..MAX_LIBRARY_BYTES) { "Bundled native library has an invalid size" }
        val root = cacheHome.toAbsolutePath().normalize().resolve("delos/native/linux-x86_64")
        Files.createDirectories(root)
        runCatching { Files.setPosixFilePermissions(root, DIRECTORY_PERMISSIONS) }
        val destination = root.resolve(name)
        if (Files.isRegularFile(destination) && Files.size(destination) == bytes.size.toLong() &&
            Files.readAllBytes(destination).contentEquals(bytes)) return destination
        val temporary = Files.createTempFile(root, ".native-", ".tmp")
        try {
            Files.write(temporary, bytes)
            runCatching { Files.setPosixFilePermissions(temporary, LIBRARY_PERMISSIONS) }
            try { Files.move(temporary, destination, ATOMIC_MOVE, REPLACE_EXISTING) }
            catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(temporary, destination, REPLACE_EXISTING) }
            runCatching { Files.setPosixFilePermissions(destination, LIBRARY_PERMISSIONS) }
        } finally { Files.deleteIfExists(temporary) }
        return destination
    }

    /** Loads the Moonlight core dependency from beside an adapter or the Linux build tree. */
    fun loadMoonlightDependency(adapter: Path): Boolean {
        val core = listOf(
            adapter.toAbsolutePath().parent.resolve("libmoonlight-common-c.so"),
            Path.of("build-linux/core/libmoonlight-common-c.so"),
            Path.of("../build-linux/core/libmoonlight-common-c.so"),
        ).firstOrNull(Files::isRegularFile) ?: extract("libmoonlight-common-c.so") ?: return false
        return try {
            System.load(core.toAbsolutePath().toString())
            true
        } catch (_: Exception) {
            false
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    private const val MAX_LIBRARY_BYTES = 128 * 1024 * 1024
    private val DIRECTORY_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
    private val LIBRARY_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)

    private fun defaultCacheHome(): Path =
        System.getenv("XDG_CACHE_HOME")?.takeIf(String::isNotBlank)?.let(Path::of)
            ?: Path.of(System.getProperty("user.home"), ".cache")
}
