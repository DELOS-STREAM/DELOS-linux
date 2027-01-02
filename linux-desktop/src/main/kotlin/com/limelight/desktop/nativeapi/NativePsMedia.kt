// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

/**
 * A PlayStation stream's media in the core bridge (moonlight_core_bridge.cpp): PsConnection speaks the console's protocol in Kotlin
 * and hands over whole frames and decoded PCM; the frames take the PC stream's own video path (the same callbacks into the same
 * [NativeStreamRenderer], FFmpeg/VA-API, the GPU frames and the HDR presenter), the PCM the same PulseAudio-protocol output.
 */
object NativePsMedia {
    /** Opens the decoder for Moonlight's video [format] into [renderer] with the [presentation] a PC stream would use. 0 when it runs. */
    fun startVideo(listener: NativeConnectionListener, renderer: NativeStreamRenderer, format: Int, width: Int, height: Int, fps: Int,
                   presentation: String, preferHardware: Boolean = true): Int {
        check(NativeMoonlightCore.load()) { "The DELOS Moonlight native bridge could not be loaded" }
        return nativeVideoStart(listener, renderer, format, width, height, fps, presentation, preferHardware)
    }

    /** One frame (Annex-B) as a decode unit: MoonBridge.DR_OK, or DR_NEED_IDR when the decoder wants a keyframe. */
    fun submitVideo(frame: ByteArray, length: Int, frameNumber: Int, frameType: Int, receiveTimeUs: Long, enqueueTimeUs: Long): Int =
        nativeVideoSubmit(frame, length, frameNumber, frameType, receiveTimeUs, enqueueTimeUs)

    /** Closes the decoder: the renderer gets its stop and cleanup. */
    fun stopVideo() = nativeVideoStop()

    /** The statistics of the video since it started, as [NativeMoonlightConnection.videoStats]. */
    fun videoStats(): NativeMoonlightConnection.VideoStats = NativeMoonlightConnection.VideoStats.of(nativeVideoStats())

    /**
     * A 16-bit PCM output of [channels] at [sampleRate]: the default sink, or the sink whose name or description contains [sinkMatch]
     * with exactly [channels] channels. Null when it does not open.
     */
    fun openPcm(sampleRate: Int, channels: Int, sinkMatch: String? = null): PcmOutput? {
        if (!NativeMoonlightCore.load()) return null
        val handle = nativePcmOpen(sampleRate, channels, sinkMatch)
        return if (handle == 0L) null else PcmOutput(handle, channels)
    }

    /** What plays PCM ([PcmOutput]). */
    interface PcmSink : AutoCloseable {
        /** Plays [frames] interleaved frames of [pcm]; [blocking] waits for room (AudioTrack's blocking write), else drops them. */
        fun play(pcm: ShortArray, frames: Int, blocking: Boolean): Boolean

        /** The sound that still waits to be played, the least since the last [play], and what the output takes at once, in ms; null when unknown. */
        fun queue(): FloatArray?
    }

    /** An open PCM output ([openPcm]). One writing thread at a time; [close] waits for a write in progress. */
    class PcmOutput internal constructor(private var handle: Long, private val channels: Int) : PcmSink {
        @Synchronized
        override fun play(pcm: ShortArray, frames: Int, blocking: Boolean): Boolean =
            handle != 0L && frames > 0 && nativePcmPlay(handle, pcm, frames, channels, blocking)

        @Synchronized
        override fun queue(): FloatArray? = if (handle != 0L) nativePcmQueue(handle) else null

        /** Discards the queued frames and plays on (AudioTrack's pause, flush and play). */
        @Synchronized
        fun flush() {
            if (handle != 0L) nativePcmFlush(handle)
        }

        @Synchronized
        override fun close() {
            val open = handle
            handle = 0L
            if (open != 0L) nativePcmClose(open)
        }
    }

    private external fun nativeVideoStart(listener: NativeConnectionListener, renderer: NativeStreamRenderer, format: Int, width: Int,
                                          height: Int, fps: Int, presentation: String, preferHardware: Boolean): Int
    private external fun nativeVideoSubmit(data: ByteArray, length: Int, frameNumber: Int, frameType: Int, receiveTimeUs: Long,
                                           enqueueTimeUs: Long): Int
    private external fun nativeVideoStop()
    private external fun nativeVideoStats(): LongArray?
    private external fun nativePcmOpen(sampleRate: Int, channels: Int, sinkMatch: String?): Long
    private external fun nativePcmPlay(handle: Long, pcm: ShortArray, frames: Int, channels: Int, blocking: Boolean): Boolean
    private external fun nativePcmQueue(handle: Long): FloatArray?
    private external fun nativePcmFlush(handle: Long)
    private external fun nativePcmClose(handle: Long)
}
