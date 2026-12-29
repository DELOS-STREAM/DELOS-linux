package com.limelight.shell.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** [SheetThrough]: two sheets never lie readable over each other, and a run of changes composes one leaving sheet at most. */
class SheetThroughTest {
    private val shown = mutableStateOf(0)
    private val composed = HashSet<Int>()
    // Even sheets have a red tile on the left, odd ones a green one on the right, both round the middle
    private val scene = ImageComposeScene(200, 100, Density(1f)) {
        Box(Modifier.fillMaxSize().background(Color.Blue)) {
            SheetThrough(shown.value, Modifier.fillMaxSize(), contentKey = { it }, move = { _, _ -> SheetMove(zoom = 1.6f, leaves = Offset(100f, 50f), comes = Offset(100f, 50f)) }) { n ->
                DisposableEffect(Unit) { composed += n; onDispose { composed -= n } }
                Box(Modifier.fillMaxSize().drawBehind { drawRect(if (n % 2 == 0) Color.Red else Color.Green, Offset(if (n % 2 == 0) 20f else 120f, 20f), Size(60f, 60f)) })
            }
        }
    }
    private var frame = 0L

    @AfterTest
    fun close() = scene.close()

    /** The opacity of the red and of the green tile's middle, and how far left the red one reaches. */
    private fun step(ms: Long = 8): Triple<Float, Float, Int> {
        frame += ms * 1_000_000L
        val pixels = scene.render(frame).peekPixels()!!
        fun share(x: Int, shift: Int) = ((pixels.getColor(x, 50) shr shift) and 0xff) / 255f
        return Triple(share(50, 16), share(150, 8), (0 until 100).firstOrNull { share(it, 16) > .1f } ?: 100)
    }

    @Test
    fun `the old sheet is gone before the new one can be read`() {
        assertEquals(20, step().third)
        shown.value = 1
        var widest = 20
        repeat(60) {
            val (old, new, left) = step()
            assertTrue(minOf(old, new) < .2f, "$old and $new in frame $it")
            if (left < widest) widest = left
        }
        assertTrue(widest in 1..15, "the old tile grew towards the new size: $widest")
        assertEquals(1f, step().second, .01f)
        assertEquals(setOf(1), composed.toSet())
    }

    @Test
    fun `fast changes go on from what is seen with one leaving sheet`() {
        step()
        var before = 1f
        for (n in 1..6) {
            shown.value = n
            repeat(5) {
                val (red, green) = step()
                assertTrue(composed.size <= 2, "$composed")
                val seen = maxOf(red, green)
                assertTrue(seen >= before - .45f, "no sheet vanishes at once: $before to $seen")
                before = seen
            }
        }
        repeat(60) { step() }
        assertEquals(setOf(6), composed.toSet())
        assertEquals(1f, step().first, .01f)
    }
}
