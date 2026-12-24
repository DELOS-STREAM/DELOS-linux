// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.protocol

/** Request values sent by DELOS's GameStream launch endpoint before native RTSP/stream startup. */
data class LinuxStreamRequest(
    val width: Int = 1920,
    val height: Int = 1080,
    val framesPerSecond: Int = 60,
    val bitrateKbps: Int = 20_000,
    val resolutionScalePercent: Int = 100,
    val enableSops: Boolean = true,
    val localAudio: Boolean = true,
    val audioChannels: Int = 2,
    val audioChannelMask: Int = 0x3,
    // Android DELOS reserves player 1 by default when multi-controller mode is off.
    val controllerMask: Int = 1,
    /** Keeps the PC's virtual controller after the stream (gcpersist): Android sends it with multi-controller off (DelosStreamActivity.java:775). */
    val persistController: Boolean = false,
    val virtualDisplay: Boolean = false,
    val hdr: Boolean = false,
    val fullRange: Boolean = false,
    /**
     * The frame rate the PC is asked to render and send (Android: StreamConfiguration.getRefreshRate, StreamDisplayPlanner's
     * streamFrameRate): [framesPerSecond] times Warp Drive's factor (2, Warp 2's 4), else [framesPerSecond]. The launch's mode keeps
     * [framesPerSecond] (StreamConfiguration.getLaunchRefreshRate).
     */
    val streamFramesPerSecond: Int = framesPerSecond,
) {
    init {
        // Android sends what Settings offer. Only what cannot run here is refused, as the native bridge does (stream_limits.h): the
        // decoder's largest picture, and a frame rate or bitrate of nothing. Warp 2 on a fast screen asks for well above 240 FPS.
        require(width in SIZE && height in SIZE) { "Unsupported stream dimensions" }
        require(framesPerSecond > 0 && streamFramesPerSecond > 0) { "Frame rate must be above 0" }
        require(bitrateKbps > 0) { "Bitrate must be above 0" }
        require(resolutionScalePercent in 20..200) { "Resolution scale must be between 20 and 200 percent" }
        require(audioChannels in setOf(2, 6, 8)) { "Audio must use stereo, 5.1, or 7.1 channels" }
        require(audioChannelMask in 0..0xffff) { "Invalid audio channel mask" }
        require(controllerMask in 0..0xffff) { "Invalid controller mask" }
    }

    companion object {
        /** The picture sizes the decoder opens (FfmpegVideoDecoder::open; stream_limits.h). */
        val SIZE = 16..8192
    }
}

/** Server-accepted launch parameters, ready for the later `LiStartConnection` integration. */
data class LinuxPendingSession(
    val app: LinuxGameStreamTransport.GameStreamApp,
    val verb: String,
    val sessionUrl: String?,
    val serverAppVersion: String,
    val serverGfeVersion: String?,
    /** GameStream ServerCodecModeSupport bits consumed by native SERVER_INFORMATION. */
    val serverCodecModeSupport: Int,
    val request: LinuxStreamRequest,
    /** 128-bit remote-input key, kept in memory for transfer to Moonlight common. */
    val remoteInputKey: ByteArray,
    val remoteInputKeyId: Int,
    /** Android's MoonBridge encodes the key ID as the first big-endian int of the 16-byte IV. */
    val remoteInputIv: ByteArray,
)
