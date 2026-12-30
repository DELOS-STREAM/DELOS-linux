package com.limelight.shell.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import org.jetbrains.skia.Bitmap
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** Glass partly outside the window ([LensGlass]) shows what the same glass shows inside it: half out of a row, a menu dragged in, an element scaled in. */
class LensGlassSceneTest {
    private class Glass(val name: String, val width: Int, val height: Int, val large: Boolean, val corner: Float, val edges: Boolean = true)

    private val glasses = listOf(
        Glass("circle", 120, 120, large = false, corner = 60f), Glass("small panel", 160, 130, large = true, corner = 24f),
        Glass("panel", 300, 260, large = true, corner = 28f), Glass("caret card", 300, 260, large = true, corner = 0f, edges = false),
    )

    /** The [WINDOW] whose top left corner lies [margin] inside a scene that much larger on every side, over one picture (or one [plain] colour), with [glass] at [at] in it. */
    private fun window(glass: Glass, at: Offset, scale: Float, margin: Int, plain: Boolean): Bitmap {
        val style = LensStyle(glass.large, dark = true, Color(0x5E161C2C), RoundedCornerShape(glass.corner), 1f, StaticGlassLight, edges = glass.edges)
        val scene = ImageComposeScene(WINDOW + 2 * margin, WINDOW + 2 * margin, Density(1f)) {
            val haze = rememberHazeState()
            Box(Modifier.fillMaxSize()) {
                Canvas(Modifier.fillMaxSize().hazeSource(haze)) {
                    drawRect(Color(0xFF3A5068))
                    if (!plain) for (x in -20..60) for (y in -20..60) if ((x + y) and 1 == 0)
                        drawRect(Color(60 + (x + 20) * 2, 150 - (y + 20), 90 + (x * 7 and 63)), Offset(margin + x * 23f, margin + y * 23f), Size(23f, 23f))
                }
                Box(
                    Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
                        .graphicsLayer { translationX = margin + at.x; translationY = margin + at.y; scaleX = scale; scaleY = scale }
                        .requiredSize(glass.width.dp, glass.height.dp).clip(style.shape).lensGlass(style, HazeInput.Sources(haze)),
                )
            }
        }
        try {
            repeat(3) { scene.render(it * 16_000_000L) }
            val image = scene.render(64_000_000L)
            return Bitmap().apply { allocN32Pixels(image.width, image.height); image.readPixels(this, 0, 0) }
        } finally {
            scene.close()
        }
    }

    /** Of the pixels the glass shows: the share that is off by more than 8 of 255 away from the window's edges, and the mean difference in the [strip] beside them. */
    private fun differences(glass: Glass, at: Offset, scale: Float, strip: Int, plain: Boolean): Pair<Float, Float> {
        val cut = window(glass, at, scale, 0, plain)
        val whole = window(glass, at, scale, MARGIN, plain)
        var off = 0; var inner = 0; var sum = 0L; var outer = 0
        for (x in 0 until WINDOW) for (y in 0 until WINDOW) {
            if (x < at.x || y < at.y || x > at.x + glass.width || y > at.y + glass.height) continue
            val a = cut.getColor(x, y); val b = whole.getColor(x + MARGIN, y + MARGIN)
            val d = maxOf(abs((a shr 16 and 255) - (b shr 16 and 255)), abs((a shr 8 and 255) - (b shr 8 and 255)), abs((a and 255) - (b and 255)))
            if (minOf(x, y, WINDOW - 1 - x, WINDOW - 1 - y) >= strip) { inner++; if (d > 8) off++ } else { outer++; sum += d }
        }
        return off.toFloat() / inner.coerceAtLeast(1) to sum.toFloat() / outer.coerceAtLeast(1)
    }

    /** Every glass with the share [out] of it outside the window on each side, at its size and scaled. */
    private fun everySide(out: Float, check: (String, Glass, Offset, Float) -> Unit) {
        for (glass in glasses) {
            val x = (WINDOW - glass.width) / 2f; val y = (WINDOW - glass.height) / 2f
            val left = -out * glass.width - .2f; val top = -out * glass.height - .2f
            val right = WINDOW - (1 - out) * glass.width + .2f; val bottom = WINDOW - (1 - out) * glass.height + .2f
            for ((side, at) in listOf(
                "inside" to Offset(x, y), "left" to Offset(left, y), "right" to Offset(right, y), "top" to Offset(x, top), "bottom" to Offset(x, bottom),
                "corner" to Offset(left, top), "far corner" to Offset(right, bottom),
            )) for (scale in listOf(1f, .9f)) check("${glass.name} $side x$scale", glass, at, scale)
        }
    }

    @Test
    fun `glass half out of the window on any side is the glass inside it`() {
        val wrong = ArrayList<String>()
        everySide(.4f) { name, glass, at, scale ->
            // The outermost row of the lens reads far for a hair's difference: a few pixels there may be off
            val (off, beside) = differences(glass, at, scale, if (glass.large) STRIP else 1, plain = false)
            if (off > .015f || beside > 3f && glass.large) wrong += "$name: $off of it off, beside the edge $beside"
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    @Test
    fun `glass mostly out of the window never shows what is missing there`() {
        val wrong = ArrayList<String>()
        everySide(.7f) { name, glass, at, scale ->
            val (_, mean) = differences(glass, at, scale, WINDOW, plain = true)
            if (mean > .3f) wrong += "$name: $mean"
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    private companion object {
        const val WINDOW = 500
        const val MARGIN = 200
        /** How far the blur and the lens reach at scale 1, pixels. */
        const val STRIP = 45
    }
}
