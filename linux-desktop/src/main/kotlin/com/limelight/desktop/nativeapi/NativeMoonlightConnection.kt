// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.nvstream.input.HostInput
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.desktop.protocol.LinuxPendingSession
import com.limelight.desktop.protocol.LinuxStreamRequest
import com.limelight.nvstream.HostRoute
import com.limelight.nvstream.StreamConfiguration
import java.util.concurrent.atomic.AtomicReference
import java.time.Instant
import java.util.UUID

/** Connection events emitted by moonlight-common-c. No credentials or key material are included. */
interface NativeConnectionListener {
    fun onStageStarting(stage: Int)
    fun onStageComplete(stage: Int)
    fun onStageFailed(stage: Int, errorCode: Int)
    fun onConnectionStarted()
    fun onConnectionTerminated(errorCode: Int)
    fun onStatusUpdate(status: Int)
    fun onRumble(controllerNumber: Int, lowFrequency: Int, highFrequency: Int)
    fun onRumbleTriggers(controllerNumber: Int, left: Int, right: Int)
    /** The host wants controller [controllerNumber]'s LI_MOTION_TYPE_* [motionType] at [reportRateHz] (0: off). */
    fun onSetMotionEventState(controllerNumber: Int, motionType: Int, reportRateHz: Int) = Unit
    /** The host sets controller [controllerNumber]'s light bar. */
    fun onSetControllerLED(controllerNumber: Int, r: Int, g: Int, b: Int) = Unit
    /** The host sets a DualSense's adaptive triggers: DS_EFFECT_* [eventFlags], each trigger's effect type and payload. */
    fun onSetAdaptiveTriggers(controllerNumber: Int, eventFlags: Int, typeLeft: Int, typeRight: Int, left: ByteArray, right: ByteArray) = Unit
    /**
     * Vibepollo waveform haptics (0x5601) for controller [controllerNumber]: [frames] left/right pairs of signed 16-bit PCM at 48 kHz
     * in [pcm], an array the bridge reuses (play it before returning). The control receive thread.
     */
    fun onControllerHaptics(controllerNumber: Int, pcm: ByteArray, frames: Int) = Unit
    /** The PC stream's sound opened, before its first [onAudioArrived]. */
    fun onAudioSetup(sampleRate: Int, channels: Int) = Unit
    /** A sound packet is taken from the core's queue, which holds [pendingMs] behind it: whether it plays. The core's audio thread. */
    fun onAudioArrived(pendingMs: Int): Boolean = true
    /**
     * A decoded sound packet [pcm] (interleaved, an array the bridge reuses) before it plays: returns what to play, [pcm] itself or a
     * shorter or longer copy. [backlogMs] is the least sound that waited behind the output since the last packet (negative: unknown),
     * [blockMs] what the output takes at once, [ranDry] whether it ran out of sound since then. The core's audio thread.
     */
    fun onAudioPacket(pcm: ShortArray, backlogMs: Float, blockMs: Float, ranDry: Boolean): ShortArray = pcm
}

/** Video presentation boundary; FFmpeg decoding and Linux audio playback live in native renderer adapters. */
interface NativeStreamRenderer {
    /**
     * A decode unit completed [ageNanos] ago on the core clock (negative: unavailable); it is [bytes] long and belongs to frame
     * [frameNumber] (DELOS Pearl's bit-rate input counts them).
     */
    fun onVideoFrameReceived(presentationTimeUs: Long, ageNanos: Long, frameNumber: Int, bytes: Int) = Unit
    /**
     * The decode unit's whole frame as the decoder gets it, `data[0 until length]` (a PlayStation stream's too), for DELOS Pearl's
     * stream QP. [data] is one array the bridge reuses: read it before returning. Decoder thread.
     */
    fun onVideoUnit(data: ByteArray, length: Int) = Unit
    fun usesPacedSlots(): Boolean = false
    fun chooseVideoSlot(preferred: Int, gpu: Boolean): Int = preferred

    /** An HDR stream's next frame: the HDR window's slot it goes into ([HdrFramePacer]); -1 drops it. Decoder thread. */
    fun chooseHdrSlot(): Int = -1

    /** An HDR stream's frame is in the HDR window's [slot]: the stream's pacing queues it; false drops it. Decoder thread. */
    fun onHdrFramePublished(slot: Int, presentationTimeUs: Long): Boolean = false

