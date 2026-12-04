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

    /**
     * One of the first joystick-level changes SDL saw (a hat or a raw button, before SDL's controller mapping), for the diagnostic
     * log only: [type] is SDL's event type, [index] the hat or button, [value] the hat's direction bits or the button's state.
     */
    data class Joystick(override val instance: Int, val type: Int, val index: Int, val value: Int) : PadEvent {
        override fun toString(): String = when (type) {
            SDL_JOYHATMOTION -> "hat $index = $value"
            SDL_JOYBUTTONDOWN, SDL_JOYBUTTONUP -> "button $index ${if (value != 0) "down" else "up"}"
            else -> "event 0x${type.toString(16)} $index = $value"
        }

        companion object {
            const val SDL_JOYHATMOTION = 0x602
            const val SDL_JOYBUTTONDOWN = 0x603
            const val SDL_JOYBUTTONUP = 0x604
        }
    }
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

    /** The SDL library in use ("2.32.70"), for the diagnostic log. */
    fun version(): String = if (libraryLoaded) runCatching { nativeVersion() }.getOrDefault("?") else "?"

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
                6 -> events += PadEvent.Joystick(instance, first, second ushr 16, second and 0xFFFF)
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

    /**
     * The pad's part of a forwarded stream: [held] while DELOS's stream menu owns the pad (the PC sees it at rest), [guide] while a
     * held Guide button is Guide on the PC (GuideTapHold: a tap opens the menu and never reaches the PC).
     */
    fun setStreamInput(held: Boolean, guide: Boolean) {
        if (initialized) runCatching { nativeSetStreamInput(held, guide) }
    }

    internal fun mappingSmoke(): IntArray {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary()
        check(libraryLoaded) { "The bundled/native SDL controller bridge could not be loaded" }
        return nativeMappingSmoke()
    }

    /**
     * Fills SDL's event queue with joystick axis events as a stick in use does, polls once and pushes a D-pad press: the axis events
     * the queue took, SDL's result for the press (1 queued) and the poll's records after it. Null without the native bridge.
     */
    internal fun queueSmoke(): IntArray? {
        if (!libraryLoaded) libraryLoaded = loadNativeLibrary()
        return if (libraryLoaded) nativeQueueSmoke() else null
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
    private external fun nativeSetStreamInput(held: Boolean, guide: Boolean)
    private external fun nativeMappingSmoke(): IntArray
    private external fun nativeQueueSmoke(): IntArray?
    private external fun nativeVersion(): String
    private external fun nativeClose()
}
