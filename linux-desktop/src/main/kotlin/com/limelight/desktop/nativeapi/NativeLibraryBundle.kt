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
        "libdelos-core-fallback.so",
        "libdelos-sdl-controller.so",
        "libdelos-trailer.so",
        "libdelos-volume.so",
        "libdelos-hdr.so",
        // Debug builds only (NativeXboxTransport)
        "libdelos-xbox-transport.so",
    )

    fun extract(name: String, cacheHome: Path = defaultCacheHome()): Path? = extract(name, cacheHome, ::bundled)

    /**
     * [resource] reads a bundled file's bytes (the JAR's, or a test's); null when this build bundles none. The third-party libraries a
     * portable release carries ([BUNDLED_LIST], tools/linux/build-bundled-natives.sh) are unpacked first, beside the natives, where
     * their RUNPATH `$ORIGIN` finds them (DELOS-STREAM/DELOS-linux#18).
     */
    @Synchronized
    internal fun extract(name: String, cacheHome: Path, resource: (String) -> ByteArray?): Path? {
        require(name in allowed) { "Unknown DELOS native library resource" }
        val bytes = resource(name) ?: return null
        val root = cacheRoot(cacheHome)
        Files.createDirectories(root)
        runCatching { Files.setPosixFilePermissions(root, DIRECTORY_PERMISSIONS) }
        if (dependenciesExtracted.add(root)) {
            try {
                bundledDependencies(resource).forEach { dependency ->
                    install(root, dependency, checkNotNull(resource(dependency)) { "Listed bundled library is missing" })
                }
            } catch (failure: Exception) {
                dependenciesExtracted.remove(root)
                throw failure
            }
        }
        return install(root, name, bytes)
    }

    /** The third-party libraries listed in [BUNDLED_LIST]; empty when the natives use the system's. */
    private fun bundledDependencies(resource: (String) -> ByteArray?): List<String> {
        val names = resource(BUNDLED_LIST)?.toString(Charsets.UTF_8)?.lineSequence()?.map(String::trim)?.filter(String::isNotEmpty)?.toList()
            ?: return emptyList()
        names.forEach { require(BUNDLED_NAME.matches(it) && it !in allowed) { "Invalid bundled library name" } }
        return names
    }

    /** Writes [bytes] to [root]/[name] unless that file already holds exactly them. */
    private fun install(root: Path, name: String, bytes: ByteArray): Path {
        require(bytes.size in 1..MAX_LIBRARY_BYTES) { "Bundled native library has an invalid size" }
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

    /** Loads the Moonlight core dependency of [adapter] ([moonlightDependency]); a failure is recorded in [NativeLoadFailures]. */
    fun loadMoonlightDependency(adapter: Path): Boolean {
        val core = try {
            moonlightDependency(adapter, defaultCacheHome(), ::bundled)
        } catch (failure: Exception) {
            NativeLoadFailures.record(MOONLIGHT_CORE, failure)
            null
        } ?: return false
        return load(core)
    }

    /**
     * The Moonlight core for [adapter]. An adapter extracted to the cache takes the core bundled with it, through [extract]'s byte
     * comparison: a core an older DELOS left in the cache is replaced, never trusted (DELOS-STREAM/DELOS-linux#18). An adapter from a
     * build tree (development) takes the core beside it or the Linux build tree's.
     */
    internal fun moonlightDependency(adapter: Path, cacheHome: Path, resource: (String) -> ByteArray?): Path? {
        val directory = adapter.toAbsolutePath().normalize().parent
        if (directory == cacheRoot(cacheHome)) return extract(MOONLIGHT_CORE, cacheHome, resource)
        return listOf(
            directory.resolve(MOONLIGHT_CORE),
            Path.of("build-linux/core/$MOONLIGHT_CORE"),
            Path.of("../build-linux/core/$MOONLIGHT_CORE"),
        ).firstOrNull(Files::isRegularFile) ?: extract(MOONLIGHT_CORE, cacheHome, resource)
    }

    /** Loads [library] into the JVM; a library the dynamic linker refuses (a missing dependency) is recorded and gives false. */
    fun load(library: Path): Boolean = try {
        System.load(library.toAbsolutePath().toString())
        true
    } catch (failure: UnsatisfiedLinkError) {
        NativeLoadFailures.record(library.fileName.toString(), failure)
        false
    }

    private const val MOONLIGHT_CORE = "libmoonlight-common-c.so"
    /** The release's list of bundled third-party libraries, one SONAME per line (tools/linux/build-bundled-natives.sh). */
    private const val BUNDLED_LIST = "bundled-libraries.txt"
    private val BUNDLED_NAME = Regex("lib[A-Za-z0-9_+-]+(\\.[A-Za-z0-9_+-]+)*\\.so(\\.[0-9]+)+")
    /** Cache directories whose bundled third-party libraries this process has already unpacked. */
    private val dependenciesExtracted = mutableSetOf<Path>()
    private const val MAX_LIBRARY_BYTES = 128 * 1024 * 1024
    private val DIRECTORY_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
    private val LIBRARY_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)

    private fun bundled(name: String): ByteArray? =
        NativeLibraryBundle::class.java.getResourceAsStream("/native/linux-x86_64/$name")
            ?.use { input -> input.readNBytes(MAX_LIBRARY_BYTES + 1) }

    private fun cacheRoot(cacheHome: Path): Path = cacheHome.toAbsolutePath().normalize().resolve("delos/native/linux-x86_64")

    private fun defaultCacheHome(): Path =
        System.getenv("XDG_CACHE_HOME")?.takeIf(String::isNotBlank)?.let(Path::of)
            ?: Path.of(System.getProperty("user.home"), ".cache")
}
