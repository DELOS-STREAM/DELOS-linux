package com.limelight.shell.screens

import kotlin.test.Test
import kotlin.test.assertEquals

class OverviewCanvasTest {
    /** Applies the row-major 3x3 [m] to ([x], [y]). */
    private fun map(m: FloatArray, x: Float, y: Float) = Pair(m[0] * x + m[1] * y + m[2], m[3] * x + m[4] * y + m[5])

    @Test
    fun `a quarter turn round the pivot moves 3 o'clock to 6 o'clock`() {
        val (x, y) = map(rotation(90f, 100f, 50f).mat, 110f, 50f)
        assertEquals(100f, x, 1e-3f)
        assertEquals(60f, y, 1e-3f)
    }

    @Test
    fun `a full turn keeps every point`() {
        val (x, y) = map(rotation(360f, 100f, 50f).mat, 130f, 20f)
        assertEquals(130f, x, 1e-3f)
        assertEquals(20f, y, 1e-3f)
    }
}
