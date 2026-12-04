// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import com.limelight.desktop.nativeapi.NativeLibraryBundle
import java.nio.file.Files
import java.nio.file.Path

enum class ControllerAction { LEFT, RIGHT, UP, DOWN, ACCEPT, BACK, SECONDARY, MENU, EXIT_STREAM }

/** Optional SDL2 game-controller adapter. It uses SDL's standardized Xbox mapping and owns no UI/platform code. */
object SdlController {
    private val mutableActions = MutableSharedFlow<ControllerAction>(extraBufferCapacity = 32)
    val actions = mutableActions.asSharedFlow()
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

    suspend fun pollUntilCancelled() {
        if (!initialized) return
        try {
            while (true) {
                pollOnce().forEach { mutableActions.emit(it) }
                delay(12)
            }
        } finally {
            close()
        }
    }

    fun pollOnce(): List<ControllerAction> {
        if (!initialized) return emptyList()
        return localActions(nativePoll())
    }

    /** A D-pad event and sampled stick can report the same direction in one poll. Coalesce only that poll,
     * preserving deliberate rapid presses and the native held-stick repeat timing across polls. */
    internal fun localActions(codes: IntArray): List<ControllerAction> {
        val actions = ArrayList<ControllerAction>()
        for (code in codes) mapAction(code)?.let { action ->
            if (code !in 1..4 || action !in actions) actions += action
        }
        if (System.getenv("DELOS_TRACE_FOCUS") == "1" && actions.isNotEmpty()) {
            System.err.println("[DELOS input] poll codes=${codes.joinToString(",")} actions=${actions.joinToString(",")}")
        }
        return actions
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

    internal fun mapAction(code: Int): ControllerAction? = when (code) {
        1 -> ControllerAction.LEFT
        2 -> ControllerAction.RIGHT
        3 -> ControllerAction.UP
        4 -> ControllerAction.DOWN
        5 -> ControllerAction.ACCEPT
        6 -> ControllerAction.BACK
        7 -> ControllerAction.SECONDARY
        8, 9 -> ControllerAction.MENU
        10 -> ControllerAction.EXIT_STREAM
        else -> null
    }

    /**
     * Gameplay buttons belong to the remote game while streaming; only the explicit exit chord is DELOS's, and only in
     * an in-process stream. In a Moonlight worker stream every button, the chord too, belongs to the worker.
     */
    internal fun shouldHandleLocalActionWhileStreaming(action: ControllerAction, workerStreaming: Boolean): Boolean =
        !workerStreaming && action == ControllerAction.EXIT_STREAM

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
    private external fun nativeRumble(low: Int, high: Int, milliseconds: Int): Boolean
    private external fun nativeRumbleTriggers(left: Int, right: Int, milliseconds: Int): Boolean
    private external fun nativeControllerCount(): Int
    private external fun nativeSetStreamingForwarding(enabled: Boolean, sessionId: String)
    private external fun nativeMappingSmoke(): IntArray
    private external fun nativeClose()
}
