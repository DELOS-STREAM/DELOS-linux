// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.nativeapi.LinuxTunnelRenderer
import com.limelight.desktop.nativeapi.NativeVideoFrames
import com.limelight.shell.settings.Appearance
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.LaunchTunnel
import com.limelight.shell.ui.SystemHues
import com.limelight.shell.ui.TunnelFrame
import com.limelight.shell.ui.TunnelPicture
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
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
            val picture = TunnelPicture(tunnel, colours)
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

    @Test fun aWindowWithoutGlIsToldSo() {
        val gl = context
        context = null
        assertFalse(renderer.draw(surface.canvas, TunnelPicture(LaunchTunnel.GATES, PlatformSide.PC.tunnelColours(PlatformSide.PC.passageColors(Appearance(), null))), TunnelFrame(1f, 1f, 0f, 0f), WIDTH, HEIGHT))
        context = gl
    }

    private companion object {
        const val WIDTH = 1280
        const val HEIGHT = 720
    }
}
