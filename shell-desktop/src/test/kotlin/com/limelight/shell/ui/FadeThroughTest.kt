package com.limelight.shell.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [FadeThrough]: what a content draws past its edges (Home's STREAMING TIME stands over its line where the smallest text raises it) fades
 * with the rest of it and is not cut off until the fade is over.
 *
 * The scene: 100 × 100 blue; a 60 × 20 content at (20, 40) drawing red over itself and [OVER] px past its top.
 */
class FadeThroughTest {
    private val shown = mutableStateOf(0)
    private var place = IntSize.Zero
    private val scene = ImageComposeScene(100, 100, Density(1f)) {
        Box(Modifier.fillMaxSize().background(Color.Blue).padding(start = 20.dp, top = 40.dp)) {
            FadeThrough(shown.value, Modifier.onSizeChanged { place = it }, travel = { _, _ -> 0 }, contentKey = { it }, label = "test") {
                Box(Modifier.size(60.dp, 20.dp).drawBehind { drawRect(Color.Red, Offset(0f, -OVER), Size(size.width, size.height + OVER)) })
            }
        }
    }
    private var frame = 0L

    @AfterTest
    fun close() = scene.close()

    /** The red share over the content's top edge and inside it, in the frame [ms] after the last one. */
    private fun reds(ms: Long): Pair<Float, Float> {
        frame += ms * 1_000_000L
        val pixels = scene.render(frame).peekPixels()!!
        fun red(y: Int) = ((pixels.getColor(50, y) shr 16) and 0xff) / 255f
        return red(36) to red(50)
    }

    @Test
    fun `what stands over the content's edge fades with it`() {
        assertEquals(1f to 1f, reds(16))
        shown.value = 1
        var fading = 0
        repeat(30) {
            val (over, inside) = reds(16)
            assertEquals(inside, over, .02f, "frame $it")
            if (inside in .1f..<.9f) fading++
        }
        assertTrue(fading > 5, "the content faded in only $fading frames")
        assertEquals(1f to 1f, reds(16))
    }

    @Test
    fun `the room for the fade takes no place`() {
        reds(16)
        assertEquals(IntSize(60, 20), place)
    }

    private companion object {
        const val OVER = 6f
    }
}
