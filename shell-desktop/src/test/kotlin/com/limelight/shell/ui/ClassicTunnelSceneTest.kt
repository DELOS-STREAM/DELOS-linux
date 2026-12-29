package com.limelight.shell.ui

import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import com.limelight.shell.settings.Appearance
import com.limelight.shell.side.PlatformSide
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The classic tunnel as one shader, which an HDR stream's window shows: Skia takes its source, and it opens into the stream. */
class ClassicTunnelSceneTest {
    private val opening = mutableFloatStateOf(0f)
    private val side = PlatformSide.PLAYSTATION
    private val scene = ImageComposeScene(480, 270, Density(1f)) {
        HyperspaceTunnel({ 1f }, { opening.floatValue }, { 3.5f }, side.tunnelColours(side.passageColors(Appearance(), null, tunnel = true)))
    }

    @AfterTest fun close() {
        scene.close()
        LaunchHandoff.reset()
    }

    /** Alpha and brightness of each pixel. */
    private fun picture(at: Float): List<Pair<Int, Int>> {
        opening.floatValue = at
        val bitmap = org.jetbrains.skia.Bitmap.makeFromImage(scene.render(0))
        return (0 until 270 step 3).flatMap { y -> (0 until 480 step 3).map { x -> bitmap.getColor(x, y).let { (it ushr 24) to maxOf(it shr 16 and 255, it shr 8 and 255, it and 255) } } }
    }

    @Test fun itFliesAndOpensIntoTheStream() {
        val flight = picture(0f)
        assertTrue(flight.all { it.first == 255 }, "nothing of the stream shows in the flight")
        assertTrue(flight.count { it.second > 60 } > flight.size / 20, "light on the walls")
        val arrival = picture(.8f)
        assertTrue(arrival[45 * 160 + 80].first < 10, "the stream in the middle")
        assertTrue(arrival.first().first > 200, "the tunnel still in the corner")
        assertEquals(0, picture(1f).maxOf { it.first })
    }
}
