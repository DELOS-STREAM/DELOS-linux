package com.limelight.shell.settings

import com.limelight.binding.input.geranos.GeranosPrefs
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.ShellText
import com.limelight.R
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.UpscalerMode
import com.limelight.utils.RumblePreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.roundToInt

/** Writes the classic keys with their original types into the selected user's preferences. */
class StreamSettingsStore(val catalog: SettingsCatalog, private val settings: () -> SharedPreferences) {
    /** The device rules of the screen showing these settings: a new aspect ratio picks a resolution from its list ([write]). */
    var capabilities: SettingsCapabilities? = null

    private val state = MutableStateFlow<Map<String, *>>(emptyMap<String, Any>())
    val values = state.asStateFlow()
    private var observed: SharedPreferences? = null
    private val listener = com.limelight.shell.platform.OnSharedPreferenceChangeListener { _, _ -> refresh() }

    init { reload() }

    fun reload() {
        observed?.unregisterOnSharedPreferenceChangeListener(listener)
        observed = settings().also { it.registerOnSharedPreferenceChangeListener(listener) }
        refresh()
    }

    private fun refresh() {
        val prefs = settings()
        // "Rumble feel" is derived from the saved rumble parameters, never stored itself
        state.value = prefs.all.filterKeys { !isCodecBitrateStorageKey(it) } + (RumblePreferences.FEEL to RumblePreferences.feelValue(prefs))
    }

    fun value(spec: SettingSpec): Any? = state.value[spec.key] ?: spec.default

    /**
     * Whether [spec]'s row can be changed. [gpu]: this device's GPU verdict for these settings ([GpuFitStore]): DELOS Pearl's switch (in
     * its Pearl mode) and its neural model grey out when Pearl does not fit, the Mode row then stays open for Sharpen only, and
     * DELOS Tide's row greys out when Tide has no room or does not fit (owner, 2026-12-13; [SettingsHelp.gpuFit] says why). A row
     * whose feature is on stays open, so it can be turned off (a stream starts without it anyway, [GpuFitStore.applyTo]).
     */
    fun enabled(spec: SettingSpec, caps: SettingsCapabilities?, gpu: GpuVerdict? = null): Boolean {
        if (spec.key == "checkbox_enable_hdr" && caps?.brokenHdr == true) return false
        // PyroWave has its own Vulkan decoder; MediaCodec-only options do not apply.
        if (spec.key in setOf("checkbox_async_decode", "checkbox_ultra_low_latency", "pref_low_latency_frame_balance") &&
            state.value["video_format"] == "pyrowave") return false
        // 4:4:4 is PyroWave-only and is never offered with HDR (the P010 bridge is 4:2:0).
        if (spec.key == "list_pyrowave_chroma" &&
            (state.value["video_format"] != "pyrowave" || state.value["checkbox_enable_hdr"] == true)) return false
        // The upscaler runs in the DELOS output stage (OpenGL ES 3.1) for every codec, PyroWave included
        if (spec.key in UPSCALER_KEYS && caps?.delosOutput == false) return false
        // Sharpen only never scales, so there is no supersampling quality to choose
        if (spec.key == "list_sgsr_supersampling_level" &&
            UpscalerMode.fromValue(state.value["list_sgsr_quality"] as? String) == UpscalerMode.SHARPEN_ONLY) return false
        // The neural model guides DELOS Pearl only: Sharpen only does not run it
        if (spec.key == "list_pearl_net" &&
            UpscalerMode.fromValue(state.value["list_sgsr_quality"] as? String) == UpscalerMode.SHARPEN_ONLY) return false
        if (spec.key == "pref_low_latency_frame_balance" &&
            (state.value["frame_pacing"] == "fast-vsync" || state.value["frame_pacing"] == "phase-lock")) return false
        // The game's rumble for touch play and what shapes it there: nothing of a game vibrates while Gamepad rumble is off
        if ((spec.key == GeranosPrefs.RUMBLE || spec.row in GeranosPrefs.PLACES) && state.value["checkbox_enable_rumble"] == false) return false
        if (spec.key == "seekbar_gyro_smoothing" && !gyroSourceEnabled(gamepadSensorSdk, state.value)) return false
        if (gpu != null) {
            val pearlMode = UpscalerMode.fromValue(state.value["list_sgsr_quality"] as? String) == UpscalerMode.PEARL
            val pearlOn = state.value["checkbox_sgsr"] as? Boolean ?: false
            if (!gpu.pearlFits && pearlMode && !pearlOn && spec.key in setOf("checkbox_sgsr", "list_pearl_net")) return false
            // The Mode row stays open for Sharpen only, but not back to DELOS Pearl while the upscaler is on: that would turn on a Pearl
            // that does not fit (owner, 2026-12-14); with the upscaler off it opens again and Pearl's switch is greyed
            if (!gpu.pearlFits && spec.key == "list_sgsr_quality") return !(pearlOn && !pearlMode)
            val tideOn = PreferenceConfiguration.parseFrameGenMultiplier(state.value["list_frame_generation"] as? String ?: "1") > 1
            if (spec.key == "list_frame_generation" && !gpu.tideFits && !tideOn) return false
        }
        fun dependencyEnabled(key: String?, seen: Set<String>): Boolean {
            if (key == null) return true
            if (key in seen) return false
            val parent = catalog.all.firstOrNull { it.key == key } ?: return true
            val v = value(parent)
            return v != false && v != "" && v != PreferenceConfiguration.DEVICE_OFF && dependencyEnabled(parent.dependency, seen + key)
        }
        return dependencyEnabled(spec.dependency, emptySet())
    }

