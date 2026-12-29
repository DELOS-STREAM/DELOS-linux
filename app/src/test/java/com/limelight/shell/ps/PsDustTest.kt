package com.limelight.shell.ps

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Native graphics: the dust's sprites are ALPHA_8 bitmaps, which Robolectric's legacy shadows cannot fill
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PsDustTest {
    private fun drawn(dust: PsDust, t: Double): Triple<Int, Int, Int> {
        val bitmap = Bitmap.createBitmap(480, 270, Bitmap.Config.ARGB_8888)
        dust.draw(Canvas(android.graphics.Canvas(bitmap)), t)
        bitmap.recycle()
        return Triple(dust.drawnPoints, dust.drawnSprites, dust.drawnGlints)
    }

    @Test fun `one picture size always makes the same dust, complete from its first frame`() {
        val first = PsDust(960f, 540f, .5f)
        val second = PsDust(960f, 540f, .5f)
        assertEquals(first.candidates, second.candidates)
        val frame = drawn(first, 0.0)
        assertEquals(frame, drawn(second, 0.0))
        assertTrue("motes on the first frame: ${frame.first}", frame.first > 0)
        // The twelve large lights (disc and glow) and the five giant ones always draw
        assertTrue("sprites: ${frame.second}", frame.second >= 12 * 2 + 5)
    }

    /** The second colour of the side is in the dust too, among the white and the blue, on the navy and on the pale veil. */
    @Test fun `a part of the dust is gold in both themes`() {
        val dust = PsDust(960f, 540f, .5f)
        for (light in listOf(false, true)) {
            val bitmap = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888).apply { eraseColor(if (light) 0xFFDCEBFA.toInt() else 0xFF000A20.toInt()) }
            dust.draw(Canvas(android.graphics.Canvas(bitmap)), 0.0, light)
            val pixels = IntArray(960 * 540).also { bitmap.getPixels(it, 0, 960, 0, 0, 960, 540) }
            bitmap.recycle()
            fun count(test: (Int, Int, Int) -> Boolean) = pixels.count { test(it shr 16 and 0xFF, it shr 8 and 0xFF, it and 0xFF) }
            val gold = count { r, g, b -> r > g + 10 && g > b + 10 }
            val blue = count { r, _, b -> b > r + 60 }
            assertTrue("light=$light gold=$gold", gold > 40)
            assertTrue("light=$light blue=$blue", blue > 40)
        }
    }

    @Test fun `a larger picture holds more motes`() {
        assertTrue(PsDust(1920f, 1080f, .5f).candidates > PsDust(960f, 540f, .5f).candidates)
    }

    @Test fun `the cache keeps one dust per view size and makes it anew only for another size`() = runBlocking {
        val small = IntSize(640, 360)
        val large = IntSize(960, 540)
        val made = PsDustCache.get(small)
        assertSame(made, PsDustCache.ready(small))
        assertSame(made, PsDustCache.get(small))
        val other = PsDustCache.get(large)
        assertNotSame(made, other)
        assertNull(PsDustCache.ready(small))
        assertSame(other, PsDustCache.ready(large))
    }
}
