package com.limelight.shell.ps

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Draws [PsVeil]: its program on Android 13+, before it the same picture from gradients, a mesh and paths. */
internal object PsVeilPainter {
    private val program: Program? by lazy { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) compiled() else null }
    private val shapes by lazy(LazyThreadSafetyMode.NONE) { VeilShapes() }

    /** Draws the veil at [seconds] on a canvas in units, [width] × [height] of them, each [unit] pixels large. */
    fun draw(scope: DrawScope, width: Float, height: Float, unit: Float, seconds: Float) {
        val program = program
        if (program != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) program.draw(scope, width, height, unit, seconds)
        else shapes.draw(scope, width, height, seconds)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun compiled(): Program? = try {
        Program(RuntimeShader(PsVeil.PROGRAM))
    } catch (e: IllegalArgumentException) {
        com.limelight.LimeLog.warning("The light PlayStation background does not compile: ${e.message}") // l10n-ignore
        null
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private class Program(private val shader: RuntimeShader) {
        private val brush = ShaderBrush(shader)

        init { PsVeil.SHAPE.forEach { (name, value) -> shader.setFloatUniform(name, value) } }

        fun draw(scope: DrawScope, width: Float, height: Float, unit: Float, seconds: Float) {
            shader.setFloatUniform("size", width, height)
            shader.setFloatUniform("unit", unit)
            shader.setFloatUniform("time", seconds)
            scope.drawRect(brush, size = Size(width, height))
        }
    }
}

/**
 * The veil without a shader: the ground and the glows are gradients, a line's sheet and shade one mesh coloured at its corners ([ROWS] rows
 * along the curve, a column every [STEP] units), its white edge and the line itself strokes. Nothing is allocated per frame but the brushes.
 */
private class VeilShapes {
    private val path = Path()
    private val paint = Paint().apply { color = android.graphics.Color.WHITE }
    private var columns = 0
    private var points = FloatArray(0)
    private var colours = IntArray(0)
    private var corners = ShortArray(0)

    fun draw(scope: DrawScope, w: Float, h: Float, t: Float) = with(scope) {
        drawRect(Brush.verticalGradient(0f to PsVeil.top, 1f to PsVeil.bottom, endY = h), size = Size(w, h))
        glow(PsVeil.glowBlue, PsVeil.GLOW_BLUE, Offset(w * (.62f + .14f * sin(t * .07f)), h * (.42f + .12f * cos(t * .05f))), w * .55f, w, h)
        glow(PsVeil.glowCyan, PsVeil.GLOW_CYAN, Offset(w * (.22f + .1f * cos(t * .06f)), h * (.8f + .08f * sin(t * .08f))), w * .42f, w, h)
        for (i in 0 until 2) {
            drawIntoCanvas { mesh(it.nativeCanvas, i, w, h, t) }
            stroke(i, w, h, t, -PsVeil.EDGE_HALF)
            drawPath(path, ends(Color.White, PsVeil.EDGE, w), style = Stroke(2f * PsVeil.EDGE_HALF))
            stroke(i, w, h, t, 0f)
            drawPath(path, ends(PsVeil.line[i], PsVeil.LINE[i], w), style = Stroke(2f * PsVeil.LINE_HALF[i]))
        }
    }

    private fun DrawScope.glow(color: Color, strength: Float, center: Offset, radius: Float, w: Float, h: Float) {
        val stops = Array(GLOW_STOPS) { i ->
            val at = i / (GLOW_STOPS - 1f)
            at to color.copy(alpha = strength * smooth(1f - at))
        }
        drawRect(Brush.radialGradient(*stops, center = center, radius = radius), size = Size(w, h))
    }

    /** [color] at [strength] along the screen, coming in from both its sides. */
    private fun ends(color: Color, strength: Float, w: Float): Brush = Brush.horizontalGradient(
        *Array(END_STOPS) { i -> (i / (END_STOPS - 1f)).let { it to color.copy(alpha = strength * fade(it)) } }, startX = 0f, endX = w,
    )

    private fun stroke(i: Int, w: Float, h: Float, t: Float, off: Float) {
        path.rewind()
        var x = 0f
        while (x <= w + STEP) {
            val y = curve(x, i, h, t) + off * steep(x, i, t)
            if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
            x += STEP / 2f
        }
    }

    private fun mesh(canvas: Canvas, i: Int, w: Float, h: Float, t: Float) {
        val wanted = (w / STEP).toInt() + 2
        if (wanted != columns) {
            columns = wanted
            points = FloatArray(columns * ROWS.size * 2)
            colours = IntArray(columns * ROWS.size)
            corners = ShortArray((columns - 1) * (ROWS.size - 1) * 6)
            var at = 0
            for (c in 0 until columns - 1) for (r in 0 until ROWS.size - 1) {
                val a = c * ROWS.size + r
                val b = a + ROWS.size
                for (corner in intArrayOf(a, b, a + 1, b, b + 1, a + 1)) corners[at++] = corner.toShort()
            }
        }
        for (c in 0 until columns) {
            val x = c * STEP
            val y = curve(x, i, h, t)
            val steep = steep(x, i, t)
            val fade = fade(x / w)
            for (r in ROWS.indices) {
                val at = c * ROWS.size + r
                points[at * 2] = x
                points[at * 2 + 1] = y + ROWS[r] * steep
                colours[at] = INKS[i][r].let { it.copy(alpha = it.alpha * fade) }.toArgb()
            }
        }
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, points.size, points, 0, null, 0, colours, 0, corners, 0, corners.size, paint)
    }

    private companion object {
        const val STEP = 16f
        const val GLOW_STOPS = 13
        const val END_STOPS = 25

        /** The mesh's rows, units under the line (two at the line: the sheet begins there at once). */
        val ROWS = floatArrayOf(-27f, -20f, -14f, -9f, -5f, 0f, 0f, 5f, 9f, 14f, 20f, 27f, 40f, 58f, 80f, 110f, 150f, 200f, 270f, 360f)
        private const val FIRST_UNDER = 6

        /** Each line's colours on [ROWS]: the shade over the sheet as one colour. */
        val INKS = Array(2) { i ->
            Array(ROWS.size) { r ->
                val s = ROWS[r]
                val sheet = if (r < FIRST_UNDER || r == ROWS.size - 1) 0f else PsVeil.SHEET * exp(-s / PsVeil.SHEET_REACH)
                val shade = if (r == 0) 0f else PsVeil.SHADE * exp(-s * s / (2f * PsVeil.SHADE_SPREAD * PsVeil.SHADE_SPREAD))
                val alpha = shade + sheet * (1f - shade)
                fun mixed(over: Float, under: Float) = if (alpha <= 0f) under else (over * shade + under * sheet * (1f - shade)) / alpha
                val ink = PsVeil.line[i]
                val ground = if (sheet > 0f || r >= FIRST_UNDER) PsVeil.sheet[i] else ink
                Color(mixed(ink.red, ground.red).coerceIn(0f, 1f), mixed(ink.green, ground.green).coerceIn(0f, 1f), mixed(ink.blue, ground.blue).coerceIn(0f, 1f), alpha)
            }
        }

        fun smooth(x: Float) = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
        fun fade(share: Float) = smooth((1f - abs(share * 2f - 1f)) / PsVeil.ENDS)
        fun speed(i: Int) = .16f + i * .07f
        fun curve(x: Float, i: Int, h: Float, t: Float) =
            h * (.58f + i * .16f) + sin(x * .0052f + t * speed(i) + i * 2.1f) * 52f + sin(x * .011f - t * speed(i) * 1.4f) * 16f

        /** How much longer the way down is than the way across the line there. */
        fun steep(x: Float, i: Int, t: Float): Float {
            val g = cos(x * .0052f + t * speed(i) + i * 2.1f) * 52f * .0052f + cos(x * .011f - t * speed(i) * 1.4f) * 16f * .011f
            return sqrt(1f + g * g)
        }
    }
}
