package com.limelight.shell.settings

import android.content.pm.PackageManager
import android.media.MediaCodecInfo
import android.os.Build
import android.os.Vibrator
import android.view.Display
import com.limelight.LimeLog
import com.limelight.binding.video.MediaCodecHelper
import com.limelight.binding.video.PyroWaveRenderer
import com.limelight.binding.video.DelosOutput
import com.limelight.preferences.GlPreferences
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.Activity
import com.limelight.shell.platform.Context

/** A mode of the display: its physical size and refresh rate. */
data class DisplayModeFacts(val width: Int, val height: Int, val refreshRate: Float)

/**
 * What [SettingsCapabilities.read] learns about the device: the display, the system features, the vibrator and the video
 * decoders. Gathered by [deviceFacts]; DELOS for Linux has a twin (shell-desktop/.../settings/SettingsDevice.kt).
 */
data class DeviceFacts(
    val modes: List<DisplayModeFacts>,
    /** The screen's landscape size without its display cutout ([CameraCutout.freeSize]); null without a cutout. */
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
    /** Whether the app has a window the user can open full screen or not ("Open in full screen"; DELOS for Linux). */
    val windowFullscreen: Boolean,
    /** Whether the stream draws Ambient mode's fill: from Android 7.0, which copies the picture ([AmbientSettings.MIN_SDK]). */
    val ambientFill: Boolean,
)

/** The platform's API level: Android's SDK_INT. */
internal val platformSdk: Int get() = Build.VERSION.SDK_INT

/** Rows this platform has nothing to choose for (DELOS for Linux lists those it has not ported): the decoder options a chip always gets. */
internal val platformUnportedKeys: Set<String> get() =
    if (MediaCodecHelper.alwaysUltraLowLatency()) setOf("checkbox_ultra_low_latency") else emptySet()

/** The HDR setting's note that a desktop may offer only EDR (DELOS for Linux, [SettingsHelp]); none on Android. */
internal val platformHdrEdrNote: Boolean get() = false

/** Whether DELOS can show its game on Discord ([DISCORD_PRESENCE_KEY]): not on Android, where Discord takes no Rich Presence from apps. */
internal val discordPresenceAvailable: Boolean get() = false

/** Catalog categories whose feature this platform has not ported: none on Android. */
internal val platformUnportedCategories: Set<String> get() = emptySet()

internal val platformUnportedFramePacing: Set<String> get() = emptySet()

/** The API level that decides the external gamepad's motion rows: Android forwards a gamepad's sensors from Android 12 (31). */
internal val gamepadSensorSdk: Int get() = Build.VERSION.SDK_INT

/** The widths [DeviceFacts.decoderWidths] checks. */
val DECODER_WIDTHS = listOf(1280, 1920, 3840)

