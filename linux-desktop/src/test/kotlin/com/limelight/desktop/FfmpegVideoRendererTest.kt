// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FfmpegVideoRendererTest {
    @Test fun allocatesTripleSkiaSurfacesAndTracksAspectRatioResolutionChanges() {
        val renderer = FfmpegVideoRenderer()
        try {
            val original = renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 1280, 720, 60)
            assertEquals(4, original.size)
            assertTrue(original.take(3).all { it != 0L })
            assertEquals(1280L * 4, original[3])
            assertEquals(original.toList(), renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 1280, 720, 60).toList())

            renderer.startVideo()
            renderer.onVideoFramePresented(2, 1280, 720, 42, 1_234_567, false, 1)
            assertEquals(1280, renderer.frame.value?.width)
            assertEquals(720, renderer.frame.value?.height)
            assertEquals(42, renderer.frame.value?.frameNumber)
            assertFalse(renderer.initAudio(0, 0, 0, 0, 0, 0, byteArrayOf()))

            val resized = renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 1920, 1080, 60)
            assertNotEquals(original[0], resized[0])
            assertEquals(1920L * 4, resized[3])
            assertEquals(null, renderer.frame.value)
        } finally {
            renderer.cleanupVideo()
        }
    }
}
