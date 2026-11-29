// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.awt.EventQueue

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
        repeat(8) { session ->
            val renderer = FfmpegVideoRenderer("renderer-lifecycle-test-$session")
            val surfaces = renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 320, 180, 60)
            assertEquals(4, surfaces.size)
            assertEquals(3, surfaces.take(3).toSet().size)
            renderer.startVideo()
            repeat(12) { frameNumber ->
                assertTrue(renderer.onVideoFramePresented(frameNumber % 3, 320, 180, frameNumber, frameNumber * 16_667L, false, 1))
                renderer.recordComposeDraw(checkNotNull(renderer.frame.value))
            }
            assertEquals(12L, renderer.renderCounters().delivered)
            assertEquals(12L, renderer.renderCounters().composeDrawCallbacks)
            renderer.stopVideo()
            assertFalse(renderer.onVideoFramePresented(0, 320, 180, 99, 0, false, 1))
            renderer.cleanupVideo()
            assertEquals(null, renderer.frame.value)
            EventQueue.invokeAndWait { }
            EventQueue.invokeAndWait { }
            assertEquals(0, renderer.renderCounters().retainedNativeBuffers)
        }
    }

    @Test fun keepsBitmapMemoryAliveUntilComposeDetachesAndSkiaQueueDrains() {
        val renderer = FfmpegVideoRenderer("bitmap-ownership-test")
        renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 320, 180, 60)
        renderer.attachComposeSurface()
        renderer.startVideo()
        assertTrue(renderer.onVideoFramePresented(0, 320, 180, 1, 16_667, false, 1))
        val drawing = checkNotNull(renderer.frame.value)
        renderer.beginComposeDraw(drawing)
        renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 640, 360, 60)
        assertEquals(6, renderer.renderCounters().retainedNativeBuffers)

        renderer.stopVideo()
        renderer.cleanupVideo()
        assertEquals("Compose still owns displayable images", 6, renderer.renderCounters().retainedNativeBuffers)
        renderer.detachComposeSurface()
        assertEquals("Release must be deferred past the current draw queue", 6, renderer.renderCounters().retainedNativeBuffers)
        renderer.endComposeDraw(drawing)
        EventQueue.invokeAndWait { }
        EventQueue.invokeAndWait { }
        assertEquals(0, renderer.renderCounters().retainedNativeBuffers)
        assertEquals(0, renderer.renderCounters().composeSurfaceAttachments)
    }
}