/** Reads [DeviceFacts] from [activity]'s display, the package manager, the vibrator and the decoders. */
fun deviceFacts(activity: Activity): DeviceFacts {
    val pm = activity.packageManager
    val display = activity.windowManager.defaultDisplay
    // The cutout's insets are those of the screen as it is turned now, so they come off its real size in the same orientation
    // (the modes' sizes keep the panel's natural orientation: a phone's 1080 x 2340 in landscape too)
    val cutoutFree = display.cutout?.let {
        val real = android.util.DisplayMetrics()
        @Suppress("DEPRECATION") display.getRealMetrics(real)
        CameraCutout.freeSize(real.widthPixels, real.heightPixels, it.safeInsetLeft, it.safeInsetTop, it.safeInsetRight, it.safeInsetBottom)
    }
    MediaCodecHelper.initialize(activity, GlPreferences.readPreferences(activity).glRenderer)
    val avc = MediaCodecHelper.findProbableSafeDecoder("video/avc", -1)
    val hevc = MediaCodecHelper.findProbableSafeDecoder("video/hevc", -1)
    val av1 = MediaCodecHelper.findProbableSafeDecoder("video/av01", -1)
    val decoderWidths = listOf("video/avc" to avc, "video/hevc" to hevc).map { (mime, codec) ->
        val widths = runCatching { codec?.getCapabilitiesForType(mime)?.videoCapabilities?.supportedWidths }.getOrNull()
        DECODER_WIDTHS.filterTo(HashSet()) { widths?.contains(it) == true }
    }
    val hevcProfiles = runCatching { hevc?.getCapabilitiesForType("video/hevc")?.profileLevels?.map { it.profile }?.distinct() }.getOrNull().orEmpty()
    val hdrTypes = display.hdrCapabilities?.supportedHdrTypes
    // Why the HDR row shows or not, for a device that is not at hand
    LimeLog.info("HDR: display types ${hdrTypes?.toList()}, HEVC decoder ${hevc?.name}, profiles $hevcProfiles") // l10n-ignore
    val vibrator = activity.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    val sdk = Build.VERSION.SDK_INT
    return DeviceFacts(
        modes = display.supportedModes.map { DisplayModeFacts(it.physicalWidth, it.physicalHeight, it.refreshRate) },
        cutoutFree = cutoutFree,
        refreshRate = display.refreshRate,
        television = pm.hasSystemFeature(PackageManager.FEATURE_TELEVISION),
        largeScreen = AspectRatios.largeScreen(com.limelight.shell.ui.isTvDevice(activity),
            activity.resources.configuration.smallestScreenWidthDp.takeIf { it != android.content.res.Configuration.SMALLEST_SCREEN_WIDTH_DP_UNDEFINED } ?: 0,
            diagonalInches(display)),
        shield = pm.hasSystemFeature("com.nvidia.feature.shield"),
        deviceSensors = pm.hasSystemFeature(PackageManager.FEATURE_SENSOR_ACCELEROMETER) || pm.hasSystemFeature(PackageManager.FEATURE_SENSOR_GYROSCOPE),
        usbHost = pm.hasSystemFeature(PackageManager.FEATURE_USB_HOST),
        pictureInPicture = pm.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE),
        fireOs = pm.hasSystemFeature("com.amazon.software.fireos"),
        vibrator = vibrator?.hasVibrator() == true,
        amplitudeControl = vibrator?.hasAmplitudeControl() == true,
        hdr10 = hdrTypes?.contains(Display.HdrCapabilities.HDR_TYPE_HDR10) == true,
        sdk = sdk,
        decoderWidths = decoderWidths,
        hevc = hevc != null,
        av1 = av1 != null,
        main10 = hdrDecoder(hevcProfiles),
        pyroWave = PyroWaveRenderer.isAvailable(),
        delosOutput = DelosOutput.isSupported(activity),
        brokenHdr = PreferenceConfiguration.isShieldAtvFirmwareWithBrokenHdr(),
        windowFullscreen = false,
        ambientFill = sdk >= com.limelight.binding.video.AmbientSettings.MIN_SDK,
    )
}

/**
 * Whether an HEVC decoder with these [profiles] decodes HDR: 10 bits under any of its names. A decoder may list only the HDR10 one, which is the one the
 * stream asks for (`MediaCodecDecoderRenderer.isHevcMain10Hdr10Supported`), without the plain Main10.
 */
internal fun hdrDecoder(profiles: List<Int>): Boolean = profiles.any {
    it == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 || it == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10 ||
        it == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus
}

/** The screen's diagonal in inches from its real size and density; null when the system reports no density. */
@Suppress("DEPRECATION")
private fun diagonalInches(display: Display): Double? {
    val real = android.util.DisplayMetrics()
    display.getRealMetrics(real)
    if (real.xdpi <= 0f || real.ydpi <= 0f) return null
    return Math.hypot(real.widthPixels / real.xdpi.toDouble(), real.heightPixels / real.ydpi.toDouble())
}
