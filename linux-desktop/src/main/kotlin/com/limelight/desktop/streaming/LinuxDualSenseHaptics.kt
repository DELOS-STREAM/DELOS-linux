// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.binding.audio.DualSenseSamples
import com.limelight.desktop.input.PadVoiceCoils
import com.limelight.desktop.nativeapi.NativePsMedia
import com.limelight.diag.DiagLog
import com.limelight.ps.PsHaptics

/**
 * The voice coils of a DualSense on USB (Android: DualSenseHaptics): its four-channel USB audio as PipeWire or PulseAudio lists it,
 * channels 3 and 4 the actuators, 1 and 2 (speaker, headset) silent. It plays a console's haptics units stretched to 48 kHz ([play]),
 * a Vibepollo PC's waveforms as they came ([playNative]) and the Haptic rumble feel's synthesis ([playSynthesized]); never blocks.
 */
internal class LinuxDualSenseHaptics private constructor(private val output: NativePsMedia.PcmOutput) : PsHaptics, PadVoiceCoils.Output {
    private val samples = DualSenseSamples()

    /** One unit from the console (signed 16-bit stereo PCM at 6 kHz). */
    override fun play(pcm: ByteArray) {
        if (pcm.size < 4) return
        val out = samples.upsample(pcm)
        output.play(out, out.size / CHANNELS, blocking = false)
    }

    /** Native waveform haptics from a Vibepollo host (0x5601): [frames] left/right pairs of signed 16-bit PCM at 48 kHz. */
    override fun playNative(pcm: ByteArray, frames: Int) {
        if (frames <= 0) return
        output.play(samples.native(pcm, frames), frames, blocking = false)
    }

    override fun playSynthesized(pcm: ShortArray) {
        output.play(pcm, pcm.size / CHANNELS, blocking = false)
    }

    /** Discards queued synthesis before handing the same output to native haptics. */
    override fun clearSynthesized() = output.flush()

    override fun close() = output.close()

    companion object {
        private const val CHANNELS = 4

        /** The haptics of a DualSense plugged in by USB; null when no four-channel DualSense output is there. */
        fun open(): LinuxDualSenseHaptics? = NativePsMedia.openPcm(48_000, CHANNELS, "DualSense")?.let { output ->
            DiagLog.i("Haptics", "DualSense haptics on its USB audio") // l10n-ignore
            LinuxDualSenseHaptics(output)
        }
    }
}
