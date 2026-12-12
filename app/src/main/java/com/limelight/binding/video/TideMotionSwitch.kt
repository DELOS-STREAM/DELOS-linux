// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.video

import android.content.Intent
import com.limelight.BuildConfig
import com.limelight.diag.DiagLog

/**
 * DELOS Tide's hidden motion switch, debug builds only (docs/FRAME_GENERATION.md, "Own motion"): the intent extra `tide_motion`
 * on ShellActivity (a plain start or an `art://launch` link) set to `own` makes the generators of this process estimate the motion
 * themselves ([TideMotion]) even where the Adreno driver offers its motion estimation, to compare both ways on the same device;
 * `driver` restores the default. Release builds ignore the extra.
 */
object TideMotionSwitch {
    const val EXTRA = "tide_motion"

    @Volatile private var own = false

    /** Whether the next generators use the own motion whatever the driver offers. */
    @JvmStatic fun forceOwnMotion(): Boolean = own

    /** The switch's state an extra value asks for, null for an unknown one (or none). */
    fun parse(value: String?): Boolean? = when (value) {
        "own" -> true
        "driver" -> false
        else -> null
    }

    /** Sets the switch directly (the debug instrumentations). */
    @JvmStatic fun set(ownMotion: Boolean) { own = ownMotion }

    /** Applies the extra of an intent that reached the Delos UI (debug builds only). */
    @JvmStatic
    fun configure(intent: Intent?) {
        if (!BuildConfig.DEBUG || intent == null) return
        val value = intent.getStringExtra(EXTRA) ?: return
        val next = parse(value)
        if (next == null) {
            DiagLog.w("FrameGen", "Unknown $EXTRA=$value ignored") // l10n-ignore
            return
        }
        own = next
        DiagLog.i("FrameGen", "Motion switch: ${if (next) "own motion" else "driver"}") // l10n-ignore
    }
}
