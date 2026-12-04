// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import com.limelight.desktop.nativeapi.Yuv420Slot
import com.limelight.desktop.nativeapi.YuvColour
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.jetbrains.skia.Color
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.junit.Test
import java.awt.EventQueue

class FfmpegVideoRendererTest {
    @Test fun allocatesYuv420SlotsAndTracksAspectRatioResolutionChanges() {
        val renderer = FfmpegVideoRenderer()
        try {
            val original = renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 1280, 720, 60)
            assertEquals(3 * FfmpegVideoRenderer.FRAME_SLOTS + 2, original.size)
            assertTrue(original.take(3 * FfmpegVideoRenderer.FRAME_SLOTS).all { it != 0L })
            assertEquals(1280L, original[12])
            assertEquals(640L, original[13])
            assertEquals(original.toList(), renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 1280, 720, 60).toList())

            renderer.startVideo()
            assertTrue(renderer.onVideoFramePresented(2, 1280, 720, 42, 1_234_567, false, 1, false))
            assertEquals(1280, renderer.frame.value?.width)
            assertEquals(720, renderer.frame.value?.height)
            assertEquals(42, renderer.frame.value?.frameNumber)
            val resized = renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 1919, 1080, 60)
            assertNotEquals(original[0], resized[0])
            assertEquals(1919L, resized[12])
            assertEquals("an odd width still holds its last chroma sample", 960L, resized[13])
            assertEquals(null, renderer.frame.value)
        } finally {
            renderer.cleanupVideo()
        }
    }

    @Test fun repeatedlyStartsPresentsDrawsAndCleansUpWithoutAcceptingLateFrames() {
        repeat(8) { session ->
            val renderer = FfmpegVideoRenderer("renderer-lifecycle-test-$session")
            val surfaces = renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 320, 180, 60)
            assertEquals(FfmpegVideoRenderer.FRAME_SLOTS, surfaces.take(FfmpegVideoRenderer.FRAME_SLOTS).toSet().size)
            renderer.startVideo()
            repeat(12) { frameNumber ->
                assertTrue(renderer.onVideoFramePresented(frameNumber % FfmpegVideoRenderer.FRAME_SLOTS, 320, 180, frameNumber, frameNumber * 16_667L, false, 1, false))
                renderer.recordComposeDraw(checkNotNull(renderer.frame.value))
            }
            assertEquals(12L, renderer.renderCounters().delivered)
            assertEquals(12L, renderer.renderCounters().composeDrawCallbacks)
            renderer.stopVideo()
            assertFalse(renderer.onVideoFramePresented(0, 320, 180, 99, 0, false, 1, false))
            renderer.cleanupVideo()
            assertEquals(null, renderer.frame.value)
            EventQueue.invokeAndWait { }
            EventQueue.invokeAndWait { }
            assertEquals(0, renderer.renderCounters().retainedNativeBuffers)
        }
    }

    @Test fun aFrameArrivingBeforeTheShownOneIsDrawnWaitsOneRefreshAndTheOldestGivesWayToAThird() {
        val renderer = FfmpegVideoRenderer("hold-test")
        try {
            renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 320, 180, 90)
            renderer.startVideo()
            assertTrue(renderer.onVideoFramePresented(0, 320, 180, 1, 0, false, 1, false))
            // Frame 2 comes before the refresh drew frame 1: frame 1 is still drawn, frame 2 at the next refresh
            assertTrue(renderer.onVideoFramePresented(1, 320, 180, 2, 11_111, false, 1, false))
            assertEquals(1, renderer.frame.value?.frameNumber)
            renderer.recordComposeDraw(checkNotNull(renderer.frame.value))
            assertEquals(2, renderer.frame.value?.frameNumber)
            // Frames 3 and 4 both come before frame 2 is drawn: 2 goes, 3 shows next and 4 waits
            assertTrue(renderer.onVideoFramePresented(2, 320, 180, 3, 22_222, false, 1, false))
            assertTrue(renderer.onVideoFramePresented(3, 320, 180, 4, 33_333, false, 1, false))
            assertEquals(3, renderer.frame.value?.frameNumber)
            renderer.recordComposeDraw(checkNotNull(renderer.frame.value))
            assertEquals(4, renderer.frame.value?.frameNumber)
            renderer.recordComposeDraw(checkNotNull(renderer.frame.value))
            assertEquals(3L, renderer.renderCounters().composeDrawCallbacks)
            assertEquals(1L, renderer.renderCounters().skippedComposeFrames)
        } finally {
            renderer.cleanupVideo()
        }
    }

    @Test fun framesQueuedAtEveryRefreshForHalfASecondLoseTheOlderOne() {
        val renderer = FfmpegVideoRenderer("pacer-drop-test")
        try {
            // 4 fps: half a second is two refreshes
            renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 320, 180, 4)
            renderer.startVideo()
            fun present(number: Int) = assertTrue(renderer.onVideoFramePresented(number % FfmpegVideoRenderer.FRAME_SLOTS, 320, 180, number, 0, false, 1, false))
            fun refresh() = checkNotNull(renderer.frameForRefresh()).also { renderer.recordComposeDraw(it) }.frameNumber
            present(1)
            present(2)
            assertEquals(1, refresh())
            present(3)
            assertEquals(2, refresh())
            present(4)
            // Two frames waited at both refreshes of the last half second: frame 3 goes, frame 4 is drawn now
            assertEquals(4, refresh())
            assertEquals(1L, renderer.renderCounters().skippedComposeFrames)
            present(5)
            assertEquals(5, refresh())
        } finally {
            renderer.cleanupVideo()
        }
    }

    @Test fun yuvColourFollowsThePicturesMatrixAndRange() {
        fun rgb(colorSpace: Int, fullRange: Boolean, y: Int, cb: Int, cr: Int): FloatArray {
            val m = YuvColour.matrix(colorSpace, fullRange)
            val yuv = floatArrayOf(y / 255f, cb / 255f, cr / 255f)
            return FloatArray(3) { row -> (0..2).sumOf { (m[row * 3 + it] * yuv[it]).toDouble() }.toFloat() + m[9 + row] }
        }
        // Limited BT.709: white, black and red as an encoder writes them
        assertArrayEquals(floatArrayOf(1f, 1f, 1f), rgb(1, false, 235, 128, 128), 0.005f)
        assertArrayEquals(floatArrayOf(0f, 0f, 0f), rgb(1, false, 16, 128, 128), 0.005f)
        assertArrayEquals(floatArrayOf(1f, 0f, 0f), rgb(1, false, 63, 102, 240), 0.01f)
        // Full-range BT.601 (JPEG) red, and BT.2020's own weights
        assertArrayEquals(floatArrayOf(1f, 0f, 0f), rgb(0, true, 76, 85, 255), 0.01f)
        assertArrayEquals(floatArrayOf(1f, 0f, 0f), rgb(2, false, 74, 97, 240), 0.01f)
    }

    @Test fun drawsAFramesPlanesInThePicturesColour() {
        val renderer = FfmpegVideoRenderer("draw-test")
        try {
            renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 16, 8, 60)
            renderer.startVideo()
            assertTrue(renderer.onVideoFramePresented(1, 16, 8, 1, 0, false, 1, false))
            val frame = checkNotNull(renderer.frame.value)
            val slot = frame.picture as Yuv420Slot
            // Limited BT.709 red, as the decoder leaves it in the slot
            slot.luma.erase(Color.makeRGB(63, 63, 63))
            slot.cb.erase(Color.makeRGB(102, 102, 102))
            slot.cr.erase(Color.makeRGB(240, 240, 240))
            Surface.makeRasterN32Premul(32, 16).use { surface ->
                assertTrue(renderer.drawFrame(surface.canvas, frame, Rect.makeWH(32f, 16f)))
                val pixel = surface.makeImageSnapshot().use { image ->
                    org.jetbrains.skia.Bitmap().use { bitmap ->
                        bitmap.allocN32Pixels(32, 16)
                        image.readPixels(bitmap)
                        bitmap.getColor(16, 8)
                    }
                }
                assertTrue("red: ${Integer.toHexString(pixel)}", Color.getR(pixel) > 245 && Color.getG(pixel) < 10 && Color.getB(pixel) < 10)
            }
        } finally {
            renderer.cleanupVideo()
        }
    }

    @Test fun keepsBitmapMemoryAliveUntilComposeDetachesAndSkiaQueueDrains() {
        val renderer = FfmpegVideoRenderer("bitmap-ownership-test")
        renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 320, 180, 60)
        renderer.attachComposeSurface()
        renderer.startVideo()
        assertTrue(renderer.onVideoFramePresented(0, 320, 180, 1, 16_667, false, 1, false))
        val drawing = checkNotNull(renderer.frame.value)
        renderer.beginComposeDraw(drawing)
        renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 640, 360, 60)
        assertEquals(2 * FfmpegVideoRenderer.FRAME_SLOTS, renderer.renderCounters().retainedNativeBuffers)

        renderer.stopVideo()
        renderer.cleanupVideo()
        assertEquals("Compose still owns displayable images", 2 * FfmpegVideoRenderer.FRAME_SLOTS, renderer.renderCounters().retainedNativeBuffers)
        renderer.detachComposeSurface()
        assertEquals("Release must be deferred past the current draw queue", 2 * FfmpegVideoRenderer.FRAME_SLOTS, renderer.renderCounters().retainedNativeBuffers)
        renderer.endComposeDraw(drawing)
        EventQueue.invokeAndWait { }
        EventQueue.invokeAndWait { }
        assertEquals(0, renderer.renderCounters().retainedNativeBuffers)
        assertEquals(0, renderer.renderCounters().composeSurfaceAttachments)
    }
}
