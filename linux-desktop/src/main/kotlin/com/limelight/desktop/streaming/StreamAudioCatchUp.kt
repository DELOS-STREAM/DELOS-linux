// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.binding.audio.AudioBacklog
import com.limelight.binding.audio.LaunchFade

/**
 * Keeps the right amount of a PC stream's sound waiting, with Android's rules and numbers ([AudioBacklog],
 * AndroidAudioRenderer.playDecodedAudio): a stall's backlog goes again, repeated pauses are covered, and an output about to run dry gets
 * a little more. The native output (linux_audio_renderer.cpp) hands over every packet before it plays. Its
 * backlog is what the sound server and the stream core hold together: the server's queue takes the first 40 ms of a stall's sound.
 * The sound is silent behind a start's loader and rises with its opening ([LaunchFade], AndroidAudioRenderer.java:367).
 */
internal class StreamAudioCatchUp(private val sampleRate: Int, private val channels: Int, private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val launchFade = LaunchFade()
    private val backlog = AudioBacklog(sampleRate, channels)

    /** Whether the next packet plays, with [pendingMs] behind it in the core's queue. */
    fun takes(pendingMs: Int): Boolean = backlog.takes(pendingMs, nowMs())

    fun play(pcm: ShortArray, backlogMs: Float, blockMs: Float, ranDry: Boolean): ShortArray {
        val now = nowMs()
        return backlog.play(pcm, backlogMs, backlogMs, blockMs, ranDry, now).also { launchFade.apply(it, channels, sampleRate, now * 1_000_000) }
    }
}
