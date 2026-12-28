package com.limelight.ps

import com.limelight.console.ConsoleAudioDecoder

/**
 * An Opus decoder for the console's audio units (7.4), over the libopus in libmoonlight-core (jni/moonlight-core/ps_opus.c). A null
 * packet conceals a lost one (Opus PLC). Not thread-safe: one decoding thread per instance.
 */
class PsOpus(private val sampleRate: Int, val channels: Int) : ConsoleAudioDecoder {
    private var handle = create(sampleRate, channels).also { require(it != 0L) { "Opus decoder for $sampleRate Hz, $channels channels" } }

    override fun decode(packet: ByteArray?, pcm: ShortArray, frameSize: Int): Int = decode(handle, packet, packet?.size ?: 0, pcm, frameSize)

    override fun close() {
        destroy(handle)
        handle = 0
    }

    private companion object {
        init { loadPsNative() }

        @JvmStatic external fun create(sampleRate: Int, channels: Int): Long
        @JvmStatic external fun decode(handle: Long, packet: ByteArray?, length: Int, pcm: ShortArray, frameSize: Int): Int
        @JvmStatic external fun destroy(handle: Long)
    }
}
