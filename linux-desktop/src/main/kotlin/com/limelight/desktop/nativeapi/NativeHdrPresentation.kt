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

    /** DELOS_HDR=off: HDR is off for this process (the settings' switch is hidden and a stream is SDR, with no warning about it). */
    val disabled: Boolean get() = System.getenv("DELOS_HDR") == "off"

    /** Whether an HDR stream's window may open here: until the first [probe] says that it cannot. */
    val mayOpen: Boolean get() = !disabled && lastProbe?.streamable != false

    @Volatile private var lastProbe: HdrSupport? = null

    /** Looks at this session's window system, GPU and video engine; a hidden window, about a tenth of a second. Not on the UI thread. */
    fun probe(): HdrSupport {
        val override = System.getenv("DELOS_HDR")
        if (disabled || !load()) return HdrSupport.NONE
        val line = runCatching { SdlThread.call { nativeProbe() } }.getOrNull()
        val support = HdrSupport.parse(line, nativeDecodesMain10(MoonBridge.VIDEO_FORMAT_H265_MAIN10),
            nativeDecodesMain10(MoonBridge.VIDEO_FORMAT_AV1_MAIN10), override)
        System.err.println("[DELOS HDR] probe: hdr10=${support.hdr10} main10Hevc=${support.main10Hevc} main10Av1=${support.main10Av1} ${support.report}")
        lastProbe = support
        return support
    }

    internal fun placementMode(scaleMode: Int, alignTop: Boolean): Int = scaleMode or if (alignTop) 0x100 else 0

    /**
     * Opens the stream window, hidden and full screen on the display whose bounds are [display] (x, y, width, height), and starts its
     * presenter for a stream at [fps]; [scaleMode] is the video scale mode's ordinal. Once shown, the window stays clear for the
     * window manager's opening animation ([HdrReveal]). Returns what it reports, null when it failed.
     */
    fun open(width: Int, height: Int, fps: Int, scaleMode: Int, display: IntArray?, alignTop: Boolean = false): String? {
        if (!load()) return null
        val line = SdlThread.call { nativeOpenWindow(width, height, display) } ?: return null
        System.err.println("[DELOS HDR] open: $line")
        if (!line.startsWith("1|")) return null
        val driver = line.substringAfter("driver=", "").substringBefore(' ')
        if (nativeStart(fps, placementMode(scaleMode, alignTop), HdrReveal.delayMs(driver))) return line.substringAfter('|')
        SdlThread.call { nativeCloseWindow() }
        return null
    }

    /** Stops the presenter and closes the window. Not on the UI thread: it waits for the presenter's thread. */
    fun close() {
        if (attached != true) return
        nativeStop()
        SdlThread.call { nativeCloseWindow() }
    }

    /** Shows or hides the window on SDL's thread, then runs [then] there. */
    fun setVisible(visible: Boolean, then: () -> Unit = {}) = SdlThread.post {
        nativeSetVisible(visible)
        then()
    }

    fun setPointer(relative: Boolean, cursorVisible: Boolean) = SdlThread.post { nativeSetPointer(relative, cursorVisible) }

    /** Pumps SDL's events for the HDR stream window and drops its copies from the queue (SDL's thread, after the controllers' poll). */
    fun pumpEvents() {
        if (attached == true) nativePumpEvents()
    }

    /**
     * What the interface does to the video ([EFFECT_FLOATS] values, hdr_presenter_api.h's DelosHdrEffect order: EFFECT_*) as change
     * number [serial]; the window reports the last one it drew over a picture ([STAT_EFFECT_DRAWN]).
     */
    fun setEffect(values: FloatArray, serial: Long) = nativeSetEffect(values, serial)

    /** The presenter's Vulkan device for the interface's renderer; null before the presenter runs. */
    fun vulkanDevice(): HdrVulkanDevice? = nativeVulkanDevice()?.let {
        HdrVulkanDevice(it[0], it[1], it[2], it[3], it[4].toInt(), it[5].toInt(), it[6], it[7])
    }

    /**
     * The interface's renderer, which the presenter's own thread calls to draw the interface's newest picture ([HdrInterfaceRenderer]);
     * null for none. Set before [open] starts the presenter, unset after [close].
     */
    fun setInterfaceRenderer(renderer: HdrInterfaceRenderer?) = nativeSetInterfaceRenderer(renderer)

    /** The stream's pacing, which the presenter's own thread asks what to draw ([HdrFramePacer]); null for none. Set before frames come. */
    fun setFramePacer(pacer: HdrFramePacer?) = nativeSetFramePacer(pacer)

    /**
     * The DELOS output for the window's pictures ([HdrDelosOutput]: DELOS Pearl, Sharpen only, DELOS Tide), which the presenter's own
     * thread runs in a GL context of the bridge's own; null for none (the frames are drawn directly). Set before frames come, unset
     * after [close].
     */
    internal fun setStage(stage: HdrDelosOutput?) = nativeSetStage(stage)

    /** What [stageCheck] read back: the plain path's and the stage's pictures, RGBA16 BT.2020 PQ code values, [report] the presenter's. */
    internal class StageCheck(val result: Int, val report: String, val plain: ShortArray, val staged: ShortArray)

    /**
     * Tests: a P010 BT.2020 PQ picture of [width] × [height] (the top half [levels] 0 on the left and 1 on the right, the bottom half a
     * ramp from [levels] 2 to 3 across, PQ code values) through the presenter's plain path and through [stage], the stream's very calls,
     * into [targetWidth] × [targetHeight]. Null without the presenter library.
     */
    internal fun stageCheck(stage: HdrDelosOutput, width: Int, height: Int, levels: FloatArray, targetWidth: Int, targetHeight: Int): StageCheck? {
        if (!load()) return null
        val plain = ShortArray(targetWidth * targetHeight * 4)
        val staged = ShortArray(targetWidth * targetHeight * 4)
        val line = nativeStageCheck(stage, width, height, levels, targetWidth, targetHeight, plain, staged) ?: return null
        return StageCheck(line.substringBefore('|').toIntOrNull() ?: -1, line.substringAfter('|'), plain, staged)
    }

    /**
     * The HDR window's tests: [stageCheck]'s picture, its ramp moved right by [shift] pixels, with a host's HDR10 metadata into the
     * presenter's [slot] (as the stream bridge hands a decoded frame over); [framePublished] once the pacing has it.
     */
    internal fun submitTestFrame(slot: Int, width: Int, height: Int, levels: FloatArray, shift: Int): Boolean =
        nativeSubmitTestFrame(slot, width, height, levels, shift)

    internal fun framePublished() = nativeFramePublished()

    /** The stream ended: the window keeps its picture and draws nothing new; hiding it then makes it clear first. Any thread. */
    fun hold() = nativeHold()

    /**
     * gamescope runs this session (Steam Deck Game Mode, Steam's Big Picture session): it shows one window of the app, opens it without an
     * animation, and needs no clear first and last picture (HdrReveal).
     */
    val gamescope: Boolean
        get() = System.getenv("GAMESCOPE_WAYLAND_DISPLAY") != null ||
            System.getenv("XDG_CURRENT_DESKTOP")?.contains("gamescope", ignoreCase = true) == true

    /** The interface has a new picture for its renderer: the presenter's thread draws and shows it. Any thread; never waits. */
    fun interfaceChanged() = nativeInterfaceChanged()

    /** No interface over the video any more. */
    fun overlayClear() = nativeOverlayClear()

    /** The HDR stream's frames that did not reach its window since the presenter started (they are never shown elsewhere). */
    fun refusedFrames(): Long = nativeRefusedFrames()

    /** Ambient mode as the presenter draws it: [AMBIENT_FLOATS] values in hdr_presenter_api.h's DelosHdrAmbient order (AMBIENT_*). */
    fun setAmbient(values: FloatArray) = nativeSetAmbient(values)

    /**
     * Glow's newest copy of the picture when it is newer than copy [after]: its pixels (0xAARRGGBB, rows from the top) into
     * [pixels] and its width and height into [size]. Returns its number, 0 when there is none newer.
     */
    fun ambientCopy(after: Long, pixels: IntArray, size: IntArray): Long = nativeAmbientCopy(after, pixels, size)

    /** Remove letterboxing's newest copy of the whole picture ([AMBIENT_PROFILE_SIZE]), as [ambientCopy] hands Glow's over. */
    fun letterboxCopy(after: Long, pixels: IntArray, size: IntArray): Long = nativeLetterboxCopy(after, pixels, size)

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
    const val INPUT_TEXT = 8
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
    /** Pictures drawn with the window's content since it was shown: 0 while it is still clear for the window manager's opening. */
    const val STAT_REVEALED = 10
    /** The serial of the last effect drawn over a picture ([setEffect]). */
    const val STAT_EFFECT_DRAWN = 11
    /** Interface pictures the window drew. */
    const val STAT_INTERFACE_PICTURES = 12
    /** The display's refresh rate in millihertz (0 unknown). */
    const val STAT_REFRESH_MILLIHZ = 13
    /** Time the presenter's thread spent drawing interface pictures, in nanoseconds. */
    const val STAT_INTERFACE_NANOS = 14
    /** The part of [STAT_RENDER_NANOS] the DELOS output's turns took (DELOS Pearl, Sharpen only, DELOS Tide with their copies). */
    const val STAT_STAGE_NANOS = 15
    /** How many numbers [stats] returns (DELOS_HDR_STAT_COUNT). */
    const val STAT_COUNT = 16
    const val SAMPLE_FIELDS = 4
    const val SAMPLE_PRESENTED_AT = 0
    const val SAMPLE_WAIT_NANOS = 1
    const val SAMPLE_RENDER_NANOS = 2
    const val SAMPLE_FRAME_ID = 3
    // DelosHdrEffect (its floats): the video's zoom and blur, the launch's arrival (on or off, LaunchArrival's pose), then the Compact
    // capsule's backdrop (its rounded rectangle, blur and opacity)
    const val EFFECT_FLOATS = 17
    const val EFFECT_ZOOM = 0
    const val EFFECT_BLUR_SIGMA = 1
    const val EFFECT_ARRIVAL = 2
    const val EFFECT_ARRIVAL_SCALE_X = 3
    const val EFFECT_ARRIVAL_SCALE_Y = 4
    const val EFFECT_ARRIVAL_SKEW = 5
    const val EFFECT_ARRIVAL_WARP = 6
    const val EFFECT_ARRIVAL_BLUR_SIGMA = 7
    const val EFFECT_ARRIVAL_CHROMATIC = 8
    const val EFFECT_PILL_X = 9
    const val EFFECT_PILL_Y = 10
    const val EFFECT_PILL_WIDTH = 11
    const val EFFECT_PILL_HEIGHT = 12
    const val EFFECT_PILL_RADIUS_X = 13
    const val EFFECT_PILL_RADIUS_Y = 14
    const val EFFECT_PILL_SIGMA = 15
    const val EFFECT_PILL_ALPHA = 16
    // DelosHdrAmbient, all floats: its fields' first index
    const val AMBIENT_FLOATS = 687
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
    /** Up to four bars (Remove letterboxing's cut on the other axis than the window's own bars). */
    const val AMBIENT_BARS = 15
    const val AMBIENT_SIZE = 31
    const val AMBIENT_VIEWPORT = 33
    const val AMBIENT_TOP_AND_BOTTOM = 37
    const val AMBIENT_COUNT = 38
    const val AMBIENT_TIME = 39
    const val AMBIENT_MARGIN = 40
    const val AMBIENT_BAR_SIZES = 41
    const val AMBIENT_SEEDS = 43
    const val AMBIENT_SLICES = 45
    const val AMBIENT_PROFILE_SIZE = 685

    private external fun nativeAttach(path: String): Boolean
    private external fun nativeProbe(): String?
    private external fun nativeDecodesMain10(format: Int): Boolean
    private external fun nativeOpenWindow(width: Int, height: Int, display: IntArray?): String?
    private external fun nativeCloseWindow()
    private external fun nativeStart(fps: Int, scaleMode: Int, revealMs: Int): Boolean
    private external fun nativeStop()
    private external fun nativeSetVisible(visible: Boolean)
    private external fun nativeSetPointer(relative: Boolean, cursorVisible: Boolean)
    private external fun nativePumpEvents()
    private external fun nativeSetEffect(values: FloatArray, serial: Long)
    private external fun nativeVulkanDevice(): LongArray?
    private external fun nativeSetInterfaceRenderer(renderer: HdrInterfaceRenderer?)
    private external fun nativeSetFramePacer(pacer: HdrFramePacer?)
    private external fun nativeSetStage(stage: HdrDelosOutput?)
    private external fun nativeStageCheck(stage: HdrDelosOutput, width: Int, height: Int, levels: FloatArray, targetWidth: Int,
                                          targetHeight: Int, plain: ShortArray, staged: ShortArray): String?
    private external fun nativeSubmitTestFrame(slot: Int, width: Int, height: Int, levels: FloatArray, shift: Int): Boolean
    private external fun nativeFramePublished()
    private external fun nativeHold()
    private external fun nativeInterfaceChanged()
    private external fun nativeOverlayClear()
    private external fun nativeRefusedFrames(): Long
    private external fun nativeWaitInput(events: IntArray, timeoutMs: Int): Int
    private external fun nativeStats(): LongArray
    private external fun nativeDrainSamples(samples: LongArray): Int
    private external fun nativeCapture(size: IntArray): ShortArray?
    private external fun nativeSetAmbient(values: FloatArray)
    private external fun nativeAmbientCopy(after: Long, pixels: IntArray, size: IntArray): Long
    private external fun nativeLetterboxCopy(after: Long, pixels: IntArray, size: IntArray): Long
}

