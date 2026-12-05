// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.binding.video.AmbientSettings
import com.limelight.desktop.nativeapi.AmbientPass
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ambient mode in the Linux stream window (Android: AmbientRenderer): the bars of a fitted picture get the fill, the picture's own
 * place never does, and the copies follow Android's pace. Drawn in Skia's CPU raster, the CPU route's surfaces.
 */
class AmbientPassTest {
    private var now = 1_000L
    private val errors = mutableListOf<String>()
    private val pass = AmbientPass({ now }) { errors += it }

    /** A 16:9 picture on a 4:3 screen: 30-pixel bars above and below it. */
    private val picture = Rect.makeXYWH(0f, 30f, WIDTH.toFloat(), 180f)

    private fun frame(surface: Surface, settings: AmbientSettings, id: Long, paint: (Canvas, Rect) -> Unit, pictureRect: Rect = picture) {
        surface.canvas.clear(Color.BLACK)
        pass.draw(surface.canvas, settings, WIDTH.toFloat(), HEIGHT.toFloat(), pictureRect, id, null) { canvas, area -> paint(canvas, area); true }
    }

    private fun solid(colour: Int): (Canvas, Rect) -> Unit = { canvas, area -> Paint().use { it.color = colour; canvas.drawRect(area, it) } }

    private fun pixel(surface: Surface, x: Int, y: Int): Int = org.jetbrains.skia.Bitmap().use { bitmap ->
        bitmap.allocN32Pixels(WIDTH, HEIGHT)
        surface.readPixels(bitmap, 0, 0)
        bitmap.getColor(x, y)
    }

    @Test fun blurFillsTheBarsWithThePictureLiftedAndAtItsOpacityAndLeavesThePictureAlone() {
        Surface.makeRasterN32Premul(WIDTH, HEIGHT).use { surface ->
            frame(surface, AmbientSettings(enabled = true, opacity = 60), 1, solid(Color.RED))
            // Pure red through saturate(1.15) stays pure red, at 60 % over black
            for (y in listOf(5, 25, 215, 235)) {
                val bar = pixel(surface, 160, y)
                assertTrue("bar at $y: ${Integer.toHexString(bar)}", Color.getR(bar) in 150..156 && Color.getG(bar) < 3 && Color.getB(bar) < 3)
            }
            assertEquals("the picture's place is the picture's", Color.BLACK, pixel(surface, 160, 120))
            assertTrue(errors.isEmpty())
        }
    }

    @Test fun nothingIsDrawnWhenOffOrWithoutBars() {
        Surface.makeRasterN32Premul(WIDTH, HEIGHT).use { surface ->
            frame(surface, AmbientSettings(enabled = false), 1, solid(Color.RED))
            assertEquals(Color.BLACK, pixel(surface, 160, 5))
            // Fill and Stretch: the picture covers the screen
            frame(surface, AmbientSettings(enabled = true), 2, solid(Color.RED), Rect.makeWH(WIDTH.toFloat(), HEIGHT.toFloat()))
            assertEquals(Color.BLACK, pixel(surface, 160, 5))
        }
    }

    @Test fun glowLightsTheBarBesideABrightColourfulEdgeLeavesTheDarkEdgesBarBlackAndHoldsStillOnAPausedPicture() {
        // Green along the picture's top edge, black elsewhere but for a small grey square that moves with the frames
        var moving = 0
        val greenTop: (Canvas, Rect) -> Unit = { canvas, area ->
            Paint().use { it.color = Color.GREEN; canvas.drawRect(Rect.makeXYWH(area.left, area.top, area.width, area.height * .1f), it) }
            Paint().use { it.color = Color.makeRGB(60, 60, 60); canvas.drawRect(Rect.makeXYWH(area.left + area.width * (.2f + .02f * moving), area.top + area.height * .5f, area.width * .1f, area.height * .1f), it) }
        }
        Surface.makeRasterN32Premul(WIDTH, HEIGHT).use { surface ->
            val glow = AmbientSettings(enabled = true, style = AmbientSettings.Style.GLOW, opacity = 100)
            // The light rises with new frames (a soft attack): a second of them, 40 ms apart
            for (id in 1L..25L) {
                moving = id.toInt() % 20
                frame(surface, glow, id, greenTop)
                now += 40
            }
            assertTrue(errors.toString(), errors.isEmpty())
            val top = pixel(surface, 160, 26)
            assertTrue("top bar: ${Integer.toHexString(top)}", Color.getG(top) > 40 && Color.getR(top) < Color.getG(top) / 4 && Color.getB(top) < Color.getG(top) / 4)
            val bottom = pixel(surface, 160, 214)
            assertTrue("bottom bar: ${Integer.toHexString(bottom)}", Color.getR(bottom) < 3 && Color.getG(bottom) < 3 && Color.getB(bottom) < 3)
            // A paused game: new frames with the same picture move nothing (Glow's own time moves with changed copies only)
            val bar = IntArray(WIDTH) { pixel(surface, it, 20) }
            for (id in 26L..30L) {
                frame(surface, glow, id, greenTop)
                now += 40
            }
            assertTrue(IntArray(WIDTH) { pixel(surface, it, 20) }.contentEquals(bar))
        }
    }

    @Test fun aFrameIsCopiedOnceAndCopiesAreAtLeastAndroidsIntervalApart() {
        var copies = 0
        Surface.makeRasterN32Premul(WIDTH, HEIGHT).use { surface ->
            val on = AmbientSettings(enabled = true)
            val counting: (Canvas, Rect) -> Unit = { canvas, area -> copies++; solid(Color.BLUE)(canvas, area) }
            frame(surface, on, 1, counting)
            assertEquals(1, copies)
            // The same frame again, much later: nothing new to copy
            now += 500
            frame(surface, on, 1, counting)
            assertEquals(1, copies)
            // A new frame is copied (once), and the next one too soon after it waits until the interval has passed
            frame(surface, on, 2, counting)
            frame(surface, on, 2, counting)
            assertEquals(2, copies)
            now += 10
            frame(surface, on, 3, counting)
            assertEquals(2, copies)
            now += AmbientPass.SAMPLE_INTERVAL_MS
            frame(surface, on, 3, counting)
            assertEquals(3, copies)
            // Another style starts again at once
            frame(surface, on.copy(style = AmbientSettings.Style.GLOW), 3, counting)
            assertEquals(4, copies)
        }
        assertNull(errors.firstOrNull())
    }

    private companion object {
        const val WIDTH = 320
        const val HEIGHT = 240
    }
}