    /**
     * Turns off a DELOS Pearl (in its Pearl mode) or DELOS Tide that is on but that [gpu] finds too slow for these settings (owner,
     * 2026-12-14: a higher resolution or frame rate chosen after turning them on must not leave them on); its row is then greyed out.
     * Only a measurement decides, and Tide without room; turning back to settings that fit leaves them off.
     */
    fun turnOffWhatDoesNotFit(gpu: GpuVerdict) {
        val pearlMode = UpscalerMode.fromValue(state.value["list_sgsr_quality"] as? String) == UpscalerMode.PEARL
        if (gpu.measured && !gpu.pearlFits && pearlMode && state.value["checkbox_sgsr"] == true)
            catalog.all.firstOrNull { it.key == "checkbox_sgsr" }?.let { write(it, false) }
        val tideOn = PreferenceConfiguration.parseFrameGenMultiplier(state.value["list_frame_generation"] as? String ?: "1") > 1
        if (tideOn && !gpu.tideFits && (gpu.measured || !gpu.tideRoom))
            catalog.all.firstOrNull { it.key == "list_frame_generation" }?.let { write(it, "1") }
    }

    fun write(spec: SettingSpec, value: Any) {
        val prefs = settings()
        if (spec.key == RumblePreferences.FEEL) {
            RumblePreferences.applyFeel(prefs, value as String)
            return
        }
        if (spec.key == RumblePreferences.INTENSITY) {
            RumblePreferences.saveIntensity(prefs, (value as Number).toInt())
            return
        }
        val editor = prefs.edit().putSetting(spec.key, value)
        // Each upscaler mode keeps its own Sharpness (owner, 2026-12-14): a new mode parks the old one's and brings back its own
        if (spec.key == "list_sgsr_quality") {
            sharpnessSwapValues(UpscalerMode.fromValue(prefs.getString(spec.key, UpscalerMode.PEARL.value())), UpscalerMode.fromValue(value as String)) { key ->
                if (prefs.contains(key)) prefs.getInt(key, 0) else null
            }.forEach { (key, v) -> editor.putInt(key, v) }
        }
        // A new aspect ratio keeps the resolution when it is in the ratio's list, else takes the one of nearest height (AspectRatios)
        if (spec.key == AspectRatios.KEY) capabilities?.let { caps ->
            val current = prefs.getString("list_resolution", "1280x720")!!
            AspectRatios.closest(current, caps.resolutionValues(state.value + (spec.key to value)))
                ?.takeIf { it != current }?.let { editor.putString("list_resolution", it) }
        }
        // Camera cutout changes the screen's own sizes: a resolution of the old list (the native one, a step of the native shape)
        // becomes the new list's of nearest height, so Native stays native; any other resolution stays
        if (spec.key == CameraCutout.KEY) capabilities?.let { caps ->
            val current = prefs.getString("list_resolution", "1280x720")!!
            if (current in caps.resolutionValues(state.value) || caps.natives(state.value).any { it.value == current }) {
                AspectRatios.closest(current, caps.resolutionValues(state.value + (spec.key to value)))
                    ?.takeIf { it != current }?.let { editor.putString("list_resolution", it) }
            }
        }
        val before = prefs.getString("video_format", "auto")!!
        val format = if (spec.key == "video_format") value as String else before
        fun resolution() = if (spec.key == "list_resolution") value as String else prefs.getString("list_resolution", "1280x720")!!
        fun fps() = if (spec.key == "list_fps") value as String else prefs.getString("list_fps", "60")!!
        fun hdr() = if (spec.key == "checkbox_enable_hdr") value as Boolean else prefs.getBoolean("checkbox_enable_hdr", false)
        fun chroma444() = (if (spec.key == "list_pyrowave_chroma") value as String else prefs.getString("list_pyrowave_chroma", "420")) == "444"
        val gameBitrate = prefs as? BitrateOverrideState
        if (spec.key == "video_format" && format != before) {
            if (prefs.contains("seekbar_bitrate_kbps") && gameBitrate?.hasBitrateOverride != false) {
                editor.putInt(codecBitrateKey(before), prefs.getInt("seekbar_bitrate_kbps", -1))
            }
            val target = codecBitrateKey(format)
            when {
                prefs.contains(target) -> editor.putInt("seekbar_bitrate_kbps", prefs.getInt(target, -1))
                format == "pyrowave" -> editor.putInt("seekbar_bitrate_kbps",
                    PreferenceConfiguration.getDefaultBitrate(resolution(), fps(), format, hdr(), chroma444()))
                before == "pyrowave" && gameBitrate != null -> editor.remove("seekbar_bitrate_kbps")
                before == "pyrowave" -> editor.putInt("seekbar_bitrate_kbps",
                    PreferenceConfiguration.getDefaultBitrate(resolution(), fps(), format, hdr(), chroma444()))
                // First use of another ordinary codec preserves the current bitrate and inheritance.
            }
        } else if (format == "pyrowave" && (spec.key == "list_resolution" || spec.key == "list_fps" ||
                spec.key == "checkbox_enable_hdr" || spec.key == "list_pyrowave_chroma")) {
            editor.putInt("seekbar_bitrate_kbps", PreferenceConfiguration.getDefaultBitrate(resolution(), fps(), format, hdr(), chroma444()))
        }
        editor.apply()
    }

