package com.limelight.ps

import com.limelight.binding.input.geranos.GeranosMigration
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.platform.psDefaultBitrate
import com.limelight.shell.settings.ConsoleStorage
import com.limelight.shell.settings.ControlsMigration

/**
 * The PlayStation stream settings, separate from every PC profile: their own preferences file. The classic stream keys
 * (`list_resolution`, `frame_pacing`, `checkbox_sgsr`, …) live here too and the stream reads them with
 * `PreferenceConfiguration.readPreferences(context, PsPrefs.forConsole(context, consoleId))`; the keys below exist only for PlayStation streams.
 */
object PsPrefs {
    /** The PS5's settings file (every console's before #180). */
    const val FILE = "ps_settings"

    /** The PS4's own settings file (#180): written from the PS5's the first time, then its own. */
    const val FILE_PS4 = "ps_settings_ps4"

    /** The rows a PS4 cannot use (#180): it streams H.264 only and no HDR, so its settings do not show them. */
    val PS5_ONLY = setOf("video_format", "checkbox_enable_hdr")

    /** Boolean, default false: ask the console for a keyframe whenever a frame is lost, not only when one cannot be rebuilt. */
    const val KEYFRAME_ON_LOSS = "ps_keyframe_on_loss"

    /**
     * Whether a stream asks for a keyframe at every lost frame: the setting, and always over the [internet], where a round trip of
     * 100-200 ms makes waiting for a repair cost more than the keyframe.
     */
    fun keyframeOnLoss(prefs: SharedPreferences, internet: Boolean): Boolean = internet || prefs.getBoolean(KEYFRAME_ON_LOSS, false)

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
     * The range of a fixed bitrate. Remote Play takes the bitrate as a ceiling. A PS5 sends no more than
     * about 100 Mbit/s (measured: a request of 65 gives about 58, 100 gives about 83, nothing gained above 100; #190), so the
     * unlocked maximum is 100; the locked one keeps 50, which every Wi-Fi link is sure to carry.
     */
    const val MIN_BITRATE_KBPS = 2_000
    const val MAX_BITRATE_KBPS = 50_000
    const val UNLOCKED_MAX_BITRATE_KBPS = 100_000

    fun autoBitrate(prefs: SharedPreferences): Boolean = prefs.getBoolean(AUTO_BITRATE, true)

    /** Whether a session on a network [metered] or not uses automatic bitrate: [METERED_AUTO_BITRATE] on a metered one, else [AUTO_BITRATE]. */
    fun autoBitrate(prefs: SharedPreferences, metered: Boolean): Boolean =
        sessionAutoBitrate(autoBitrate(prefs), prefs.getBoolean(METERED_AUTO_BITRATE, true), metered)

    /** The session's choice: [meteredAuto] on a [metered] network, [auto] on any other. */
    fun sessionAutoBitrate(auto: Boolean, meteredAuto: Boolean, metered: Boolean): Boolean = if (metered) meteredAuto else auto

    /** What the stream's congestion reports tell the console about loss, from the bitrate settings in force on a [metered] network or not. */
    fun lossReport(prefs: SharedPreferences, metered: Boolean): PsLossReport = when {
        !autoBitrate(prefs, metered) -> PsLossReport.HELD
        prefs.getBoolean(VISIBLE_LOSS, true) -> PsLossReport.VISIBLE
        else -> PsLossReport.MEASURED
    }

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

    /**
     * Int kbit/s, [MIN_BITRATE_KBPS]..[MAX_BITRATE_KBPS] in steps of [METERED_BITRATE_STEP_KBPS], default [METERED_BITRATE_DEFAULT_KBPS]:
     * the most a stream asks for on a network marked as metered (mobile data, some hotspots), on the LAN or over the internet,
     * as the PC streams' bitrate on metered networks. 5 Mbit/s is about 2.3 GB per hour.
     */
    const val METERED_BITRATE = "ps_metered_bitrate"
    const val METERED_BITRATE_DEFAULT_KBPS = 5_000
    const val METERED_BITRATE_STEP_KBPS = 1_000

    /**
     * Boolean, default true: on a metered network a session uses automatic bitrate, its ceiling at most [METERED_BITRATE], whatever
     * [AUTO_BITRATE] says for other networks (owner, 2026-12-12: fixed at home, automatic on mobile data). On by default: the console
     * then drops below the cap when the network struggles, which never uses more data than a fixed bitrate at the cap.
     * Off: the fixed bitrate, at most [METERED_BITRATE].
     */
    const val METERED_AUTO_BITRATE = "ps_metered_auto_bitrate"

    fun meteredBitrateKbps(prefs: SharedPreferences): Int =
        prefs.getInt(METERED_BITRATE, METERED_BITRATE_DEFAULT_KBPS).coerceIn(MIN_BITRATE_KBPS, MAX_BITRATE_KBPS)

    /**
     * The bitrate a session asks for: the [chosen] one (fixed, or the automatic ceiling), at most [meteredKbps] on a [metered]
     * network. The console takes it as a ceiling, so automatic bitrate still moves below it.
     */
    fun sessionBitrateKbps(chosen: Int, metered: Boolean, meteredKbps: Int): Int = if (metered) minOf(chosen, meteredKbps) else chosen

    /** The data an hour of a stream at [kbps] uses at most, in gigabytes (10^9 bytes). */
    fun gigabytesPerHour(kbps: Int): Double = kbps * 3600.0 / 8 / 1_000_000

    /**
     * Boolean, default false: a PS5 stream that started at home goes on over the internet through PSN when this device leaves the
     * console's network (Wi-Fi to mobile data), instead of ending. Needs internet play on (a PSN sign-in kept on this device).
     */
    const val INTERNET_HANDOVER = "ps_internet_handover"

    /** The internet play switch and the row that signs out of PSN: neither is a setting of the file. */
    const val INTERNET_PLAY = "ps_internet_play"
    const val PSN_SIGN_OUT = "ps_psn_sign_out"

    /** What a console's own rows are until the player changes them. */
    val DEFAULTS: Map<String, Any> get() = mapOf(AUTO_BITRATE to true, UNLOCK_BITRATE to false, METERED_BITRATE to METERED_BITRATE_DEFAULT_KBPS, METERED_AUTO_BITRATE to true,
        KEYFRAME_ON_LOSS to false, VISIBLE_LOSS to true, VIDEO_QUEUE to "few", SOUND_ON_DEVICE to true, AUDIO_BUFFER to "low", SWAP_CHANNELS to false,
        MICROPHONE to false, DUALSENSE_USB to true, TOUCHSCREEN_TOUCHPAD to true, GYRO_AIM to "off", GYRO_AIM_H to GYRO_AIM_H_DEFAULT, GYRO_AIM_V to GYRO_AIM_V_DEFAULT)

    private const val RESOLUTION = "list_resolution"
    private const val FPS = "list_fps"
    private const val FORMAT = "video_format"
    private const val BITRATE = "seekbar_bitrate_kbps"

    /** The settings of the console [consoleId] is (its model's, #180); a console no longer paired gets the PS5's. */
    fun forConsole(context: Context, consoleId: String?): SharedPreferences = prefs(context, isPs5(context, consoleId))

    /** Whether the paired console [consoleId] is a PS5; an unknown one counts as one. */
    fun isPs5(context: Context, consoleId: String?): Boolean =
        consoleId?.let { id -> com.limelight.shell.ps.PsConsoleStore.get(context).consoles.value.firstOrNull { it.id == id } }
            ?.console?.target?.ps5 ?: true

    /** Whether a PS5's ([ps5]) or a PS4's settings were ever opened, by a stream or by the player; asking makes no file. */
    fun used(context: Context, ps5: Boolean): Boolean =
        context.applicationContext.getSharedPreferences(if (ps5) FILE else FILE_PS4, Context.MODE_PRIVATE).contains(RESOLUTION)

    /**
     * The settings file of a PS5 ([ps5]) or a PS4, with the PlayStation defaults written the first time: 1080p, 60 fps, HEVC and the
     * bitrate DELOS recommends for them (the classic keys' own defaults are a PC's). A PS4's starts as a copy of the PS5's, so
     * the controls, audio and look carry over, with what a PS4 streams: 720p (1080p needs a PS4 Pro), H.264, no HDR (#180).
     * The rows shared by every platform are the profile's ([ConsoleStorage]).
     */
    fun prefs(context: Context, ps5: Boolean = true): SharedPreferences {
        val file = context.applicationContext.getSharedPreferences(if (ps5) FILE else FILE_PS4, Context.MODE_PRIVATE)
        val fresh = !file.contains(RESOLUTION)
        if (fresh && ps5) {
            file.edit()
                .putString(RESOLUTION, "1920x1080")
                .putString(FPS, "60")
                .putString(FORMAT, "forceh265")
                .putInt(BITRATE, psDefaultBitrate().coerceIn(MIN_BITRATE_KBPS, MAX_BITRATE_KBPS))
                .apply()
        } else if (fresh) {
            // The PS5's file as it is, carried over first: a value it still keeps for itself comes along
            prefs(context, true)
            seedPs4(context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE), file)
        }
        return ConsoleStorage.open(context, migrate(file), fresh)
    }

