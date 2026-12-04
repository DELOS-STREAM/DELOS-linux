// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.desktop.nativeapi.NativeLibraryBundle
import java.nio.file.Files
import java.nio.file.Path

/** What SDL reported of the game controllers since the last poll ([SdlController.poll]); [instance] is SDL's joystick instance id. */
sealed interface PadEvent {
    val instance: Int

    /** A button ([ShellKeyMap.SDL_A] ...) went down or up. */
    data class Button(override val instance: Int, val button: Int, val down: Boolean) : PadEvent

    /** The left stick's position, sampled every poll (SDL's range, y grows downwards). */
    data class Stick(override val instance: Int, val x: Int, val y: Int) : PadEvent

    /** The triggers' positions, sampled every poll (0 to 32767). */
    data class Triggers(override val instance: Int, val left: Int, val right: Int) : PadEvent

    /** A controller appeared, with its USB ids and SDL's name for it. */
    data class Added(override val instance: Int, val vendor: Int, val product: Int, val name: String) : PadEvent

    data class Removed(override val instance: Int) : PadEvent
}

/** Optional SDL2 game-controller adapter. It uses SDL's standardized Xbox mapping and owns no UI/platform code. */
object SdlController {
    @Volatile private var initialized = false
    @Volatile private var libraryLoaded = false

    fun isAvailable(): Boolean = initialized
    fun connectedControllers(): Int = if (initialized) nativeControllerCount() else 0

    fun initialize(): Boolean {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary()
        if (!libraryLoaded) return false
        return runCatching { nativeInit() }.getOrDefault(false).also { initialized = it }
    }

    fun initializeBundled(): Boolean {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary(bundledOnly = true)
        if (!libraryLoaded) return false
        return runCatching { nativeInit() }.getOrDefault(false).also { initialized = it }
    }

    /** Everything SDL reported since the last call, in order. */
    fun poll(): List<PadEvent> {
        if (!initialized) return emptyList()
        return decode(nativePoll(), ::nativeControllerName)
    }

    /** The native poll's records (four ints each: kind, instance, two values) as events; [name] is SDL's name of a controller. */
    internal fun decode(records: IntArray, name: (Int) -> String): List<PadEvent> {
        val events = ArrayList<PadEvent>(records.size / 4)
        var i = 0
        while (i + 3 < records.size) {
            val instance = records[i + 1]
            val first = records[i + 2]
            val second = records[i + 3]
            when (records[i]) {
                1 -> events += PadEvent.Button(instance, first, second != 0)
                2 -> events += PadEvent.Stick(instance, first, second)
                3 -> events += PadEvent.Triggers(instance, first, second)
                4 -> events += PadEvent.Added(instance, first, second, name(instance))
                5 -> events += PadEvent.Removed(instance)
            }
            i += 4
        }
        return events
    }

    fun close() {
        if (initialized) runCatching { nativeClose() }
        initialized = false
    }

    /** Low and high motor strengths use SDL's 0–65535 range. */
    fun rumble(low: Int, high: Int, milliseconds: Int): Boolean =
        initialized && runCatching { nativeRumble(low, high, milliseconds) }.getOrDefault(false)
    fun rumbleTriggers(left: Int, right: Int, milliseconds: Int): Boolean =
        initialized && runCatching { nativeRumbleTriggers(left, right, milliseconds) }.getOrDefault(false)

    /** Enables forwarding the primary mapped pad's full state to Moonlight during an active stream. */
    fun setStreamingForwarding(enabled: Boolean, sessionId: String = "") {
        if (initialized) runCatching { nativeSetStreamingForwarding(enabled, sessionId) }
    }

    internal fun mappingSmoke(): IntArray {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary()
        check(libraryLoaded) { "The bundled/native SDL controller bridge could not be loaded" }
        return nativeMappingSmoke()
    }

    private fun loadNativeLibrary(bundledOnly: Boolean = false): Boolean {
        if (bundledOnly) {
            val library = NativeLibraryBundle.extract("libdelos-sdl-controller.so") ?: return false
            if (!NativeLibraryBundle.loadMoonlightDependency(library)) return false
            return runCatching { System.load(library.toAbsolutePath().toString()); true }.getOrDefault(false)
        }
        val explicit = System.getProperty("delos.sdl.library")?.let(Path::of)
        val candidates = listOfNotNull(
            explicit,
            Path.of("build/native/libdelos-sdl-controller.so"),
            Path.of("linux-desktop/build/native/libdelos-sdl-controller.so"),
        )
        val local = candidates.firstOrNull(Files::isRegularFile)
        return try {
            val library = local ?: NativeLibraryBundle.extract("libdelos-sdl-controller.so")
            if (library != null) {
                if (!NativeLibraryBundle.loadMoonlightDependency(library)) return false
                System.load(library.toAbsolutePath().toString())
            } else System.loadLibrary("delos-sdl-controller")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private external fun nativeInit(): Boolean
    private external fun nativePoll(): IntArray
    private external fun nativeControllerName(instance: Int): String
    private external fun nativeRumble(low: Int, high: Int, milliseconds: Int): Boolean
    private external fun nativeRumbleTriggers(left: Int, right: Int, milliseconds: Int): Boolean
    private external fun nativeControllerCount(): Int
    private external fun nativeSetStreamingForwarding(enabled: Boolean, sessionId: String)
    private external fun nativeMappingSmoke(): IntArray
    private external fun nativeClose()
}
