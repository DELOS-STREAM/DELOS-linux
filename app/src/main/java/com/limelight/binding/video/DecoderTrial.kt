package com.limelight.binding.video

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.view.Surface
import com.limelight.LimeLog
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.shell.settings.VideoCodec
import com.limelight.shell.settings.VideoMode

/** A real trial of a video mode: the decoder a stream would pick is created, configured, started and released, without a frame. */
internal object DecoderTrial {
    fun mime(codec: VideoCodec): String = when (codec) {
        VideoCodec.AV1 -> "video/av01"
        VideoCodec.HEVC -> "video/hevc"
        VideoCodec.H264 -> "video/avc"
    }

    /** The decoder a stream picks for [codec] ([MediaCodecDecoderRenderer]), or null. */
    fun decoder(codec: VideoCodec): MediaCodecInfo? = if (codec == VideoCodec.H264) MediaCodecDecoderRenderer.findAvcDecoder()
        else MediaCodecHelper.findProbableSafeDecoder(mime(codec), -1)

    /** Whether the decoder starts [mode] with any of the formats a stream tries, in the stream's order. */
    fun starts(mode: VideoMode): Boolean {
        val info = decoder(mode.codec) ?: return false
        val mime = mime(mode.codec)
        val adaptive = MediaCodecHelper.decoderSupportsAdaptivePlayback(info, mime)
        // Not attached to a GL context: it only has to be a valid output, no picture is ever taken from it
        val texture = SurfaceTexture(false)
        val surface = Surface(texture)
        try {
            var tryNumber = 0
            while (true) {
                val format = StreamMediaFormat.create(mime, mode.width, mode.height, mode.fps, adaptive, false, mode.tenBit, MoonBridge.COLORSPACE_REC_709)
                val another = MediaCodecHelper.setDecoderLowLatencyOptions(format, info, false, tryNumber++)
                val refusal = startOnce(info.name, format, surface)
                LimeLog.info("Decoder trial: ${info.name} ${mode.key()}, try $tryNumber: ${refusal ?: "started"}") // l10n-ignore
                if (refusal == null) return true
                if (!another) return false
            }
        } finally {
            surface.release()
            texture.release()
        }
    }

    /** Null when the decoder started, else why not. The exceptions are those MediaCodecDecoderRenderer takes for a refusal. */
    private fun startOnce(name: String, format: android.media.MediaFormat, surface: Surface): Exception? {
        var codec: MediaCodec? = null
        return try {
            codec = MediaCodec.createByCodecName(name)
            codec.configure(format, surface, null, 0)
            codec.start()
            null
        } catch (e: IllegalArgumentException) {
            e
        } catch (e: IllegalStateException) {
            e
        } catch (e: java.io.IOException) {
            e
        } finally {
            codec?.release()
        }
    }
}
