package com.limelight.binding.audio

/**
 * Reusable four-channel PCM conversion for a DualSense's USB audio ([DualSenseHaptics]; DELOS for Linux's voice coils too). Gain is
 * unity; the speaker channels stay silent.
 */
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
