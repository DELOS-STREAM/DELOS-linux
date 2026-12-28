package com.limelight.binding.video

import android.content.Context
import com.limelight.LimeLog
import com.limelight.R
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.PreferenceConfiguration.FormatOption
import com.limelight.shell.settings.DecoderLimits
import com.limelight.shell.settings.DecoderLimitsStore
import com.limelight.shell.settings.VideoChoice
import com.limelight.shell.settings.VideoCodec
import com.limelight.shell.settings.VideoMode
import com.limelight.shell.settings.VideoRequest
import com.limelight.shell.settings.label

/**
 * Starts a stream in a video mode this device decodes ([DecoderLimits]): what the settings ask for and the decoder cannot run is
 * lowered in [config], which belongs to this stream only; the saved settings stay. Before the start by what is known
 * ([atStart]), and in the start when the decoder refuses all the same ([afterRefusal]). [codecs]: what the host can send.
 */
class DecoderFallback @JvmOverloads constructor(
    private val context: Context, private val config: PreferenceConfiguration, private val codecs: Set<VideoCodec>,
    private val store: DecoderLimitsStore = DecoderLimitsStore(context),
) {
    /** Refusals of this start: kept once a lower mode started, which shows that the decoder was not merely taken by something else. */
    private val refused = ArrayList<VideoMode>()
    private var restart = false

    /** Lowers [config] to a mode not known to fail; the toast's text when it did, else null. */
    fun atStart(): String? {
        if (config.videoFormat == FormatOption.PYROWAVE && PyroWaveRenderer.isAvailable()) return null
        return store.limits().closest(request(config.enableHdr, codecs))?.let(::use)
    }

    /**
     * The decoder refused the stream's negotiated [format], whose size is the stream's own. [offered] are the formats the host had to
     * choose from and [hdr] whether this stream may use HDR. Lowers [config]; the toast's text, or null when there is nothing to try.
     */
    fun afterRefusal(format: Int, offered: Int, hdr: Boolean): String? {
        val codec = codec(format) ?: return null
        refused += mode(codec, format, config.width, config.height)
        if (refused.size > MOST_STEPS) return null
        // The host takes the best codec it has of those offered, so it has none of the better ones
        val missing = codecs.filter { it < codec && offered and mask(it) != 0 }.toSet()
        var limits = store.limits()
        for (mode in refused.dropLast(1)) limits = limits.without(mode)
        val choice = limits.afterRefusal(request(hdr, codecs - missing), refused.last()) ?: return null
        restart = true
        return use(choice)
    }

    /** True once after each [afterRefusal] that found a lower mode: the connection starts again with it. */
    fun takeRestart(): Boolean = restart.also { restart = false }

    /** The stream runs in [format] at [width] x [height]: what the decoder started and what it refused before is worth keeping. */
    fun onStarted(format: Int, width: Int, height: Int) {
        val codec = codec(format) ?: return
        refused.forEach { store.record(it, started = false) }
        refused.clear()
        store.record(mode(codec, format, width, height), started = true)
    }

    private fun request(hdr: Boolean, allowed: Set<VideoCodec>) = VideoRequest(when (config.videoFormat) {
        FormatOption.FORCE_AV1 -> VideoCodec.AV1
        FormatOption.FORCE_HEVC -> VideoCodec.HEVC
        FormatOption.FORCE_H264 -> VideoCodec.H264
        else -> null
    }?.takeIf { it in allowed } ?: allowed.singleOrNull(), hdr, config.width, config.height, config.fps, allowed)

    private fun mode(codec: VideoCodec, format: Int, width: Int, height: Int) =
        VideoMode.of(codec, format and MoonBridge.VIDEO_FORMAT_MASK_10BIT != 0, width, height, config.fps)

    private fun use(choice: VideoChoice): String {
        config.width = choice.width
        config.height = choice.height
        config.fps = choice.fps
        config.enableHdr = choice.hdr
        config.videoFormat = when (choice.codec) {
            VideoCodec.AV1 -> FormatOption.FORCE_AV1
            VideoCodec.HEVC -> FormatOption.FORCE_HEVC
            VideoCodec.H264 -> FormatOption.FORCE_H264
        }
        LimeLog.info("The decoder cannot run the settings' video mode; streaming ${choice.label()}") // l10n-ignore
        return context.getString(R.string.stream_decoder_lowered, choice.label())
    }

    companion object {
        /** A start that keeps failing ends in the result screen: something else is wrong then. */
        private const val MOST_STEPS = 3

        /** What a PC can send. */
        @JvmField val PC: Set<VideoCodec> = VideoCodec.entries.toSet()

        private fun mask(codec: VideoCodec) = when (codec) {
            VideoCodec.AV1 -> MoonBridge.VIDEO_FORMAT_MASK_AV1
            VideoCodec.HEVC -> MoonBridge.VIDEO_FORMAT_MASK_H265
            VideoCodec.H264 -> MoonBridge.VIDEO_FORMAT_MASK_H264
        }

        private fun codec(format: Int): VideoCodec? = VideoCodec.entries.firstOrNull { format and mask(it) != 0 }

        /** The formats [renderer] decodes, offered to the host: 10-bit ones only for an HDR stream. H.264 always is. */
        @JvmStatic fun formats(renderer: MediaCodecDecoderRenderer, hdr: Boolean): Int {
            var formats = MoonBridge.VIDEO_FORMAT_H264
            if (renderer.isHevcSupported) {
                formats = formats or MoonBridge.VIDEO_FORMAT_H265
                if (hdr && renderer.isHevcMain10Hdr10Supported) formats = formats or MoonBridge.VIDEO_FORMAT_H265_MAIN10
            }
            if (renderer.isAv1Supported) {
                formats = formats or MoonBridge.VIDEO_FORMAT_AV1_MAIN8
                if (hdr && renderer.isAv1Main10Supported) formats = formats or MoonBridge.VIDEO_FORMAT_AV1_MAIN10
            }
            return formats
        }
    }
}
