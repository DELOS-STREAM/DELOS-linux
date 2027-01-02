// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.desktop.nativeapi.NativeMoonlightConnection.AudioStats

/**
 * The stream's audio line in the diagnostic log, once per A/B sample (5 s): the format, then what changed since the last line (the
 * packets from the PC, the sample frames written to the sound server and dropped, the packets the queue bound (AudioBacklog) left out, those
 * Opus refused) and the loudest sample. Tells a silent PC (packets, peak 0) from packets that never come or never play, and says when
 * the sound server moved the stream to another output, when the output was lost and why, and when DELOS opened it again.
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
            !stats.open -> "; no sound output is open"
            written == 0L -> "; nothing played"
            stats.peak == 0 -> "; silence: the PC sends no sound"
            else -> ""
        }
        val events = buildString {
            if (stats.deviceMoves > (previous?.deviceMoves ?: 0)) append("; moved to another output") // l10n-ignore
            if (stats.losses > (previous?.losses ?: 0)) {
                append(if (stats.lossReason == AudioStats.STALLED) "; output lost: it took no sound for 2 s" // l10n-ignore
                    else "; output lost: the sound server ended it (PulseAudio error ${stats.lossReason})") // l10n-ignore
            }
            if (stats.reopens > (previous?.reopens ?: 0)) append("; output opened again") // l10n-ignore
        }
        return (if (previous == null) "Audio started: " else "Audio: ") +
            "${stats.sampleRate} Hz, ${stats.channels} channels; packets $packets, sample frames written $written, dropped $dropped, " +
            "queue-bound drops $queueDrops, underruns $underruns, Opus failures $failures; peak ${stats.peak} of 32767$verdict$events" // l10n-ignore
    }
}
