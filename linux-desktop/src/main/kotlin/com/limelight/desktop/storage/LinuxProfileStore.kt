// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.storage

import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.BackgroundKind
import com.limelight.shell.settings.ClockFormat
import com.limelight.shell.settings.InterfaceSize
import com.limelight.shell.settings.Palette
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.nio.file.StandardOpenOption.WRITE
import java.nio.file.attribute.PosixFilePermission
import java.util.Properties
import java.util.UUID

data class LinuxProfile(val id: String, val name: String, val avatar: Int)
data class LinuxProfiles(val profiles: List<LinuxProfile>, val currentId: String?) {
    val current: LinuxProfile? get() = profiles.firstOrNull { it.id == currentId } ?: profiles.firstOrNull()
}

/** XDG configuration with atomic, owner-only files. Appearance remains independent per DELOS profile. */
class LinuxProfileStore(
    configDirectory: Path = defaultConfigDirectory(),
) {
    private val directory = configDirectory.toAbsolutePath().normalize()
    private val profilesFile = directory.resolve("profiles.properties")
    private val lock = Any()

    fun profiles(): LinuxProfiles = synchronized(lock) { readProfiles() }

    fun create(name: String, avatar: Int = 0): LinuxProfile = synchronized(lock) {
        val cleanName = validateName(name)
        require(avatar in 0..15) { "Avatar index must be between 0 and 15" }
        val before = readProfiles()
        val profile = LinuxProfile(UUID.randomUUID().toString(), cleanName, avatar)
        val inherited = before.current?.let { readAppearance(it.id) } ?: Appearance()
        writeAppearance(profile.id, inherited)
        writeProfiles(LinuxProfiles(before.profiles + profile, profile.id))
        profile
    }

    fun rename(id: String, name: String): LinuxProfile = synchronized(lock) {
        validateId(id)
        val before = readProfiles()
        val index = before.profiles.indexOfFirst { it.id == id }
        require(index >= 0) { "Unknown profile: $id" }
        val updated = before.profiles[index].copy(name = validateName(name))
        writeProfiles(before.copy(profiles = before.profiles.toMutableList().also { it[index] = updated }))
        updated
    }

    fun select(id: String): LinuxProfile = synchronized(lock) {
        validateId(id)
        val state = readProfiles()
        val selected = state.profiles.firstOrNull { it.id == id } ?: error("Unknown profile: $id")
        writeProfiles(state.copy(currentId = id))
        selected
    }

    fun delete(id: String) = synchronized(lock) {
        validateId(id)
        val before = readProfiles()
        require(before.profiles.any { it.id == id }) { "Unknown profile: $id" }
        val after = before.profiles.filterNot { it.id == id }
        val current = if (before.currentId == id) after.firstOrNull()?.id else before.currentId
        writeProfiles(LinuxProfiles(after, current))
        Files.deleteIfExists(settingsFile(id))
    }

    fun appearance(profileId: String? = profiles().currentId): Appearance = synchronized(lock) {
        profileId?.let(::validateId)
        if (profileId != null) require(readProfiles().profiles.any { it.id == profileId }) { "Unknown profile: $profileId" }
        profileId?.let(::readAppearance) ?: Appearance()
    }

    fun saveAppearance(appearance: Appearance, profileId: String? = profiles().currentId) = synchronized(lock) {
        profileId?.let(::validateId)
        if (profileId == null) return@synchronized
        require(readProfiles().profiles.any { it.id == profileId }) { "Unknown profile: $profileId" }
        writeAppearance(profileId, appearance)
    }

    private fun readProfiles(): LinuxProfiles {
        if (!Files.exists(profilesFile)) return LinuxProfiles(emptyList(), null)
        val p = loadProperties(profilesFile)
        require(p.getProperty("version") == "1") { "Unsupported DELOS profile storage version" }
        val count = p.getProperty("count")?.toIntOrNull() ?: error("Invalid profile count")
        require(count in 0..64) { "Profile count is outside the supported range" }
        val profiles = (0 until count).map { index ->
            val prefix = "profile.$index."
            val id = p.getProperty(prefix + "id") ?: error("Missing profile id at index $index")
            validateId(id)
            val name = validateName(p.getProperty(prefix + "name") ?: error("Missing profile name at index $index"))
            val avatar = p.getProperty(prefix + "avatar")?.toIntOrNull() ?: error("Invalid avatar at index $index")
            require(avatar in 0..15) { "Avatar index must be between 0 and 15" }
            LinuxProfile(id, name, avatar)
        }
        require(profiles.map { it.id }.distinct().size == profiles.size) { "Duplicate DELOS profile ids" }
        val current = p.getProperty("currentId").orEmpty().ifEmpty { null }
        require(current == null || profiles.any { it.id == current }) { "Current profile id is missing from profile list" }
        return LinuxProfiles(profiles, current)
    }

    private fun writeProfiles(state: LinuxProfiles) {
        val p = Properties()
        p.setProperty("version", "1")
        p.setProperty("count", state.profiles.size.toString())
        p.setProperty("currentId", state.currentId.orEmpty())
        state.profiles.forEachIndexed { index, profile ->
            val prefix = "profile.$index."
            p.setProperty(prefix + "id", validateId(profile.id))
            p.setProperty(prefix + "name", validateName(profile.name))
            p.setProperty(prefix + "avatar", profile.avatar.also { require(it in 0..15) }.toString())
        }
        atomicStore(profilesFile, p)
    }

    private fun readAppearance(id: String): Appearance {
        val path = settingsFile(id)
        if (!Files.exists(path)) return Appearance()
        val p = loadProperties(path)
        fun bool(key: String, default: Boolean) = p.getProperty(key)?.toBooleanStrictOrNull() ?: default
        fun int(key: String, default: Int, range: IntRange) = (p.getProperty(key)?.toIntOrNull() ?: default).coerceIn(range)
        fun <T : Enum<T>> enum(key: String, values: Array<T>, default: T) = p.getProperty(key)?.let { raw -> values.firstOrNull { it.name == raw } } ?: default
        return Appearance(
            dark = bool("dark", true), materialYou = bool("materialYou", false),
            palette = enum("palette", Palette.entries.toTypedArray(), Palette.DELOS),
            clock = enum("clock", ClockFormat.entries.toTypedArray(), ClockFormat.SYSTEM),
            matchGameColors = bool("matchGameColors", true),
            background = enum("background", BackgroundKind.entries.toTypedArray(), BackgroundKind.CONTOUR),
            heroBackground = bool("heroBackground", true), heroBlur = int("heroBlur", 5, 0..40),
            heroOpacity = int("heroOpacity", 80, 0..100), interfaceSize = InterfaceSize.read(p.getProperty("interfaceSize")?.toIntOrNull()),
            reducedMotion = bool("reducedMotion", false), sounds = bool("sounds", true), haptics = bool("haptics", true),
        )
    }

    private fun writeAppearance(id: String, value: Appearance) {
        val p = Properties()
        p.setProperty("dark", value.dark.toString())
        p.setProperty("materialYou", value.materialYou.toString())
        p.setProperty("palette", value.palette.name)
        p.setProperty("clock", value.clock.name)
        p.setProperty("matchGameColors", value.matchGameColors.toString())
        p.setProperty("background", value.background.name)
        p.setProperty("heroBackground", value.heroBackground.toString())
        p.setProperty("heroBlur", value.heroBlur.coerceIn(0, 40).toString())
        p.setProperty("heroOpacity", value.heroOpacity.coerceIn(0, 100).toString())
        // The text-only "uiScale" (100–130 %) it replaced is not carried over (AppearanceStore.kt:197); a Properties rewrite drops it
        p.setProperty("interfaceSize", InterfaceSize.read(value.interfaceSize).toString())
        p.setProperty("reducedMotion", value.reducedMotion.toString())
        p.setProperty("sounds", value.sounds.toString())
        p.setProperty("haptics", value.haptics.toString())
        atomicStore(settingsFile(id), p)
    }

    private fun loadProperties(path: Path): Properties = Properties().also { properties ->
        Files.newInputStream(path).use(properties::load)
    }

    private fun atomicStore(destination: Path, properties: Properties) {
        Files.createDirectories(directory)
        setPermissions(directory, OWNER_DIRECTORY)
        val bytes = ByteArrayOutputStream().also { properties.store(it, "DELOS Linux profile data; do not edit while DELOS is running") }.toByteArray()
        val temporary = Files.createTempFile(directory, ".delos-", ".tmp")
        try {
            setPermissions(temporary, OWNER_FILE)
            FileChannel.open(temporary, WRITE).use { channel ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) channel.write(buffer)
                channel.force(true)
            }
            try { Files.move(temporary, destination, ATOMIC_MOVE, REPLACE_EXISTING) }
            catch (_: AtomicMoveNotSupportedException) { Files.move(temporary, destination, REPLACE_EXISTING) }
            setPermissions(destination, OWNER_FILE)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun settingsFile(id: String): Path = directory.resolve("profile-${validateId(id)}.properties")

    private fun validateId(id: String): String = UUID.fromString(id).toString()

    private fun validateName(name: String): String {
        val clean = name.trim()
        require(clean.isNotEmpty() && clean.length <= 40 && clean.none(Char::isISOControl)) { "Profile name must be 1–40 printable characters" }
        return clean
    }

    private fun setPermissions(path: Path, permissions: Set<PosixFilePermission>) {
        runCatching { Files.setPosixFilePermissions(path, permissions) }
    }

    companion object {
        private val OWNER_DIRECTORY = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
        private val OWNER_FILE = setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)

        fun defaultConfigDirectory(): Path {
            val root = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }?.let(Path::of)
                ?: Path.of(System.getProperty("user.home"), ".config")
            return root.resolve("delos")
        }
    }
}
