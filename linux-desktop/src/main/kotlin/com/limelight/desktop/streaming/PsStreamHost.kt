// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.DelosStreamActivity
import com.limelight.desktop.input.SdlController
import com.limelight.desktop.nativeapi.NativeConnectionListener
import com.limelight.desktop.nativeapi.NativeMoonlightCore
import com.limelight.desktop.nativeapi.NativePsMedia
import com.limelight.desktop.nativeapi.NativeStreamRenderer
import com.limelight.diag.DiagLog
import com.limelight.nvstream.av.audio.AudioRenderer
import com.limelight.nvstream.av.video.VideoDecoderRenderer
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.ps.PsConnection
import com.limelight.ps.PsDesktopPlatform
import com.limelight.ps.PsRoutes
import com.limelight.shell.platform.Context
import com.limelight.shell.platform.Intent
import com.limelight.shell.ps.PsDesktopStreams
import java.io.ByteArrayOutputStream

/**
 * PlayStation Remote Play on DELOS for Linux (shell/ps/PsPlatform.kt's desktop host): the shared PsConnection behind the in-process
 * stream window ([NativeStream] with a console's intent), its frames and sound through the engine's video and audio paths, the pads
 * through SDL. [install] makes the shell's PlayStation side live (PLAYSTATION_SUPPORTED).
 */
internal object PsStreams {
    /** The shell's console streams start through [app]'s stream requests, as Android's launchPsStream starts DelosStreamActivity. */
    fun install(app: Context) {
        PsDesktopPlatform.loadNative = { check(NativeMoonlightCore.load()) { "The DELOS Moonlight native bridge could not be loaded" } }
        PsDesktopPlatform.haptics = { LinuxDualSenseHaptics.open() }
        PsDesktopStreams.prefetch = { consoleId -> PsConnection.prefetch(app, consoleId) }
        // The metered bitrate of a console stream follows NetworkManager, as the PC stream's does (NativeStream.meteredNetwork)
        PsRoutes.metered = { LinuxMeteredNetwork.read().metered }
        // Internet play as on Android (registerInternetPlay): opt-in, on while a PSN sign-in for it is kept (PsnFileSeal)
        PsRoutes.internet = com.limelight.ps.remote.PsRemotePlay
        PsDesktopStreams.launch = { consoleId, name, resumed -> app.startActivity(intent(app, consoleId, name, resumed)) }
        // A Kishi V3 Pro or V3 Pro XL plays the console's DualSense haptics as Sensa HD frames: the Rumble feel row is left out
        PsDesktopStreams.sensaPad = { com.limelight.desktop.input.RazerHapticsHidraw.sensaConnected() }
    }

    /** The stream request of console [consoleId] (PsPlatform.android.kt's launchPsStream). */
    fun intent(app: Context, consoleId: String, name: String, resumed: Boolean): Intent = Intent()
        .setClassName(app, STREAM_ACTIVITY)
        .putExtra(PsConnection.EXTRA_CONSOLE, consoleId)
        .putExtra(DelosStreamActivity.EXTRA_PC_NAME, name)
        .putExtra(DelosStreamActivity.EXTRA_APP_NAME, "PlayStation") // l10n-ignore
        .putExtra(DelosStreamActivity.EXTRA_RESUMED, resumed)

    private const val STREAM_ACTIVITY = "com.limelight.DelosStreamActivity"
}

/**
 * Parameter sets in front of their picture: PsConnection hands each one over as its own decode unit (as moonlight-common-c does to
 * Android's decoder); the engine's decoder takes a keyframe as one unit, its parameter sets first.
 */
internal class PsDecodeUnits {
    private val parameterSets = ByteArrayOutputStream()

    /** A unit of MoonBridge's [bufferType]: a parameter set is held (null), a picture comes back with the held sets in front of it. */
    fun add(data: ByteArray, length: Int, bufferType: Int): ByteArray? {
        if (bufferType != MoonBridge.BUFFER_TYPE_PICDATA) {
            parameterSets.write(data, 0, length)
            return null
        }
        if (parameterSets.size() == 0) return if (length == data.size) data else data.copyOf(length)
        parameterSets.write(data, 0, length)
        return parameterSets.toByteArray().also { parameterSets.reset() }
    }

    fun clear() = parameterSets.reset()
}