    /**
     * Returns the renderer-owned planar 4:2:0 slots the decoder writes into ([FfmpegVideoRenderer.FRAME_SLOTS] of them): every slot's
     * luma address, every slot's Cb address, every slot's Cr address, then the luma and the chroma row bytes.
     */
    fun setupVideo(format: Int, width: Int, height: Int, frameRate: Int): LongArray
    fun startVideo()
    fun stopVideo()
    fun cleanupVideo()
    fun onDecoderStatus(description: String) = Unit
    /** A decoded picture is in [slot]; [colorSpace] is Moonlight's COLORSPACE_* of its matrix, [fullRange] its sample range. */
    fun onVideoFramePresented(slot: Int, width: Int, height: Int, frameNumber: Int, presentationTimeUs: Long, hdr: Boolean, colorSpace: Int,
                              fullRange: Boolean): Boolean
    /**
     * A decoded picture is in GPU [slot] of the ring [generation], already in colour: the window's GL reads it as a texture
     * ([NativeVideoFrames.importSlot]).
     */
    fun onGpuFramePresented(slot: Int, generation: Long, width: Int, height: Int, frameNumber: Int, presentationTimeUs: Long): Boolean
}

/**
 * Owns one native Moonlight connection. Call [startBlocking] on an IO thread: the native call
 * performs DNS and the RTSP/control/audio/video/input handshakes before it returns. The caller
 * must provide real media callbacks; no discard renderer is substituted, except for an input-only stream, whose
 * [selectedPresentation] is [NO_PICTURE]: the PC's one black picture is dropped and no decoder is opened.
 */