    /** Returns a short validation error, or null after applying the value. No confirmation dialogs. */
    fun writeText(res: ShellText, spec: SettingSpec, input: String): String? {
        val value = input.trim().lowercase(Locale.ROOT)
        when (spec.key) {
            "edit_diy_w_h" -> {
                val parts = value.split('x').map { it.toIntOrNull() }
                if (parts.size != 2 || parts.any { it == null || it !in 1..32768 }) return res.getString(R.string.settings_error_resolution_format)
                // An odd side is stored as the even one the stream uses
                write(spec, AspectRatios.even("${parts[0]}x${parts[1]}"))
            }
            "custom_refresh_rate" -> {
                // A decimal comma as typed on a number pad in Czech, German, French and others (59,94) is the decimal point
                val fps = value.replace(',', '.').toFloatOrNull()
                if (fps == null || !fps.isFinite() || fps <= 0f || fps > 1000f) return res.getString(R.string.settings_error_fps_range)
                write(spec, String.format(Locale.US, "%.3f", fps).trimEnd('0').trimEnd('.'))
            }
            "edit_diy_bitrate" -> {
                val number = value.replace(',', '.')
                val mbps = number.toFloatOrNull()
                if (mbps == null || !mbps.isFinite() || mbps <= 0 || mbps > 9999) return res.getString(R.string.settings_error_bitrate_range)
                val prefs = settings()
                prefs.edit().putString(spec.key, number).putInt("seekbar_bitrate_kbps", (mbps * 1000).roundToInt()).apply()
            }
            else -> write(spec, input.trim())
        }
        return null
    }

