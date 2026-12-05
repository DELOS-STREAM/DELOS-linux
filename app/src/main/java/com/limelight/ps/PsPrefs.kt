package com.limelight.ps

import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.psDefaultBitrate

/**
 * The PlayStation stream settings, separate from every PC profile: their own preferences file. The classic stream keys
 * (`list_resolution`, `frame_pacing`, `checkbox_sgsr`, …) live here too and the stream reads them with
 * `PreferenceConfiguration.readPreferences(context, PsPrefs.prefs(context))`; the keys below exist only for PlayStation streams.
 */
object PsPrefs {
    const val FILE = "ps_settings"

    /** Boolean, default false: ask the console for a keyframe whenever a frame is lost, not only when one cannot be rebuilt. */
    const val KEYFRAME_ON_LOSS = "ps_keyframe_on_loss"

    /** "low" | "normal" | "high", default "low": the audio jitter buffer (frames buffered before playback starts, and at most). */
    const val AUDIO_BUFFER = "ps_audio_buffer"

    /** Boolean, default false: left and right audio channels swapped. */
    const val SWAP_CHANNELS = "ps_swap_channels"

    /** Boolean, default false: the device microphone goes to the console's voice chat (needs the record-audio permission). */
    const val MICROPHONE = "ps_microphone"

    /** "off" | "aim" | "always", default "off": the device's turn moves the right stick (while L2 is held, or always). */
    const val GYRO_AIM = "ps_gyro_aim"

    /**
     * Int percent, [GYRO_AIM_MIN]..[GYRO_AIM_MAX] in steps of [GYRO_AIM_STEP]: how far the right stick moves per degree per second
     * of turn, sideways ([GYRO_AIM_H], default 100) and up and down ([GYRO_AIM_V], default 180: tilting is a smaller wrist
     * movement than turning). One pair for every game: a PS5 does not say which game runs during Remote Play.
     */
    const val GYRO_AIM_H = "ps_gyro_aim_h"
    const val GYRO_AIM_V = "ps_gyro_aim_v"
    const val GYRO_AIM_MIN = 25
    const val GYRO_AIM_MAX = 300
    const val GYRO_AIM_STEP = 5
    const val GYRO_AIM_H_DEFAULT = 100
    const val GYRO_AIM_V_DEFAULT = 180

    /** Before the two axes had their own value: "low" | "normal" | "high" for both, moved to the new keys once ([prefs]). */
    private const val GYRO_AIM_SENSITIVITY_OLD = "ps_gyro_aim_sensitivity"

    /** The horizontal and vertical gyro aiming sensitivity (percent). */
    fun gyroAim(prefs: SharedPreferences): Pair<Int, Int> =
        prefs.getInt(GYRO_AIM_H, GYRO_AIM_H_DEFAULT).coerceIn(GYRO_AIM_MIN, GYRO_AIM_MAX) to
            prefs.getInt(GYRO_AIM_V, GYRO_AIM_V_DEFAULT).coerceIn(GYRO_AIM_MIN, GYRO_AIM_MAX)

    /** Stores one axis' sensitivity. */
    fun setGyroAim(prefs: SharedPreferences, horizontal: Boolean, percent: Int) {
        prefs.edit().putInt(if (horizontal) GYRO_AIM_H else GYRO_AIM_V, percent.coerceIn(GYRO_AIM_MIN, GYRO_AIM_MAX)).apply()
    }

    /** "few" | "normal" | "many", default "few": video frames that may wait for the decoder before the oldest are dropped. */
    const val VIDEO_QUEUE = "ps_video_queue"

    /** Boolean, default true: the console sets the bitrate itself from the loss DELOS reports, up to [autoCeilingKbps]. */
    const val AUTO_BITRATE = "ps_auto_bitrate"

    /** Boolean, default true: automatic bitrate reacts only to loss FEC could not repair (the loss the picture shows). */
    const val VISIBLE_LOSS = "ps_visible_loss"

    /** Boolean, default true: fingers on the device's screen are the DualSense touchpad's touches (gestures, no click). */
    const val TOUCHSCREEN_TOUCHPAD = "ps_touchscreen_touchpad"

    /**
     * Boolean, default true: a DualSense plugged in by USB is driven by DELOS during PlayStation streams: the console's haptics on
     * its voice coils, its adaptive triggers and light bar (#125). Off: Android drives it, and the haptics come as rumble.
     */
    const val DUALSENSE_USB = "ps_dualsense_usb"

    /** Boolean, default true: the stream's sound stays on the device when a DualSense is plugged in, not on the controller. */
    const val SOUND_ON_DEVICE = "ps_sound_on_device"

    /** Boolean, default false: a fixed bitrate may go past [MAX_BITRATE_KBPS], up to [UNLOCKED_MAX_BITRATE_KBPS]. */
    const val UNLOCK_BITRATE = "ps_unlock_bitrate"

    /**
     * The range of a fixed bitrate. Remote Play takes the bitrate as a ceiling; a PS5 at 1080p60 is reported to send about 30–50 Mbit/s
     * at most (protocol spec, 9 [UNVERIFIED]), so more is not guaranteed to change the picture: it is offered only unlocked.
     */
    const val MIN_BITRATE_KBPS = 2_000
    const val MAX_BITRATE_KBPS = 50_000
    const val UNLOCKED_MAX_BITRATE_KBPS = 200_000

