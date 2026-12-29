package com.limelight.shell.ui

import android.app.Instrumentation
import android.opengl.GLES30
import android.os.Bundle
import android.util.Log
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.Palette
import com.limelight.shell.side.PlatformSide
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Every line of a launch's information keeps [TunnelText.CONTRAST] : 1 over the brightest pixel behind it, particles included: every tunnel,
 * side, palette and shape of screen, a whole flight long. Draws with the app's own [TunnelRenderer]; no screen and no stream is started:
 * `adb shell am instrument -w <app id>/com.limelight.shell.ui.TunnelTextInstrumentation` (`-e tunnel spiral` for one of them).
 */
class TunnelTextInstrumentation : Instrumentation() {
    private companion object {
        const val TILE = 16
        const val FALLOFF_ERROR = .03f

        /** So many tiles have to be bright enough to tell, or nothing was measured. */
        const val TILES = 200

        /** Far outside the picture: the tunnel as it is without a text. */
        val NOWHERE = TunnelText(9f, 9f, .2f, .1f)
    }

    private var only: LaunchTunnel? = null

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        only = arguments?.getString("tunnel")?.let { name -> LaunchTunnel.entries.first { it.name.equals(name, ignoreCase = true) } }
        start()
    }

    private class Shape(val name: String, val width: Int, val height: Int, val block: Rect, val title: Float = .34f)

    private val shapes = listOf(
        Shape("16:9", 1280, 720, Rect(400f, 516f, 880f, 654f)), Shape("phone", 1434, 660, Rect(560f, 392f, 872f, 544f)),
        Shape("portrait", 660, 1434, Rect(170f, 1080f, 490f, 1240f)), Shape("4:3", 1032, 774, Rect(330f, 560f, 702f, 700f)),
        Shape("16:9, two lines", 1280, 720, Rect(342f, 461f, 938f, 653f), .5f),
    )

    /** Reads the picture behind the information before it is shown. */
    private class Reader(private val shape: Shape) : TunnelProbe {
        private val width = shape.block.width.toInt()
        private val height = shape.block.height.toInt()
        private val pixels = ByteBuffer.allocateDirect(width * height * 4)
        @Volatile var brightest = -1f
        @Volatile var brightestTitle = -1f
        @Volatile var done = CountDownLatch(1)

        override fun begin() = Unit
        override fun end() {
            pixels.clear()
            GLES30.glReadPixels(shape.block.left.toInt(), shape.height - shape.block.bottom.toInt(), width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
            var most = 0f
            var title = 0f
            // GL counts its rows from below: the title is the last ones
            val lines = (width * (height * (1f - shape.title)).toInt())
            for (i in 0 until width * height) {
                val r = pixels.get(4 * i).toInt() and 255
                val g = pixels.get(4 * i + 1).toInt() and 255
                val b = pixels.get(4 * i + 2).toInt() and 255
                // Cheap first: only a pixel this bright can be the worst one
                if (r > 50 || g > 50 || b > 50) Color(r, g, b).luminance().let { if (i < lines) most = maxOf(most, it) else title = maxOf(title, it) }
            }
            brightest = most
            brightestTitle = title
        }
        override fun presented() = done.countDown()
    }

    /** The walls as they were drawn, without the particles, which dim by a law of their own: out of the renderer's own scene texture. */
    private class Walls(shape: Shape) : TunnelProbe {
        val width = max(480, (shape.width * HyperspaceConfig.RENDER_SCALE).roundToInt())
        val height = (width.toFloat() * shape.height / shape.width).roundToInt()
        private val pixels = ByteBuffer.allocateDirect(width * height * 4)
        @Volatile var picture = ByteArray(0)
        @Volatile var done = CountDownLatch(1)

        override fun begin() = Unit
        override fun end() {
            pixels.clear()
            val id = IntArray(1)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glGetIntegerv(GLES30.GL_TEXTURE_BINDING_2D, id, 0)
            val scene = id[0]
            GLES30.glGenFramebuffers(1, id, 0)
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, id[0])
            GLES30.glFramebufferTexture2D(GLES30.GL_READ_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, scene, 0)
            GLES30.glReadPixels(0, 0, width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, 0)
            GLES30.glDeleteFramebuffers(1, id, 0)
            picture = ByteArray(pixels.capacity()).also { pixels.get(it) }
        }
        override fun presented() = done.countDown()
    }

    /**
     * How far the drawn walls step back, taken back out of the picture with and without the information. Every bright pixel is held against
     * [TunnelText.behind] at its own place, whose falloff has no edge (`LaunchTunnelTest`); the middle value of each tile counts. Returns the
     * greatest difference: a step anywhere in the picture would be one.
     */
    private fun falloff(tunnel: LaunchTunnel): Float {
        val shape = shapes[0]
        val colors = PlatformSide.PC.passageColors(Appearance(), null, tunnel = true)
        val ceiling = TunnelText.ceiling(colors.text2)
        val reader = Walls(shape)
        TunnelRenderer.probe = reader
        val output = TunnelRenderer.open(tunnel, PlatformSide.PC.tunnelColours(colors), shape.width, shape.height, ceiling)
        fun picture(time: Float, place: TunnelText): ByteArray {
            reader.done = CountDownLatch(1)
            output.draw(TunnelFrame(time, time * HyperspaceTravel.speed(1f), 1f, 0f, place))
            check(reader.done.await(20, TimeUnit.SECONDS)) { "no frame of $tunnel" }
            return reader.picture
        }
        fun light(of: ByteArray, at: Int): Float {
            fun part(i: Int) = ((of[at + i].toInt() and 255) / 255f).pow(2.2f)
            return .2126f * part(0) + .7152f * part(1) + .0722f * part(2)
        }
        val place = TunnelText.of(shape.block, shape.width.toFloat(), shape.height.toFloat())
        val columns = reader.width / TILE
        val rows = reader.height / TILE
        val found = Array(rows * columns) { ArrayList<Float>() }
        for (time in listOf(2f, 3.5f, 5f, 6.5f)) {
            val shaded = picture(time, place)
            val bare = picture(time, NOWHERE)
            for (y in 0 until rows * TILE) for (x in 0 until columns * TILE) {
                val at = 4 * (y * reader.width + x)
                val before = light(bare, at)
                if (before > .12f) {
                    // GL counts its rows from below
                    val curve = place.behind((x + .5f - reader.width / 2f) / reader.height, .5f - (y + .5f) / reader.height)
                    found[y / TILE * columns + x / TILE] += ln(before / maxOf(light(shaded, at), 1e-4f)) / -ln(ceiling) - curve
                }
            }
        }
        output.release()
        val tiles = found.filter { it.size >= TILE * TILE / 4 }.map { abs(it.sorted()[it.size / 2]) }
        check(tiles.size >= TILES) { "$tunnel: only ${tiles.size} tiles are bright enough to measure the falloff" }
        return tiles.max()
    }

    override fun onStart() {
        val result = Bundle()
        val report = StringBuilder()
        var failed = 0
        try {
            val looks = PlatformSide.entries.map { it to Appearance() } + Palette.entries.map { PlatformSide.PC to Appearance(palette = it) }
            for (tunnel in LaunchTunnel.entries.filter { only == null || it == only }) {
                var worst = 100f
                var bare = 100f
                for (shape in shapes) for ((index, look) in looks.withIndex()) {
                    val (side, appearance) = look
                    val own = index < PlatformSide.entries.size
                    val colors = side.passageColors(appearance, null, tunnel = true)
                    val ink = colors.text2.luminance()
                    val titleInk = colors.text.luminance()
                    val reader = Reader(shape)
                    TunnelRenderer.probe = reader
                    val output = TunnelRenderer.open(tunnel, side.tunnelColours(colors), shape.width, shape.height, TunnelText.ceiling(colors.text2))
                    fun contrast(time: Float, place: TunnelText): Float {
                        reader.done = CountDownLatch(1)
                        output.draw(TunnelFrame(time, time * HyperspaceTravel.speed(1f), 1f, 0f, place))
                        check(reader.done.await(20, TimeUnit.SECONDS)) { "no frame of $tunnel" }
                        return minOf((ink + .05f) / (reader.brightest + .05f), (titleInk + .05f) / (reader.brightestTitle + .05f))
                    }
                    val place = TunnelText.of(shape.block, shape.width.toFloat(), shape.height.toFloat())
                    var time = .5f
                    while (time <= 6f) {
                        val now = contrast(time, place)
                        worst = minOf(worst, now)
                        if (now < TunnelText.CONTRAST) {
                            failed++
                            report.append("FAIL $tunnel ${shape.name} $side ${appearance.palette} at $time: $now\n")
                        }
                        if (own) bare = minOf(bare, contrast(time, NOWHERE))
                        time += if (own) .5f else 2.5f
                    }
                    output.release()
                }
                val off = falloff(tunnel)
                if (off > FALLOFF_ERROR) failed++
                report.append("%s: %.2f, without stepping back %.2f; the falloff is %.3f from its curve at most\n".format(Locale.ROOT, tunnel.name.lowercase(), worst, bare, off))
            }
        } catch (e: Exception) {
            failed++
            report.append("FAIL: ").append(Log.getStackTraceString(e))
        } finally {
            TunnelRenderer.probe = null
        }
        result.putString("stream", report.append(if (failed == 0) "PASS\n" else "$failed failed\n").toString())
        finish(if (failed == 0) -1 else 0, result)
    }
}
