package com.limelight.xbox

import com.limelight.ps.PsPrefs
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.SharedPreferences

/**
 * The XBOX stream settings, separate from every PC profile and from the PlayStation's: their own preferences file. The classic stream keys
 * live here too, so that a stream reads them with `PreferenceConfiguration.readPreferences(context, XboxPrefs.prefs(context))`.
 */
internal object XboxPrefs {
    const val FILE = "xbox_settings"

    const val RESOLUTION = "list_resolution"
    const val FRAME_PACING = "frame_pacing"

    /**
     * Boolean, default false: ask a console for 2560 × 1440 instead of 1920 × 1080. Experimental: it needs an XBOX Series X or S whose own
     * output is set to 1440p or 4K.
     */
    const val EXPERIMENTAL_1440P = "xbox_1440p"

    const val FULL_HD = "1920x1080"
    const val QUAD_HD = "2560x1440"

    /** Boolean, default false: the device's microphone goes to the game. */
    const val MICROPHONE = "xbox_microphone"

    /** The pacing modes of a console stream: a console has no pacing timer of ours either. */
    val PACING_MODES = PsPrefs.FRAME_PACING

    /** The settings file, with what a console streams written the first time: 1080p, 60 frames, H.264, no HDR (the classic keys' own defaults are a PC's). */
    fun prefs(context: Context): SharedPreferences {
        val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (!prefs.contains(RESOLUTION)) prefs.edit()
            .putString(RESOLUTION, FULL_HD)
            .putString("list_fps", "60")
            .putString("video_format", "neverh265")
            .putBoolean("checkbox_enable_hdr", false)
            .apply()
        if (prefs.getString(FRAME_PACING, null)?.let { it !in PACING_MODES } == true) prefs.edit().remove(FRAME_PACING).apply()
        return prefs
    }

    /** Turns [EXPERIMENTAL_1440P] [on] or off, and the size the stream reads with it. */
    fun set1440p(prefs: SharedPreferences, on: Boolean) =
        prefs.edit().putBoolean(EXPERIMENTAL_1440P, on).putString(RESOLUTION, if (on) QUAD_HD else FULL_HD).apply()
}
