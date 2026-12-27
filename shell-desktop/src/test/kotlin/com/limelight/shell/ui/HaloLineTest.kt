package com.limelight.shell.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertTrue

/** The glass's hairline ([haloLine]) as drawn round a circle: a clear dark line in a dark theme, only a hint of one in a light theme. */
class HaloLineTest {
    /** The largest share of the [ground]'s light the line takes, in the row through the circle's middle. */
    private fun darkening(ground: Color, halo: Color): Float {
        val scene = ImageComposeScene(100, 100, Density(1f)) {
            Box(Modifier.fillMaxSize().background(ground).padding(20.dp)) { Box(Modifier.size(60.dp).haloLine(CircleShape, 1f, halo)) }
        }
        try {
            val pixels = scene.render().peekPixels()!!
            fun green(x: Int) = ((pixels.getColor(x, 50) shr 8) and 0xff).toFloat()
            return 1f - (0 until 100).minOf(::green) / green(0)
        } finally {
            scene.close()
        }
    }

    @Test
    fun `a light theme's glass has no black sides`() {
        val share = darkening(Color(0xFFF3F6F1), GLASS_HALO_LIGHT)
        assertTrue(share in .05f..<.16f, "the line takes $share of the light")
    }

    @Test
    fun `a dark theme's glass keeps its dark hairline`() {
        val share = darkening(Color(0xFF30363C), GLASS_HALO)
        assertTrue(share > .6f, "the line takes $share of the light")
    }
}
