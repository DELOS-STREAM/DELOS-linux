package com.limelight.shell.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The glass's hairline ([haloLine]) as drawn: Apple's measured line at its share of the glass, fainter where it is under a pixel, nothing at the top and bottom. */
class HaloLineTest {
    /** The light the line takes of the [ground], as shares, at each pixel of the 100 x 100 scene round a [width] x 60 shape. */
    private fun darkening(ground: Color, halo: Color, shape: Shape = CircleShape, width: Int = 60, density: Float = 1f): (Int, Int) -> Float {
        val scene = ImageComposeScene((40 + width), 100, Density(density)) {
            Box(Modifier.fillMaxSize().background(ground).padding((20 / density).dp)) { Box(Modifier.fillMaxSize().haloLine(shape, 1f, halo)) }
        }
        try {
            val pixels = scene.render().peekPixels()!!
            val shares = Array(40 + width) { x -> FloatArray(100) { y -> 1f - ((pixels.getColor(x, y) shr 8) and 0xff) / (ground.green * 255f) } }
            return { x, y -> shares[x][y] }
        } finally {
            scene.close()
        }
    }

    private fun side(ground: Long, halo: Color) = darkening(Color(ground), halo).let { at -> (0 until 100).maxOf { at(it, 50) } }

    @Test
    fun `each ground's glass has the hairline's share of its darkness`() {
        for ((share, range) in mapOf(
            side(0xFF30363C, GLASS_HALO) to .33f..<.52f,
            side(0xFF808080, GLASS_HALO_MEDIA) to .25f..<.4f,
            side(0xFFF3F6F1, GLASS_HALO_LIGHT) to .04f..<.1f,
        )) assertTrue(share in range, "the line takes $share of the light, not $range")
    }

    @Test
    fun `it is a line of two pixels at most`() {
        val at = darkening(Color(0xFF30363C), GLASS_HALO)
        assertEquals(emptyList(), (0 until 18).filter { at(it, 50) > .02f })
    }

    @Test
    fun `the top and bottom are clear at every width`() {
        val shape = RoundedCornerShape(20f)
        val at = darkening(Color(0xFF30363C), GLASS_HALO, shape, width = 600)
        assertTrue(at(19, 50) > .33f && at(620, 50) > .33f, "the straight sides have the line")
        for (x in 36 until 604) for (y in listOf(18, 19, 80, 81)) assertTrue(at(x, y) < .02f, "$x, $y: ${at(x, y)}")
    }

    @Test
    fun `a coarse screen's thinner line is as much lighter`() {
        val coarse = darkening(Color(0xFF30363C), GLASS_HALO, density = .5f)
        assertTrue((0 until 100).maxOf { coarse(it, 50) } < .3f)
    }

    @Test
    fun `a card's sides keep the line beside its caret`() {
        val card = object : CaretShape {
            override fun body(size: Size) = CaretBody(24f, size.width, 4f)
            override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
                Outline.Generic(cardCaretPath(CaretSide.Left, 24f, 0f, size.width - 24f, size.height, 4f, 30f, .5f))
        }
        val at = darkening(Color(0xFF30363C), GLASS_HALO, card, width = 300)
        // Under the caret's base, on the body's straight side
        assertTrue((41..43).maxOf { at(it, 72) } > .33f, "the side with the caret")
        assertTrue((318..322).maxOf { at(it, 50) } > .33f, "the side without the caret")
    }
}
