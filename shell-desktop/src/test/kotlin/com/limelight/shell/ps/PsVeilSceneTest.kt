package com.limelight.shell.ps

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.Density
import com.limelight.shell.ui.TvLook
import org.jetbrains.skia.Image
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The PlayStation side's light background is the approved prototype's, and still where nothing may move. */
class PsVeilSceneTest {
    /** The prototype's picture at one moment, as its page drew it (`ps-veil-prototype.txt`). */
    private class Moment(val seconds: Float, val colours: List<Int>)

    private val moments = checkNotNull(javaClass.getResource("/ps-veil-prototype.txt")).readText().lines()
        .filter { it.isNotEmpty() && !it.startsWith("#") }.map { line -> line.split(' ').let { p -> Moment(p[0].toFloat(), p.drop(1).map { it.toInt(16) }) } }

    @AfterTest fun fullLook() { TvLook.on = false }

    private fun scene(content: @Composable () -> Unit) = ImageComposeScene(1920, 1080, Density(1f), content = content)

    private fun Image.points(): List<Int> = peekPixels()!!.let { pixels -> List(32 * 18) { i -> pixels.getColor(32 + i % 32 * 60, 32 + i / 32 * 60) and 0xFFFFFF } }

    private fun difference(a: List<Int>, b: List<Int>): Double =
        a.zip(b).sumOf { (x, y) -> listOf(16, 8, 0).sumOf { abs((x shr it and 0xFF) - (y shr it and 0xFF)) } } / 3.0 / a.size

    private fun assertPrototype(moment: Moment, found: List<Int>) {
        val visible = moment.colours.zip(found).count { (x, y) -> listOf(16, 8, 0).any { abs((x shr it and 0xFF) - (y shr it and 0xFF)) > 3 } }
        assertTrue(difference(moment.colours, found) < .6 && visible <= 5, "${moment.seconds} s: mean ${difference(moment.colours, found)}, $visible points visibly off")
    }

    @Test
    fun `the program draws the prototype's picture`() {
        assertEquals(3, moments.size)
        for (moment in moments) {
            val scene = scene { Canvas(Modifier.fillMaxSize()) { scale(2f, 2f, Offset.Zero) { PsVeilPainter.draw(this, 960f, 540f, 2f, moment.seconds) } } }
            val image = scene.render(0)
            System.getenv("PS_VEIL_DIR")?.let { java.io.File(it, "app-${moment.seconds}.png").writeBytes(image.encodeToData()!!.bytes) }
            assertPrototype(moment, image.points())
            scene.close()
        }
    }

    /** [frames] of the background, a second apart; the first ones give its dust the time to be made. */
    private fun ImageComposeScene.frames(vararg seconds: Long): List<List<Int>> = seconds.map { s ->
        var image = render(s * 1_000_000_000)
        repeat(3) { image = render(s * 1_000_000_000 + it * 40_000_000L) }
        image.points()
    }

    @Test
    fun `a TV and reduced motion show one still picture without the dust`() {
        for (tv in listOf(true, false)) {
            TvLook.on = tv
            val scene = scene { PlayStationBackground(dark = false, reducedMotion = !tv) }
            val (first, later) = scene.frames(1, 30)
            assertEquals(first, later, "tv=$tv")
            assertPrototype(moments.first { it.seconds == 0f }, first)
            scene.close()
        }
    }

    @Test
    fun `the old picture fades out over the new one when the theme changes`() {
        TvLook.on = false
        var dark by mutableStateOf(true)
        val scene = scene { PlayStationBackground(dark = dark, reducedMotion = true) }
        fun light(at: Long) = scene.render(at * 1_000_000).points().sumOf { it shr 8 and 0xFF } / (32 * 18)
        light(0)
        val before = light(100)
        dark = false
        // The frame that learns of the change still shows the old picture, then it gets lighter step by step
        val steps = listOf(116L, 132L, 300L, 450L, 600L, 900L).map(::light)
        scene.close()
        assertTrue(before < 40, "dark: $before")
        assertTrue(steps.first() < 60, "no jump: $steps")
        assertTrue(steps.zipWithNext().all { (a, b) -> b >= a }, "no flash: $steps")
        assertTrue(steps.last() > 215, "light: $steps")
    }
}
