// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import java.nio.file.StandardOpenOption.READ
import java.nio.charset.StandardCharsets
import java.nio.channels.FileChannel
import java.nio.ByteBuffer
import com.limelight.desktop.discovery.LinuxDiscoveredHost
import com.limelight.desktop.protocol.LinuxClientIdentity
import com.limelight.desktop.protocol.LinuxGameStreamTransport
import com.limelight.desktop.storage.LinuxDesktopSettings
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.UUID

/**
 * Experimental process boundary for Moonlight Qt's mature native streaming session.
 * The worker owns its SDL window, FFmpeg decoder, renderer, pacer, audio and input lifecycle;
 * DELOS retains its Compose shell and supplies its already-paired identity and pinned host cert.
 */
class MoonlightQtWorker(
    private val executable: Path = defaultExecutable(),
    private val logDirectory: Path = Path.of(
        System.getenv("XDG_STATE_HOME") ?: Path.of(System.getProperty("user.home"), ".local", "state").toString(),
        "delos", "moonlight-worker",
    ),
) {
    data class Request(
        val host: LinuxDiscoveredHost,
        val app: LinuxGameStreamTransport.GameStreamApp,
        val hostCertificate: X509Certificate,
        val identity: LinuxClientIdentity,
        val settings: LinuxDesktopSettings,
    )

    class Session internal constructor(
        val process: Process,
        val logFile: Path,
        private val profileDirectory: Path,
    ) : AutoCloseable {
        fun isAlive(): Boolean = process.isAlive
        fun waitFor(): Int = process.waitFor()

        /** Ends the worker in at most [STOP_GRACE_SECONDS] + [KILL_WAIT_SECONDS] and removes its profile; never blocks longer. */
        override fun close() {
            if (process.isAlive) {
                process.destroy()
                if (!process.waitFor(STOP_GRACE_SECONDS, java.util.concurrent.TimeUnit.SECONDS)) {
                    process.destroyForcibly().waitFor(KILL_WAIT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
                }
            }
            LIVE.remove(this)
            runCatching { deleteTree(profileDirectory) }
        }
    }

    fun start(request: Request): Session {
        val resolvedExecutable = resolveExecutable(executable)
        require(request.host.paired) { "Moonlight Qt worker requires a paired DELOS host" }
        require(request.host.serverId?.isNotBlank() == true) { "Moonlight Qt worker requires the validated GameStream server ID" }
        require(request.host.addresses.isNotEmpty()) { "Moonlight Qt worker requires a validated host address" }
        require(request.app.id > 0 && request.app.name.isNotBlank()) { "Moonlight Qt worker requires a real host application" }
        // The title is a positional argument: one starting with '-' would be read as a worker option.
        require(!request.app.name.startsWith("-")) { "This game's name starts with '-', which the Moonlight worker cannot launch; rename it on the PC" }

        Files.createDirectories(logDirectory)
        restrict(logDirectory, DIRECTORY_PERMISSIONS)
        sweepStaleProfilesOnce()
        // The profile holds the client's private key: created owner-only (no window with wider rights), under the
        // per-user runtime directory, which logout clears.
        val profile = Files.createTempDirectory(profileRoot(), PROFILE_PREFIX, ownerOnly(DIRECTORY_PERMISSIONS))
        val configRoot = Files.createDirectories(profile.resolve("config/Moonlight Game Streaming Project"))
        restrict(configRoot, DIRECTORY_PERMISSIONS)
        val configPath = configRoot.resolve("Moonlight.conf")
        Files.createFile(configPath, ownerOnly(FILE_PERMISSIONS))
        Files.writeString(configPath, createQSettingsProfile(request))

        runCatching { pruneLogs(logDirectory) }
        val logFile = logDirectory.resolve("worker-${System.currentTimeMillis()}-${UUID.randomUUID()}.log")
        System.err.println("[DELOS selection] worker handoff profileAppId=${request.app.id} lookup=case-insensitive-title; HTTP appid is resolved by the unchanged worker")
        val command = command(resolvedExecutable, request)
        val builder = ProcessBuilder(command)
            .directory(profile.toFile())
            .redirectErrorStream(true)
            .redirectOutput(logFile.toFile())
        builder.environment()["XDG_CONFIG_HOME"] = profile.resolve("config").toString()
        builder.environment()["XDG_CACHE_HOME"] = profile.resolve("cache").toString()
        builder.environment()["XDG_DATA_HOME"] = profile.resolve("data").toString()
        return try {
            Session(builder.start(), logFile, profile).also(LIVE::add)
        } catch (failure: Throwable) {
            deleteTree(profile)
            throw failure
        }
    }

    fun command(executable: Path, request: Request): List<String> = buildList {
        add(executable.toString())
        addAll(listOf("stream", request.host.addresses.first(), request.app.name))
        addAll(listOf("--resolution", "${request.settings.width}x${request.settings.height}"))
        addAll(listOf("--fps", request.settings.framesPerSecond.toString()))
        addAll(listOf("--bitrate", request.settings.bitrateKbps.toString()))
        addAll(listOf("--display-mode", if (request.settings.fullscreen) "fullscreen" else "windowed"))
        addAll(listOf("--video-codec", if (request.settings.codec.name == "H264") "H.264" else "HEVC"))
        addAll(listOf("--video-decoder", if (request.settings.decoder.name == "SOFTWARE") "software" else "auto"))
        addAll(listOf("--audio-config", when (request.settings.audioChannels) { 2 -> "stereo"; 6 -> "5.1-surround"; 8 -> "7.1-surround"; else -> error("Unsupported Moonlight audio channel count") }))
        addAll(listOf("--delos-worker", "--vsync"))
        add(if (request.settings.framePacing) "--frame-pacing" else "--no-frame-pacing")
        add("--no-hdr")
    }

    private fun resolveExecutable(requested: Path): Path {
        if (requested.parent != null || requested.isAbsolute) {
            require(Files.isRegularFile(requested) && Files.isExecutable(requested)) {
                "Moonlight Qt worker is not executable: $requested"
            }
            return requested.toAbsolutePath().normalize()
        }
        val match = System.getenv("PATH").orEmpty().split(java.io.File.pathSeparator)
            .asSequence().map { Path.of(it).resolve(requested) }
            .firstOrNull { Files.isRegularFile(it) && Files.isExecutable(it) }
        return match ?: error("Moonlight Qt worker '${requested.fileName}' was not found on PATH; set DELOS_MOONLIGHT_WORKER")
    }

    internal fun createQSettingsProfile(request: Request): String {
        val identity = request.identity
        val pemCertificate = identity.getPemEncodedClientCertificate().toString(Charsets.US_ASCII)
        val privateKeyPem = pem("PRIVATE KEY", identity.getClientPrivateKey().encoded)
        val host = request.host
        val app = request.app
        return buildString {
            appendLine("[General]")
            appendLine("certificate=${byteArray(pemCertificate)}")
            appendLine("key=${byteArray(privateKeyPem)}")
            appendLine("uniqueid=${quoted(identity.uniqueId)}")
            appendLine("width=${request.settings.width}")
            appendLine("height=${request.settings.height}")
            appendLine("fps=${request.settings.framesPerSecond}")
            appendLine("bitrate=${request.settings.bitrateKbps}")
            appendLine("hdr=false")
            appendLine("vsync=true")
            appendLine("framepacing=${request.settings.framePacing}")
            appendLine("quitAppAfter=false")
            appendLine()
            appendLine("[hosts]")
            appendLine("size=1")
            appendLine("1\\hostname=${quoted(host.name)}")
            appendLine("1\\customname=true")
            appendLine("1\\uuid=${quoted(host.serverId.orEmpty())}")
            appendLine("1\\mac=${byteArray("")}")
            appendLine("1\\localaddress=")
            appendLine("1\\localport=${host.port}")
            appendLine("1\\remoteaddress=")
            appendLine("1\\remoteport=${host.port}")
            appendLine("1\\ipv6address=")
            appendLine("1\\ipv6port=${host.port}")
            appendLine("1\\manualaddress=${quoted(host.addresses.first())}")
            appendLine("1\\manualport=${host.port}")
            appendLine("1\\srvcert=${byteArray(pem("CERTIFICATE", request.hostCertificate.encoded))}")
            appendLine("1\\nvidiasw=false")
            appendLine("1\\apps\\size=1")
            appendLine("1\\apps\\1\\name=${quoted(app.name)}")
            appendLine("1\\apps\\1\\id=${app.id}")
            appendLine("1\\apps\\1\\hdr=${app.hdr}")
            appendLine("1\\apps\\1\\appcollector=false")
            appendLine("1\\apps\\1\\hidden=false")
            appendLine("1\\apps\\1\\directlaunch=false")
        }
    }

    private fun byteArray(value: String): String = "@ByteArray(${value.replace("\\", "\\\\").replace("\r", "").replace("\n", "\\n")})"
    /** A Qt INI string value in double quotes, so a comma or a leading space stays part of the text (no list). */
    private fun quoted(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "\\r").replace("\n", "\\n") + "\""
    private fun pem(label: String, encoded: ByteArray): String = buildString {
        appendLine("-----BEGIN $label-----")
        appendLine(Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(encoded))
        append("-----END $label-----\n")
    }

    private fun restrict(path: Path, permissions: Set<PosixFilePermission>) {
        runCatching { Files.setPosixFilePermissions(path, permissions) }
    }

    companion object {
        /** The last DELOS_STREAM_ERROR the worker wrote to [logFile] (its tail), cleaned and shortened; null when none. */
        fun failureMessage(logFile: Path): String? = runCatching {
    if (!Files.isRegularFile(logFile)) return@runCatching null
    val size = Files.size(logFile)
    val offset = (size - MAX_WORKER_LOG_TAIL_BYTES).coerceAtLeast(0)
    val buffer = ByteBuffer.allocate((size - offset).toInt())
    FileChannel.open(logFile, READ).use { channel ->
        channel.position(offset)
        while (buffer.hasRemaining() && channel.read(buffer) > 0) Unit
    }
    buffer.flip()
    val text = StandardCharsets.UTF_8.decode(buffer).toString()
    Regex("DELOS_STREAM_ERROR:([^\\r\\n\\\"]+)").findAll(text).lastOrNull()?.groupValues?.get(1)
        ?.replace(Regex("[\\p{Cntrl}]+"), " ")?.trim()?.take(MAX_WORKER_ERROR_LENGTH)
}.getOrNull()

        private const val MAX_WORKER_LOG_TAIL_BYTES = 1024 * 1024L
        private const val MAX_WORKER_ERROR_LENGTH = 500

        private const val PROFILE_PREFIX = "delos-moonlight-profile-"
        private const val STOP_GRACE_SECONDS = 2L
        private const val KILL_WAIT_SECONDS = 2L
        internal const val KEEP_LOGS = 20
        private val LIVE: MutableSet<Session> = java.util.concurrent.ConcurrentHashMap.newKeySet()
        private val swept = java.util.concurrent.atomic.AtomicBoolean(false)

        init {
            // A worker must not outlive DELOS: on exit every live session is stopped, each within its bounded close().
            Runtime.getRuntime().addShutdownHook(Thread({ LIVE.toList().forEach { runCatching { it.close() } } }, "delos-worker-shutdown"))
        }

        /** `$XDG_RUNTIME_DIR/delos` (owner-only), or the JVM temporary directory where there is no runtime directory. */
        internal fun profileRoot(runtimeDir: String? = System.getenv("XDG_RUNTIME_DIR")): Path {
            val runtime = runtimeDir?.takeIf(String::isNotBlank)?.let(Path::of)?.takeIf(Files::isDirectory)
                ?: return Path.of(System.getProperty("java.io.tmpdir"))
            val root = runtime.resolve("delos")
            if (!Files.isDirectory(root)) Files.createDirectories(root, ownerOnly(DIRECTORY_PERMISSIONS))
            return root
        }

        /** Keeps the newest [KEEP_LOGS] - 1 worker logs, so with the new one there are at most [KEEP_LOGS]. */
        internal fun pruneLogs(directory: Path) {
            val logs = Files.newDirectoryStream(directory, "worker-*.log").use { it.toList() }
                .sortedByDescending { Files.getLastModifiedTime(it) }
            logs.drop(KEEP_LOGS - 1).forEach { runCatching { Files.deleteIfExists(it) } }
        }

        /** Profiles left by a DELOS that crashed or was killed: removed once per run, before the first stream. */
        internal fun sweepStaleProfiles(root: Path) {
            Files.newDirectoryStream(root, "$PROFILE_PREFIX*").use { stale -> stale.forEach { runCatching { deleteTree(it) } } }
        }

        private fun sweepStaleProfilesOnce() {
            if (!swept.compareAndSet(false, true)) return
            runCatching { sweepStaleProfiles(profileRoot()) }
            runCatching { sweepStaleProfiles(Path.of(System.getProperty("java.io.tmpdir"))) }
        }

        private fun ownerOnly(permissions: Set<PosixFilePermission>) =
            java.nio.file.attribute.PosixFilePermissions.asFileAttribute(permissions)

        val DIRECTORY_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
        val FILE_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
        val EXECUTABLE_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)

        fun defaultExecutable(): Path {
            System.getenv("DELOS_MOONLIGHT_WORKER")?.takeIf(String::isNotBlank)?.let { return Path.of(it) }
            System.getProperty("delos.moonlight.worker")?.takeIf(String::isNotBlank)?.let { return Path.of(it) }
            val buildWorker = runCatching {
                val classes = Path.of(MoonlightQtWorker::class.java.protectionDomain.codeSource.location.toURI())
                if (Files.isDirectory(classes)) classes.parent.parent.parent.resolve("native/delos-stream-worker") else null
            }.getOrNull()
            if (buildWorker != null && Files.isExecutable(buildWorker)) return buildWorker

            MoonlightQtWorker::class.java.getResourceAsStream("/native/linux-x86_64/delos-stream-worker")?.use { bundled ->
                val cacheRoot = Path.of(
                    System.getenv("XDG_CACHE_HOME")?.takeIf(String::isNotBlank)
                        ?: Path.of(System.getProperty("user.home"), ".cache").toString(),
                    "delos", "moonlight-worker", "6.2.0-delos1",
                )
                Files.createDirectories(cacheRoot)
                runCatching { Files.setPosixFilePermissions(cacheRoot, DIRECTORY_PERMISSIONS) }
                val target = cacheRoot.resolve("delos-stream-worker")
                val temporary = Files.createTempFile(cacheRoot, ".worker-", ".tmp")
                try {
                    Files.copy(bundled, temporary, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                    runCatching { Files.setPosixFilePermissions(temporary, EXECUTABLE_PERMISSIONS) }
                    try { Files.move(temporary, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING) }
                    catch (_: java.nio.file.AtomicMoveNotSupportedException) { Files.move(temporary, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING) }
                    runCatching { Files.setPosixFilePermissions(target, EXECUTABLE_PERMISSIONS) }
                    return target
                } finally { Files.deleteIfExists(temporary) }
            }
            error("The bundled DELOS Moonlight streaming worker is unavailable; rebuild or reinstall DELOS. Set DELOS_MOONLIGHT_WORKER only to override it for development.")
        }

        fun deleteTree(path: Path) {
            if (!Files.exists(path)) return
            Files.walk(path).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) } }
        }
    }
}