    /**
     * Match the classic screen's fallback when device rules remove the selected resolution or FPS. [res] only labels the
     * choices that are compared; the stored values do not depend on the language. The video decoders' limits change nothing that is
     * stored: they may lift again, the row says so and a stream starts in the closest mode that works ([DecoderLimits.closest]).
     */
    fun normalize(res: ShellText, device: SettingsCapabilities) {
        val caps = device.copy(decoding = DecoderLimits.NONE)
        normalizeResolution(res, caps)
        listOf("list_fps", "video_format").forEach { key ->
            val spec = catalog.all.first { it.key == key }
            val choices = caps.choices(res, spec, state.value)
            if (choices.isNotEmpty() && choices.none { it.value == value(spec) }) {
                write(spec, (choices.firstOrNull { it.value == if (key == "list_fps") "60" else "auto" } ?: choices.first()).value)
            }
        }
        if (caps.brokenHdr) catalog.all.firstOrNull { it.key == "checkbox_enable_hdr" }?.let { write(it, false) }
        // A mode from before DELOS Pearl (the old SGSR presets, e.g. "high", "temporal-quality") already runs as DELOS Pearl
        // ([UpscalerMode.fromValue]): it is stored as that, the profile's and every game's own, so the Mode row names it
        val modes = catalog.all.firstOrNull { it.key == "list_sgsr_quality" }?.choices?.map { it.value }.orEmpty()
        val legacy = settings().all.filter { (key, value) -> key.endsWith("list_sgsr_quality") && value is String && value !in modes }
        if (modes.isNotEmpty() && legacy.isNotEmpty()) settings().edit().apply {
            legacy.forEach { (key, value) -> putString(key, UpscalerMode.fromValue(value as String).value()) }
        }.apply()
    }

    /**
     * Gives a profile that never chose a resolution this screen's default ([AspectRatios.defaultResolution]: 1600 x 720 on a 20:9
     * phone, 1280 x 800 on a 16:10 handheld, 1920 x 1080 on a TV, 1440 x 1080 on a 4:3 tablet), so its first stream does not wait
     * for Settings to be opened. The shell runs it for the current profile; a chosen resolution stays.
     */
    fun pickDefaultResolution(res: ShellText, caps: SettingsCapabilities) {
        if (state.value["list_resolution"] == null) normalizeResolution(res, caps)
    }

    private fun normalizeResolution(res: ShellText, caps: SettingsCapabilities) {
        val spec = catalog.all.first { it.key == "list_resolution" }
        // Device rules only: a saved resolution of another aspect ratio is never dropped here, only when the ratio changes
        val choices = caps.choices(res, spec, state.value + (AspectRatios.KEY to AspectRatios.ALL))
        if (choices.isEmpty()) return
        val current = value(spec) as String
        val unset = state.value[spec.key] == null
        if (!unset && choices.any { it.value == current }) return
        // An odd size stored by a version up to 1.7.3 becomes the even one the stream uses
        val even = AspectRatios.even(current)
        if (!unset && even != current && choices.any { it.value == even }) return write(spec, even)
        val offered = caps.choices(res, spec, state.value).map { it.value }
        // The unset default takes this screen's default; a size the device cannot decode the closest size the ratio offers
        val fallback = (if (unset) caps.nativeSize(state.value).let { (w, h) -> AspectRatios.defaultResolution(w, h, caps.largeScreen, offered) }
            else AspectRatios.closest(current, offered)) ?: choices.first().value
        // The unset default is written even when it stays 1280 x 720: the profile then has its own and the shell stops checking
        if (fallback != current || unset) write(spec, fallback)
    }

    fun close() { observed?.unregisterOnSharedPreferenceChangeListener(listener) }
}

internal const val CODEC_BITRATE_PREFIX = "ui_codec_bitrate_"
/**
 * Whether any gyroscope source is on, which is what Gyro smoothing acts on: an external gamepad's sensors (Android 12+,
 * on by default except on Android 12 itself) or the built-in device sensors (off by default).
 */
internal fun gyroSourceEnabled(sdk: Int, values: Map<String, *>): Boolean =
    (sdk >= 31 && (values["checkbox_gamepad_motion_sensors"] as? Boolean ?: (sdk != 31))) ||
        (values[PreferenceConfiguration.DEVICE_MOTION_PREF_STRING] ?: PreferenceConfiguration.DEVICE_OFF) != PreferenceConfiguration.DEVICE_OFF

internal fun codecBitrateKey(codec: String) = CODEC_BITRATE_PREFIX + codec
internal fun isCodecBitrateStorageKey(key: String) =
    key.startsWith(CODEC_BITRATE_PREFIX) || (key.startsWith("ui_game_") && key.contains("_$CODEC_BITRATE_PREFIX"))
