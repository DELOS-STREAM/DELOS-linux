package com.limelight.shell.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import com.limelight.shell.settings.Appearance
import com.limelight.shell.side.PlatformSide
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** A circle's name and state have the same roles and strengths on every side, in both themes, as they are drawn. */
class CircleLabelHierarchyTest {
    /** The strongest pixel of a label with a [name] and a [meta] (either may be empty): the letters' colour at their full cover. */
    private fun ink(colors: DelosColors, name: String, meta: String?, lit: Float): Color {
        val scene = ImageComposeScene(400, 160, Density(1f)) {
            CompositionLocalProvider(LocalDelosColors provides colors, LocalStage provides StageMetrics(dpPerPx = 1f)) {
                CircleItemText(name, meta, null, big = true, fixed = 220f, beside = false) { lit }
            }
        }
        val map = try { scene.render().toComposeImageBitmap().toPixelMap() } finally { scene.close() }
        var best = Color.Transparent
        for (y in 0 until map.height) for (x in 0 until map.width) if (map[x, y].alpha > best.alpha) best = map[x, y]
        return best
    }

    private fun assertInk(what: String, expected: Color, alpha: Float, actual: Color) {
        assertTrue(abs(actual.alpha - alpha) < .03f, "$what: strength ${actual.alpha}, not $alpha")
        for ((a, b) in listOf(expected.red to actual.red, expected.green to actual.green, expected.blue to actual.blue)) assertTrue(abs(a - b) < .03f, "$what: $actual, not $expected")
    }

    @Test
    fun `the same roles on every side`() {
        for (side in PlatformSide.entries) for (dark in listOf(true, false)) {
            val colors = side.colors(Appearance(dark = dark), null)
            val name = "$side dark=$dark"
            assertInk("$name, focused name", colors.text, 1f, ink(colors, "HHHH", null, 1f))
            assertInk("$name, other name", colors.text, .55f, ink(colors, "HHHH", null, 0f))
            for (lit in listOf(0f, 1f)) assertInk("$name, state", colors.text3, 1f, ink(colors, "", "HHHH", lit))
        }
    }
}
