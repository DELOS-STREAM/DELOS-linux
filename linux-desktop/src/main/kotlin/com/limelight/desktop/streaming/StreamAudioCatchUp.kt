// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.LimeLog
import com.limelight.binding.audio.AudioCatchUp
import com.limelight.binding.audio.LaunchFade

/**
 * Takes the backlog a network stall leaves behind out of a PC stream's sound again, with Android's rule and numbers ([AudioCatchUp],
 * AndroidAudioRenderer.playDecodedAudio). The native output (linux_audio_renderer.cpp) hands over every packet before it plays. Its
 * backlog is what the sound server and the stream core hold together: the server's queue takes the first 40 ms of a stall's sound.
 * The sound is silent behind a start's loader and rises with its opening ([LaunchFade], AndroidAudioRenderer.java:367).
 */
internal class StreamAudioCatchUp(private val sampleRate: Int, private val channels: Int, private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val launchFade = LaunchFade()
    private val catchUp = AudioCatchUp(AudioCatchUp.KEEP_MS, sampleRate, channels)

    fun play(pcm: ShortArray, backlogMs: Float, ranDry: Boolean): ShortArray {
        val caughtUp = catchUp.takeFinishedMs()
        if (caughtUp > 0) LimeLog.info("Stream audio: caught up $caughtUp ms that a stall had left waiting")
        return catchUp.play(pcm, backlogMs, ranDry, nowMs()).also { launchFade.apply(it, channels, sampleRate, nowMs() * 1_000_000) }
    }
}