/** PsConnection's decoder renderer: the console's frames into the engine's video path ([NativePsMedia]) and [renderer]. */
internal class PsVideoDecoder(
    private val listener: NativeConnectionListener,
    private val renderer: NativeStreamRenderer,
    /** The presentation a PC stream of this window would use ("compose", or "hdr" with the HDR stream window). */
    private val presentation: () -> String,
) : VideoDecoderRenderer() {
    private val units = PsDecodeUnits()
    @Volatile private var open = false
    private var watch: com.limelight.desktop.diagnostics.StageWatch? = null
    @Volatile private var lastFrame = -1
    @Volatile private var idrRequests = 0L
    @Volatile private var lastReceiveUs = 0L
    @Volatile private var lastCompleteUs = 0L
    @Volatile private var timestampBackwards = 0L

    private fun progress(): String = "frame=$lastFrame idrRequests=$idrRequests timestampBackwards=$timestampBackwards " +
        "sourceAgeMs=${if (lastReceiveUs > 0) (System.nanoTime() / 1000 - lastReceiveUs) / 1000 else -1} " +
        "assemblyMs=${if (lastReceiveUs > 0) (lastCompleteUs - lastReceiveUs) / 1000 else -1} " +
        "output=${(renderer as? com.limelight.desktop.nativeapi.FfmpegVideoRenderer)?.diagnosticProgress() ?: "unavailable"} presenter=${presentation()}"

    override fun setup(format: Int, width: Int, height: Int, redrawRate: Int): Int {
        val result = NativePsMedia.startVideo(listener, renderer, format, width, height, redrawRate, presentation())
        open = result == 0
        if (open) {
            watch?.close()
            watch = com.limelight.desktop.diagnostics.StageWatch().also { it.enter("await-frame") }.start(heartbeat = { "progress" }) {
                DiagLog.w("PsStage", "$it ${progress()}")
            }
        }
        if (!open) DiagLog.e("PlayStation", "The video decoder did not start: $result") // l10n-ignore
        return if (open) 0 else -1
    }

    override fun start() = Unit
    override fun stop() = Unit

    override fun submitDecodeUnit(decodeUnitData: ByteArray, decodeUnitLength: Int, decodeUnitType: Int, frameNumber: Int, frameType: Int,
                                  frameHostProcessingLatency: Char, receiveTimeUs: Long, enqueueTimeUs: Long): Int {
        if (!open) return MoonBridge.DR_NEED_IDR
        val unit = units.add(decodeUnitData, decodeUnitLength, decodeUnitType) ?: return MoonBridge.DR_OK
        if (lastCompleteUs > 0 && enqueueTimeUs > 0 && enqueueTimeUs < lastCompleteUs) timestampBackwards++
        lastReceiveUs = receiveTimeUs
        lastCompleteUs = enqueueTimeUs
        lastFrame = frameNumber
        watch?.enter("native-submit")
        return NativePsMedia.submitVideo(unit, unit.size, frameNumber, frameType, receiveTimeUs, enqueueTimeUs).also { result ->
            if (result == MoonBridge.DR_NEED_IDR) idrRequests++
            watch?.enter("await-frame")
        }
    }

    override fun cleanup() {
        watch?.close()
        watch = null
        if (open) {
            open = false
            NativePsMedia.stopVideo()
        }
        units.clear()
    }

    override fun getCapabilities(): Int = 0
    override fun setHdrMode(enabled: Boolean, hdrMetadata: ByteArray?) = Unit
}

/**
 * PsConnection's audio renderer: its decoded PCM on the PulseAudio-protocol output. A blocking write, as Android's AudioTrack: the
 * stream's jitter buffer is paced by the device.
 */
internal class PsAudioOutput : AudioRenderer {
    @Volatile private var output: NativePsMedia.PcmOutput? = null
    private var channels = 2

    /** The console sound's channels while the output is open, 0 otherwise (the statistics overlay's Audio reading). */
    val playingChannels: Int get() = if (output != null) channels else 0

    override fun setup(audioConfiguration: MoonBridge.AudioConfiguration, sampleRate: Int, samplesPerFrame: Int): Int {
        channels = audioConfiguration.channelCount
        output = NativePsMedia.openPcm(sampleRate, channels)
        if (output == null) DiagLog.e("PlayStation", "The sound output did not open") // l10n-ignore
        return if (output != null) 0 else -1
    }

    override fun start() = Unit
    override fun stop() = Unit

    override fun playDecodedAudio(audioData: ShortArray) {
        output?.play(audioData, audioData.size / channels, blocking = true)
    }

    override fun cleanup() {
        output?.close()
        output = null
    }
}

/** The forwarded pads ([SdlController.PadSink]) as the console's controller: StreamConnection's controller calls of [console]. */
internal class PsPadSink(private val console: PsConnection) : SdlController.PadSink {
    override fun controllerInput(number: Int, activeMask: Int, buttons: Int, leftTrigger: Int, rightTrigger: Int, leftX: Int, leftY: Int,
                                 rightX: Int, rightY: Int) =
        console.sendControllerInput(number.toShort(), activeMask.toShort(), buttons, leftTrigger.toByte(), rightTrigger.toByte(),
            leftX.toShort(), leftY.toShort(), rightX.toShort(), rightY.toShort())

    override fun controllerArrival(number: Int, activeMask: Int, type: Int, buttons: Int, capabilities: Int) {
        console.sendControllerArrivalEvent(number.toByte(), activeMask.toShort(), type.toByte(), buttons, capabilities.toShort())
    }

    override fun controllerTouch(number: Int, eventType: Int, pointerId: Int, x: Float, y: Float, pressure: Float) {
        console.sendControllerTouchEvent(number.toByte(), eventType.toByte(), pointerId, x, y, pressure)
    }

    override fun controllerMotion(number: Int, type: Int, x: Float, y: Float, z: Float) {
        console.sendControllerMotionEvent(number.toByte(), type.toByte(), x, y, z)
    }
}