    /** Writes the PS4's first settings into [ps4]: everything of the PS5's [from], with a PS4's stream (#180). */
    internal fun seedPs4(from: SharedPreferences, ps4: SharedPreferences) {
        val edit = ps4.edit()
        for ((key, value) in from.all) when (value) {
            is Boolean -> edit.putBoolean(key, value)
            is Int -> edit.putInt(key, value)
            is Long -> edit.putLong(key, value)
            is Float -> edit.putFloat(key, value)
            is String -> edit.putString(key, value)
            is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
        }
        edit.putString(RESOLUTION, PS4_RESOLUTION)
            .putString(FORMAT, "neverh265")
            .putBoolean(HDR, false)
            .putInt(BITRATE, idealBitrateKbps(720))
            .apply()
    }

    private const val PS4_RESOLUTION = "1280x720"
    private const val HDR = "checkbox_enable_hdr"

    /** The settings' one-time corrections, for both files. */
    private fun migrate(prefs: SharedPreferences): SharedPreferences {
        // A handheld's built-in controls may announce themselves as an external pad without a vibrator (the Odin in Xbox mode):
        // the device vibrates for them, so a console's rumble and haptics are felt (owner, 2026-11-23). Written once, a setting.
        ControlsMigration.migrate(prefs)
        if (!prefs.contains(PreferenceConfiguration.DEVICE_VIBRATION_PREF_STRING))
            prefs.edit().putString(PreferenceConfiguration.DEVICE_VIBRATION_PREF_STRING, PreferenceConfiguration.DEVICE_FALLBACK).apply()
        // The single gyro aiming sensitivity became one per axis: its value carries over (the vertical axis keeps its 1.8 boost)
        if (prefs.contains(GYRO_AIM_SENSITIVITY_OLD)) {
            val factor = when (prefs.getString(GYRO_AIM_SENSITIVITY_OLD, "normal")) { "low" -> .5f; "high" -> 2f; else -> 1f }
            prefs.edit().remove(GYRO_AIM_SENSITIVITY_OLD)
                .putInt(GYRO_AIM_H, (GYRO_AIM_H_DEFAULT * factor).toInt().coerceIn(GYRO_AIM_MIN, GYRO_AIM_MAX))
                .putInt(GYRO_AIM_V, (GYRO_AIM_V_DEFAULT * factor).toInt().coerceIn(GYRO_AIM_MIN, GYRO_AIM_MAX))
                .apply()
        }
        migratePacing(prefs)
        GeranosMigration.migrate(prefs)
        return prefs
    }

