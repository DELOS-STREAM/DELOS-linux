// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import com.limelight.desktop.nativeapi.Yuv420Slot
import com.limelight.shell.platform.StreamRect
import org.jetbrains.skia.Color
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class StreamScreenshotTest {
    @Test fun anHdrScreenshotIsToneMappedToAnOpaqueSdrPictureWithItsColoursInPlace() {
        // Two PQ pixels: bright red (BT.2020) and black
        val pq = ShortArray(8)
        pq[0] = 0xB000.toShort(); pq[3] = 0xFFFF.toShort(); pq[7] = 0xFFFF.toShort()
        val bitmap = StreamScreenshot.toneMapped(pq, 2, 1)
        val red = bitmap.getColor(0, 0)
        assertEquals(0xFF, Color.getA(red))
        assertTrue(Color.getR(red) > 200 && Color.getG(red) < 40 && Color.getB(red) < 40, "red stays red: ${Integer.toHexString(red)}")
        assertEquals(Color.BLACK, bitmap.getColor(1, 0))
    }

    @Test fun thePictureGoesToTheDelosFolderOfTheXdgPicturesDirectory() {
        val home = Files.createTempDirectory("delos-home").toFile()
        val config = File(home, "config").apply { mkdirs() }
        // No user-dirs.dirs: ~/Pictures
        assertEquals(File(home, "Pictures/DELOS"), StreamScreenshot.picturesDirectory(mapOf("XDG_CONFIG_HOME" to config.path), home.path))
        // The user's own pictures directory, with $HOME in it as xdg-user-dirs writes it
        File(config, "user-dirs.dirs").writeText("# comment\nXDG_DESKTOP_DIR=\"\$HOME/Desktop\"\nXDG_PICTURES_DIR=\"\$HOME/Obrázky\"\n")
        assertEquals(File(home, "Obrázky/DELOS"), StreamScreenshot.picturesDirectory(mapOf("XDG_CONFIG_HOME" to config.path), home.path))
        // A pictures directory set to the home itself is unset
        File(config, "user-dirs.dirs").writeText("XDG_PICTURES_DIR=\"\$HOME/\"\n")
        assertEquals(File(home, "Pictures/DELOS"), StreamScreenshot.picturesDirectory(mapOf("XDG_CONFIG_HOME" to config.path), home.path))
    }

    @Test fun theNextDrawnPictureIsSavedAsAPngAndHandedToTheEffect() {
        val renderer = FfmpegVideoRenderer("screenshot-test")
        renderer.gpuContext = { null }
        val folder = Files.createTempDirectory("delos-shots").toFile()
        try {
            renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 64, 36, 60)
            renderer.startVideo()
            assertTrue(renderer.onVideoFramePresented(0, 64, 36, 1, 0, false, 1, true))
            val frame = checkNotNull(renderer.frame.value)
            val slot = frame.picture as Yuv420Slot
            slot.luma.erase(Color.makeRGB(255, 255, 255))
            slot.cb.erase(Color.makeRGB(128, 128, 128))
            slot.cr.erase(Color.makeRGB(128, 128, 128))

            val done = CountDownLatch(2)
            var where: StreamRect? = null
            var saved: Boolean? = null
            val before = renderer.copyRequested.value
            StreamScreenshot.capture(renderer, { _, rect -> where = rect; done.countDown() }, { saved = it; done.countDown() },
                directory = { folder }, nowMs = { 1234L })
            assertTrue(renderer.copyRequested.value != before, "the video's layer is asked to draw again")
            // The window's next draw: the video letterboxed in a 128 × 100 window
            Surface.makeRasterN32Premul(128, 100).use { assertTrue(renderer.drawFrame(it.canvas, frame, Rect.makeXYWH(0f, 14f, 128f, 72f))) }
            assertTrue(done.await(5, TimeUnit.SECONDS))

            assertEquals(true, saved)
            assertEquals(listOf(0, 14, 128, 86), where!!.let { listOf(it.left, it.top, it.right, it.bottom) })
            val png = File(folder, "DELOS_1234.png")
            assertEquals(listOf("DELOS_1234.png"), folder.list()!!.toList(), "no partial file is left")
            Image.makeFromEncoded(png.readBytes()).use { image ->
                // The stream's own size, not the window's
                assertEquals(64 to 36, image.width to image.height)
                val pixels = org.jetbrains.skia.Bitmap().apply { allocN32Pixels(64, 36) }
                assertTrue(image.readPixels(pixels))
                assertEquals(Color.WHITE, pixels.getColor(10, 10))
            }
        } finally {
            renderer.cleanupVideo()
        }
    }

    @Test fun withoutAPictureTheScreenshotFails() {
        val renderer = FfmpegVideoRenderer("screenshot-none")
        var saved: Boolean? = null
        StreamScreenshot.capture(renderer, { _, _ -> error("no picture") }, { saved = it }, directory = { error("nothing is saved") })
        assertEquals(false, saved)
        assertFalse(renderer.copyRequested.value != 0)
        assertNotNull(saved)
    }
}
