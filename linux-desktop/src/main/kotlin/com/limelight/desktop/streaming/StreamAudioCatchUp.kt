// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.LimeLog
import com.limelight.binding.audio.AudioCatchUp

/**
 * Takes the backlog a network stall leaves behind out of a PC stream's sound again, with Android's rule and numbers ([AudioCatchUp],
 * AndroidAudioRenderer.playDecodedAudio). The native output (linux_audio_renderer.cpp) hands over every packet before it plays. Its
 * backlog is what the sound server and the stream core hold together: the server's queue takes the first 40 ms of a stall's sound.
 */
internal class StreamAudioCatchUp(sampleRate: Int, channels: Int, private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val catchUp = AudioCatchUp(AudioCatchUp.KEEP_MS, sampleRate, channels)

    fun play(pcm: ShortArray, backlogMs: Float, ranDry: Boolean): ShortArray {
        val caughtUp = catchUp.takeFinishedMs()
        if (caughtUp > 0) LimeLog.info("Stream audio: caught up $caughtUp ms that a stall had left waiting")
        return catchUp.play(pcm, backlogMs, ranDry, nowMs())
    }
}
