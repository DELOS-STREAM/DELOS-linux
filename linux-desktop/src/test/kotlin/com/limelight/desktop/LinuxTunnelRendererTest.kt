// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.LaunchArrivalPass
import com.limelight.desktop.nativeapi.LinuxTunnelRenderer
import com.limelight.desktop.nativeapi.NativeVideoFrames
import com.limelight.shell.settings.Appearance
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.LaunchTunnel
import com.limelight.shell.ui.SystemHues
import com.limelight.shell.ui.TunnelFrame
import com.limelight.shell.ui.TunnelPicture
import com.limelight.shell.ui.TunnelText
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * The launch tunnels in the kind of OpenGL the window draws with: every scene compiles there, fills the screen, moves and gives way to the
 * stream. `DELOS_SCENE_DIR=<folder>` keeps the pictures.
 */
class LinuxTunnelRendererTest {
    private var context: DirectContext? = null
    private lateinit var surface: Surface
    private val renderer = LinuxTunnelRenderer({ context })

    @Before fun openGl() {
        assumeTrue(System.getProperty("os.name") == "Linux" && NativeVideoFrames.makeOffscreenGlCurrent())
        context = DirectContext.makeGL()
        // RGBA: Mesa's software GL takes no BGRA target
        surface = Surface.makeRenderTarget(context!!, false, ImageInfo(WIDTH, HEIGHT, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
    }

    @After fun closeGl() {
        val gl = context ?: return
        surface.close()
        gl.close()
        NativeVideoFrames.releaseOffscreenGl()
    }

    /** One frame over magenta, as the stream's picture lies below it. */
    private fun draw(picture: TunnelPicture, frame: TunnelFrame): Bitmap {
        surface.canvas.clear(Color.MAGENTA)
        assertTrue("${picture.tunnel} is drawn", renderer.draw(surface.canvas, picture, frame, WIDTH, HEIGHT))
        surface.flushAndSubmit(true)
        return Bitmap().apply {
            allocPixels(ImageInfo(WIDTH, HEIGHT, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
            assertTrue(surface.readPixels(this, 0, 0))
        }
    }

    private fun Bitmap.light(): Double {
        var sum = 0L
        for (y in 0 until HEIGHT step 4) for (x in 0 until WIDTH step 4) getColor(x, y).let { sum += Color.getR(it) + Color.getG(it) + Color.getB(it) }
        return sum / 3.0 / (WIDTH / 4 * (HEIGHT / 4))
    }

    private fun Bitmap.differs(other: Bitmap): Double {
        var count = 0
        for (y in 0 until HEIGHT step 4) for (x in 0 until WIDTH step 4) if (getColor(x, y) != other.getColor(x, y)) count++
        return count.toDouble() / (WIDTH / 4 * (HEIGHT / 4))
    }

    private fun keep(name: String, picture: Bitmap) {
        val folder = System.getenv("DELOS_SCENE_DIR") ?: return
        File(folder).mkdirs()
        Image.makeFromBitmap(picture).use { File(folder, "$name.png").writeBytes(it.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
    }

    @Test fun everyTunnelFillsTheScreenMovesAndOpensOntoTheStream() {
        for (side in PlatformSide.entries) for (tunnel in LaunchTunnel.entries) {
            val colours = side.tunnelColours(side.passageColors(Appearance(), null))
            val picture = TunnelPicture(tunnel, colours, CEILING)
            val name = "tunnel-${side.name.lowercase()}-${tunnel.name.lowercase()}"
            val flying = draw(picture, TunnelFrame(6f, 9f, .5f, 0f))
            keep(name, flying)
            assertTrue("$name shines: ${flying.light()}", flying.light() in 4.0..160.0)
            assertFalse("nothing of what lies below shows before the exit", (0 until WIDTH step 8).any { flying.getColor(it, HEIGHT / 3) == Color.MAGENTA })
            draw(picture, TunnelFrame(6.05f, 9.1f, .5f, 0f)).use { later -> assertTrue("$name moves", later.differs(flying) > .3) }
            draw(picture, TunnelFrame(8f, 12f, 1f, .85f)).use { opening ->
                keep("$name-exit", opening)
                assertEquals("$name opens in the middle first", Color.MAGENTA, opening.getColor(WIDTH / 2, HEIGHT / 2))
                assertTrue("and last at the edge", opening.getColor(2, 2) != Color.MAGENTA)
            }
            flying.close()
            renderer.release(picture)
        }
    }

    /** A window behind another one is drawn about once a second: that says nothing about the computer. */
    @Test fun aWindowThatIsNotInFrontIsNotJudged() {
        val colours = PlatformSide.PC.tunnelColours(PlatformSide.PC.passageColors(Appearance(), null))
        for (front in listOf(false, true)) {
            var now = 1L
            val judged = LinuxTunnelRenderer({ context }, inFront = { front }, refreshHz = { 60 }, nanoTime = { now })
            val picture = TunnelPicture(LaunchTunnel.GATES, colours, CEILING)
            repeat(16) {
                assertTrue(judged.draw(surface.canvas, picture, TunnelFrame(6f, 9f, .5f, 0f), WIDTH, HEIGHT))
                now += 1_000_000_000L
            }
            assertEquals("in front: $front", front, picture.calm)
            judged.release(picture)
        }
    }

    /** The stream's picture as the loader has it at [opening]: through the arrival, under the tunnel. */
    private fun arrive(game: Image, opening: Float, picture: TunnelPicture?): Bitmap {
        val arrival = LaunchArrivalPass { error(it) }
        arrival.setProgress(opening)
        surface.canvas.clear(Color.BLACK)
        val whole = Rect.makeWH(WIDTH.toFloat(), HEIGHT.toFloat())
        fun plain(canvas: org.jetbrains.skia.Canvas, area: Rect): Boolean { canvas.drawImageRect(game, area); return true }
        // In CPU memory: Mesa's software GL takes no BGRA target
        Surface.makeRasterN32Premul(WIDTH, HEIGHT).use { stream ->
            if (arrival.active) assertTrue(arrival.draw(stream.canvas, WIDTH, HEIGHT, whole, null, ::plain)) else plain(stream.canvas, whole)
            stream.makeImageSnapshot().use { surface.canvas.drawImage(it, 0f, 0f) }
        }
        if (picture != null) assertTrue(renderer.draw(surface.canvas, picture, TunnelFrame(8f, 12f, 1f, opening), WIDTH, HEIGHT))
        surface.flushAndSubmit(true)
        return Bitmap().apply {
            allocPixels(ImageInfo(WIDTH, HEIGHT, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
            assertTrue(surface.readPixels(this, 0, 0))
            arrival.release()
        }
    }

    /** The share of the picture's points where red and blue lie apart: the grey picture has none of its own. */
    private fun Bitmap.fringes(): Double {
        var count = 0
        for (y in 0 until HEIGHT step 2) for (x in 0 until WIDTH step 2) getColor(x, y).let { if (kotlin.math.abs(Color.getR(it) - Color.getB(it)) > 24) count++ }
        return count.toDouble() / (WIDTH / 2 * (HEIGHT / 2))
    }

    /** The wobble, the blur and the colour fringes play from the hole's beginning until it is whole. */
    @Test fun theStreamArrivesWithItsWobbleAndColourFringes() {
        val side = PlatformSide.PC
        val picture = TunnelPicture(LaunchTunnel.GATES, side.tunnelColours(side.passageColors(Appearance(), null)), CEILING)
        // Grey bars and lines, wide enough to outlast the blur: every shift, blur and fringe shows on them
        val grey = Surface.makeRasterN32Premul(WIDTH, HEIGHT).use { target ->
            target.canvas.clear(Color.WHITE)
            org.jetbrains.skia.Paint().use { ink ->
                for (x in 0 until WIDTH step 96) target.canvas.drawRect(Rect.makeXYWH(x.toFloat(), 0f, 48f, HEIGHT.toFloat()), ink)
                for (y in 0 until HEIGHT step 40) target.canvas.drawRect(Rect.makeXYWH(0f, y.toFloat(), WIDTH.toFloat(), 3f), ink)
            }
            target.makeImageSnapshot()
        }
        val photo = File("../docs/readme/dashboard.webp").takeIf { it.isFile }?.let { Image.makeFromEncoded(it.readBytes()) }
        val plain = arrive(grey, 1f, null)
        assertEquals(0.0, plain.fringes(), 0.0)
        for (opening in listOf(.4f, .5f, .6f, .7f, .8f, .9f)) {
            val posed = arrive(grey, opening, null)
            val name = "arrival-${(opening * 100).toInt()}"
            assertTrue("$name moves the picture: ${posed.differs(plain)}", posed.differs(plain) > .05)
            // They grow with the hole and are nearly gone at its end
            if (opening > .45f && opening < .85f) assertTrue("$name has colour fringes: ${posed.fringes()}", posed.fringes() > .05)
            keep("$name-lines", arrive(grey, opening, picture))
            photo?.let { keep(name, arrive(it, opening, picture)) }
        }
        renderer.release(picture)
    }

    /** Skia shrinks a picture for a wide blur in OpenGL: magnified again it must not show squares, so it is as smooth as the one made in full. */
    @Test fun theArrivalsWidestBlurHasNoSquaresInOpenGl() {
        val sigma = LaunchArrivalPass.blurSigma(com.limelight.binding.video.LaunchArrival.MAX_BLUR_SOURCE_PIXELS)
        fun blurred(target: Surface): Bitmap {
            target.canvas.clear(Color.BLACK)
            org.jetbrains.skia.Paint().use { paint ->
                org.jetbrains.skia.ImageFilter.makeBlur(sigma, sigma, org.jetbrains.skia.FilterTileMode.CLAMP, null, null).use { blur ->
                    paint.imageFilter = blur
                    target.canvas.saveLayer(null, paint)
                }
            }
            org.jetbrains.skia.Paint().use { ink ->
                ink.color = Color.WHITE
                target.canvas.drawRect(Rect.makeXYWH(200f, 100f, 377f, 251f), ink)
                for (i in 0 until 12) target.canvas.drawRect(Rect.makeXYWH(700f + i * 41, 120f + i * 37, 9f, 9f), ink)
            }
            target.canvas.restore()
            target.flushAndSubmit(true)
            return Bitmap().apply {
                allocPixels(ImageInfo(WIDTH, HEIGHT, ColorType.RGBA_8888, ColorAlphaType.PREMUL))
                assertTrue(target.readPixels(this, 0, 0))
            }
        }
        val gl = blurred(surface)
        keep("arrival-blur-gl", gl)
        // A square's edge is a kink: the slope changes at once. A Gaussian's changes by at most 255 / (sigma² · 4) a pixel, and rounding adds 2
        var kink = 0
        for (y in 1 until HEIGHT - 1) for (x in 1 until WIDTH - 1) {
            fun at(dx: Int, dy: Int) = Color.getR(gl.getColor(x + dx, y + dy))
            kink = maxOf(kink, kotlin.math.abs(at(-1, 0) - 2 * at(0, 0) + at(1, 0)), kotlin.math.abs(at(0, -1) - 2 * at(0, 0) + at(0, 1)))
        }
        gl.close()
        assertTrue("kink $kink", kink <= 255 / (4 * sigma * sigma) + 2.5f)
    }

    @Test fun aWindowWithoutGlIsToldSo() {
        val gl = context
        context = null
        assertFalse(renderer.draw(surface.canvas, TunnelPicture(LaunchTunnel.GATES, PlatformSide.PC.tunnelColours(PlatformSide.PC.passageColors(Appearance(), null)), CEILING), TunnelFrame(1f, 1f, 0f, 0f), WIDTH, HEIGHT))
        context = gl
    }

    private companion object {
        const val WIDTH = 1280
        const val HEIGHT = 720
        val CEILING = TunnelText.ceiling(androidx.compose.ui.graphics.Color.White)
    }
}
