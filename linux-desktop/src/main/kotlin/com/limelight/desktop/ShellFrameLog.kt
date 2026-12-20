// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.runtime.withFrameNanos
import com.limelight.diag.DiagLog

/**
 * DELOS_FRAME_LOG=1, for measuring the shell's smoothness (a fast Home scroll on the Steam Deck): every frame is asked for, and every
 * 2 s the diagnostic log gets the frame intervals (mean, p95, max) and the hitches (intervals over 1.5 refreshes of the fastest
 * interval seen). Never on in a normal run.
 */
internal object ShellFrameLog {
    suspend fun run() {
        var last = 0L
        val gaps = ArrayList<Long>()
        var windowStart = 0L
        while (true) {
            val now = withFrameNanos { it }
            if (last != 0L) gaps += now - last
            last = now
            if (windowStart == 0L) windowStart = now
            if (now - windowStart >= 2_000_000_000L && gaps.isNotEmpty()) {
                val ms = gaps.map { it / 1e6 }.sorted()
                val refresh = ms.first()
                val hitches = ms.count { it > refresh * 1.5 }
                DiagLog.i("Frames", "frames=%d mean=%.2fms p95=%.2fms max=%.2fms hitches=%d refresh=%.2fms".format( // l10n-ignore
                    ms.size, ms.average(), ms[(ms.size * 95 / 100).coerceAtMost(ms.size - 1)], ms.last(), hitches, refresh))
                gaps.clear()
                windowStart = now
            }
        }
    }
}
