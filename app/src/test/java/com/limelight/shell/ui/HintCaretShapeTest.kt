package com.limelight.shell.ui

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The hint's outline with its pointer, drawn (owner, 2026-12-19 evening): every hint is a capsule, both ends a half circle of half its
 * height whatever its size, its pointer down from the straight edge at its anchor or out of the round start end's apex; its content keeps
 * clear of the round ends ([HintCapsule]).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HintCaretShapeTest {
    private val tip = HintSize.CARET / 2f

    /** Whether the pixel at ([x], [y]) is inside [shape] drawn at [w] × [h] px. */
    private fun drawn(shape: HintCaretShape, w: Int, h: Int): (Int, Int) -> Boolean {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(android.graphics.Canvas(bitmap)).drawOutline(shape.createOutline(Size(w.toFloat(), h.toFloat()), LayoutDirection.Ltr, Density(1f)),
            Paint().apply { color = Color.White })
        return { x, y -> android.graphics.Color.alpha(bitmap.getPixel(x, y)) > 128 }
    }

    @Test
    fun aTallCardIsACapsulePointingDownAtItsAnchor() {
        val inside = drawn(HintCaretShape(450f, tip), 900, 360 + tip.toInt())
        // Its ends are half circles of half its height (180): a point an 84 px corner would hold lies outside, the end's apex inside
        assertFalse(inside(10, 60))
        assertTrue(inside(4, 180))
        assertTrue(inside(180, 4))
        // The pointer's tip under its anchor's x, nothing beside it
        assertTrue(inside(450, 360 + tip.toInt() - 6))
        assertFalse(inside(390, 360 + tip.toInt() - 6))
    }

    @Test
    fun aDownPointerStaysOnTheStraightEdge() {
        // Asked for inside the round end, it comes out where the straight lower edge begins
        val inside = drawn(HintCaretShape(40f, tip), 900, 200 + tip.toInt())
        assertFalse(inside(40, 200 + tip.toInt() - 4))
        assertTrue(inside(100 + (HintCaretOutline.baseHalf(tip)).toInt(), 200 + tip.toInt() - 4))
    }

    @Test
    fun aStartPointerLeavesTheRoundEndsApex() {
        for (height in listOf(150, 360)) {
            val inside = drawn(HintCaretShape(0f, tip, start = true), 900 + tip.toInt(), height)
            assertTrue("$height", inside(6, height / 2))
            assertFalse("$height", inside(6, height / 2 - 40))
            // Its start end is one round arc
            assertFalse("$height", inside(tip.toInt() + 10, 12))
        }
    }

    @Test
    fun theRoundEndsComeInAsACircle() {
        assertEquals(0f, HintCapsule.inset(200f, 100f), .001f)
        assertEquals(100f, HintCapsule.inset(200f, 0f), .001f)
        assertEquals(100f - kotlin.math.sqrt(100f * 100f - 60f * 60f), HintCapsule.inset(200f, 40f), .001f)
    }

    @Test
    fun theContentKeepsClearOfTheRoundEnds() {
        // A one-line hint keeps its own sides; a two-line one and a tall card's grow where the arc comes in, never under the base
        assertEquals(30f to 44f, HintCapsule.sides(153f, 18f, 57f, 30f, 44f))
        for ((height, top, block) in listOf(Triple(190f, 18f, 92f), Triple(360f, 26f, 246f), Triple(520f, 26f, 400f))) {
            val (s, e) = HintCapsule.sides(height, top, block, 44f, 56f)
            val r = height / 2f
            val air = HintSize.END_AIR - .01f
            // The disc, centred on the block, inside the start end's circle by its air
            val disc = HintSize.DISC / 2f
            assertTrue("$height disc", kotlin.math.hypot(r - (s + disc), r - (top + block / 2f)) + disc <= r - HintSize.DISC_AIR + .01f)
            // The text column's corners and the first line of text, at the start and the end
            assertTrue("$height column", s + HintSize.DISC + HintSize.DISC_GAP - HintCapsule.inset(height, top) >= air)
            assertTrue("$height first line", e - HintCapsule.inset(height, top + HintSize.KICKER) >= air)
            assertTrue("$height last line", e - HintCapsule.inset(height, top + block) >= air)
            assertTrue(s >= 44f && e >= 56f)
        }
    }
}
