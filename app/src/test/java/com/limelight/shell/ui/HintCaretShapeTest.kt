package com.limelight.shell.ui

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The hint's outline with its pointer, drawn (owner, 2026-12-19: the PlayStation card four rows tall was a huge oval): every hint keeps
 * the one corner ([HintSize.CORNER]) and its pointer at its anchor; only a one-line hint is the full pill, its start pointer on the round
 * end's apex.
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
    fun aTallCardKeepsTheCornerAndPointsDownAtItsAnchor() {
        val inside = drawn(HintCaretShape(HintSize.CORNER, 450f, tip), 900, 360 + tip.toInt())
        // The corner's arc is the one corner, not half the card's height (a full pill would leave this point outside)
        assertTrue(inside(10, 60))
        assertFalse(inside(2, 2))
        // The pointer's tip under its anchor's x, nothing beside it
        assertTrue(inside(450, 360 + tip.toInt() - 6))
        assertFalse(inside(390, 360 + tip.toInt() - 6))
    }

    @Test
    fun aTallCardPointsToItsStartAtTheAnchorsHeight() {
        val inside = drawn(HintCaretShape(HintSize.CORNER, 110f, tip, start = true), 900 + tip.toInt(), 360)
        assertTrue(inside(tip.toInt() + 10, 60))
        // The pointer leaves the straight start side at the anchor's middle, not at the card's middle
        assertTrue(inside(6, 110))
        assertFalse(inside(6, 180))
    }

    @Test
    fun aOneLinePillPointsFromItsRoundEndsApex() {
        val inside = drawn(HintCaretShape(HintSize.CORNER, 40f, tip, start = true), 600 + tip.toInt(), 150)
        assertTrue(inside(6, 75))
        assertFalse(inside(6, 40))
        // Its start end is one round arc
        assertFalse(inside(tip.toInt() + 10, 20))
    }
}
