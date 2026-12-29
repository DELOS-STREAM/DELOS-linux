package com.limelight.shell.settings

import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.shell.platform.Activity
import java.awt.DisplayMode
import java.awt.GraphicsDevice
import java.awt.GraphicsEnvironment
import java.io.File
import kotlin.math.roundToInt

/** A mode of the display: its physical size and refresh rate. */
data class DisplayModeFacts(val width: Int, val height: Int, val refreshRate: Float)

/** What [SettingsCapabilities.read] learns about the device (Android: settings/SettingsDevice.android.kt). */
data class DeviceFacts(
    val modes: List<DisplayModeFacts>,
    /** The screen's landscape size without its display cutout ([CameraCutout.freeSize]); null without a cutout (none on a desktop). */
    val cutoutFree: Pair<Int, Int>?,
    val refreshRate: Float,
    val television: Boolean,
    /** A tablet, TV or desktop screen ([AspectRatios.largeScreen]): what the default resolution follows. */
    val largeScreen: Boolean,
    val shield: Boolean,
    val deviceSensors: Boolean,
    val usbHost: Boolean,
    val pictureInPicture: Boolean,
    val fireOs: Boolean,
    /** Something plays rumble that the Rumble feel shapes: here the controllers' motors ([DesktopControllers.rumble]). */
    val vibrator: Boolean,
    val amplitudeControl: Boolean,
    val hdr10: Boolean,
    /** The platform's API level (Android's SDK_INT). */
    val sdk: Int,
    /** Of [DECODER_WIDTHS], those the AVC and the HEVC decoder handle, per decoder. */
    val decoderWidths: List<Set<Int>>,
    val hevc: Boolean,
    val av1: Boolean,
    val main10: Boolean,
    val pyroWave: Boolean,
    val delosOutput: Boolean,
    val brokenHdr: Boolean,
    /** Whether the app has a window the user can open full screen or not ("Open in full screen"). */
    val windowFullscreen: Boolean,
    /** Whether the stream draws Ambient mode's fill ([DesktopDecoders.ambientFill]). */
    val ambientFill: Boolean,
)

/**
 * The video formats this computer decodes and shows, as the platform's stream decoder and presenter report them (DELOS for Linux:
 * FFmpeg with VA-API or in software, set once at start). They offer the Force HEVC and Force AV1 choices as Android's decoder list
 * does, and the HDR setting as Android's display and decoder do: [hdr10] when the platform's HDR presenter shows HDR10 here (its
 * window's surface lists the HDR10 colour space), [main10] when the decoder has a 10-bit profile; Ambient mode's rows (Settings →
 * Appearance, More → Visuals) as Android 7.0's do, [ambientFill] when the platform's stream presenter draws its fill. Nothing set
 * offers none of them. [pyroWave] offers PyroWave as Android's PyroWaveRenderer.isAvailable does: a Vulkan 1.3 device with the features
 * its decoder needs. [hdrEdrNote]: the HDR setting's help says that a desktop may offer only EDR (the Steam Deck's KDE desktop: HDR
 * streams are shown in its extended range there; Game Mode has full HDR). [delosOutput]: the stream's presenter runs the DELOS
 * output's passes (DELOS Pearl and Sharpen only), as Android's DelosOutput.isSupported; [frameGeneration]: it runs DELOS Tide.
 */
object DesktopDecoders {
    @Volatile var hevc: Boolean = false
    @Volatile var av1: Boolean = false
    @Volatile var pyroWave: Boolean = false
    @Volatile var hdr10: Boolean = false
    @Volatile var main10: Boolean = false
    @Volatile var hdrEdrNote: Boolean = false
    @Volatile var ambientFill: Boolean = false
    @Volatile var delosOutput: Boolean = false
    @Volatile var frameGeneration: Boolean = false
}

/** The HDR setting's note about EDR ([DesktopDecoders.hdrEdrNote]). */
internal val platformHdrEdrNote: Boolean get() = DesktopDecoders.hdrEdrNote

/**
 * The desktop window: [fullscreenChoice] is whether the player may choose between a window and full screen ("Open in full screen"),
 * false where the host forces full screen (Steam's Big Picture and Game Mode). The host sets it once at start.
 */
object DesktopWindow {
    @Volatile var fullscreenChoice: Boolean = false
}

/** The controllers as the host reads them: [rumble] once it plays rumble on their motors (DELOS for Linux: SDL is running). */
object DesktopControllers {
    @Volatile var rumble: Boolean = false
}

/** Whether DELOS can show its game on Discord ([DISCORD_PRESENCE_KEY]): DELOS for Linux talks to the local Discord app. */
internal val discordPresenceAvailable: Boolean get() = true