/**
 * The HDR presenter's Vulkan device (hdr_presenter_api.h's DelosHdrVulkan), for Skia's Vulkan backend: the interface is drawn on the
 * same device and [queue] (family [queueFamily]) the window draws with, into its own pictures, without a copy.
 */
class HdrVulkanDevice(
    val instance: Long,
    val physicalDevice: Long,
    val device: Long,
    val queue: Long,
    val queueFamily: Int,
    val apiVersion: Int,
    val getInstanceProcAddr: Long,
    val getDeviceProcAddr: Long,
)

/**
 * How long a shown HDR stream window stays clear (DELOS-STREAM/DELOS-linux#7): a desktop's window manager animates a new window as it
 * opens (KWin scales and fades it in over 200 ms times its animation speed, GNOME over about 250 ms), which would show the stream
 * window's content zooming in. The window shows nothing until then, the DELOS window's launch under it, and then appears at once.
 * gamescope opens windows without an animation.
 */
object HdrReveal {
    /** KWin's scale effect's duration at animation speed 1 (its default), and the margin for the frame it ends in. */
    private const val KWIN_OPEN_MS = 200f
    private const val MARGIN_MS = 100
    private const val OTHER_WAYLAND_MS = 350

    /** For the window system [driver] ("wayland" or "x11") of this session. */
    fun delayMs(driver: String): Int = delayMs(driver, System.getenv("XDG_CURRENT_DESKTOP"), System.getenv("GAMESCOPE_WAYLAND_DISPLAY"),
        ::kdeAnimationFactor)