    fun autoBitrate(prefs: SharedPreferences): Boolean = prefs.getBoolean(AUTO_BITRATE, true)

    /** The most a fixed bitrate may be: [MAX_BITRATE_KBPS], or [UNLOCKED_MAX_BITRATE_KBPS] when unlocked. */
    fun maxBitrateKbps(prefs: SharedPreferences): Int =
        if (prefs.getBoolean(UNLOCK_BITRATE, false)) UNLOCKED_MAX_BITRATE_KBPS else MAX_BITRATE_KBPS

    /** The ceiling of the automatic bitrate for a stream [height] lines high: the most that size uses. */
    fun autoCeilingKbps(height: Int): Int = when {
        height <= 360 -> 4_000
        height <= 540 -> 8_000
        height <= 720 -> 20_000
        else -> MAX_BITRATE_KBPS
    }

    /**
     * The bitrate up to which a stream [height] lines high is sure to get what it asks for: the low end of what a PS5 is reported to
     * send at 1080p (30 Mbit/s, protocol spec, 9 [UNVERIFIED]), scaled down for smaller sizes, above the reference presets.
     */
    fun idealBitrateKbps(height: Int): Int = when {
        height <= 360 -> 3_000
        height <= 540 -> 6_000
        height <= 720 -> 12_000
        else -> 30_000
    }

    private const val RESOLUTION = "list_resolution"
    private const val FPS = "list_fps"
    private const val FORMAT = "video_format"
    private const val BITRATE = "seekbar_bitrate_kbps"

    /**
     * The settings file, with the PlayStation defaults written the first time: 1080p, 60 fps, HEVC and the bitrate DELOS
     * recommends for them (the classic keys' own defaults are a PC's).
     */
    fun prefs(context: Context): SharedPreferences {
        val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (!prefs.contains(RESOLUTION)) {
            prefs.edit()
                .putString(RESOLUTION, "1920x1080")
                .putString(FPS, "60")
                .putString(FORMAT, "forceh265")
                .putInt(BITRATE, psDefaultBitrate().coerceIn(MIN_BITRATE_KBPS, MAX_BITRATE_KBPS))
                .apply()
        }
        // A handheld's built-in controls may announce themselves as an external pad without a vibrator (the Odin in Xbox mode):
        // the device vibrates for them, so a console's rumble and haptics are felt (owner, 2026-11-23). Written once, a setting.
        if (!prefs.contains(VIBRATE_FALLBACK)) prefs.edit().putBoolean(VIBRATE_FALLBACK, true).apply()
        // The single gyro aiming sensitivity became one per axis: its value carries over (the vertical axis keeps its 1.8 boost)
        if (prefs.contains(GYRO_AIM_SENSITIVITY_OLD)) {
            val factor = when (prefs.getString(GYRO_AIM_SENSITIVITY_OLD, "normal")) { "low" -> .5f; "high" -> 2f; else -> 1f }
            prefs.edit().remove(GYRO_AIM_SENSITIVITY_OLD)
                .putInt(GYRO_AIM_H, (GYRO_AIM_H_DEFAULT * factor).toInt().coerceIn(GYRO_AIM_MIN, GYRO_AIM_MAX))
                .putInt(GYRO_AIM_V, (GYRO_AIM_V_DEFAULT * factor).toInt().coerceIn(GYRO_AIM_MIN, GYRO_AIM_MAX))
                .apply()
        }
        // A pacing mode the console does not offer (Phase lock, FRAME_PACING) goes back to the default, so the settings show
        // what the stream uses
        if (prefs.getString(PACING, null)?.let { it !in FRAME_PACING } == true) prefs.edit().remove(PACING).apply()
        return prefs
    }

    /**
     * The `frame_pacing` modes a console stream offers: every mode but Phase lock, which needs frame timing (a pacing timer) on
     * the host as well, and a console has none (owner, 2026-12-05). Fast V-Sync stays: it paces from the frames' arrival on this
     * device, the same clock a PC stream gives it (docs/PS_REMOTE_PLAY.md, Frame pacing).
     */
    val FRAME_PACING = setOf("fast-vsync", "latency", "balanced", "cap-fps", "smoothness", "warp", "warp2")

    /**
     * The mode (PreferenceConfiguration.FRAME_PACING_*) a console stream uses for [mode], the stored one or a debug A/B
     * override: Phase lock streams with the default, Lowest latency.
     */
    fun framePacing(mode: Int): Int =
        if (mode == PreferenceConfiguration.FRAME_PACING_PHASE_LOCK) PreferenceConfiguration.FRAME_PACING_MIN_LATENCY else mode

    private const val PACING = "frame_pacing"

    private const val VIBRATE_FALLBACK = "checkbox_vibrate_fallback"

    /** Audio frames (10 ms each) buffered before playback starts, and the most kept before the oldest are dropped. */
    fun audioBuffer(prefs: SharedPreferences): Pair<Int, Int> = when (prefs.getString(AUDIO_BUFFER, "low")) {
        "normal" -> 3 to 8
        "high" -> 6 to 12
        else -> 2 to 6
    }

    /** Frames waiting for the decoder at most. */
    fun videoQueue(prefs: SharedPreferences): Int = when (prefs.getString(VIDEO_QUEUE, "few")) {
        "normal" -> 4
        "many" -> 8
        else -> 2
    }
}