/** The platform's API level: 0 on DELOS for Linux, so the rows of Android-only features (by API level) stay hidden. */
internal val platformSdk: Int get() = 0

/**
 * Rows whose feature DELOS for Linux has not ported though the computer has what they need (a touch screen), hidden through
 * [SettingsCapabilities.hidden]: the touchpad's trackpad settings (a Linux touchpad is X's mouse) and drag and drop on it. The
 * touchscreen modes, the trackpad mode's sensitivity, the touch sensitivity of direct touches, the touch-driven zoom, the multi-finger
 * gestures and the touch controls (DELOS Geranos) are ported, so their rows stay.
 */
private val platformUnportedRows: Set<String> = setOf(
    "seekbar_trackpad_sensitivity_x",
    "seekbar_trackpad_sensitivity_y",
    "checkbox_trackpad_swap_axis",
    "checkbox_trackpad_drag_drop_vibration",
    "seekbar_trackpad_drag_drop_threshold",

    // The native stream owns presentation, decoding and audio buffering; it does not apply these Android controls.
    "pref_low_latency_frame_balance",
    "checkbox_ultra_low_latency",
    "checkbox_async_decode",
    "checkbox_enable_audiofx",
    "checkbox_low_latency_audio",

    // Android display and input controls a desktop has no counterpart for (owner, 2026-12-05, DELOS-STREAM/DELOS-linux#10):
    // the choice of the system's on-screen keyboard (a desktop has none),
    // screen orientation, the external-display and display-mode switches, the Joy-Con fix, the soft keyboard's QWERTY and
    // commit-text paths and Android's synthetic key events
    "checkbox_system_text_keyboard",
    "checkbox_auto_orientation",
    "checkbox_auto_invert_video_resolution",
    "checkbox_enable_fullexdisplay",
    "checkbox_enforce_display_mode",
    "checkbox_reduce_refresh_rate",
    "checkbox_enable_joyconfix",
    "checkbox_force_qwerty",
    "checkbox_enable_commit_text",
    "checkbox_ignore_synth_events",

    // The device's own vibration motor, which a computer has none of (a controller's motors have the Rumble feel and strength rows)
    "checkbox_vibrate_fallback",
    "seekbar_vibrate_fallback_strength",
    "checkbox_vibrate_osc",
    "checkbox_vibrate_keyboard",
    "checkbox_enable_device_rumble",
)

/** Rows of DELOS Geranos about the device's own vibration motor, which a computer has none of. */
private val touchControlsWithoutMotor: Set<String> = GeranosPrefs.PLACES.keys + setOf(GeranosPrefs.HAPTICS, GeranosPrefs.RUMBLE)

/**
 * The rows of the stream's GPU passes while the platform's presenter cannot run them: the upscaler (DELOS Pearl, Sharpen only) without
 * [DesktopDecoders.delosOutput], frame generation (DELOS Tide) without [DesktopDecoders.frameGeneration].
 */
internal val platformUnportedKeys: Set<String> get() = platformUnportedRows + touchControlsWithoutMotor +
    (if (DesktopDecoders.delosOutput) emptyList() else UPSCALER_KEYS) +
    (if (DesktopDecoders.frameGeneration) emptyList() else listOf("list_frame_generation"))

/**
 * Catalog categories whose every row belongs to a feature DELOS for Linux has not ported: the special keys' layout overlay.
 */
internal val platformUnportedCategories: Set<String> = setOf("category_special_key_layout")

/** Frame pacing modes the desktop presentation does not run: none, Warp and Warp 2 are ported. */
internal val platformUnportedFramePacing: Set<String> = emptySet()

/** The API level that decides the external gamepad's motion rows: SDL forwards a pad's gyroscope and accelerometer, as Android 13 does. */
internal val gamepadSensorSdk: Int get() = 33

/** The widths [DeviceFacts.decoderWidths] checks. */
val DECODER_WIDTHS = listOf(1280, 1920, 3840)

/**
 * The main screen's real sizes and DELOS for Linux's answers for the rest: no TV, Shield, Fire OS, cutout, sensors or
 * picture-in-picture; rumble where the host plays it on the controllers ([DesktopControllers]); no Android USB driver (Linux's kernel drives the controllers); the decoder takes every width up to 4K (FFmpeg
 * decodes 4K in software where the GPU cannot), so the resolutions run from HD to 4K as on a 4K Android device; HEVC, AV1 and PyroWave as
 * [DesktopDecoders] reports them; HDR where [DesktopDecoders] reports an HDR10 presenter and a Main10 decoder; Ambient mode where it
 * reports the fill; the upscaler where it reports the DELOS output; API level 0, so the rows of Android-only features stay hidden.
 */
