// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import java.nio.file.Files
import java.nio.file.Path

data class MoonlightCoreProbe(val stages: List<String>, val launchQueryParameters: String, val firstClockMillis: Long, val secondClockMillis: Long)

/** Narrow JNI access to actual moonlight-common-c exports; it deliberately does not claim to start a session. */
object NativeMoonlightCore {
    @Volatile private var loaded = false

    @Synchronized
    fun load(): Boolean {
        if (loaded) return true
        val explicit = System.getProperty("delos.core.library")?.let(Path::of)
        val candidates = listOfNotNull(
            explicit,
            Path.of("build/native/libdelos-core-bridge.so"),
            Path.of("linux-desktop/build/native/libdelos-core-bridge.so"),
        )
        val local = candidates.firstOrNull(Files::isRegularFile)
        loaded = try {
            val library = local ?: NativeLibraryBundle.extract("libdelos-core-bridge.so")
            if (library != null) {
                if (!NativeLibraryBundle.loadMoonlightDependency(library)) false
                else {
                    System.load(library.toAbsolutePath().toString())
                    true
                }
            } else {
                System.loadLibrary("delos-core-bridge")
                true
            }
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: Exception) {
            false
        }
        return loaded
    }

    @Synchronized
    fun loadBundled(): Boolean {
        if (loaded) return true
        return try {
            checkNotNull(NativeLibraryBundle.extract("libmoonlight-common-c.so"))
            val bridge = checkNotNull(NativeLibraryBundle.extract("libdelos-core-bridge.so"))
            System.load(bridge.toAbsolutePath().toString())
            loaded = true
            true
        } catch (failure: UnsatisfiedLinkError) {
            System.err.println("[DELOS native bundle] JNI bridge load failed: ${failure.javaClass.simpleName}: ${failure.message?.replace(System.getProperty("user.home"), "~") ?: "no linker detail"}")
            false
        } catch (failure: Exception) {
            System.err.println("[DELOS native bundle] extraction/load failed: ${failure.javaClass.simpleName}: ${failure.message ?: "no detail"}")
            false
        }
    }

    fun probe(): MoonlightCoreProbe {
        check(load()) { "The DELOS Moonlight native bridge could not be loaded" }
        val stages = (1..3).map { stage -> checkNotNull(nativeStageName(stage)) { "Unknown Moonlight connection stage $stage" } }
        val parameters = checkNotNull(nativeLaunchQueryParameters()) { "Moonlight launch-query parameters unavailable" }
        val first = nativeClockMillis()
        Thread.sleep(25)
        val second = nativeClockMillis()
        check(second > first) { "Moonlight native clock did not advance: $first -> $second" }
        return MoonlightCoreProbe(stages, parameters, first, second)
    }

    /** ABI dry-run: initializes native connection/configuration/callback structures without a host. */
    fun connectionSmoke(fullRange: Boolean = false): String {
        check(load()) { "The DELOS Moonlight native bridge could not be loaded" }
        return checkNotNull(nativeConnectionSmoke(fullRange)) { "Native connection configuration smoke check failed" }
    }

    /** Exercises JNI callback attachment/dispatch with synthetic media; it does not contact a host. */
    fun callbackSmoke(listener: NativeConnectionListener, renderer: NativeStreamRenderer): Boolean {
        check(load()) { "The DELOS Moonlight native bridge could not be loaded" }
        return nativeCallbackSmoke(listener, renderer)
    }

    /** Decodes a local Annex-B H.264/HEVC sample; native output is real decoded BGRA data. */
    fun videoSmoke(codec: Int, annexB: ByteArray, forceSoftware: Boolean = false): String {
        require(codec == NativeMoonlightConnection.VIDEO_FORMAT_H264 || codec == NativeMoonlightConnection.VIDEO_FORMAT_H265)
        require(annexB.isNotEmpty() && annexB.size <= 32 * 1024 * 1024) { "Video smoke sample must be 1 byte to 32 MiB" }
        check(load()) { "The DELOS Moonlight native bridge could not be loaded" }
        return checkNotNull(nativeVideoSmoke(codec, annexB, forceSoftware)) { "FFmpeg could not decode the sample" }
    }

