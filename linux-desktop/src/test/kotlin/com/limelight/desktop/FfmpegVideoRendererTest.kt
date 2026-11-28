// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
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
            assertTrue(renderer.onVideoFramePresented(2, 1280, 720, 42, 1_234_567, false, 1))
            assertEquals(1280, renderer.frame.value?.width)
            assertEquals(720, renderer.frame.value?.height)
            assertEquals(42, renderer.frame.value?.frameNumber)
            val resized = renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 1920, 1080, 60)
            assertNotEquals(original[0], resized[0])
            assertEquals(1920L * 4, resized[3])
            assertEquals(null, renderer.frame.value)
        } finally {
            renderer.cleanupVideo()
        }
    }

    @Test fun repeatedlyStartsPresentsDrawsAndCleansUpWithoutAcceptingLateFrames() {
        val renderer = FfmpegVideoRenderer("renderer-lifecycle-test")
        repeat(8) { session ->
            val surfaces = renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 320, 180, 60)
            assertEquals(4, surfaces.size)
            assertEquals(3, surfaces.take(3).toSet().size)
            renderer.startVideo()
            repeat(12) { frameNumber ->
                assertTrue(renderer.onVideoFramePresented(frameNumber % 3, 320, 180, frameNumber, frameNumber * 16_667L, false, 1))
                renderer.recordComposeDraw(checkNotNull(renderer.frame.value))
            }
            assertEquals((session + 1) * 12L, renderer.renderCounters().delivered)
            assertEquals((session + 1) * 12L, renderer.renderCounters().composeDrawn)
            renderer.stopVideo()
            assertFalse(renderer.onVideoFramePresented(0, 320, 180, 99, 0, false, 1))
            renderer.cleanupVideo()
            assertEquals(null, renderer.frame.value)
        }
    }
}
