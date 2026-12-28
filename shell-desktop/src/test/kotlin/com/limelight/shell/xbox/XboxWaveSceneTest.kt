package com.limelight.shell.xbox

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertTrue

/** The program both platforms run compiles and draws the prototype's picture. */
class XboxWaveSceneTest {
    @Test
    fun `the program draws the prototype's picture`() {
        assertTrue(XboxWaveShader.available)
        for (moment in PrototypeWave.all()) {
            val scene = ImageComposeScene(1920, 1080, Density(1f)) {
                Canvas(Modifier.fillMaxSize()) { XboxWaveShader.draw(this, 1920f, 1080f, moment.clock, XboxWave.greens(moment.dark)) }
            }
            val image = scene.render(0)
            System.getenv("XBOX_WAVE_DIR")?.let { java.io.File(it, "app-$moment.png").writeBytes(image.encodeToData()!!.bytes) }
            val pixels = image.peekPixels()!!
            val (mean, visible) = moment.difference { x, y -> pixels.getColor(x, y) }
            scene.close()
            assertTrue(mean < .6 && visible <= .01, "$moment: mean $mean, visible $visible")
        }
    }
}