    /** Encodes generated stereo PCM to Opus and decodes every packet through the production multistream decoder. */
    fun audioSmoke(): String {
        check(load()) { "The DELOS Moonlight native bridge could not be loaded" }
        return checkNotNull(nativeAudioSmoke()) { "Generated Opus audio sample could not be decoded" }
    }

    /** Stable upstream Moonlight stage name, including the RTSP handshake stage. */
    fun stageName(stage: Int): String = nativeStageName(stage) ?: "stage $stage"

    /** The core's own launch parameters, appended to /launch and /resume (NvHTTP.launchApp does the same on Android). */
    fun launchQueryParameters(): String {
        check(load()) { "The DELOS Moonlight native bridge could not be loaded" }
        return checkNotNull(nativeLaunchQueryParameters()) { "Moonlight launch-query parameters unavailable" }
    }

    /**
     * Whether this machine decodes Moonlight's video [format] (VIDEO_FORMAT_*): in software, or AV1 on a GPU whose video engine has
     * it (VA-API's profiles). False without the native bridge.
     */
    fun canDecode(format: Int): Boolean = load() && runCatching { nativeCanDecode(format) }.getOrDefault(false)

    /**
     * Runs a local Annex-B [annexB] clip of [width]x[height] through the stream's own video path into [renderer] at [fps] frames per
     * second, as a connection delivers it (no host), with the hardware decoder when [preferHardware] and the machine has one.
     * Blocks until the clip ends; returns the decode units submitted. For a PyroWave [codec] the clip is a synthetic frame from the
     * vendored encoder instead, sent [annexB]'s length times.
     */
    fun pipelineSmoke(listener: NativeConnectionListener, renderer: NativeStreamRenderer, codec: Int, annexB: ByteArray,
                      width: Int, height: Int, fps: Int, preferHardware: Boolean = true): Int {
        check(load()) { "The DELOS Moonlight native bridge could not be loaded" }
        val result = nativePipelineSmoke(listener, renderer, codec, annexB, width, height, fps, preferHardware)
        check(result > 0) { "The video pipeline smoke failed at step $result" }
        return result
    }

    /**
     * PyroWave's native check (pyrowave_video.h): a synthetic [width]x[height] picture through the vendored encoder, the stream's framing,
     * the Vulkan decode and colour conversion, read back and compared, then the CPU path. "PASS …", "FAIL …", or "SKIP …" without a
     * Vulkan device that decodes PyroWave.
     */
    fun pyroWaveSmoke(width: Int, height: Int, chroma444: Boolean): String {
        check(load()) { "The DELOS Moonlight native bridge could not be loaded" }
        return checkNotNull(nativePyroWaveSmoke(width, height, chroma444))
    }

    private external fun nativePyroWaveSmoke(width: Int, height: Int, chroma444: Boolean): String?
    private external fun nativeStageName(stage: Int): String?
    private external fun nativeClockMillis(): Long
    private external fun nativeCanDecode(format: Int): Boolean
    private external fun nativeLaunchQueryParameters(): String?
    private external fun nativeConnectionSmoke(fullRange: Boolean): String?
    private external fun nativeCallbackSmoke(listener: NativeConnectionListener, renderer: NativeStreamRenderer): Boolean
    private external fun nativeVideoSmoke(codec: Int, annexB: ByteArray, forceSoftware: Boolean): String?
    private external fun nativeAudioSmoke(): String?
    private external fun nativePipelineSmoke(listener: NativeConnectionListener, renderer: NativeStreamRenderer, codec: Int, annexB: ByteArray,
                                             width: Int, height: Int, fps: Int, preferHardware: Boolean): Int
}
