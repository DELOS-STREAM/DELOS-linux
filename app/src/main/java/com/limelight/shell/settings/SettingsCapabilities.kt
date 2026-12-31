package com.limelight.shell.settings

import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.shell.platform.Activity
import com.limelight.shell.platform.ShellText
import com.limelight.shell.ui.formatLaunchStreamParameters
import com.limelight.R
import com.limelight.binding.video.VrrMode
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.ui.text
import com.limelight.utils.RumbleCapabilities
import com.limelight.utils.RumblePreferences
import com.limelight.utils.RumblePresets
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A resolution of this display offered next to the catalog's fixed ones, with even sides ([AspectRatios.even]). Only the numbers are kept: the label is built
 * when the choices are listed, so it follows the language.
 */
data class NativeResolution(val width: Int, val height: Int, val portrait: Boolean = false) {
    val value: String get() = AspectRatios.even("${width}x$height")

    fun label(res: ShellText): String = res.getString(
        if (portrait) R.string.settings_resolution_native_portrait else R.string.settings_resolution_native, AspectRatios.name(value))
}

/** Device rules ported from StreamSettings, separate from rendering and persistence. */
data class SettingsCapabilities(
    val resolutions: List<NativeResolution>,
    val maxResolution: Int,
    val maxFps: Float,
    val hdr: Boolean,
    val brokenHdr: Boolean,
    val hevc: Boolean,
    val av1: Boolean,
    val hidden: Set<String>,
    // Delos: whether this device can decode PyroWave (PyroWaveRenderer)
    val pyroWave: Boolean = false,
    // Delos: whether MediaCodec streams can use the DELOS output upscaler (OpenGL ES 3.1)
    val delosOutput: Boolean = true,
    // The screen's largest mode in landscape: the shape of the Device native aspect ratio
    val nativeWidth: Int = 0,
    val nativeHeight: Int = 0,
    // The current mode in landscape without the display cutout (CameraCutout.freeSize); 0 without a cutout
    val cutoutWidth: Int = 0,
    val cutoutHeight: Int = 0,
    // A tablet, TV or desktop screen: its default resolution is its shape at 1080 lines (AspectRatios.defaultResolution)
    val largeScreen: Boolean = false,
    // What the video decoders run: the resolution and frame rate rows leave out what they cannot
    val decoding: DecoderLimits = DecoderLimits.NONE,
    // This device's own motor; null without one
    val rumble: RumbleCapabilities? = null,
) {
    /** Whether [values] keep the picture beside a cutout this screen has (Camera cutout, [CameraCutout.BESIDE]). */
    private fun besideCutout(values: Map<String, *>): Boolean = cutoutWidth > 0 && cutoutHeight > 0 && CameraCutout.beside(values)

    /** The screen's own sizes for [values]: its modes, or only the panel without the cutout's band when the picture keeps beside it. */
    fun natives(values: Map<String, *>): List<NativeResolution> =
        if (besideCutout(values)) mutableListOf<NativeResolution>().also { addResolution(it, cutoutWidth, cutoutHeight) } else resolutions

    /** [choices] of a console's own sizes: one that is a size of this screen says so, as in the PC's list. */
    fun named(res: ShellText, choices: List<SettingChoice>, values: Map<String, *>): List<SettingChoice> = natives(values).let { own ->
        choices.map { choice -> own.firstOrNull { it.value == choice.value }?.let { choice.copy(label = it.label(res)) } ?: choice }
    }

    /** The shape of the Device native aspect ratio for [values]: the largest mode, or the panel without the cutout's band. */
    fun nativeSize(values: Map<String, *>): Pair<Int, Int> =
        if (besideCutout(values)) cutoutWidth to cutoutHeight else nativeWidth to nativeHeight

    /**
     * The resolutions the Video resolution row offers for the chosen aspect ratio ([AspectRatios]; [AspectRatios.ALL] for every
     * ratio), within what the decoder handles: up to a quarter more pixels than the 16:9 class it supports (16:10 at the same width).
     */
    fun resolutionValues(values: Map<String, *>): List<String> {
        val aspect = values[AspectRatios.KEY] as? String ?: AspectRatios.NATIVE
        val limit = maxResolution.toLong() * (maxResolution * 9 / 16) * 5 / 4
        val (width, height) = nativeSize(values)
        return AspectRatios.resolutions(aspect, width, height).filter { AspectRatios.pixels(it) <= limit }
    }

    fun choices(res: ShellText, spec: SettingSpec, values: Map<String, *>): List<SettingChoice> =
        decodable(spec.key, deviceChoices(res, spec, values), values)

    /** What the stream of the settings [values] asks the decoder for; null where no decoder of the device is asked (PyroWave). */
    fun videoRequest(values: Map<String, *>): VideoRequest? = VideoRequest.of(values, hdr)

    /**
     * Of [choices] of the row [key], those the decoders run with the codec and HDR of [values] ([DecoderLimits]): a frame rate at the
     * chosen resolution, a resolution at any frame rate, so a high rate never hides a large picture. A row never ends up empty.
     */
    fun decodable(key: String, choices: List<SettingChoice>, values: Map<String, *>): List<SettingChoice> {
        if (key != "list_resolution" && key != "list_fps") return choices
        val request = videoRequest(values) ?: return choices
        return choices.filter { choice ->
            if (key == "list_fps") choice.value.toFloatOrNull()?.let { decoding.runs(request.copy(fps = it)) } != Decoding.CANNOT
            else VideoRequest.size(choice.value)?.let { (w, h) -> decoding.runsAtAnyRate(request, w, h) } != Decoding.CANNOT
        }.ifEmpty { choices }
    }

    /**
     * On the rows that make up the video mode, why the mode of [values] does not run here and what a stream starts with instead
     * ([DecoderLimits.closest], from the codecs [allowed] by the host); null for every mode that may run.
     */
    private fun decoderNote(res: ShellText, key: String, values: Map<String, *>, allowed: Set<VideoCodec> = VideoCodec.entries.toSet()): String? {
        if (key !in VIDEO_MODE_ROWS) return null
        val request = videoRequest(values)?.copy(allowed = allowed) ?: return null
        if (decoding.runs(request) != Decoding.CANNOT) return null
        val used = decoding.closest(request) ?: return null
        return res.getString(R.string.help_note_decoder, formatLaunchStreamParameters(request.width, request.height,
            request.codec?.label ?: res.getString(R.string.stream_loader_codec_auto), request.fps, request.hdr), used.label())
    }

    /** Why the choice of a row does not run on this device as it says: a video mode ([decoderNote]), a rumble feel the motor has no technique for. */
    fun note(res: ShellText, key: String, values: Map<String, *>, allowed: Set<VideoCodec> = VideoCodec.entries.toSet()): String? =
        if (key == RumblePreferences.FEEL) RumblePresets.values().firstOrNull { it.value == values[key] }?.let { rumble?.unavailableReason(it.profile.technique) }
            ?.let { res.getString(R.string.stream_menu_rumble_problem, it.text(res)) }
        else decoderNote(res, key, values, allowed)

    private fun deviceChoices(res: ShellText, spec: SettingSpec, values: Map<String, *>): List<SettingChoice> = when (spec.key) {
        "list_resolution" -> {
            val aspect = values[AspectRatios.KEY] as? String ?: AspectRatios.NATIVE
            val custom = (values["edit_diy_w_h"] as? String)?.takeIf { it.matches(Regex("[1-9][0-9]*x[1-9][0-9]*")) }?.let(AspectRatios::even)
            val (width, height) = nativeSize(values)
            // The screen's own sizes keep their Native label; in a preset ratio only those of that shape stay
            val native = natives(values).filter { aspect == AspectRatios.NATIVE || aspect == AspectRatios.ALL ||
                it.value in AspectRatios.resolutions(aspect, width, height) }
            // Every size by its exact numbers; the screen's own sizes keep their Native label
            val listed = resolutionValues(values).map { value ->
                native.firstOrNull { it.value == value }?.let { SettingChoice(it.label(res), it.value) } ?: SettingChoice(AspectRatios.name(value), value)
            }
            (listed + native.map { SettingChoice(it.label(res), it.value) } +
                listOfNotNull(custom?.let { SettingChoice(res.getString(R.string.settings_resolution_custom, AspectRatios.name(it)), it) })).distinctBy { it.value }
        }
        AspectRatios.KEY -> {
            // The screen's own ratio is listed once, as Device native; a saved preset of that ratio keeps its value under the same name
            val own = nativeSize(values).let { (w, h) -> AspectRatios.label(w, h) }
            val twin = if (values[spec.key] == own) AspectRatios.NATIVE else own
            val label = res.getString(R.string.settings_aspect_native, own)
            spec.choices.filter { it.value != twin }.map { if (it.value == AspectRatios.NATIVE || it.value == own) it.copy(label = label) else it }
        }
        "list_fps" -> {
            val filtered = spec.choices.filter { values["checkbox_unlock_fps"] == true || (it.value.toFloatOrNull() ?: 0f) <= max(60f, maxFps + 2f) }
            val native = SettingChoice(res.getString(R.string.settings_fps_native, maxFps.roundToInt()), maxFps.roundToInt().toString())
            // The rate that is the screen's highest says so, whether it is a preset or not; a 59.94 or 119.88 Hz screen is a 60 or 120 one
            val base = filtered.map { if (it.value == native.value) native else it }
            val custom = (values["custom_refresh_rate"] as? String)?.takeIf { it.toFloatOrNull()?.let { f -> f.isFinite() && f > 0 } == true }
            (base + native + listOfNotNull(custom?.let { SettingChoice(res.getString(R.string.settings_fps_custom, it), it) })).distinctBy { it.value }
        }
        "video_format" -> spec.choices.filter {
            (it.value != "forceh265" || hevc) && (it.value != "forceav1" || av1) && (it.value != "pyrowave" || pyroWave)
        }
        "frame_pacing" -> spec.choices.filter {
            it.value !in platformUnportedFramePacing &&
                (values["video_format"] != "pyrowave" || it.value != "fast-vsync" && it.value != "phase-lock")
        }
        // A selection that matches no preset (Advanced edits in the Debug lab) stays visible instead of looking unset
        "list_rumble_feel" -> if (values[spec.key] == "CUSTOM") spec.choices + SettingChoice(res.getString(R.string.settings_choice_custom), "CUSTOM") else spec.choices
        else -> spec.choices
    }

    companion object {
        /** What [read] found last: a settings screen starts with it instead of laying itself out twice, once without and once with the answer. */
        @Volatile var last: SettingsCapabilities? = null
            private set

        fun read(activity: Activity): SettingsCapabilities = readNow(activity).also { last = it }

        private fun readNow(activity: Activity): SettingsCapabilities {
            val device = deviceFacts(activity)
            val modes = device.modes
            val native = mutableListOf<NativeResolution>()
            var maxWidth = 1280
            modes.forEach { mode ->
                val w = max(mode.width, mode.height)
                val h = min(mode.width, mode.height)
                if (!device.television || w > 3840 || h > 2160) {
                    addResolution(native, w, h)
                }
                maxWidth = max(maxWidth, when { w >= 3840 || h >= 2160 -> 3840; w >= 2560 || h >= 1440 -> 2560; w >= 1920 || h >= 1080 -> 1920; else -> 1280 })
            }
            device.decoderWidths.forEach { widths ->
                if (widths.contains(1280)) {
                    maxWidth = max(maxWidth, when { widths.contains(3840) -> 3840; widths.contains(1920) -> 1920; else -> 1280 })
                }
            }
            val pyroWave = device.pyroWave
            val delosOutput = device.delosOutput
            val hidden = mutableSetOf<String>()
            // A TV hides the upscaler and frame generation (owner, 2026-11-30): its GPU has no room for them at a TV's resolution
            val tv = com.limelight.shell.ui.isTvDevice(activity)
            // DELOS Pearl and Sharpen only run in the DELOS output stage (OpenGL ES 3.1) for every codec, PyroWave included
            if (!delosOutput || tv) {
                hidden += UPSCALER_KEYS
            }
            if (tv) hidden += "list_frame_generation"
            // Ignoring the benchmark's limits only means something where DELOS Pearl or DELOS Tide can run
            if (!delosOutput || tv) hidden += IGNORE_LIMITS_KEY
            // Camera cutout only on a screen that has one (#166)
            if (device.cutoutFree == null) hidden += CameraCutout.KEY
            if (device.shield) hidden += "checkbox_absolute_mouse_mode"
            hidden += motionHiddenKeys(gamepadSensorSdk, device.deviceSensors)
            if (!device.usbHost) hidden += setOf("checkbox_usb_driver", "checkbox_usb_bind_all", "checkbox_dualsense_usb", "checkbox_sound_on_device",
                com.limelight.ps.PsPrefs.SOUND_ON_DEVICE)
            if (!device.pictureInPicture || device.fireOs) hidden += "checkbox_enable_pip"
            if (!device.vibrator) hidden += setOf(PreferenceConfiguration.DEVICE_VIBRATION_PREF_STRING, "seekbar_vibrate_fallback_strength", "checkbox_vibrate_keyboard", "list_rumble_feel", GeranosPrefs.RUMBLE)
            if (!device.amplitudeControl) hidden += "seekbar_vibrate_fallback_strength"
            val hdr10 = device.hdr10
            val main10 = device.main10
            if (!hdr10 || !main10) hidden += "checkbox_enable_hdr"
            hidden += vrrHiddenKeys(device.sdk)
            hidden += ambientHiddenKeys(device.ambientFill)
            hidden += platformUnportedKeys
            hidden += windowHiddenKeys(device.windowFullscreen)
            val largest = modes.maxByOrNull { it.width.toLong() * it.height }
            return SettingsCapabilities(native.distinctBy { it.value }, maxWidth,
                modes.maxOfOrNull { it.refreshRate } ?: device.refreshRate,
                hdr10 && main10, device.brokenHdr, device.hevc, device.av1, hidden,
                pyroWave, delosOutput,
                largest?.let { max(it.width, it.height) } ?: 0, largest?.let { min(it.width, it.height) } ?: 0,
                device.cutoutFree?.first ?: 0, device.cutoutFree?.second ?: 0, device.largeScreen,
                DecoderLimitsStore(activity).limits(), RumbleCapabilities.get(activity).takeIf { device.vibrator })
        }

        private val VIDEO_MODE_ROWS = setOf("list_resolution", "list_fps", "video_format", "checkbox_enable_hdr")

        /** Variable refresh rate drives {@code Surface.setFrameRate()}, which Android 11 introduced: no row below it. */
        internal fun vrrHiddenKeys(sdk: Int): Set<String> = if (sdk < VrrMode.MIN_SDK) setOf("list_vrr") else emptySet()

        /** "Open in full screen" exists only where the app has a window the player can leave full screen with (DELOS for Linux). */
        internal fun windowHiddenKeys(windowFullscreen: Boolean): Set<String> =
            if (windowFullscreen) emptySet() else setOf(WINDOW_FULLSCREEN_KEY)

        /** The "Open in full screen" row's key (preferences.xml). */
        const val WINDOW_FULLSCREEN_KEY = "checkbox_window_fullscreen"

        /** Ambient mode needs the stream to draw its fill ([DeviceFacts.ambientFill]); without it its rows are hidden. */
        internal fun ambientHiddenKeys(fill: Boolean): Set<String> =
            if (fill) emptySet() else com.limelight.binding.video.AmbientSettings.KEYS.toSet()

        /**
         * The motion rows that do not apply: an external gamepad's sensors need Android 12, the built-in sensors need
         * a sensor on the device, and Gyro smoothing needs at least one of the two sources.
         */
        internal fun motionHiddenKeys(sdk: Int, hasDeviceSensors: Boolean): Set<String> = buildSet {
            if (sdk < 31) addAll(setOf("checkbox_gamepad_motion_sensors", "checkbox_gamepad_motion_other_pads"))
            if (!hasDeviceSensors) add(PreferenceConfiguration.DEVICE_MOTION_PREF_STRING)
            if (sdk < 31 && !hasDeviceSensors) add("seekbar_gyro_smoothing")
        }

        private fun addResolution(into: MutableList<NativeResolution>, width: Int, height: Int) {
            if (PreferenceConfiguration.isSquarishScreen(width, height)) into += NativeResolution(height, width, portrait = true)
            into += NativeResolution(width, height)
        }
    }
}

/** A mode as the launch and the notes name it: "3840 × 2160 · HEVC · 60 FPS · HDR". */
internal fun VideoChoice.label(): String = formatLaunchStreamParameters(width, height, codec.label, fps, hdr)
