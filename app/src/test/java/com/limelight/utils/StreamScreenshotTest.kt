package com.limelight.utils

import android.os.Looper
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.math.pow

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StreamScreenshotTest {
    private fun gray(code: Float, pq: Boolean = true) = ScreenshotPixels.argb(code, code, code, pq) and 255
    private fun pq(nits: Double): Float {
        val light = (nits / 10000).pow(.1593017578125)
        return ((.8359375 + 18.8515625 * light) / (1 + 18.6875 * light)).pow(78.84375).toFloat()
    }

    @Test fun `PQ black stays black and reference white leaves highlight headroom`() {
        assertEquals(0xff000000.toInt(), ScreenshotPixels.argb(0f, 0f, 0f, true))
        val reference = gray(pq(203.0))
        assertTrue(reference in 185..195)
        assertTrue(reference < gray(pq(1000.0)))
        assertTrue(reference <= gray(1f, false))
        assertEquals(255, gray(pq(1000.0)))
    }

    @Test fun `the complete PQ gray ramp is monotonic and neutral`() {
        var previous = -1
        for (i in 0..4095) {
            val color = ScreenshotPixels.argb(i / 4095f, i / 4095f, i / 4095f, true)
            val red = color ushr 16 and 255
            val green = color ushr 8 and 255
            val blue = color and 255
            assertTrue("PQ step $i", blue >= previous)
            assertTrue(kotlin.math.abs(red - green) <= 1)
            assertTrue(kotlin.math.abs(green - blue) <= 1)
            assertEquals(255, color ushr 24)
            previous = blue
        }
    }

    @Test fun `SDR channel bytes stay unchanged instead of receiving PQ or gamma twice`() {
        for (i in 0..255) {
            val r = i / 255f
            val g = (255 - i) / 255f
            assertEquals((0xff000000.toInt() or (i shl 16) or ((255 - i) shl 8) or 64),
                ScreenshotPixels.argb(r, g, 64 / 255f, false))
        }
    }

    @Test fun `a frame read back from the video stage comes out upright and tone-mapped like a window copy`() {
        // A 2 x 2 frame as GL reads it, the bottom row first: bottom red and green, top blue and PQ reference white
        val white = pq(203.0)
        val gl = floatArrayOf(
            1f, 0f, 0f, 1f, 0f, 1f, 0f, 1f,
            0f, 0f, 1f, 1f, white, white, white, 1f,
        )
        val sdr = StreamScreenshot.stageArgb(java.nio.FloatBuffer.wrap(gl), 2, 2, pq = false)
        assertArrayEquals(intArrayOf(0xff0000ff.toInt(), ScreenshotPixels.argb(white, white, white, false), 0xffff0000.toInt(), 0xff00ff00.toInt()), sdr)
        // An HDR stream's PQ code values get the same tone mapping as the window copy (an HDR stream's sharpen or upscaler layer)
        val hdr = StreamScreenshot.stageArgb(java.nio.FloatBuffer.wrap(gl), 2, 2, pq = true)
        assertEquals(ScreenshotPixels.argb(white, white, white, true), hdr[1])
        assertEquals(ScreenshotPixels.argb(1f, 0f, 0f, true), hdr[2])
    }

    @Test fun `a picture larger than the memory left is a failed screenshot and not the end of the stream`() {
        val results = java.util.concurrent.CopyOnWriteArrayList<Boolean>()
        fun take(picture: StreamScreenshot.StagePicture?) {
            val before = results.size
            StreamScreenshot.captureStage(ApplicationProvider.getApplicationContext(), { it.accept(picture) }, true, null) { results += it }
            val until = System.nanoTime() + 20_000_000_000L
            while (results.size == before && System.nanoTime() < until) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5) }
        }
        take(StreamScreenshot.StagePicture(java.nio.FloatBuffer.allocate(0), 60_000, 30_000))
        assertEquals(listOf(false), results)
        // The next one is taken again
        take(null)
        assertEquals(listOf(false, false), results)
    }

    @Test fun `PNG metadata uses the DELOS pictures folder and stays pending until published`() {
        val values = screenshotValues(1_234_567_890L)
        assertEquals("DELOS_1234567890.png", values.getAsString(MediaStore.Images.Media.DISPLAY_NAME))
        assertEquals("image/png", values.getAsString(MediaStore.Images.Media.MIME_TYPE))
        assertEquals("Pictures/DELOS", values.getAsString(MediaStore.Images.Media.RELATIVE_PATH))
        assertEquals(1, values.getAsInteger(MediaStore.Images.Media.IS_PENDING))
        assertNotEquals(values.getAsString(MediaStore.Images.Media.DISPLAY_NAME),
            screenshotValues(1_234_567_891L).getAsString(MediaStore.Images.Media.DISPLAY_NAME))
    }
}
