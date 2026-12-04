package com.limelight.shell.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The shell fades its layers with CompositingStrategy.ModulateAlpha: the game overview's backdrop and page, the dashboard's hero,
 * menus, toasts. On the desktop renderer that strategy must fade as Android's does. Compose Multiplatform 1.12.2 baked the alpha
 * into the layer's recording and drew child layers at full opacity, so the overview's backdrop hid the dashboard in its first frame.
 *
 * The scene: blue under 20 × 20 pixels; a ModulateAlpha box over the lower half; inside it a child layer drawing red over the whole
 * scene, its upper half outside the box.
 */
class ModulateAlphaTest {
    private val fade = mutableFloatStateOf(0f)
    private val scene = ImageComposeScene(20, 20, Density(1f)) {
        Box(Modifier.fillMaxSize().background(Color.Blue)) {
            Box(
                Modifier.padding(top = 10.dp).fillMaxSize()
                    .graphicsLayer { alpha = fade.floatValue; compositingStrategy = CompositingStrategy.ModulateAlpha },
            ) {
                Box(Modifier.fillMaxSize().graphicsLayer { translationY = 0f }.drawBehind { drawRect(Color.Red, Offset(0f, -10f), Size(20f, 20f)) })
            }
        }
    }
    private var frame = 0L

    @AfterTest
    fun close() = scene.close()

    /** The red share of the pixel at ([x], [y]) in a frame drawn at [alpha] (0: the blue below, 1: the red content). */
    private fun redAt(alpha: Float, x: Int = 10, y: Int = 15): Float {
        fade.floatValue = alpha
        frame += 16_000_000L
        val pixel = scene.render(frame).peekPixels()!!.getColor(x, y)
        return ((pixel shr 16) and 0xff) / 255f
    }

    @Test
    fun `a child layer follows every alpha the layer takes`() {
        for (alpha in listOf(0f, .5f, .25f, 1f, .5f, 0f)) assertEquals(alpha, redAt(alpha), .02f, "alpha $alpha")
    }

    @Test
    fun `what the content draws outside the layer's bounds fades with it and is not cut`() {
        for (alpha in listOf(.5f, .25f, 1f)) assertEquals(alpha, redAt(alpha, y = 5), .02f, "alpha $alpha")
    }
}
