// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.desktop.input.SdlThread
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
 * after Moonlight Qt's Vulkan renderer, with the stream's interface over it as an overlay. The presenter is libdelos-hdr.so, which the
 * stream bridge opens; without it, or without libplacebo and Vulkan, there is no HDR and everything else works. Its calls go through
 * the stream bridge's JNI; those that touch SDL run on SDL's one thread ([SdlThread]).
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
        val line = runCatching { SdlThread.call { nativeProbe() } }.getOrNull()
        val support = HdrSupport.parse(line, nativeDecodesMain10(MoonBridge.VIDEO_FORMAT_H265_MAIN10),
            nativeDecodesMain10(MoonBridge.VIDEO_FORMAT_AV1_MAIN10), override)
        System.err.println("[DELOS HDR] probe: hdr10=${support.hdr10} main10Hevc=${support.main10Hevc} main10Av1=${support.main10Av1} ${support.report}")
        return support
    }

    /**
     * Opens the stream window, hidden and full screen on the display whose bounds are [display] (x, y, width, height), and starts its
     * presenter for a stream at [fps]; [scaleMode] is the video scale mode's ordinal. Returns what it reports, null when it failed.
     */
    fun open(width: Int, height: Int, fps: Int, scaleMode: Int, display: IntArray?): String? {
        if (!load()) return null
        val line = SdlThread.call { nativeOpenWindow(width, height, display) } ?: return null
        System.err.println("[DELOS HDR] open: $line")
        if (!line.startsWith("1|")) return null
        if (nativeStart(fps, scaleMode)) return line.substringAfter('|')
        SdlThread.call { nativeCloseWindow() }
        return null
    }

    /** Stops the presenter and closes the window. Not on the UI thread: it waits for the presenter's thread. */
    fun close() {
        if (attached != true) return
        nativeStop()
        SdlThread.call { nativeCloseWindow() }
    }

    fun setVisible(visible: Boolean) = SdlThread.post { nativeSetVisible(visible) }

    fun setPointer(relative: Boolean, cursorVisible: Boolean) = SdlThread.post { nativeSetPointer(relative, cursorVisible) }

    /** Pumps SDL's events for the HDR stream window and drops its copies from the queue (SDL's thread, after the controllers' poll). */
    fun pumpEvents() {
        if (attached == true) nativePumpEvents()
    }

    /**
     * The interface over the video: premultiplied 8-bit RGBA ([rgba]) or BGRA at native [address] (a raster Skia pixmap), [rowBytes]
     * apart; 0 takes it away. The presenter compares it with the last one: false when it is the same (nothing is copied or drawn
     * again), true when it was copied and the window draws it.
     */
    fun setOverlay(address: Long, width: Int, height: Int, rowBytes: Int, rgba: Boolean): Boolean = nativeSetOverlay(address, width, height, rowBytes, rgba)

    /** What the interface does to the video: [zoom], and the blur as a Gaussian's [blurSigma] in window pixels (0 none). */
    fun setEffect(zoom: Float, blurSigma: Float) = nativeSetEffect(zoom, blurSigma)

    /**
     * While the window is hidden, each new frame also becomes an SDR picture of at most [maxWidth] × [maxHeight] for the DELOS window
     * ([waitPreview]); 0 stops it.
     */
    fun setPreview(maxWidth: Int, maxHeight: Int) = nativeSetPreview(maxWidth, maxHeight)

    /**
     * Waits up to [timeoutMs] for an SDR picture newer than [after]: copies it (RGBA8) to [address] ([rowBytes] apart) when it fits
     * [capacityWidth] × [capacityHeight] (0 only looks), writes its size to [size] and returns its number; 0 when there is none.
     */
    fun waitPreview(after: Long, address: Long, rowBytes: Int, capacityWidth: Int, capacityHeight: Int, size: IntArray, timeoutMs: Int): Long =
        nativeWaitPreview(after, address, rowBytes, capacityWidth, capacityHeight, size, timeoutMs)

    /** Ambient mode as the presenter draws it: [AMBIENT_FLOATS] values in hdr_presenter_api.h's DelosHdrAmbient order (AMBIENT_*). */
    fun setAmbient(values: FloatArray) = nativeSetAmbient(values)

    /**
     * Glow's newest copy of the picture when it is newer than copy [after]: its pixels (0xAARRGGBB, rows from the top) into
     * [pixels] and its width and height into [size]. Returns its number, 0 when there is none newer.
     */
    fun ambientCopy(after: Long, pixels: IntArray, size: IntArray): Long = nativeAmbientCopy(after, pixels, size)

    /** Waits up to [timeoutMs] for the window's input; [INPUT_FIELDS] ints per event in [events]. -1 when no window runs. */
    fun waitInput(events: IntArray, timeoutMs: Int): Int = nativeWaitInput(events, timeoutMs)

    /** The presenter's numbers (hdr_presenter_api.h's DelosHdrStat order: STAT_*). */
    fun stats(): LongArray = nativeStats()

    /** The frames presented since the last call, [SAMPLE_FIELDS] longs each (SAMPLE_*); returns how many. */
    fun drainSamples(samples: LongArray): Int = nativeDrainSamples(samples)

    /** The current picture in BT.2020 PQ code values (RGBA16) and its size; null without one. Blocks up to a second. */
    fun capture(): Pair<ShortArray, IntArray>? {
        val size = IntArray(2)
        val pixels = nativeCapture(size) ?: return null
        return pixels to size
    }

    const val INPUT_FIELDS = 7
    const val INPUT_KEY = 1
    const val INPUT_MOTION = 2
    const val INPUT_BUTTON = 3
    const val INPUT_WHEEL = 4
    const val INPUT_FOCUS = 5
    const val INPUT_CLOSE = 6
    const val INPUT_TOUCH = 7
    const val STAT_PRESENTED = 0
    const val STAT_DROPPED = 1
    const val STAT_WAIT_NANOS = 2
    const val STAT_RENDER_NANOS = 3
    const val STAT_HDR_FRAMES = 4
    const val STAT_RECEIVED = 5
    const val STAT_DRAWABLE_WIDTH = 6
    const val STAT_DRAWABLE_HEIGHT = 7
    const val STAT_FRAME_WIDTH = 8
    const val STAT_FRAME_HEIGHT = 9
    /** How many numbers [stats] returns (DELOS_HDR_STAT_COUNT). */
    const val STAT_COUNT = 10
    const val SAMPLE_FIELDS = 3
    const val SAMPLE_PRESENTED_AT = 0
    const val SAMPLE_WAIT_NANOS = 1
    const val SAMPLE_RENDER_NANOS = 2
    // DelosHdrAmbient, all floats: its fields' first index
    const val AMBIENT_FLOATS = 677
    const val AMBIENT_ENABLED = 0
    const val AMBIENT_STYLE = 1
    const val AMBIENT_COPY_SIZE = 2
    const val AMBIENT_FIELD_SIZE = 4
    const val AMBIENT_SIGMA = 6
    const val AMBIENT_RADIUS = 7
    const val AMBIENT_CROP = 8
    const val AMBIENT_SATURATION = 12
    const val AMBIENT_OPACITY = 13
    const val AMBIENT_BAR_COUNT = 14
    const val AMBIENT_BARS = 15
    const val AMBIENT_SIZE = 23
    const val AMBIENT_VIEWPORT = 25
    const val AMBIENT_TOP_AND_BOTTOM = 29
    const val AMBIENT_COUNT = 30
    const val AMBIENT_TIME = 31
    const val AMBIENT_MARGIN = 32
    const val AMBIENT_BAR_SIZES = 33
    const val AMBIENT_SEEDS = 35
    const val AMBIENT_SLICES = 37

    private external fun nativeAttach(path: String): Boolean
    private external fun nativeProbe(): String?
    private external fun nativeDecodesMain10(format: Int): Boolean
    private external fun nativeOpenWindow(width: Int, height: Int, display: IntArray?): String?
    private external fun nativeCloseWindow()
    private external fun nativeStart(fps: Int, scaleMode: Int): Boolean
    private external fun nativeStop()
    private external fun nativeSetVisible(visible: Boolean)
    private external fun nativeSetPointer(relative: Boolean, cursorVisible: Boolean)
    private external fun nativePumpEvents()
    private external fun nativeSetOverlay(address: Long, width: Int, height: Int, rowBytes: Int, rgba: Boolean): Boolean
    private external fun nativeSetEffect(zoom: Float, blurSigma: Float)
    private external fun nativeSetPreview(maxWidth: Int, maxHeight: Int)
    private external fun nativeWaitPreview(after: Long, address: Long, rowBytes: Int, capacityWidth: Int, capacityHeight: Int, size: IntArray,
        timeoutMs: Int): Long
    private external fun nativeWaitInput(events: IntArray, timeoutMs: Int): Int
    private external fun nativeStats(): LongArray
    private external fun nativeDrainSamples(samples: LongArray): Int
    private external fun nativeCapture(size: IntArray): ShortArray?
    private external fun nativeSetAmbient(values: FloatArray)
    private external fun nativeAmbientCopy(after: Long, pixels: IntArray, size: IntArray): Long
}
