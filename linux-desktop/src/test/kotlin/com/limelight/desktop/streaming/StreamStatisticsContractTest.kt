// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.shell.StreamLoader
import com.limelight.shell.StreamStats
import com.limelight.shell.StreamMeasurements
import com.limelight.shell.platform.ShellText
import org.junit.Assert.*
import org.junit.Test

class StreamStatisticsContractTest {
    @Test fun tunnelUsesTheRequestBeforeNegotiationAndTheActualRangeAfterwards() {
        val prefs = PreferenceConfiguration().apply { enableHdr = true; fps = 60f }
        val text = ShellText("en")
        fun line(format: Int) = StreamLoader.parameters(text, prefs, format, 1920, 1080)
        assertTrue(line(0).endsWith("HDR"))
        assertTrue(line(MoonBridge.VIDEO_FORMAT_H264).endsWith("SDR"))
        assertTrue(line(MoonBridge.VIDEO_FORMAT_H265_MAIN10).endsWith("HDR"))
        prefs.enableHdr = false
        assertTrue(line(0).endsWith("SDR"))
        assertTrue(line(MoonBridge.VIDEO_FORMAT_H265_MAIN10).endsWith("HDR"))
    }

    @Test fun totalLatencyNeedsClientCompletionAndAddsHalfRttAndHostProcessing() {
        val stats = StreamStats(1920, 1080, 60f, 60f, 60f, "HEVC", false, "vaapi", null,
            0f, 8, 1, 2f, 0f, -1f, -1f, 3f, -1f)
        assertNull(stats.totalLatencyMs)
        fun measurement(complete: Float) = StreamMeasurements(60f, 2f, 1f, 1f, complete, -1f, -1f, -1f, 60f)
        stats.measurements = measurement(-1f)
        assertNull(stats.totalLatencyMs)
        stats.measurements = measurement(10f)
        assertEquals(17f, stats.totalLatencyMs!!, 0.001f)
        stats.measurements = measurement(0f)
        assertEquals(7f, stats.totalLatencyMs!!, 0.001f)
    }
}
