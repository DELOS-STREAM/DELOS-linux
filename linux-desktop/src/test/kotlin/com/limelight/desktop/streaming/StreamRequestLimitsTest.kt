// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.R
import com.limelight.desktop.protocol.LinuxStreamRequest
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.PreferenceConfiguration.FormatOption
import com.limelight.shell.settings.AspectRatios
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** What Settings offers reaches the PC as chosen, as on Android; only what this computer cannot decode is refused, before the launch. */
class StreamRequestLimitsTest {
    private fun preferences(change: PreferenceConfiguration.() -> Unit) = PreferenceConfiguration().apply {
        width = 1920; height = 1080; fps = 60f; bitrate = 20_000; resolutionScaleFactor = 100
        change()
    }

    private fun request(metered: Boolean = false, change: PreferenceConfiguration.() -> Unit) =
        NativeStream.streamRequest(preferences(change), attachedPads = 0, metered = metered, outputChannels = 2)

    @Test fun everyResolutionOfEveryAspectRatioStarts() {
        for (size in AspectRatios.resolutions(AspectRatios.ALL, 7680, 2160)) {
            val (w, h) = size.split('x').map(String::toInt)
            val request = request { width = w; height = h }
            assertEquals(size, "${request.width}x${request.height}")
            assertNull(NativeStream.unsupportedSize(preferences { width = w; height = h }), size)
        }
    }

    @Test fun fastScreensAndWarpAreNotCapped() {
        for (rate in listOf(24, 90, 120, 144, 240, 280, 360, 540)) {
            // PreferenceConfiguration's framePacingWarpFactor: none, Warp Drive, Warp 2
            for ((warp, factor) in listOf(0 to 1, 2 to 2, 4 to 4)) {
                val request = request { fps = rate.toFloat(); framePacingWarpFactor = warp }
                assertEquals(rate to rate * factor, request.framesPerSecond to request.streamFramesPerSecond, "$rate FPS, warp $warp")
            }
        }
    }

    /** A quarter of a low bitrate is what a metered network gets, and a typed bitrate may be above the slider's end. */
    @Test fun lowMeteredAndHighTypedBitratesStart() {
        assertEquals(500, request(metered = true) { bitrate = 2_000; meteredBitrate = 500 }.bitrateKbps)
        assertEquals(1_500_000, request { bitrate = 1_500_000 }.bitrateKbps)
    }

    /** NvConnection.java:316-319: above 4096 pixels H.264 alone cannot be decoded; HEVC, AV1 and PyroWave can. */
    @Test fun aboveFourKNeedsMoreThanH264() {
        val wide = PreferenceConfiguration().apply { width = 5120; height = 1440 }
        for (format in FormatOption.entries) {
            wide.videoFormat = format
            assertEquals(if (format == FormatOption.FORCE_H264) R.string.conn_above_4k_device else null, NativeStream.unsupportedSize(wide), "$format")
        }
        assertNull(NativeStream.unsupportedSize(PreferenceConfiguration().apply { width = 3840; height = 2160; videoFormat = FormatOption.FORCE_H264 }))
    }

    @Test fun aSizeNoDecoderTakesIsRefused() {
        assertEquals(R.string.stream_result_decoder, NativeStream.unsupportedSize(PreferenceConfiguration().apply { width = 10240; height = 4320 }))
        assertFailsWith<IllegalArgumentException> { LinuxStreamRequest(width = 10240, height = 4320) }
    }

    /** DelosStreamActivity.java:775: the PC keeps its virtual controller only with multi-controller off. */
    @Test fun theVirtualControllerIsKeptOnlyWithMultiControllerOff() {
        assertEquals(false, request { multiController = true }.persistController)
        assertEquals(true, request { multiController = false }.persistController)
    }
}