@Suppress("UNUSED_PARAMETER")
fun deviceFacts(activity: Activity): DeviceFacts {
    val screen = if (GraphicsEnvironment.isHeadless()) null else GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice
    val refreshRate = screen?.displayMode?.let(::rate) ?: DEFAULT_RATE
    val sizes = panelSizes(File("/sys/class/drm")).ifEmpty { listOfNotNull(screen?.let(::backingSize)) }
    return DeviceFacts(
        modes = sizes.map { (width, height) -> DisplayModeFacts(width, height, refreshRate) }.distinct(),
        cutoutFree = null,
        refreshRate = refreshRate,
        television = com.limelight.shell.ui.isTvDevice(activity),
        // A computer has no smallest width: its main panel's diagonal (EDID) tells a handheld such as the Steam Deck from a monitor
        largeScreen = AspectRatios.largeScreen(com.limelight.shell.ui.isTvDevice(activity), 0, panelDiagonalInches(File("/sys/class/drm"))),
        shield = false,
        deviceSensors = false,
        usbHost = false,
        pictureInPicture = false,
        fireOs = false,
        vibrator = DesktopControllers.rumble,
        amplitudeControl = false,
        hdr10 = DesktopDecoders.hdr10,
        sdk = 0,
        decoderWidths = listOf(DECODER_WIDTHS.toSet()),
        hevc = DesktopDecoders.hevc,
        av1 = DesktopDecoders.av1,
        main10 = DesktopDecoders.main10,
        pyroWave = DesktopDecoders.pyroWave,
        delosOutput = DesktopDecoders.delosOutput,
        brokenHdr = false,
        windowFullscreen = DesktopWindow.fullscreenChoice,
        ambientFill = DesktopDecoders.ambientFill,
    )
}

/**
 * The preferred mode of every connected screen the kernel reports under [drm] (Linux: /sys/class/drm/card*-<output>/modes, first
 * line), as Android's Display.supportedModes lists the panel's own sizes. Java's modes cannot stand in: on XWayland with scaling
 * the X screen is the scaled size (the Steam Deck at 125 %: 1024x640) and its list is emulated sizes, none of them the panel's.
 * Empty where there is no such directory (macOS).
 */
internal fun panelSizes(drm: File): List<Pair<Int, Int>> =
    drm.listFiles { file -> CONNECTOR.matches(file.name) }.orEmpty().sortedBy { it.name }.mapNotNull { output ->
        val connected = runCatching { File(output, "status").readText().trim() == "connected" }.getOrDefault(false)
        if (!connected) return@mapNotNull null
        val preferred = runCatching { File(output, "modes").useLines { it.firstOrNull() } }.getOrNull() ?: return@mapNotNull null
        MODE.matchEntire(preferred.trim())?.destructured?.let { (width, height) -> width.toInt() to height.toInt() }
    }

/**
 * The diagonal in inches of the largest connected screen under [drm] whose EDID gives its size (bytes 21 and 22: width and
 * height in centimetres), as the largest mode is the screen's shape; null where none does (macOS, a projector).
 */
internal fun panelDiagonalInches(drm: File): Double? =
    drm.listFiles { file -> CONNECTOR.matches(file.name) }.orEmpty().mapNotNull { output ->
        val connected = runCatching { File(output, "status").readText().trim() == "connected" }.getOrDefault(false)
        val edid = if (connected) runCatching { File(output, "edid").readBytes() }.getOrNull() else null
        val width = edid?.getOrNull(21)?.toInt()?.and(0xff) ?: 0
        val height = edid?.getOrNull(22)?.toInt()?.and(0xff) ?: 0
        if (width > 0 && height > 0) Math.hypot(width.toDouble(), height.toDouble()) / 2.54 else null
    }.maxOrNull()

/** The screen's size in its own pixels: the desktop's size times its scale (a Retina Mac's 4K, not its points). */
private fun backingSize(screen: GraphicsDevice): Pair<Int, Int> {
    val config = screen.defaultConfiguration
    val scale = config.defaultTransform
    return (config.bounds.width * scale.scaleX).roundToInt() to (config.bounds.height * scale.scaleY).roundToInt()
}

private val CONNECTOR = Regex("card\\d+-.+")
private val MODE = Regex("(\\d+)x(\\d+)\\w*")

/** A mode's refresh rate; 60 Hz when the system does not tell it. */
private fun rate(mode: DisplayMode): Float =
    if (mode.refreshRate == DisplayMode.REFRESH_RATE_UNKNOWN) DEFAULT_RATE else mode.refreshRate.toFloat()

private const val DEFAULT_RATE = 60f
