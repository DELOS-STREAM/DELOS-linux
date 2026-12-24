package com.limelight.shell.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Density
import com.limelight.shell.settings.EdgeBlur
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The edge dissolve drawn by Skia (the desktop's shader is Android 13's): a 400 × 40 row of 2 px black and white stripes whose end fades
 * over its last 100 px, at the Edge blur setting [blur]. Inside the row the stripes stay sharp; across the fade they blur more and more,
 * in both directions; Off keeps the plain fade.
 */
class EdgeDissolveSceneTest {
    /** Stripes across the row (columns) or along it (rows). */
    private val across = mutableStateOf(true)
    private val blur = mutableFloatStateOf(EdgeBlur.SOFT.sigma)
    private val scene = ImageComposeScene(400, 40, Density(1f)) {
        CompositionLocalProvider(LocalEdgeBlur provides blur.floatValue) {
            Box(Modifier.fillMaxSize().fadeMask(StageMetrics(dpPerPx = 1f), vertical = false, startClear = 0f, startSolid = 0f, endSolid = 100f, endClear = 0f)
                .drawBehind {
                    val columns = across.value
                    drawRect(Color.Black)
                    val count = ((if (columns) size.width else size.height) / 2).toInt()
                    for (i in 0 until count step 2) {
                        if (columns) drawRect(Color.White, Offset(i * 2f, 0f), Size(2f, size.height))
                        else drawRect(Color.White, Offset(0f, i * 2f), Size(size.width, 2f))
                    }
                })
        }
    }
    private var frame = 0L

    @AfterTest
    fun close() = scene.close()

    /** The difference between the brightest and the darkest of four neighbouring pixels at [x] (0: one flat grey), unpremultiplied. */
    private fun contrastAt(x: Int, columns: Boolean): Float {
        across.value = columns
        frame += 16_000_000L
        val pixels = scene.render(frame).peekPixels()!!
        val values = (0 until 4).map { i ->
            val c = if (columns) pixels.getColor(x + i, 20) else pixels.getColor(x, 18 + i)
            (c and 0xff) / 255f
        }
        return values.max() - values.min()
    }

    /** The alpha (0..1) at [x] on the row's middle line. */
    private fun alphaAt(x: Int): Float {
        frame += 16_000_000L
        return (scene.render(frame).peekPixels()!!.getColor(x, 20) ushr 24) / 255f
    }

    /** Every strength, Off too, keeps the alpha fade: opaque inside the row, half way through the fade about half, at the edge gone. */
    @Test
    fun `every strength fades the alpha to the edge`() {
        for (strength in EdgeBlur.entries) {
            blur.floatValue = strength.sigma
            val inside = alphaAt(150)
            val middle = alphaAt(350)
            val edge = alphaAt(398)
            assertTrue(inside > .99f, "$strength inside: $inside")
            assertTrue(middle in .35f..0.65f, "$strength middle of the fade: $middle")
            assertTrue(edge < .05f, "$strength edge: $edge")
        }
    }

    @Test
    fun `soft keeps the row sharp and blurs its fade more and more towards the edge`() {
        for (columns in listOf(true, false)) {
            val sharp = contrastAt(150, columns)
            val early = contrastAt(306, columns)
            val late = contrastAt(380, columns)
            assertTrue(sharp > .95f, "sharp row ($columns): $sharp")
            assertTrue(early > .6f, "fade start ($columns): $early")
            assertTrue(late < .1f, "fade end ($columns): $late")
        }
    }

    /** Strong (σ 16) still blurs smoothly: one tap per pixel, so no stripe survives between taps anywhere in the outer fade. */
    @Test
    fun `strong has no banding`() {
        blur.floatValue = EdgeBlur.STRONG.sigma
        assertTrue(contrastAt(150, columns = true) > .95f, "sharp row")
        for (columns in listOf(true, false)) for (x in 340..375 step 5) {
            val c = contrastAt(x, columns)
            assertTrue(c < .05f, "x $x ($columns): $c")
        }
    }

    /**
     * Changing the setting while the row stands still re-draws it at once (the owner switched Off / Soft / Strong and saw no change):
     * the fade's node reads the setting while drawing and is drawn again when it changes, without anything else moving.
     */
    @Test
    fun `a change of the setting redraws a row that is already drawn`() {
        val soft = contrastAt(370, columns = true)
        assertTrue(soft < .1f, "soft: $soft")
        blur.floatValue = EdgeBlur.OFF.sigma
        val off = contrastAt(370, columns = true)
        assertTrue(off > .9f, "off after soft: $off")
        blur.floatValue = EdgeBlur.STRONG.sigma
        val strong = contrastAt(370, columns = true)
        assertTrue(strong < .05f, "strong after off: $strong")
    }

    @Test
    fun `off keeps the plain fade`() {
        blur.floatValue = EdgeBlur.OFF.sigma
        assertTrue(contrastAt(380, columns = true) > .9f)
    }

    /** The mask drawn over the two ends alone leaves the middle as it is and fades each end once, all the way along. */
    @Test
    fun `the plain fade is one even ramp at each end`() {
        val row = ImageComposeScene(400, 20, Density(1f)) {
            CompositionLocalProvider(LocalEdgeBlur provides EdgeBlur.OFF.sigma) {
                Box(Modifier.fillMaxSize().fadeMask(StageMetrics(dpPerPx = 1f), vertical = false, startClear = 0f, startSolid = 60.5f, endSolid = 100f, endClear = 20f)
                    .drawBehind { drawRect(Color.White) })
            }
        }
        try {
            val pixels = row.render(0L).peekPixels()!!
            for (x in 0 until 400) {
                val at = x + .5f
                val expected = minOf((at / 60.5f).coerceIn(0f, 1f), ((400f - at - 20f) / 80f).coerceIn(0f, 1f))
                val alpha = (pixels.getColor(x, 10) ushr 24) / 255f
                assertTrue(kotlin.math.abs(alpha - expected) < .02f, "x $x: $alpha, expected $expected")
            }
        } finally {
            row.close()
        }
    }
}
