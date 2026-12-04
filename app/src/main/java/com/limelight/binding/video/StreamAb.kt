// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import android.content.Intent
import com.limelight.BuildConfig
import com.limelight.diag.DiagLog
import com.limelight.preferences.PreferenceConfiguration

/**
 * The A/B measurement's switch (DELOS-android #173), debug builds only: intent extras on ShellActivity, on an `art://launch` link or
 * a plain start, arm the `[A/B android]` lines ([AbRecorder]) for the streams of this process and choose what they measure:
 *
 * - `ab_pacing` `new` (the current presentation) or `legacy` (the presentation before #173: Balanced's Choreographer queue and
 *   Smoothest's unbounded queue in the display), `off` disarms;
 * - `ab_frame_pacing` a frame pacing mode as the settings store it (`latency`, `balanced`, `cap-fps`, `smoothness`, `fast-vsync`,
 *   `phase-lock`) for these streams, without touching the stored settings;
 * - `ab_seconds` N: the stream ends itself N seconds after it started (it disconnects; the game on the PC keeps running).
 *
 * Release builds ignore the extras: the legacy presentation and the A/B lines are not reachable there.
 */
object StreamAb {
    const val EXTRA_PACING = "ab_pacing"
    const val EXTRA_FRAME_PACING = "ab_frame_pacing"
    const val EXTRA_SECONDS = "ab_seconds"

    /** What the extras ask for; [framePacing] is a PreferenceConfiguration.FRAME_PACING_* id or -1 for the stored setting. */
    data class Config(val armed: Boolean, val legacyPacing: Boolean, val framePacing: Int, val seconds: Int)

    @Volatile private var config = Config(armed = false, legacyPacing = false, framePacing = -1, seconds = 0)

    /** The A/B lines are written for the next streams. */
    @JvmStatic val armed: Boolean get() = config.armed

    /** The presentation before #173 (debug builds, armed by `ab_pacing legacy`). */
    @JvmStatic val legacyPacing: Boolean get() = config.legacyPacing

    /** The frame pacing mode the measured streams use instead of the stored one, -1 for the stored one. */
    @JvmStatic val framePacing: Int get() = config.framePacing

    /** How long a measured stream runs before it ends itself, 0 until the user ends it. */
    @JvmStatic val seconds: Int get() = config.seconds

    /**
     * The configuration the extras ask for on top of [current], or null when they ask for nothing (or name an unknown
     * presentation or pacing mode, which is ignored as a whole rather than half applied).
     */
    fun parse(current: Config, pacing: String?, framePacing: String?, seconds: Int?): Config? {
        if (pacing == null && framePacing == null && seconds == null) return null
        if (pacing == "off") return Config(armed = false, legacyPacing = false, framePacing = -1, seconds = 0)
        val legacy = when (pacing) {
            null -> current.legacyPacing
            "new" -> false
            "legacy" -> true
            else -> return null
        }
        val mode = if (framePacing == null) current.framePacing
            else PreferenceConfiguration.parseFramePacing(framePacing).takeIf { it != PreferenceConfiguration.FRAME_PACING_UNKNOWN } ?: return null
        return Config(armed = true, legacyPacing = legacy, framePacing = mode, seconds = (seconds ?: current.seconds).coerceAtLeast(0))
    }

    /** Applies the extras of an intent that reached the Delos UI (debug builds only). */
    @JvmStatic
    fun configure(intent: Intent?) {
        if (!BuildConfig.DEBUG || intent == null) return
        val seconds = if (intent.hasExtra(EXTRA_SECONDS)) intent.getIntExtra(EXTRA_SECONDS, 0) else null
        val pacing = intent.getStringExtra(EXTRA_PACING)
        val framePacing = intent.getStringExtra(EXTRA_FRAME_PACING)
        val next = parse(config, pacing, framePacing, seconds)
        if (next == null) {
            if (pacing != null || framePacing != null) DiagLog.w("Stream", AbMetrics.line("unknown extras ignored: $EXTRA_PACING=$pacing $EXTRA_FRAME_PACING=$framePacing")) // l10n-ignore
            return
        }
        config = next
        val line = AbMetrics.line(if (!next.armed) "off" else // l10n-ignore
            "armed: presentation=${if (next.legacyPacing) "legacy" else "new"} framePacing=${if (next.framePacing < 0) "stored" else next.framePacing} seconds=${next.seconds}") // l10n-ignore
        DiagLog.i("Stream", line)
        android.util.Log.i(AbMetrics.TAG, line)
    }

    /** A frame pacing mode as the settings store it (the inverse of PreferenceConfiguration.parseFramePacing), for the run line. */
    @JvmStatic
    fun framePacingName(mode: Int): String = when (mode) {
        PreferenceConfiguration.FRAME_PACING_MIN_LATENCY -> "latency"
        PreferenceConfiguration.FRAME_PACING_BALANCED -> "balanced"
        PreferenceConfiguration.FRAME_PACING_CAP_FPS -> "cap-fps"
        PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS -> "smoothness"
        PreferenceConfiguration.FRAME_PACING_FAST_VSYNC -> "fast-vsync"
        PreferenceConfiguration.FRAME_PACING_PHASE_LOCK -> "phase-lock"
        else -> "unknown"
    }
}
