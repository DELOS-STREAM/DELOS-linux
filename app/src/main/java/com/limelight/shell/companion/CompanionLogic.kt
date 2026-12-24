package com.limelight.shell.companion

import com.limelight.shell.StreamStats
import java.util.Locale

/*
 * The pure parts of the companion screen (no Compose, no views), unit tested in CompanionLogicTest: the burn-in policy, the
 * statistics throttle and the readout.
 */

/**
 * The burn-in policy of the AMOLED companion (docs/DUAL_SCREEN.md, "Burn-in"). Two measures, both cheap:
 * - **Pixel shift**: all content moves by a few device-independent pixels every [SHIFT_PERIOD_MS], through a fixed serpentine
 *   path over a 3 × 3 grid with a [SHIFT_STEP_DP] pitch, so no edge (the header rule, a button outline, a logo) stays on the
 *   same pixels for more than two minutes. The cycle is 18 minutes. It is always on, whatever the dim setting says.
 * - **Dim**: the content fades to [DIM_ALPHA] after the delay of [CompanionDim] without a touch; a touch wakes it (and is not passed on,
 *   so waking can never press a button).
 */
object CompanionBurnIn {
    const val SHIFT_PERIOD_MS = 120_000L
    const val SHIFT_STEP_DP = 3
    const val DIM_ALPHA = .22f

    /** Offset of a shift position in steps of [SHIFT_STEP_DP]: -1, 0 or 1 on each axis. */
    data class Shift(val x: Int, val y: Int)

    private val PATH = listOf(
        Shift(0, 0), Shift(1, 0), Shift(1, 1), Shift(0, 1), Shift(-1, 1), Shift(-1, 0), Shift(-1, -1), Shift(0, -1), Shift(1, -1),
    )

    /** The shift [elapsedMs] after the window started. Starts in place; the whole path is visited once per cycle, then repeats. */
    fun shiftAt(elapsedMs: Long): Shift = PATH[((elapsedMs.coerceAtLeast(0L) / SHIFT_PERIOD_MS) % PATH.size).toInt()]
}

/**
 * The idle dimming of the companion screen as the user sets it (Settings > Display, only while a companion display exists): [Policy.enabled]
 * (default on, because of OLED burn-in) and the minutes without a touch before it dims. Device-wide, in the default shared preferences (excluded
 * from backup), like the other two display settings.
 */
object CompanionDim {
    const val KEY_ENABLED = "display_companion_dim"
    const val KEY_MINUTES = "display_companion_dim_minutes"

    /** The delays the setting offers, in minutes. */
    val MINUTES = listOf(1, 2, 5, 10)
    const val DEFAULT_MINUTES = 1

    data class Policy(val enabled: Boolean = true, val minutes: Int = DEFAULT_MINUTES) {
        /** Milliseconds of rest before the dim; null while dimming is off. */
        val delayMs: Long? get() = if (enabled) minutes * 60_000L else null
    }

    /** The stored policy; a missing or unknown delay is [DEFAULT_MINUTES]. */
    fun read(prefs: com.limelight.shell.platform.SharedPreferences): Policy {
        val minutes = prefs.getInt(KEY_MINUTES, DEFAULT_MINUTES).takeIf { it in MINUTES } ?: DEFAULT_MINUTES
        return Policy(prefs.getBoolean(KEY_ENABLED, true), minutes)
    }

    fun writeEnabled(prefs: com.limelight.shell.platform.SharedPreferences, enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun writeMinutes(prefs: com.limelight.shell.platform.SharedPreferences, minutes: Int) {
        prefs.edit().putInt(KEY_MINUTES, minutes.takeIf { it in MINUTES } ?: DEFAULT_MINUTES).apply()
    }

    /** The next (or, with [direction] -1, the previous) delay of [MINUTES], wrapping around. */
    fun step(minutes: Int, direction: Int): Int = MINUTES[Math.floorMod(MINUTES.indexOf(minutes).coerceAtLeast(0) + direction, MINUTES.size)]

    /** Whether the content is dimmed at [now] when the last touch was at [lastTouchMs] (same clock): never while dimming is off. */
    fun dimmed(policy: Policy, lastTouchMs: Long, now: Long): Boolean = policy.delayMs?.let { now - lastTouchMs >= it } ?: false
}

/**
 * Lets at most one statistics snapshot through per [minIntervalMs] (2 Hz by default), so the companion's recomposition costs
 * nothing next to the stream: the decoder reports about once a second, and anything faster is dropped before it reaches the main
 * thread. Not thread safe: one caller (the thread that reports statistics).
 */
class StatsThrottle(private val minIntervalMs: Long = 500L) {
    private var last = Long.MIN_VALUE

    /** True when a snapshot arriving at [now] (milliseconds, a monotonic clock) is to be shown. */
    fun accept(now: Long): Boolean {
        if (last != Long.MIN_VALUE && now - last < minIntervalMs) return false
        last = now
        return true
    }

    fun reset() {
        last = Long.MIN_VALUE
    }
}

/** The numbers the stream state shows, formatted like the statistics panel does ([Locale.US]: readouts are not translated). */
data class StatsReadout(val fps: String, val network: String, val decode: String, val picture: String?) {
    companion object {
        /** No statistics yet: the dash of every value. */
        val EMPTY = StatsReadout("\u2013", "\u2013", "\u2013", null)

        fun of(stats: StreamStats?): StatsReadout {
            if (stats == null) return EMPTY
            val picture = buildString {
                append("${stats.width} \u00d7 ${stats.height} \u00b7 ${String.format(Locale.US, "%.0f", stats.fps)} FPS \u00b7 ${stats.codec}") // l10n-ignore
                if (stats.hdr) append(" HDR")
            }
            return StatsReadout(
                fps = String.format(Locale.US, "%.1f", stats.fps),
                network = "${stats.networkMs} ms", // l10n-ignore
                decode = String.format(Locale.US, "%.1f ms", stats.decodeMs), // l10n-ignore
                picture = picture,
            )
        }
    }
}
