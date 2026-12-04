package com.limelight.shell.settings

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
    /** The current mode's size inside the display cutout's safe insets; null without a cutout. */
    val cutoutSafe: Pair<Int, Int>?,
    val refreshRate: Float,
    val television: Boolean,
    val shield: Boolean,
    val deviceSensors: Boolean,
    val usbHost: Boolean,
    val pictureInPicture: Boolean,
    val fireOs: Boolean,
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
    val sgsr: Boolean,
    val brokenHdr: Boolean,
)

/**
 * The video formats this computer decodes and shows, as the platform's stream decoder and presenter report them (DELOS for Linux:
 * FFmpeg with VA-API or in software, set once at start). They offer the Force HEVC and Force AV1 choices as Android's decoder list
 * does, and the HDR setting as Android's display and decoder do: [hdr10] when the platform's HDR presenter shows HDR10 here (its
 * window's surface lists the HDR10 colour space), [main10] when the decoder has a 10-bit profile. Nothing set offers none of them.
 */
object DesktopDecoders {
    @Volatile var hevc: Boolean = false
    @Volatile var av1: Boolean = false
    @Volatile var hdr10: Boolean = false
    @Volatile var main10: Boolean = false
}

/** The platform's API level: 0 on DELOS for Linux, so the rows of Android-only features (by API level) stay hidden. */
internal val platformSdk: Int get() = 0

/** The widths [DeviceFacts.decoderWidths] checks. */
val DECODER_WIDTHS = listOf(1280, 1920, 3840)

/**
 * The main screen's real sizes and DELOS for Linux's answers for the rest: no TV, Shield, Fire OS, cutout, sensors, vibrator or
 * picture-in-picture; no Android USB driver (Linux's kernel drives the controllers); the decoder takes every width up to 4K (FFmpeg
 * decodes 4K in software where the GPU cannot), so the resolutions run from HD to 4K as on a 4K Android device; HEVC and AV1 as
 * [DesktopDecoders] reports them; HDR where [DesktopDecoders] reports an HDR10 presenter and a Main10 decoder; API level 0, so the rows
 * of Android-only features stay hidden.
 */
@Suppress("UNUSED_PARAMETER")
fun deviceFacts(activity: Activity): DeviceFacts {
    val screen = if (GraphicsEnvironment.isHeadless()) null else GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice
    val refreshRate = screen?.displayMode?.let(::rate) ?: DEFAULT_RATE
    val sizes = panelSizes(File("/sys/class/drm")).ifEmpty { listOfNotNull(screen?.let(::backingSize)) }
    return DeviceFacts(
        modes = sizes.map { (width, height) -> DisplayModeFacts(width, height, refreshRate) }.distinct(),
        cutoutSafe = null,
        refreshRate = refreshRate,
        television = false,
        shield = false,
        deviceSensors = false,
        usbHost = false,
        pictureInPicture = false,
        fireOs = false,
        vibrator = false,
        amplitudeControl = false,
        hdr10 = DesktopDecoders.hdr10,
        sdk = 0,
        decoderWidths = listOf(DECODER_WIDTHS.toSet()),
        hevc = DesktopDecoders.hevc,
        av1 = DesktopDecoders.av1,
        main10 = DesktopDecoders.main10,
        pyroWave = false,
        sgsr = false,
        brokenHdr = false,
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
