// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.storage

import com.limelight.desktop.protocol.LinuxStreamRequest
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.PosixFilePermission
import java.util.Properties

enum class LinuxVideoCodec { H264, HEVC }
enum class LinuxDecoderPreference { AUTO, SOFTWARE }

data class LinuxDesktopSettings(
    val width: Int = 1920,
    val height: Int = 1080,
    val framesPerSecond: Int = 60,
    val bitrateKbps: Int = 20_000,
    val codec: LinuxVideoCodec = LinuxVideoCodec.H264,
    val decoder: LinuxDecoderPreference = LinuxDecoderPreference.AUTO,
    val audioChannels: Int = 2,
    val fullscreen: Boolean = true,
    val framePacing: Boolean = false,
) {
    fun streamRequest() = LinuxStreamRequest(
        width = width, height = height, framesPerSecond = framesPerSecond,
        bitrateKbps = bitrateKbps, audioChannels = audioChannels,
        audioChannelMask = when (audioChannels) { 2 -> 0x3; 6 -> 0x3f; 8 -> 0x63f; else -> error("Unsupported channel count") },
    )

    init {
        streamRequest()
        require(audioChannels in setOf(2, 6, 8))
    }
}

/** XDG config storage for non-secret stream defaults. Writes are owner-only and atomic. */
class LinuxDesktopSettingsStore(
    configDirectory: Path = LinuxProfileStore.defaultConfigDirectory(),
) {
    private val directory = configDirectory.toAbsolutePath().normalize()
    private val file = directory.resolve("desktop.properties")
    private val lock = Any()

    fun load(): LinuxDesktopSettings = synchronized(lock) {
        if (!Files.isRegularFile(file)) return@synchronized LinuxDesktopSettings()
        val values = Properties().also { props -> Files.newInputStream(file).use(props::load) }
        val version = values.getProperty("version")?.toIntOrNull()
        require(version in setOf(1, 2, 3, 4)) { "Unsupported DELOS desktop settings version" }
        fun integer(key: String, default: Int, range: IntRange) =
            (values.getProperty(key)?.toIntOrNull() ?: default).coerceIn(range)
        fun <T : Enum<T>> choice(key: String, options: Array<T>, default: T) =
            options.firstOrNull { it.name == values.getProperty(key) } ?: default
        val isPreviousOutOfBoxProfile = version in setOf(1, 2) &&
            values.getProperty("width") == "1280" && values.getProperty("height") == "720" &&
            values.getProperty("bitrateKbps") == "10000" && values.getProperty("fps") == "60" &&
            values.getProperty("codec") == LinuxVideoCodec.H264.name
        LinuxDesktopSettings(
            width = if (isPreviousOutOfBoxProfile) 1920 else integer("width", 1920, 640..4096),
            height = if (isPreviousOutOfBoxProfile) 1080 else integer("height", 1080, 360..4096),
            framesPerSecond = integer("fps", 60, 30..240),
            bitrateKbps = if (isPreviousOutOfBoxProfile) 20_000 else integer("bitrateKbps", 20_000, 1000..1_000_000),
            codec = choice("codec", LinuxVideoCodec.entries.toTypedArray(), LinuxVideoCodec.H264),
            decoder = choice("decoder", LinuxDecoderPreference.entries.toTypedArray(), LinuxDecoderPreference.AUTO),
            audioChannels = values.getProperty("audioChannels")?.toIntOrNull()?.takeIf { it in setOf(2, 6, 8) } ?: 2,
            // Preserve an explicit version 1 windowed choice; new or missing values
            // use the TV-friendly fullscreen default.
            fullscreen = values.getProperty("fullscreen")?.toBooleanStrictOrNull() ?: true,
            framePacing = values.getProperty("framePacing")?.toBooleanStrictOrNull() ?: false,
        )
    }

    fun save(settings: LinuxDesktopSettings) = synchronized(lock) {
        settings.streamRequest()
        val values = Properties().apply {
            setProperty("version", "4")
            setProperty("width", settings.width.toString())
            setProperty("height", settings.height.toString())
            setProperty("fps", settings.framesPerSecond.toString())
            setProperty("bitrateKbps", settings.bitrateKbps.toString())
            setProperty("codec", settings.codec.name)
            setProperty("decoder", settings.decoder.name)
            setProperty("audioChannels", settings.audioChannels.toString())
            setProperty("fullscreen", settings.fullscreen.toString())
            setProperty("framePacing", settings.framePacing.toString())
        }
        Files.createDirectories(directory)
        runCatching { Files.setPosixFilePermissions(directory, DIRECTORY_PERMISSIONS) }
        val bytes = ByteArrayOutputStream().also { values.store(it, "DELOS Linux desktop settings") }.toByteArray()
        val temporary = Files.createTempFile(directory, ".delos-settings-", ".tmp")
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

    companion object {
        private val DIRECTORY_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
        private val FILE_PERMISSIONS = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
    }
}
