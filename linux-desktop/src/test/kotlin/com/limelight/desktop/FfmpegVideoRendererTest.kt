// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import com.limelight.desktop.nativeapi.WindowFramePacer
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

    @Test fun theNewestFrameWinsAndOneReplacedBeforeItWasDrawnCountsAsSkipped() {
        val renderer = FfmpegVideoRenderer("newest-test")
        try {
            renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 320, 180, 90)
            renderer.startVideo()
            assertFalse(renderer.hasUndrawnFrame)
            assertTrue(renderer.onVideoFramePresented(0, 320, 180, 1, 0, false, 1, false))
            assertTrue(renderer.hasUndrawnFrame)
            renderer.recordComposeDraw(checkNotNull(renderer.frame.value))
            assertFalse(renderer.hasUndrawnFrame)
            // Frame 3 comes before frame 2 was drawn: the next draw shows frame 3, frame 2 is never drawn
            assertTrue(renderer.onVideoFramePresented(1, 320, 180, 2, 11_111, false, 1, false))
            assertTrue(renderer.onVideoFramePresented(2, 320, 180, 3, 22_222, false, 1, false))
            assertEquals(3, renderer.frame.value?.frameNumber)
            renderer.recordComposeDraw(checkNotNull(renderer.frame.value))
            assertEquals(2L, renderer.renderCounters().composeDrawCallbacks)
            assertEquals(1L, renderer.renderCounters().skippedComposeFrames)
        } finally {
            renderer.cleanupVideo()
        }
    }

    @Test fun aPacerWaitingForAFrameWakesWhenOneArrivesAndOtherwiseAtItsDeadline() {
        val renderer = FfmpegVideoRenderer("await-test")
        try {
            renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 320, 180, 90)
            renderer.startVideo()
            val start = System.nanoTime()
            assertFalse(renderer.awaitFrame(start + 20_000_000L))
            assertTrue("the wait lasts until its deadline", System.nanoTime() - start >= 20_000_000L)
            val presenter = Thread {
                Thread.sleep(30)
                renderer.onVideoFramePresented(0, 320, 180, 1, 0, false, 1, false)
            }.apply { start() }
            val waited = System.nanoTime()
            assertTrue(renderer.awaitFrame(waited + 10_000_000_000L))
            assertTrue("the frame ends the wait, not the deadline", System.nanoTime() - waited < 5_000_000_000L)
            presenter.join()
        } finally {
            renderer.cleanupVideo()
        }
    }

    @Test fun aFrameWithoutNewVideoWaitsUntilShortlyBeforeTheEndOfTheNextRefreshOrOneRefresh() {
        val period = 11_111_111L
        val slack = WindowFramePacer.SLACK_NANOS
        // vblanks at 1 ms + k periods
        val nextVBlank = { time: Long -> 1_000_000L + ((time - 1_000_000L) / period + 1) * period }
        // A frame began at 2 ms: its refresh gets no second one, the next refresh's frame may wait until 3 ms before its end
        assertEquals(1_000_000L + 2 * period - slack, WindowFramePacer.deadline(2_000_000L, period, slack, nextVBlank))
        // A frame without video drawn at its deadline: the next one a refresh later, so an animation alone draws once a refresh
        val atDeadline = 1_000_000L + period - slack
        assertEquals(atDeadline + period, WindowFramePacer.deadline(atDeadline, period, slack, nextVBlank))
        // Without vblank times: one refresh after the last frame
        assertEquals(2_000_000L + period, WindowFramePacer.deadline(2_000_000L, period, slack) { 0L })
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

    @Test fun theLaunchArrivalPosesThePictureUntilItsEndAndThenDrawsItExactly() {
        val renderer = FfmpegVideoRenderer("arrival-test")
        renderer.gpuContext = { null }
        try {
            renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 32, 16, 60)
            renderer.startVideo()
            assertTrue(renderer.onVideoFramePresented(0, 32, 16, 1, 0, false, 1, true))
            val frame = checkNotNull(renderer.frame.value)
            val slot = frame.picture as Yuv420Slot
            // Black left half, white right half (full range, neutral chroma)
            slot.luma.erase(Color.makeRGB(0, 0, 0))
            slot.luma.erase(Color.makeRGB(255, 255, 255), org.jetbrains.skia.IRect.makeXYWH(16, 0, 16, 16))
            slot.cb.erase(Color.makeRGB(128, 128, 128))
            slot.cr.erase(Color.makeRGB(128, 128, 128))
            fun draw(): IntArray = Surface.makeRasterN32Premul(32, 16).use { surface ->
                assertTrue(renderer.drawFrame(surface.canvas, frame, Rect.makeWH(32f, 16f)))
                surface.makeImageSnapshot().use { image ->
                    org.jetbrains.skia.Bitmap().use { bitmap ->
                        bitmap.allocN32Pixels(32, 16)
                        image.readPixels(bitmap)
                        IntArray(32) { Color.getG(bitmap.getColor(it, 8)) }
                    }
                }
            }
            val plain = draw()
            assertFalse(renderer.arrival.ready)
            // Early in the settle: zoomed and blurred, the edge between the halves is soft
            renderer.arrival.setProgress(.72f)
            val posed = draw()
            assertTrue(renderer.arrival.ready)
            assertFalse(renderer.arrival.complete)
            assertTrue("a sharp edge: ${plain.toList()}", plain[14] < 10 && plain[17] > 245)
            assertTrue("the arrival softens the edge: ${posed.toList()}", posed[14] in 20..235 || posed[17] in 20..235)
            // The end: the exact picture, and the arrival is complete; later progress does not restart it
            renderer.arrival.setProgress(1f)
            assertArrayEquals(plain, draw())
            assertTrue(renderer.arrival.complete)
            renderer.arrival.setProgress(.8f)
            assertFalse(renderer.arrival.active)
        } finally {
            renderer.arrival.release()
            renderer.cleanupVideo()
        }
    }

    @Test fun aLaunchArrivalTheLoaderGivesUpOnStopsAndTheBlurMatchesTheMipLevelsBox() {
        val renderer = FfmpegVideoRenderer("arrival-error-test")
        renderer.arrival.setProgress(.6f)
        assertTrue(renderer.arrival.active)
        renderer.arrival.reportError("timed out")
        assertFalse(renderer.arrival.active)
        assertFalse(renderer.arrival.ready)
        assertEquals(0f, com.limelight.desktop.nativeapi.LaunchArrivalPass.blurSigma(0f), 0f)
        // Android's full blur, mip level log2(21): a box of 21 source pixels adds the variance of a Gaussian of about 6 pixels
        assertEquals(6.06f, com.limelight.desktop.nativeapi.LaunchArrivalPass.blurSigma(20f), .01f)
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

    /**
     * An HDR stream's launch runs in the DELOS window over its SDR pictures (DELOS-linux#7): a picture written into the renderer's slot
     * is the frame drawn next, in its RGBA colours and only its own part of the larger slot, it lets the loader open onto the stream,
     * and none is taken once the video stopped.
     */
    @Test fun anHdrStreamsSdrPictureIsTheFrameTheWindowDrawsUntilTheVideoStops() {
        val renderer = FfmpegVideoRenderer("sdr-picture-test")
        renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H265, 3840, 2160, 60)
        renderer.startVideo()
        try {
            // A 40 × 20 picture in a 64 × 32 slot, written as the presenter writes it (RGBA bytes): red left, green right; the rest
            // of the slot (blue) is never drawn
            assertTrue(renderer.publishSdrPicture(64, 32) { address, rowBytes ->
                val info = org.jetbrains.skia.ImageInfo(64, 32, org.jetbrains.skia.ColorType.RGBA_8888, org.jetbrains.skia.ColorAlphaType.OPAQUE)
                org.jetbrains.skia.Pixmap.make(info, address, rowBytes).use { pixels ->
                    pixels.erase(Color.makeRGB(0, 0, 255))
                    pixels.erase(Color.makeRGB(255, 0, 0), org.jetbrains.skia.IRect.makeXYWH(0, 0, 20, 20))
                    pixels.erase(Color.makeRGB(0, 255, 0), org.jetbrains.skia.IRect.makeXYWH(20, 0, 20, 20))
                }
                intArrayOf(40, 20)
            })
            val frame = checkNotNull(renderer.frame.value)
            assertEquals(40, frame.width)
            assertEquals(20, frame.height)
            assertFalse(renderer.hasDrawnFrame)
            Surface.makeRasterN32Premul(40, 20).use { surface ->
                assertTrue(renderer.drawFrame(surface.canvas, frame, Rect.makeWH(40f, 20f)))
                renderer.recordComposeDraw(frame)
                surface.makeImageSnapshot().use { image ->
                    org.jetbrains.skia.Bitmap().use { bitmap ->
                        bitmap.allocN32Pixels(40, 20)
                        image.readPixels(bitmap)
                        assertEquals(Color.makeRGB(255, 0, 0), bitmap.getColor(5, 10))
                        assertEquals(Color.makeRGB(0, 255, 0), bitmap.getColor(34, 10))
                        assertEquals("the slot beyond the picture is not drawn", Color.makeRGB(0, 255, 0), bitmap.getColor(39, 19))
                    }
                }
            }
            assertTrue("the loader may open onto the stream", renderer.hasDrawnFrame)
            renderer.stopVideo()
            assertFalse(renderer.publishSdrPicture(64, 32) { _, _ -> intArrayOf(40, 20) })
        } finally {
            renderer.cleanupVideo()
        }
    }
}
