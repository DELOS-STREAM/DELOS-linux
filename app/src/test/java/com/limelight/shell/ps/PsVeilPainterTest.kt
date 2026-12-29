package com.limelight.shell.ps

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The light PlayStation background before Android 13, which has no shader for it: the picture made of gradients, a mesh and strokes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PsVeilPainterTest {
    private val width = 960
    private val height = 540

    private fun picture(seconds: Float): (Int, Int) -> Triple<Int, Int, Int> {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val size = Size(width.toFloat(), height.toFloat())
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(android.graphics.Canvas(bitmap)), size) {
            PsVeilPainter.draw(this, size.width, size.height, 1f, seconds)
        }
        return { x, y -> bitmap.getPixel(x, y).let { Triple(it shr 16 and 0xFF, it shr 8 and 0xFF, it and 0xFF) } }
    }

    /** Where line [i] runs, as the shader's `curve` has it. */
    private fun line(x: Int, i: Int, t: Float): Int {
        val speed = .16f + i * .07f
        return (height * (.58f + i * .16f) + sin(x * .0052f + t * speed + i * 2.1f) * 52f + sin(x * .011f - t * speed * 1.4f) * 16f).toInt()
    }

    @Test fun `the first line is blue and the second gold, wherever they stand`() {
        for (seconds in listOf(0f, 7f, 40f)) {
            val at = picture(seconds)
            for (x in 300..660 step 40) {
                // Where the two lines cross, the second covers the first
                if (abs(line(x, 0, seconds) - line(x, 1, seconds)) < 12) continue
                fun near(i: Int, test: (Triple<Int, Int, Int>) -> Boolean) = (-3..3).any { test(at(x, line(x, i, seconds) + it)) }
                assertTrue("blue at $x after $seconds s", near(0) { (r, g, b) -> b > g + 30 && g > r + 30 })
                assertTrue("gold at $x after $seconds s", near(1) { (r, g, b) -> r > g + 15 && g > b + 40 })
            }
        }
    }

    @Test fun `the rest of the picture is the pale blue ground`() {
        val at = picture(0f)
        for (x in 0 until width step 60) for (y in 0..200 step 40) at(x, y).let { (r, g, b) -> assertTrue("$x $y: $r $g $b", b >= g && g >= r && r > 150) }
    }
}
