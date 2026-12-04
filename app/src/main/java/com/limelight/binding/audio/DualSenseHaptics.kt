package com.limelight.binding.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log

/**
 * The voice-coil haptics of a DualSense on USB (#125). Its USB audio interface has four output channels at 48 kHz: 1–2 are the
 * speaker and headset jack, 3–4 the left and right actuators. A PS5 sends haptics as signed 16-bit stereo PCM at 6 kHz (90 frames
 * every 15 ms, measured on the Odin 2025-11-25; PsStream, audio marker 0x02); [play] stretches each unit to 48 kHz and writes it to
 * channels 3–4, silence on 1–2.
 * [open] returns null when no DualSense audio output with four channels is there.
 */
class DualSenseHaptics private constructor(private val track: AudioTrack) {
    private val samples = DualSenseSamples()
    private var units = 0
    private var firstUnitNs = 0L

    /** One unit from the console; never blocks (a full buffer drops the unit rather than delay the next). */
    fun play(pcm: ByteArray) {
        if (pcm.size < 4) return
        // Once: how fast units come (spec Q6: 300 units of 360 bytes took 4.5 s on the Odin, so 6 kHz)
        if (units == 0) firstUnitNs = System.nanoTime()
        if (++units == 300) Log.i(TAG, "300 units of ${pcm.size} bytes in ${(System.nanoTime() - firstUnitNs) / 1_000_000} ms")
        // How loud the console's haptics are (owner: weaker than on a PlayStation, 2026-11-27): the peak per 10 s, to size a gain
        if (units % 660 == 0) { Log.i(TAG, "Haptics peak ${samples.peak * 100 / 32767} % of full scale over the last 10 s"); samples.peak = 0 }
        val out = samples.upsample(pcm)
        track.write(out, 0, out.size, AudioTrack.WRITE_NON_BLOCKING)
    }

    /**
     * Native waveform haptics from a Vibepollo host (0x5601): [frames] left/right pairs of signed 16-bit PCM at 48 kHz, the
     * actuator channels a game wrote to the host's virtual DualSense. Played as they came, without resampling; never blocks.
     */
    fun playNative(pcm: ByteArray, frames: Int) {
        if (frames <= 0) return
        val out = samples.native(pcm, frames)
        track.write(out, 0, frames * 4, AudioTrack.WRITE_NON_BLOCKING)
    }

    /** Four-channel 48 kHz rumble synthesis, already interleaved with silent speaker channels. */
    fun playSynthesized(pcm: ShortArray) {
        track.write(pcm, 0, pcm.size, AudioTrack.WRITE_NON_BLOCKING)
    }

    /** Discard queued synthesis before handing the same output to native haptics. */
    fun clearSynthesized() {
        track.pause()
        track.flush()
        track.play()
    }

    fun close() {
        runCatching { track.stop() }
        track.release()
    }

    companion object {
        private const val TAG = "DualSenseHaptics"
        private const val RATE = 48_000

        /** The DualSense's USB audio output, if one is connected. */
        fun device(context: Context): AudioDeviceInfo? =
            context.getSystemService(AudioManager::class.java)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull(::isDualSense)

        fun isDualSense(d: AudioDeviceInfo): Boolean =
            (d.type == AudioDeviceInfo.TYPE_USB_DEVICE || d.type == AudioDeviceInfo.TYPE_USB_HEADSET) &&
                d.productName?.toString()?.contains("DualSense", ignoreCase = true) == true

        fun open(context: Context): DualSenseHaptics? {
            val device = device(context) ?: return null
            if (device.channelCounts.isNotEmpty() && device.channelCounts.none { it >= 4 }) {
                Log.i(TAG, "DualSense audio has no four channels: ${device.channelCounts.joinToString()}")
                return null
            }
            val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            return runCatching {
                val track = AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE)
                        .setChannelIndexMask(0b1111).build())
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                    .setBufferSizeInBytes(RATE / 1000 * 40 * 4 * 2)
                    .build()
                track.preferredDevice = device
                // The actuators follow the media volume Android keeps for the controller; VolumeController holds it at the maximum
                track.play()
                Log.i(TAG, "DualSense haptics on ${device.productName} (${device.channelCounts.joinToString()} channels), routed to ${track.routedDevice?.productName}")
                DualSenseHaptics(track)
            }.onFailure { Log.w(TAG, "DualSense haptics unavailable", it) }.getOrNull()
        }
    }
}

/** Reusable four-channel PCM conversion. Gain is unity; the speaker channels stay silent. */
internal class DualSenseSamples {
    private var lastLeft = 0
    private var lastRight = 0
    private var buffer = ShortArray(0)
    var peak = 0

    fun upsample(pcm: ByteArray): ShortArray {
        val pairs = pcm.size / 4
        if (buffer.size != pairs * UPSAMPLE * 4) buffer = ShortArray(pairs * UPSAMPLE * 4)
        var o = 0
        repeat(pairs) { i ->
            val left = sample(pcm, i * 4)
            val right = sample(pcm, i * 4 + 2)
            peak = maxOf(peak, kotlin.math.abs(left), kotlin.math.abs(right))
            for (k in 1..UPSAMPLE) {
                buffer[o + 2] = (lastLeft + (left - lastLeft) * k / UPSAMPLE).toShort()
                buffer[o + 3] = (lastRight + (right - lastRight) * k / UPSAMPLE).toShort()
                o += 4
            }
            lastLeft = left
            lastRight = right
        }
        return buffer
    }

    fun native(pcm: ByteArray, frames: Int): ShortArray {
        if (buffer.size < frames * 4) buffer = ShortArray(frames * 4)
        repeat(frames) { i ->
            buffer[i * 4 + 2] = sample(pcm, i * 4).toShort()
            buffer[i * 4 + 3] = sample(pcm, i * 4 + 2).toShort()
        }
        return buffer
    }

    private fun sample(pcm: ByteArray, offset: Int) =
        ((pcm[offset].toInt() and 0xFF) or (pcm[offset + 1].toInt() shl 8)).toShort().toInt()

    private companion object {
        const val UPSAMPLE = 8
    }
}
