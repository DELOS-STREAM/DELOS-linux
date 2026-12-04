package com.limelight.shell.settings

import com.limelight.shell.platform.Activity
import java.awt.DisplayMode
import java.awt.GraphicsEnvironment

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

/** The platform's API level: 0 on DELOS for Linux, so the rows of Android-only features (by API level) stay hidden. */
internal val platformSdk: Int get() = 0

/** The widths [DeviceFacts.decoderWidths] checks. */
val DECODER_WIDTHS = listOf(1280, 1920, 3840)

/**
 * The main screen's modes (from Java's graphics environment) and DELOS for Linux's answers for the rest: no TV, Shield, Fire OS,
 * cutout, sensors, vibrator or picture-in-picture; no Android USB driver (Linux's kernel drives the controllers); HDR and the
 * decoders unknown until the Linux video path reports them; API level 0, so the rows of Android-only features stay hidden.
 */
@Suppress("UNUSED_PARAMETER")
fun deviceFacts(activity: Activity): DeviceFacts {
    val screen = if (GraphicsEnvironment.isHeadless()) null else GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice
    val modes = screen?.displayModes.orEmpty().map { DisplayModeFacts(it.width, it.height, rate(it)) }.distinct()
    return DeviceFacts(
        modes = modes,
        cutoutSafe = null,
        refreshRate = screen?.displayMode?.let(::rate) ?: DEFAULT_RATE,
        television = false,
        shield = false,
        deviceSensors = false,
        usbHost = false,
        pictureInPicture = false,
        fireOs = false,
        vibrator = false,
        amplitudeControl = false,
        hdr10 = false,
        sdk = 0,
        decoderWidths = emptyList(),
        hevc = false,
        av1 = false,
        main10 = false,
        pyroWave = false,
        sgsr = false,
        brokenHdr = false,
    )
}

/** A mode's refresh rate; 60 Hz when the system does not tell it. */
private fun rate(mode: DisplayMode): Float =
    if (mode.refreshRate == DisplayMode.REFRESH_RATE_UNKNOWN) DEFAULT_RATE else mode.refreshRate.toFloat()

private const val DEFAULT_RATE = 60f