    /**
     * For [driver] on [desktop] (XDG_CURRENT_DESKTOP); [gamescope] is GAMESCOPE_WAYLAND_DISPLAY; [kdeFactor] KDE's animation speed
     * factor (kdeglobals' AnimationDurationFactor, 0 no animations; null unset, 1).
     */
    fun delayMs(driver: String, desktop: String?, gamescope: String?, kdeFactor: () -> Float?): Int {
        if (gamescope != null || desktop?.contains("gamescope", ignoreCase = true) == true || driver != "wayland") return 0
        if (desktop?.split(':')?.any { it.equals("KDE", ignoreCase = true) } == true) {
            val factor = kdeFactor() ?: 1f
            return if (factor <= 0f) 0 else (KWIN_OPEN_MS * factor).toInt() + MARGIN_MS
        }
        return OTHER_WAYLAND_MS
    }

    /** kdeglobals' [KDE] AnimationDurationFactor; null when it is not set. */
    private fun kdeAnimationFactor(): Float? = runCatching {
        val config = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotEmpty() }?.let(Path::of)
            ?: Path.of(System.getProperty("user.home"), ".config")
        var group = ""
        Files.readAllLines(config.resolve("kdeglobals")).firstNotNullOfOrNull { raw ->
            val line = raw.trim()
            if (line.startsWith("[")) {
                group = line
                null
            } else if (group == "[KDE]" && line.startsWith("AnimationDurationFactor=")) {
                line.substringAfter('=').trim().toFloatOrNull()
            } else null
        }
    }.getOrNull()
}
