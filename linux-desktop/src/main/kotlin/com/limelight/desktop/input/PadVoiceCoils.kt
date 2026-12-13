// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.input

import com.limelight.LimeLog
import com.limelight.binding.audio.RumbleVoiceCoils
import com.limelight.binding.audio.VoiceCoilOutput

/**
 * The voice coils of a wired DualSense in a stream, ported from Android's ControllerHandler (synthesizeRumble,
 * handleControllerHaptics, stopVoiceCoils, stop and a DualSense context's destroy; docs/RUMBLE.md, "Wired DualSense"):
 * - Vibepollo waveform haptics (0x5601, [native]) for a pad with voice coils open the output on the first packet and play there; from
 *   then on the stream never synthesizes.
 * - The Haptic rumble feel on a PC stream without native packets turns the shaped motor levels into voice-coil waveforms
 *   ([RumbleVoiceCoils], [rumble]). One pad owns that synthesis at a time; another keeps its motor rumble until the owner stops. Taking
 *   the voice coils over first stops the pad's motors ([motorStop]), which hands its actuators back to the audio.
 * - A pad is known by its SDL instance ([voiceCoilPad]), new after a replug: when the pad the output was opened for is gone
 *   ([present]), the output closes and the next DualSense opens a fresh one.
 * Thread safe: the host's control thread, the rumble timer and the stream's end.
 */
internal class PadVoiceCoils(
    private val pcStream: () -> Boolean,
    private val hapticFeel: () -> Boolean,
    private val usbEnabled: () -> Boolean,
    private val voiceCoilPad: (number: Int) -> Int,
    private val present: (pad: Int) -> Boolean,
    private val open: () -> Output?,
    private val motorStop: (number: Int) -> Unit,
    private val synthesis: (VoiceCoilOutput) -> Synthesis = { output ->
        val coils = RumbleVoiceCoils(output)
        object : Synthesis {
            override fun levels(low: Int, high: Int) { coils.setLevels(low.toShort(), high.toShort()) }
            override fun close() { coils.close() }
        }
    },
) {
    /** A DualSense's USB audio (LinuxDualSenseHaptics). */
    interface Output : VoiceCoilOutput {
        fun playNative(pcm: ByteArray, frames: Int)
        fun clearSynthesized()
        fun close()
    }

    /** The rumble synthesis on an [Output] ([RumbleVoiceCoils]): 0-65535 levels. */
    interface Synthesis {
        fun levels(low: Int, high: Int)
        fun close()
    }

    private val lock = Any()
    private var stopped = false
    private var output: Output? = null
    private var outputTried = false
    /** The pad [output] was opened (or tried) for. */
    private var outputPad = -1
    private var nativeReceived = false
    private var voiceCoils: Synthesis? = null
    private var owner = -1
    private var ownerPad = -1

    /**
     * The shaped and intensity-scaled motor levels (0-65535) for controller [number]; true when its voice coils play them, so its motors
     * stay still (ControllerHandler.synthesizeRumble).
     */
    fun rumble(number: Int, low: Int, high: Int): Boolean {
        val pad = voiceCoilPad(number)
        synchronized(lock) {
            if (stopped) return false
            forgetGone(pad)
            val eligible = RumbleVoiceCoils.shouldSynthesize(pad >= 0, pcStream(), hapticFeel(), usbEnabled(), nativeReceived, true)
            if (!eligible) {
                if (owner == number) stopVoiceCoils()
                return false
            }
            // One output drives the voice coils of one DualSense: while another pad has them, this one keeps its motor rumble
            if (owner >= 0 && (owner != number || ownerPad != pad)) return false
            val out = opened(pad) ?: return false
            if (owner != number) {
                stopVoiceCoils()
                voiceCoils = synthesis(out)
                owner = number
                ownerPad = pad
                motorStop(number)
            }
            voiceCoils?.levels(low, high)
            return true
        }
    }

    /**
     * Native DualSense haptics from the host (0x5601) for controller [number] (ControllerHandler.handleControllerHaptics). False when
     * that controller is no pad with voice coils, so another output may take them (a Kishi XL's Sensa HD).
     */
    fun native(number: Int, pcm: ByteArray, frames: Int): Boolean {
        val pad = voiceCoilPad(number)
        if (pad < 0) return false
        synchronized(lock) {
            if (stopped || frames <= 0) return true
            forgetGone(pad)
            nativeReceived = true
            stopVoiceCoils()
            val tried = outputTried
            val out = opened(pad)
            if (!tried) {
                LimeLog.info("Waveform haptics for controller $number: " + if (out != null) "playing on the DualSense" else "no DualSense audio output")
            }
            out?.playNative(pcm, frames)
            return true
        }
    }

    /** The stream ends (ControllerHandler.stop). */
    fun stop() = synchronized(lock) {
        stopped = true
        stopVoiceCoils()
        output?.close()
        output = null
    }

    // Caller holds lock. The output opens once per pad (a DualSense without four channels is not tried again until it is replugged)
    private fun opened(pad: Int): Output? {
        if (output == null && !outputTried) {
            outputTried = true
            outputPad = pad
            output = open()
        }
        return output
    }

    // Caller holds lock. A pad seen for the first time may mean the one the output or the synthesis belonged to was unplugged
    // (ControllerHandler's UsbDeviceContext.destroy): its synthesis stops and its output closes, so the next DualSense opens afresh.
    private fun forgetGone(pad: Int) {
        if (pad < 0) return
        if (ownerPad >= 0 && pad != ownerPad && !present(ownerPad)) stopVoiceCoils()
        if (outputPad >= 0 && pad != outputPad && !present(outputPad)) {
            output?.close()
            output = null
            outputTried = false
            outputPad = -1
        }
    }

    // Caller holds lock
    private fun stopVoiceCoils() {
        val coils = voiceCoils ?: return
        coils.close()
        voiceCoils = null
        owner = -1
        ownerPad = -1
        output?.clearSynthesized()
    }
}
