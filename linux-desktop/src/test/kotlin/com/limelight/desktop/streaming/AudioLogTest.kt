// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.desktop.nativeapi.NativeMoonlightConnection.AudioStats
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AudioLogTest {
    private fun stats(packets: Long, written: Long, peak: Int, dropped: Long = 0, queueDrops: Long = 0) =
        AudioStats(48000, 2, packets, 0, written, dropped, queueDrops, peak)

    @Test fun eachLineCountsTheLastFiveSecondsAndNamesASilentPc() {
        val log = AudioLog()
        assertEquals("Audio started: 48000 Hz, 2 channels; packets 1000, sample frames written 240000, dropped 0, queue-bound drops 0, " +
            "underruns 0, Opus failures 0; peak 9000 of 32767", log.line(stats(1000, 240_000, 9000)))
        // Packets keep coming and are played, but every sample is 0: the PC itself sends silence
        assertTrue(log.line(stats(2000, 480_000, 0)).endsWith("packets 1000, sample frames written 240000, dropped 0, " +
            "queue-bound drops 0, underruns 0, Opus failures 0; peak 0 of 32767; silence: the PC sends no sound"))
        assertTrue(log.line(stats(2000, 480_000, 0)).endsWith("; no audio packets from the PC"))
        assertTrue(log.line(stats(2500, 480_000, 7000, dropped = 120_000)).endsWith("dropped 120000, queue-bound drops 0, " +
            "underruns 0, Opus failures 0; peak 7000 of 32767; nothing played"))
    }
}