    /**
     * Replaces a stored pacing mode a console does not offer ([FRAME_PACING]) with the one its stream always ran as, so the settings show
     * what the stream uses and nobody's picture changes; any other unknown value goes back to the default. For a console's own file only,
     * at every opening: a file that was brought back from elsewhere is corrected as well.
     */
    internal fun migratePacing(prefs: SharedPreferences) {
        val stored = prefs.getString(PACING, null) ?: return
        if (stored in FRAME_PACING) return
        val same = when (stored) {
            "warp", "warp2" -> "latency"
            "cap-fps" -> "smoothness"
            else -> null
        }
        prefs.edit().apply { if (same != null) putString(PACING, same) else remove(PACING) }.apply()
    }

    /**
     * The `frame_pacing` modes a console stream offers, PlayStation and XBOX alike (owner, 2026-12-29): those that work on this device alone.
     * Warp Drive, Warp 2 and Balanced with FPS limit are requests to a PC for another frame rate, and Phase lock needs frame timing on
     * the host; a console takes 30 or 60 and has no timing of ours. Fast V-Sync paces from the frames' arrival on this device
     * (docs/PS_REMOTE_PLAY.md, Frame pacing).
     */
    val FRAME_PACING = setOf("latency", "balanced", "smoothness", "fast-vsync")

    /**
     * The mode (PreferenceConfiguration.FRAME_PACING_*) a console stream uses for [mode], the stored one or a debug A/B
     * override: Phase lock streams with the default, Lowest latency, and Balanced with FPS limit as Smoothest video.
     */
    fun framePacing(mode: Int): Int = when (mode) {
        PreferenceConfiguration.FRAME_PACING_PHASE_LOCK -> PreferenceConfiguration.FRAME_PACING_MIN_LATENCY
        PreferenceConfiguration.FRAME_PACING_CAP_FPS -> PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS
        else -> mode
    }

    private const val PACING = "frame_pacing"

    /**
     * Audio frames (10 ms each) buffered before playback starts, and the most kept before the oldest are dropped; one more of
     * each over the [internet], whose jitter is larger than a home network's.
     */
    fun audioBuffer(prefs: SharedPreferences, internet: Boolean = false): Pair<Int, Int> {
        val (start, max) = when (prefs.getString(AUDIO_BUFFER, "low")) {
            "normal" -> 3 to 8
            "high" -> 6 to 12
            else -> 2 to 6
        }
        return if (internet) start + 1 to max + 1 else start to max
    }

    /** Frames waiting for the decoder at most; one more over the [internet], so a burst after a jitter spike is not dropped. */
    fun videoQueue(prefs: SharedPreferences, internet: Boolean = false): Int = when (prefs.getString(VIDEO_QUEUE, "few")) {
        "normal" -> 4
        "many" -> 8
        else -> 2
    } + if (internet) 1 else 0
}