class NativeMoonlightConnection(
    private val session: LinuxPendingSession,
    private val settings: LinuxStreamRequest = session.request,
    private val supportedVideoFormats: Int = VIDEO_FORMAT_H264,
    private val preferHardwareDecoder: Boolean = true,
    private val graphicsSelection: GraphicsBackendPair? = null,
    private val selectedPresentation: String = NativeGraphicsProbe.presentationFor(graphicsSelection),
    private val streamingLocation: Int = StreamConfiguration.STREAM_CFG_AUTO,
    val sessionId: String = UUID.randomUUID().toString(),
    private val listener: NativeConnectionListener,
    private val renderer: NativeStreamRenderer,
) : AutoCloseable {
    private enum class State { NEW, STARTING, RUNNING, STOPPED }
    private val state = AtomicReference(State.NEW)
    private val lifecycleLock = Any()
    private val shutdownRequested = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Hears of every input of the player that goes to the PC (NvConnection's InputPermissionWatch). Set before the start. */
    @Volatile var inputUsed: ((HostInput) -> Unit)? = null

    /** Synchronous because LiStartConnection owns its setup sequence. Run from a background thread. */
    fun startBlocking(address: String): Int {
        synchronized(lifecycleLock) {
            check(state.compareAndSet(State.NEW, State.STARTING)) { "Native connection can only be started once" }
            try {
                check(NativeMoonlightCore.load()) { "The DELOS Moonlight native bridge could not be loaded" }
                require(session.serverCodecModeSupport != 0) { "Host did not advertise GameStream codec support" }
                require(address.isNotBlank())
                require(supportedVideoFormats != 0) { "At least one supported video format must be selected" }
                val selectedApi = graphicsSelection?.decoder?.backend?.takeIf { it != VideoDecoderBackend.SOFTWARE }?.let {
                    when (it) {
                        VideoDecoderBackend.VAAPI -> "vaapi"
                        VideoDecoderBackend.NVDEC -> "cuda"
                        VideoDecoderBackend.VULKAN -> "vulkan"
                        VideoDecoderBackend.DRM -> "drm"
                        VideoDecoderBackend.FFMPEG_HARDWARE -> ""
                        VideoDecoderBackend.SOFTWARE -> ""
                    }
                }.orEmpty()
                require(selectedPresentation in setOf("compose", "egl", "sdl", "compare", "hdr", NO_PICTURE))
                log("graphics selection decoder=${selectedApi.ifBlank { if (preferHardwareDecoder) "AUTO hardware" else "software" }} renderer=${graphicsSelection?.renderer?.implementation ?: "compose"} presentation=$selectedPresentation conversion=${graphicsSelection?.conversionPath?.joinToString("->") ?: "not-probed"} status=${graphicsSelection?.eligibility ?: "fallback"}; exact presentation passed to native bridge")
                log("LiStartConnection beginning for appId=${session.app.id} verb=${session.verb} endpoint=$address ${settings.width}x${settings.height}@${settings.framesPerSecond} (stream ${settings.streamFramesPerSecond}) bitrate=${settings.bitrateKbps}kbps formats=0x${supportedVideoFormats.toString(16)} decoder=${if (preferHardwareDecoder) "automatic hardware with software fallback" else "software"}; session URL and input keys omitted")
                val result = nativeStart(
                    sessionId, address, session.serverAppVersion, session.serverGfeVersion, session.sessionUrl,
                    session.serverCodecModeSupport, settings.width, settings.height,
                    settings.streamFramesPerSecond, settings.bitrateKbps, HostRoute.packetSize(streamingLocation, 1392), streamingLocation,
                    audioConfiguration(settings.audioChannels, settings.audioChannelMask),
                    supportedVideoFormats, settings.framesPerSecond * 100,
                    selectedApi, selectedPresentation, graphicsSelection?.renderer?.implementation.orEmpty(),
                    session.remoteInputKey, session.remoteInputIv,
                    listener, renderer, preferHardwareDecoder, settings.fullRange, shutdownRequested,
                )
                state.set(if (result == 0) State.RUNNING else State.STOPPED)
                log("LiStartConnection returned $result for appId=${session.app.id}")
                wipeInputSecrets()
                return result
            } catch (failure: Throwable) {
                state.set(State.STOPPED)
                wipeInputSecrets()
                throw failure
            }
        }
    }

    fun isActive(): Boolean = state.get() == State.STARTING || state.get() == State.RUNNING

    /**
     * Sends Win32 virtual-key events through Moonlight while this connection is active. [nonNormalized]: the key is named by this computer's
     * layout, not by its place on a US keyboard (SS_KBE_FLAG_NON_NORMALIZED, LiSendKeyboardEvent2's flags).
     */
    fun sendKey(keyCode: Int, down: Boolean, modifiers: Int, nonNormalized: Boolean = false) {
        require(keyCode in 1..0xffff && modifiers in 0..0xff)
        // Keys are also let go when the stream loses the focus
        if (down) inputUsed?.invoke(HostInput.KEYBOARD)
        nativeSendKey(keyCode, if (down) 0x03 else 0x04, modifiers, if (nonNormalized) SS_KBE_FLAG_NON_NORMALIZED else 0)
    }

    /** Asks the PC for a whole picture now. */
    fun requestKeyframe() = nativeRequestKeyframe()

    /** Types [text] on the PC as UTF-8 (LiSendUtf8TextEvent): characters no key of the PC's keyboard has. */
    fun sendUtf8Text(text: String) {
        if (text.isEmpty()) return
        inputUsed?.invoke(HostInput.KEYBOARD)
        nativeSendUtf8Text(text.toByteArray(Charsets.UTF_8))
    }

    fun sendMousePosition(x: Int, y: Int, referenceWidth: Int, referenceHeight: Int) {
        if (referenceWidth !in 1..Short.MAX_VALUE || referenceHeight !in 1..Short.MAX_VALUE) return
        inputUsed?.invoke(HostInput.MOUSE)
        nativeSendMousePosition(x.coerceIn(0, referenceWidth - 1), y.coerceIn(0, referenceHeight - 1), referenceWidth, referenceHeight)
    }

    fun sendMouseButton(button: Int, down: Boolean) {
        require(button in 1..5)
        if (down) inputUsed?.invoke(HostInput.MOUSE)
        nativeSendMouseButton(button, if (down) 0x07 else 0x08)
    }

    fun sendMouseScroll(amount: Int) {
        if (amount == 0) return
        inputUsed?.invoke(HostInput.MOUSE)
        nativeSendMouseScroll(amount.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()))
    }

    /** The horizontal wheel, positive to the right, in 120ths of a notch. */
    fun sendMouseHScroll(amount: Int) {
        if (amount == 0) return
        inputUsed?.invoke(HostInput.MOUSE)
        nativeSendMouseHScroll(amount.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()))
    }

    /** Relative pointer motion (the pointer is captured), in client pixels. */
    fun sendMouseMove(dx: Int, dy: Int) {
        inputUsed?.invoke(HostInput.MOUSE)
        nativeSendMouseMove(dx, dy)
    }

    /** The same motion as a position the PC keeps ("Absolute mouse mode"), over a picture of [referenceWidth] × [referenceHeight]. */
    fun sendMouseMoveAsMousePosition(dx: Short, dy: Short, referenceWidth: Short, referenceHeight: Short) {
        inputUsed?.invoke(HostInput.MOUSE)
        MoonBridge.sendMouseMoveAsMousePosition(dx, dy, referenceWidth, referenceHeight)
    }

    /** A finger at its share of the picture; LI_ERR_UNSUPPORTED where the PC takes none. */
    fun sendTouchEvent(type: Byte, id: Int, x: Float, y: Float, pressure: Float): Int {
        if (type == MoonBridge.LI_TOUCH_EVENT_DOWN) inputUsed?.invoke(HostInput.TOUCH)
        return MoonBridge.sendTouchEvent(type, id, x, y, pressure, 0f, 0f, MoonBridge.LI_ROT_UNKNOWN)
    }

    fun sendKeepAlive() = nativeSendKeepAlive()

    /**
     * The decoder's numbers since the video started (for the statistics panel): [decodeNanos] as Moonlight Qt counts its decoding
     * time (from the decode unit's queueing until FFmpeg returned the frame), [handOffNanos] what follows until the window has the
     * frame (the GPU conversion or the CPU plane copy); the video bytes received, the gaps between complete frames ([arrivalGaps],
     * their sum and sum of squares in µs, StreamReceiveWindow's jitter) and the PC's processing time of the frames that report it
     * ([hostLatencyFrames], [hostLatencyTenthsMs] in tenths of a millisecond).
     */
    data class VideoStats(
        val decodeNanos: Long, val decodedUnits: Long, val receivedUnits: Long, val lostFrames: Long, val handOffNanos: Long = 0,
        val receivedBytes: Long = 0, val arrivalGaps: Long = 0, val arrivalGapMicros: Long = 0, val arrivalGapSquares: Long = 0,
        val hostLatencyFrames: Long = 0, val hostLatencyTenthsMs: Long = 0,
        val decodeQueueNanos: Long = -1, val decodeWorkNanos: Long = -1, val outputFrames: Long = -1,
    ) {
        companion object {
            /** The numbers in nativeVideoStats' order. */
            fun of(values: LongArray?): VideoStats {
                if (values == null) return VideoStats(0, 0, 0, 0)
                return VideoStats(values[0], values[1], values[2], values[3], values[4], values[5], values[6], values[7], values[8],
                    values[9], values[10], values.getOrElse(11) { -1 }, values.getOrElse(12) { -1 }, values.getOrElse(13) { -1 })
            }
        }
    }

    fun videoStats(): VideoStats = VideoStats.of(nativeVideoStats())

    /**
     * A PyroWave stream's backlog numbers since the last call, in [com.limelight.binding.video.PyroWaveRenderer]'s STAT_* order, for
     * [com.limelight.binding.video.PyroWaveBacklog] (Android: PyroWaveRenderer.takeStats). All zero without a PyroWave stream.
     */
    fun takePyroWaveStats(): LongArray =
        LongArray(com.limelight.binding.video.PyroWaveRenderer.STAT_COUNT).also { nativeTakePyroWaveStats(it) }

    /**
     * The audio playback's numbers since the audio started, for the diagnostic log ([com.limelight.desktop.streaming.AudioLog]); the
     * peak is the loudest sample since the last call. [losses] counts the times the sound output was lost during the stream (the last
     * one's [lossReason]: PulseAudio's error code, or [STALLED]), [reopens] the times DELOS opened it again. Null while no stream has sound.
     */
    data class AudioStats(
        val sampleRate: Int, val channels: Int, val packets: Long, val decodeFailures: Long, val framesWritten: Long,
        val framesDropped: Long, val queueDrops: Long, val peak: Int, val underruns: Long = 0, val deviceMoves: Long = 0,
        val losses: Long = 0, val lossReason: Int = 0, val reopens: Long = 0, val open: Boolean = true,
    ) {
        companion object {
            /** [lossReason] of an output that took no sound for two seconds (LinuxAudioRenderer::Stats::kStalled). */
            const val STALLED = -1
        }
    }

    /** Never waits, whatever the sound output does: the UI thread asks. */
    fun audioStats(): AudioStats? = nativeAudioStats()?.let {
        AudioStats(it[0].toInt(), it[1].toInt(), it[2], it[3], it[4], it[5], it[6], it[7].toInt(), it[8], it[9], it[10], it[11].toInt(),
            it[12], it[13] != 0L)
    }

    /** The stream's channels while its sound plays, 0 otherwise (the statistics overlay's Audio reading). */
    fun audioChannels(): Int = nativeAudioChannels()

    /** Releases every key and mouse button still held by the native stream input bridge. */
    fun releaseForwardedInput() = nativeReleaseForwardedInput()

    /** Interrupts a pending handshake, then serializes LiStopConnection after start returns. */
    fun close(reason: String) {
        if (!shutdownRequested.compareAndSet(false, true)) return
        val caller = Throwable("Moonlight shutdown caller").stackTraceToString()
        log("stopping Moonlight connection; releasing forwarded input, decoder and audio resources; reason=${reason.replace('\n', ' ').take(200)}; caller trace follows\n$caller")
        if (state.get() == State.STARTING && NativeMoonlightCore.load()) nativeInterrupt()
        synchronized(lifecycleLock) {
            when (state.get()) {
                State.RUNNING -> nativeStop()
                State.NEW, State.STOPPED -> Unit
                State.STARTING -> error("Lifecycle lock invariant violated")
            }
            state.set(State.STOPPED)
            wipeInputSecrets()
        }
    }

    override fun close() = close("unspecified close() caller")

    private fun log(message: String) {
        System.err.println("[DELOS stream ${Instant.now()} session=$sessionId] $message")
    }

    private fun wipeInputSecrets() {
        session.remoteInputKey.fill(0)
        session.remoteInputIv.fill(0)
    }

    private external fun nativeStart(
        sessionId: String, address: String, appVersion: String, gfeVersion: String?, sessionUrl: String?, codecSupport: Int,
        width: Int, height: Int, fps: Int, bitrateKbps: Int, packetSize: Int, streamingRemotely: Int,
        audioConfiguration: Int, supportedVideoFormats: Int, clientRefreshRateX100: Int,
        preferredHardwareApi: String, selectedRenderer: String, selectedRendererImplementation: String,
        inputKey: ByteArray, inputIv: ByteArray, listener: NativeConnectionListener, renderer: NativeStreamRenderer,
        preferHardwareDecoder: Boolean, fullRange: Boolean, shutdownRequested: java.util.concurrent.atomic.AtomicBoolean,
    ): Int
    private external fun nativeInterrupt()
    private external fun nativeStop()
    private external fun nativeSendKey(keyCode: Int, action: Int, modifiers: Int, flags: Int)
    private external fun nativeRequestKeyframe()
    private external fun nativeSendUtf8Text(text: ByteArray)
    private external fun nativeSendMousePosition(x: Int, y: Int, referenceWidth: Int, referenceHeight: Int)
    private external fun nativeSendMouseButton(button: Int, action: Int)
    private external fun nativeSendMouseScroll(amount: Int)
    private external fun nativeReleaseForwardedInput()
    private external fun nativeSendMouseMove(dx: Int, dy: Int)
    private external fun nativeSendKeepAlive()
    private external fun nativeSendMouseHScroll(amount: Int)
    private external fun nativeVideoStats(): LongArray?
    private external fun nativeTakePyroWaveStats(out: LongArray)
    private external fun nativeAudioStats(): LongArray?
    private external fun nativeAudioChannels(): Int

    companion object {
        const val VIDEO_FORMAT_H264 = 0x0001
        /** The presentation of a stream without a picture (NvApp.isInputOnly; Android: NoPictureRenderer). */
        const val NO_PICTURE = "none"
        /** Limelight.h's SS_KBE_FLAG_NON_NORMALIZED. */
        const val SS_KBE_FLAG_NON_NORMALIZED = 0x01
        const val VIDEO_FORMAT_H265 = 0x0100
        private fun audioConfiguration(channels: Int, mask: Int): Int = (mask shl 16) or (channels shl 8) or 0xCA
    }
}
