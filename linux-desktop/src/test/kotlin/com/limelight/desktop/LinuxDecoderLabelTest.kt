// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.linuxDecoderLabel
import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import org.junit.Assert.*
import org.junit.Test

class LinuxDecoderLabelTest {
    @Test fun theOverlayShowsTheActiveBackendRatherThanTheRequest() {
        assertEquals("FFmpeg/VAAPI", linuxDecoderLabel("ffmpeg=hevc requested=auto active=vaapi device=/dev/dri/renderD128 hardware-frames=60"))
        assertEquals("FFmpeg/CPU", linuxDecoderLabel("requested=auto active=software fallback=decode-error-vaapi"))
        assertEquals("FFmpeg/init", linuxDecoderLabel("requested=auto active=hardware-initialized awaiting-hardware-frame api=vaapi"))
        assertEquals("unavailable", linuxDecoderLabel("unavailable"))
    }
    @Test fun olderNativeStatisticsPreserveUnknownFieldsAndNewCountersKeepNanoseconds() {
        val older = NativeMoonlightConnection.VideoStats.of(LongArray(11))
        assertEquals(-1L, older.decodeQueueNanos)
        assertEquals(-1L, older.decodeWorkNanos)
        assertEquals(-1L, older.outputFrames)
        val fields = LongArray(14)
        fields[11] = 6_000_000_000L; fields[12] = 60_000_000L; fields[13] = 60
        val current = NativeMoonlightConnection.VideoStats.of(fields)
        assertEquals(6_000_000_000L, current.decodeQueueNanos)
        assertEquals(60_000_000L, current.decodeWorkNanos)
        assertEquals(60L, current.outputFrames)
    }
    @Test fun shorteningTheOverlayDoesNotDiscardTheStatusUsedForRouteDetection() {
        val renderer = com.limelight.desktop.nativeapi.FfmpegVideoRenderer("status-contract")
        val hardware = "ffmpeg=hevc requested=auto active=vaapi device=/dev/dri/renderD128 hardware-frames=1"
        renderer.onDecoderStatus(hardware)
        assertEquals(hardware, renderer.decoderStatus.value)
        assertEquals(com.limelight.desktop.nativeapi.VideoPath.HARDWARE_PLANES,
            com.limelight.desktop.nativeapi.VideoPaths.pathOf(false, renderer.decoderStatus.value)?.first)
        assertEquals("FFmpeg/VAAPI", linuxDecoderLabel(renderer.decoderStatus.value))
        renderer.onDecoderStatus("ffmpeg=hevc requested=auto active=software fallback=decode-error-vaapi")
        assertEquals(com.limelight.desktop.nativeapi.VideoPath.SOFTWARE_PLANES,
            com.limelight.desktop.nativeapi.VideoPaths.pathOf(false, renderer.decoderStatus.value)?.first)
        assertEquals("FFmpeg/CPU", linuxDecoderLabel(renderer.decoderStatus.value))
    }
}
