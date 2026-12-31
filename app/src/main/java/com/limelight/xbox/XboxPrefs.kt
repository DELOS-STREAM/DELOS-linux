package com.limelight.xbox

import com.limelight.binding.input.geranos.GeranosMigration
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.ps.PsPrefs
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.SharedPreferences
import com.limelight.shell.settings.ConsoleStorage
import com.limelight.shell.settings.ControlsMigration

/**
 * The XBOX stream settings, separate from every PC profile and from the PlayStation's: their own preferences file. The classic stream keys
 * live here too, so that a stream reads them with `PreferenceConfiguration.readPreferences(context, XboxPrefs.prefs(context))`. What both
 * consoles have (`ps_auto_bitrate`, `ps_gyro_aim`, …) keeps [PsPrefs]' keys, so that one code reads and shows the file of either.
 */
internal object XboxPrefs {
    const val FILE = "xbox_settings"

    const val RESOLUTION = "list_resolution"
    const val FPS = "list_fps"
    const val BITRATE = "seekbar_bitrate_kbps"
    const val FRAME_PACING = "frame_pacing"

    /**
     * The picture's size asked for: "auto" (default; the console decides, 2560 × 1440 from a Series X), "720", "1080" or "1440" lines.
     * [RESOLUTION] follows it for the code that reads the classic key; for "auto" it is the largest picture that then comes, so that what
     * is decided from it (the decoder's limits, the loader's line) is true of the stream.
     */
    const val SIZE = "xbox_resolution"
    const val AUTO = "auto"
    val SIZES = listOf(AUTO, "720", "1080", "1440")

    /** The sizes as a PC and a PlayStation name them, by both sides. */
    val PIXELS = mapOf("720" to "1280x720", "1080" to "1920x1080", "1440" to "2560x1440")

    const val MIN_BITRATE_KBPS = PsPrefs.MIN_BITRATE_KBPS
    /** Nobody has seen an XBOX send more, at any size (parts/bitrate.md). A higher value of an older file is read as this. */
    const val MAX_BITRATE_KBPS = 30_000
    private const val DEFAULT_BITRATE_KBPS = 20_000

    /** The most an automatic bitrate goes up to: what the service's own clients ask for at that [size]. */
    fun autoCeilingKbps(size: String): Int = when (size) {
        "720" -> 10_000
        "1080" -> 20_000
        else -> 30_000
    }

    /** The bitrate a picture of [height] lines is sure to get. */
    fun sureKbps(height: Int): Int = if (height <= 720) 5_000 else if (height <= 1080) 12_000 else 20_000

    /** The most a console is reported to send at [height] lines: where its quality tier ends ([XboxQuality]). */
    fun reportedKbps(height: Int): Int = if (height <= 720) 8_000 else if (height <= 1080) 18_000 else MAX_BITRATE_KBPS

    /** The pacing modes of a console stream, the PlayStation's. */
    val PACING_MODES = PsPrefs.FRAME_PACING

    /** The settings file, with what a console streams written the first time (the classic keys' own defaults are a PC's), and the profile's shared rows ([ConsoleStorage]). */
    fun prefs(context: Context): SharedPreferences {
        val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val fresh = !prefs.contains(SIZE)
        if (fresh) prefs.edit()
            .putString(SIZE, AUTO)
            .putString(RESOLUTION, classicSize(AUTO))
            .putString(FPS, "60")
            .putInt(BITRATE, DEFAULT_BITRATE_KBPS)
            .putString("video_format", "neverh265")
            .putBoolean("checkbox_enable_hdr", false)
            // As on PlayStation: a handheld whose built-in controls announce no vibrator still plays the console's rumble
            .putString(PreferenceConfiguration.DEVICE_VIBRATION_PREF_STRING, PreferenceConfiguration.DEVICE_FALLBACK)
            .apply()
        // An older file has another size there for "auto"
        val classic = classicSize(size(prefs))
        if (prefs.getString(RESOLUTION, null) != classic) prefs.edit().putString(RESOLUTION, classic).apply()
        PsPrefs.migratePacing(prefs)
        GeranosMigration.migrate(prefs)
        ControlsMigration.migrate(prefs)
        return ConsoleStorage.open(context, prefs, fresh)
    }

    fun size(prefs: SharedPreferences): String = prefs.getString(SIZE, null)?.takeIf { it in SIZES } ?: AUTO

    fun setSize(prefs: SharedPreferences, size: String) = prefs.edit().putString(SIZE, size).putString(RESOLUTION, classicSize(size)).apply()

    /** The cloud's server the account chose ([account]: [XboxStore.account]), each account its own; null: Microsoft's choice. */
    fun server(prefs: SharedPreferences, account: String?): String? = prefs.getString(serverKey(account), null)

    fun setServer(prefs: SharedPreferences, account: String?, server: String?) =
        prefs.edit().run { if (server == null) remove(serverKey(account)) else putString(serverKey(account), server) }.apply()

    private fun serverKey(account: String?) = "xbox_server_${account.orEmpty()}"

    /** The lines of the largest picture [size] brings. */
    private fun lines(size: String): Int = size.toIntOrNull() ?: AUTO_LINES

    private fun classicSize(size: String) = lines(size).let { "${it * 16 / 9}x$it" }

    /** The size to ask for so that no picture has more than [height] lines: the player's own while it fits (this device's decoder may take less). */
    fun sizeWithin(prefs: SharedPreferences, height: Int): String =
        size(prefs).takeIf { lines(it) <= height } ?: SIZES.filter { it != AUTO }.run { lastOrNull { it.toInt() <= height } ?: first() }

    /** What a Series X sends when nothing is asked of it. */
    const val AUTO_LINES = 1440

    /**
     * Opus frames of [frameMs] that wait before playback starts, and at most: the time [PsPrefs.audioBuffer] gives its 10 ms frames, one of
     * them more over the [internet], and room for [STALL_ROOM_MS]. After a stall the sound waits that much longer; [AudioCatchUp] takes it
     * back once the network is calm.
     */
    fun audioBuffer(prefs: SharedPreferences, frameMs: Int, internet: Boolean = false): Pair<Int, Int> {
        val (start, max) = PsPrefs.audioBuffer(prefs, internet)
        fun frames(count: Int) = ((count * 10 + frameMs - 1) / frameMs).coerceAtLeast(1)
        return frames(start).let { it to maxOf(frames(max), it + 3, (STALL_ROOM_MS + frameMs - 1) / frameMs) }
    }

    /** A Series X on Wi-Fi held everything back for about 80 ms every second or two (owner, 2026-12-30): with less room each burst after it was cut, and the next stall was heard again. */
    private const val STALL_ROOM_MS = 120
}
