package com.limelight.shell.platform

import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecInfo.VideoCapabilities
import android.media.MediaCodecInfo.VideoCapabilities.PerformancePoint
import android.os.Build
import android.view.Display
import com.limelight.LimeLog
import com.limelight.binding.video.DecoderTrial
import com.limelight.binding.video.MediaCodecHelper
import com.limelight.preferences.GlPreferences
import com.limelight.shell.settings.VideoCodec
import com.limelight.shell.settings.VideoDecoder
import com.limelight.shell.settings.VideoMode

/** The system build the trials' results belong to. */
internal fun platformDecoderBuild(): String = Build.FINGERPRINT

/** Whether the device's own display shows HDR. */
internal fun platformShowsHdr(context: Context): Boolean =
    context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.isHdr == true

/** The decoders a stream picks ([com.limelight.binding.video.MediaCodecDecoderRenderer]) with what they report; read once per process. */
internal fun platformVideoDecoders(context: Context): List<VideoDecoder> = decoders ?: synchronized(MediaCodecHelper::class.java) {
    decoders ?: readDecoders(context.applicationContext).also { decoders = it }
}

@Volatile private var decoders: List<VideoDecoder>? = null

/** Starts [mode]'s decoder once as a stream does and lets it go; false when it refuses. Blocks for up to a second. */
internal fun platformDecoderTrial(mode: VideoMode): Boolean = DecoderTrial.starts(mode)

/** [platformVideoDecoders], read anew. */
internal fun readDecoders(context: Context): List<VideoDecoder> {
    MediaCodecHelper.initialize(context, GlPreferences.readPreferences(context).glRenderer)
    return VideoCodec.entries.mapNotNull { codec ->
        val info = DecoderTrial.decoder(codec) ?: return@mapNotNull null
        val caps = runCatching { info.getCapabilitiesForType(DecoderTrial.mime(codec)) }.getOrNull() ?: return@mapNotNull null
        val hdr10 = when (codec) {
            VideoCodec.AV1 -> CodecProfileLevel.AV1ProfileMain10HDR10
            VideoCodec.HEVC -> CodecProfileLevel.HEVCProfileMain10HDR10
            VideoCodec.H264 -> null
        }
        val video = caps.videoCapabilities
        LimeLog.info("Decoder limits: ${info.name} reports ${video?.supportedPerformancePoints}") // l10n-ignore
        VideoDecoder(info.name, codec, tenBit = hdr10 != null && caps.profileLevels.any { it.profile == hdr10 },
            automatic = codec != VideoCodec.HEVC || MediaCodecHelper.decoderIsWhitelistedForHevc(info),
            measuredFps = { video?.let { v -> measured(v, it) } }, covers = { video?.let { v -> covers(v, it) } })
    }
}

/** Whether a performance point holds [mode]; null when the decoder reports none (an empty list says no more than a missing one). */
private fun covers(video: VideoCapabilities, mode: VideoMode): Boolean? {
    val points = video.supportedPerformancePoints?.takeIf { it.isNotEmpty() } ?: return null
    val wanted = PerformancePoint(mode.width, mode.height, mode.fps)
    return points.any { it.covers(wanted) }
}

/** The highest frame rate the maker measured near [mode]'s size; null without a measurement or for a size the decoder does not list. */
private fun measured(video: VideoCapabilities, mode: VideoMode): Float? =
    try { video.getAchievableFrameRatesFor(mode.width, mode.height)?.upper?.toFloat() } catch (_: IllegalArgumentException) { null }
