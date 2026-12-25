// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.limelight.shell.settings.BackgroundKind
import com.limelight.shell.ui.BackgroundShaderSources
import com.limelight.shell.ui.BackgroundShaders
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Nebula and Bokeh, whose shaders run at half the size here ([BackgroundShaders]), look as at full size: same place, same light. */
@OptIn(InternalComposeUiApi::class)
class HalfSizeBackgroundTest {
    init { registerSkikoComposeImplementation() }

    private val one = Color(1f, .2f, .3f)
    private val two = Color(.2f, 1f, .3f)
    private val three = Color(.3f, .2f, 1f)

    /** What [draw] draws in the backgrounds' 960 × 540 units on black, at 1440 × 810 pixels. */
    private fun picture(draw: DrawScope.() -> Unit): IntArray {
        val image = ImageBitmap(1440, 810)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(image), Size(1440f, 810f)) {
            drawRect(Color.Black)
            scale(1.5f, 1.5f, pivot = Offset.Zero) { draw() }
        }
        return image.toPixelMap().buffer
    }

    private fun DrawScope.fullSize(kind: BackgroundKind) {
        val shader = RuntimeShaderBuilder(RuntimeEffect.makeForShader(BackgroundShaderSources.PRELUDE + BackgroundShaderSources.SOURCES.getValue(kind)))
        shader.uniform("res", 960f, 540f)
        shader.uniform("t", 14f)
        for ((name, c) in listOf("c1" to one, "c2" to two, "c3" to three)) shader.uniform(name, c.red, c.green, c.blue)
        shader.uniform("glow", .62f)
        shader.uniform("dark", 1f)
        drawRect(ShaderBrush(shader.makeShader().asComposeShader()), size = Size(960f, 540f), blendMode = BlendMode.Plus)
    }

    @Test fun theyLookAsAtFullSize() {
        for (kind in listOf(BackgroundKind.NEBULA, BackgroundKind.BOKEH)) {
            val full = picture { fullSize(kind) }
            val shown = picture { assertTrue("$kind", BackgroundShaders.draw(this, kind, 960f, 540f, 14f, one, two, three, .62f, BlendMode.Plus)) }
            assertTrue("$kind lights the picture", full.any { it and 0xFFFFFF != 0 })
            val apart = full.indices.maxOf { i -> (0..16 step 8).maxOf { abs((full[i] shr it and 0xFF) - (shown[i] shr it and 0xFF)) } }
            assertTrue("$kind is $apart levels apart", apart <= 10)
        }
    }
}
