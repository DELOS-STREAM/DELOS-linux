// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import com.limelight.binding.video.AmbientSettings
import com.limelight.desktop.nativeapi.FfmpegVideoRenderer
import com.limelight.desktop.nativeapi.NativeMoonlightConnection
import com.limelight.desktop.nativeapi.Yuv420Slot
import com.limelight.preferences.PreferenceConfiguration
import kotlinx.coroutines.Dispatchers
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color
import java.awt.EventQueue
import kotlin.test.Test
import kotlin.test.assertTrue

class StreamFramePlacementTest {
    @Test fun topAlignedStreamDrawsAtTheMappedOriginAndCentredControlKeepsItsBars() {
        for (top in listOf(false, true)) {
            val renderer = FfmpegVideoRenderer("placement-regression")
            renderer.gpuContext = { null }
            var scene: ImageComposeScene? = null
            try {
                renderer.setupVideo(NativeMoonlightConnection.VIDEO_FORMAT_H264, 160, 90, 60)
                renderer.startVideo()
                scene = ImageComposeScene(128, 80, coroutineContext = Dispatchers.Unconfined) {
                    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black)) {
                        StreamFrames(renderer, PreferenceConfiguration.ScaleMode.FIT, { AmbientSettings() }, Modifier.fillMaxSize(), top)
                    }
                }
                scene.render().close()
                assertTrue(renderer.onVideoFramePresented(0, 160, 90, 1, 1_000, false, 1, false))
                val slot = renderer.frame.value!!.picture as Yuv420Slot
                slot.luma.erase(Color.makeRGB(235, 235, 235))
                slot.cb.erase(Color.makeRGB(128, 128, 128))
                slot.cr.erase(Color.makeRGB(128, 128, 128))
                scene.render().use { image ->
                    Bitmap().use { pixels ->
                        pixels.allocN32Pixels(128, 80)
                        assertTrue(image.readPixels(pixels))
                        val nearTop = Color.getR(pixels.getColor(64, 1))
                        val nearBottom = Color.getR(pixels.getColor(64, 75))
                        assertTrue(if (top) nearTop > 245 else nearTop < 8,
                            "The actual draw must use the mapped top origin: top=$top pixel=$nearTop")
                        assertTrue(if (top) nearBottom < 8 else nearBottom > 245,
                            "The remaining letterbox must move with the picture: top=$top pixel=$nearBottom")
                    }
                }
            } finally {
                scene?.close()
                renderer.cleanupVideo()
                EventQueue.invokeAndWait { }
                EventQueue.invokeAndWait { }
            }
        }
    }
}
