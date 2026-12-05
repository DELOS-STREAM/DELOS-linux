// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.desktop.nativeapi.NativeMoonlightConnection.AudioStats

/**
 * The stream's audio line in the diagnostic log, once per A/B sample (5 s): the format, then what changed since the last line (the
 * packets from the PC, the sample frames written to the sound server and dropped, the packets the 40 ms queue bound left out, those
 * Opus refused) and the loudest sample. Tells a silent PC (packets, peak 0) from packets that never come or never play.
 */
internal class AudioLog {
    private var last: AudioStats? = null

    fun line(stats: AudioStats): String {
        val previous = last
        last = stats
        val packets = stats.packets - (previous?.packets ?: 0)
        val written = stats.framesWritten - (previous?.framesWritten ?: 0)
        val dropped = stats.framesDropped - (previous?.framesDropped ?: 0)
        val queueDrops = stats.queueDrops - (previous?.queueDrops ?: 0)
        val failures = stats.decodeFailures - (previous?.decodeFailures ?: 0)
        val underruns = stats.underruns - (previous?.underruns ?: 0)
        val verdict = when {
            packets == 0L && queueDrops == 0L -> "; no audio packets from the PC"
            written == 0L -> "; nothing played"
            stats.peak == 0 -> "; silence: the PC sends no sound"
            else -> ""
        }
        return (if (previous == null) "Audio started: " else "Audio: ") +
            "${stats.sampleRate} Hz, ${stats.channels} channels; packets $packets, sample frames written $written, dropped $dropped, " +
            "queue-bound drops $queueDrops, underruns $underruns, Opus failures $failures; peak ${stats.peak} of 32767$verdict" // l10n-ignore
    }
}
