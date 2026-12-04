// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.desktop.input.SdlController
import com.limelight.nvstream.jni.MoonBridge
import java.nio.file.Files
import java.nio.file.Path

/**
 * What the HDR presenter found on this computer: [hdr10] when its stream window's Vulkan surface lists the HDR10 (ST.2084 PQ) colour
 * space and the GPU imports VA-API frames, [main10Hevc] and [main10Av1] when the GPU's video engine decodes them in 10 bits.
 */
data class HdrSupport(val hdr10: Boolean, val main10Hevc: Boolean, val main10Av1: Boolean, val report: String) {
    /** An HDR stream can be shown here (Android: an HDR10 display and a Main10 decoder). */
    val streamable: Boolean get() = hdr10 && (main10Hevc || main10Av1)

    companion object {
        val NONE = HdrSupport(false, false, false, "no HDR presenter")

        /**
         * Reads the presenter's probe line ("<DelosHdrProbe>|<report>"); [override] is DELOS_HDR: "off" never offers HDR, "force" takes
         * the surface as HDR10 whatever it lists (gamescope may list HDR10 only for a window on screen; for tests).
         */
        fun parse(line: String?, main10Hevc: Boolean, main10Av1: Boolean, override: String?): HdrSupport {
            if (override == "off") return NONE
            val result = line?.substringBefore('|')?.toIntOrNull() ?: 0
            val report = line?.substringAfter('|', "")?.ifEmpty { null } ?: "no HDR presenter"
            return HdrSupport(result == PROBE_HDR10 || (override == "force" && result > 0), main10Hevc, main10Av1, report)
        }

        /** hdr_presenter_api.h's DELOS_HDR_PROBE_HDR10. */
        private const val PROBE_HDR10 = 2
    }
}

/**
 * The HDR presenter (DELOS-STREAM/DELOS-linux#7): during an HDR stream the video is shown in a native stream window of its own (a
 * Wayland window on a desktop, an X11 window in gamescope) whose Vulkan swapchain libplacebo draws into in the display's HDR10 colour,
 * after Moonlight Qt's Vulkan renderer. The presenter is libdelos-hdr.so, which the stream bridge opens; without it, or without
 * libplacebo and Vulkan, there is no HDR and everything else works. Its calls go through the stream bridge's JNI.
 */
object NativeHdrPresentation {
    @Volatile private var attached: Boolean? = null

    /** Opens the presenter library once (the build tree's, delos.hdr.library, or the one bundled in the JAR). */
    @Synchronized
    fun load(): Boolean {
        attached?.let { return it }
        val result = NativeMoonlightCore.load() && runCatching {
            val local = listOfNotNull(
                System.getProperty("delos.hdr.library")?.let(Path::of),
                Path.of("build/native/libdelos-hdr.so"),
                Path.of("linux-desktop/build/native/libdelos-hdr.so"),
            ).firstOrNull(Files::isRegularFile)
            val library = local ?: NativeLibraryBundle.extract("libdelos-hdr.so")
            library != null && nativeAttach(library.toAbsolutePath().toString())
        }.getOrDefault(false)
        attached = result
        return result
    }

    /** Looks at this session's window system, GPU and video engine; a hidden window, about a tenth of a second. Not on the UI thread. */
    fun probe(): HdrSupport {
        val override = System.getenv("DELOS_HDR")
        if (override == "off" || !load()) return HdrSupport.NONE
        val line = synchronized(SdlController.sdlLock) { runCatching { nativeProbe() }.getOrNull() }
        val support = HdrSupport.parse(line, nativeDecodesMain10(MoonBridge.VIDEO_FORMAT_H265_MAIN10),
            nativeDecodesMain10(MoonBridge.VIDEO_FORMAT_AV1_MAIN10), override)
        System.err.println("[DELOS HDR] probe: hdr10=${support.hdr10} main10Hevc=${support.main10Hevc} main10Av1=${support.main10Av1} ${support.report}")
        return support
    }

    /** Opens the stream window (hidden) for a [width] × [height] stream at [fps]; [scaleMode] is the video scale mode's ordinal. */
    fun start(width: Int, height: Int, fps: Int, scaleMode: Int): Boolean =
        load() && synchronized(SdlController.sdlLock) { nativeStart(width, height, fps, scaleMode) }

    fun stop() {
        if (attached == true) synchronized(SdlController.sdlLock) { nativeStop() }
    }

    fun setVisible(visible: Boolean) = nativeSetVisible(visible)

    fun setPointer(relative: Boolean, cursorVisible: Boolean) = nativeSetPointer(relative, cursorVisible)

    /** Waits up to [timeoutMs] for the window's input; [INPUT_FIELDS] ints per event in [events]. -1 when no window runs. */
    fun waitInput(events: IntArray, timeoutMs: Int): Int = nativeWaitInput(events, timeoutMs)

    /** The presenter's counters (hdr_presenter_api.h's DelosHdrStat order). */
    fun stats(): LongArray = nativeStats()

    const val INPUT_FIELDS = 7
    const val INPUT_KEY = 1
    const val INPUT_MOTION = 2
    const val INPUT_BUTTON = 3
    const val INPUT_WHEEL = 4
    const val INPUT_FOCUS = 5
    const val INPUT_CLOSE = 6
    const val STAT_PRESENTED = 0
    const val STAT_RECEIVED = 5

    private external fun nativeAttach(path: String): Boolean
    private external fun nativeProbe(): String?
    private external fun nativeDecodesMain10(format: Int): Boolean
    private external fun nativeStart(width: Int, height: Int, fps: Int, scaleMode: Int): Boolean
    private external fun nativeSetVisible(visible: Boolean)
    private external fun nativeSetPointer(relative: Boolean, cursorVisible: Boolean)
    private external fun nativeWaitInput(events: IntArray, timeoutMs: Int): Int
    private external fun nativeStats(): LongArray
    private external fun nativeStop()
}
