package com.limelight.shell.companion

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.limelight.shell.platform.SystemClock
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.px
import kotlinx.coroutines.channels.Channel
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The surface the fingers move on (`.pad`), whatever [pad] makes of them: a rounded box with sparse dots, a glow under each finger and the trail behind it in
 * [glow]. [under] lies below the fingers' marks (the stream's line), [over] above them (the hints). [onTouched] tells of the first finger.
 *
 * It costs nothing while nothing changes: the marks are one layer of their own, drawn again only when a finger moves or something still fades, and frames are
 * asked for only then or while the pointer rolls on ([TouchPad.frame]).
 */
@Composable
internal fun TouchSurface(
    pad: TouchPad, fill: Brush, glow: Color, modifier: Modifier = Modifier, onTouched: () -> Unit = {},
    under: @Composable BoxScope.() -> Unit = {}, over: @Composable BoxScope.() -> Unit = {},
) {
    val reduced = LocalReducedMotion.current
    val unit = LocalStage.current.dpPerPx * LocalDensity.current.density
    val marks = remember(pad, reduced) { TouchMarks(reduced) }
    // One more for every picture of the marks; the drawing reads it, the composition never does
    val picture = remember { mutableIntStateOf(0) }
    val wake = remember { Channel<Unit>(Channel.CONFLATED) }
    val touched by rememberUpdatedState(onTouched)
    val open = LocalStreamPageOpen.current
    LaunchedEffect(pad, marks) {
        for (ignored in wake) {
            var shown = true
            do {
                withFrameNanos { }
                val now = SystemClock.uptimeMillis()
                val rolls = pad.frame(now)
                val fades = marks.fading(now)
                // The last picture is the one with nothing left in it; a roll alone draws none
                if (fades || shown) picture.intValue++
                shown = fades
            } while (rolls || fades)
        }
    }
    // The window is gone from the panel: composition may stand still from here on, so what is held is let go right now
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        pad.cancel()
        marks.clear(SystemClock.uptimeMillis())
    }
    Box(
        modifier.clip(RoundedCornerShape(48.px)).background(fill)
            .onSizeChanged { pad.resize(it.width / unit, it.height / unit) }
            .pointerInput(pad, marks, unit, open) {
                // Another tab was chosen: the page that still leaves takes no more touches
                if (!open) return@pointerInput
                awaitPointerEventScope {
                    // Whatever ends this (the tab changes, the page goes, the surface gets another size), nothing it holds or rolls outlives it
                    try {
                        follow(pad, marks, unit) { down ->
                            if (down) touched()
                            picture.intValue++
                            wake.trySend(Unit)
                        }
                    } finally {
                        pad.cancel()
                        marks.clear(SystemClock.uptimeMillis())
                    }
                }
            },
    ) {
        DotField(LocalCompanionFills.current.dot, unit)
        under()
        Marks(pad, marks, glow, unit) { picture.intValue }
        over()
    }
}

/** Feeds [pad] and [marks] with every touch in units of the canvas; [changed] after each, true when a finger landed. */
private suspend fun AwaitPointerEventScope.follow(pad: TouchPad, marks: TouchMarks, unit: Float, changed: (Boolean) -> Unit) {
    while (true) {
        val deadline = pad.deadline
        val event = if (deadline == TouchPad.NEVER) awaitPointerEvent()
        else withTimeoutOrNull((deadline - SystemClock.uptimeMillis()).coerceAtLeast(1)) { awaitPointerEvent() }
        if (event == null) {
            pad.expire(SystemClock.uptimeMillis())
            changed(false)
            continue
        }
        val changes = event.changes
        val time = changes.first().uptimeMillis
        var known = false
        var lifting = false
        for (i in changes.indices) with(changes[i]) {
            if (previousPressed) {
                known = true
                if (!pressed) lifting = true
                // Compose lifts the fingers of a cancelled gesture itself and marks them as used
                if (!pressed && isConsumed) {
                    pad.cancel()
                    marks.clear(time)
                } else {
                    pad.place(id.value, position.x / unit, position.y / unit)
                    marks.move(time, id.value, position.x / unit, position.y / unit)
                }
            }
        }
        if (known) pad.moved(time, lifting)
        var landed = false
        for (i in changes.indices) with(changes[i]) {
            if (pressed && !previousPressed) {
                landed = true
                pad.down(time, id.value, position.x / unit, position.y / unit)
                marks.down(time, id.value, position.x / unit, position.y / unit)
            } else if (!pressed && previousPressed) {
                pad.up(time, id.value)
                marks.up(time, id.value)
            }
            if (pressed || previousPressed) consume()
        }
        if (known || landed) changed(landed)
    }
}

/** The glows, the trails and the dots they colour, and the light of a pressed pad: a layer of its own, so nothing else is drawn again with it. */
@Composable
private fun Marks(pad: TouchPad, marks: TouchMarks, glow: Color, unit: Float, picture: () -> Int) {
    val light = remember(glow, unit) {
        // The prototype's radial gradient reaches to the corners of its square
        Brush.radialGradient(
            0f to glow.copy(alpha = .5f), .32f to glow.copy(alpha = .42f), .52f to glow.copy(alpha = .14f), .7f to glow.copy(alpha = 0f),
            center = Offset.Zero, radius = GLOW_RADIUS * 1.4142f * unit,
        )
    }
    val path = remember { Path() }
    Box(
        Modifier.fillMaxSize().graphicsLayer { }.drawBehind {
            picture()
            val now = SystemClock.uptimeMillis()
            if (pad.pressed) drawRect(glow, alpha = PRESSED_LIGHT)
            for (stroke in 0 until TouchTrail.STROKES) {
                val points = marks.trail.ribbon(stroke, now)
                if (points == 0) continue
                for (layer in LAYER_WIDTH.indices) {
                    path.ribbon(marks.trail, points, LAYER_WIDTH[layer] / 2f, unit)
                    drawPath(path, glow, alpha = LAYER_ALPHA[layer])
                }
            }
            for (g in 0 until TouchMarks.GLOWS) {
                val alpha = marks.glow(g, now)
                if (alpha > 0f) translate(marks.x[g] * unit, marks.y[g] * unit) { drawCircle(light, GLOW_RADIUS * unit, Offset.Zero, alpha) }
            }
            // The dots round each finger take the glow's colour, over the glow and a little beyond it
            for (g in 0 until TouchMarks.GLOWS) {
                val alpha = marks.glow(g, now)
                if (alpha > 0f) TouchDots.lit(marks.x[g], marks.y[g], size.width / unit, size.height / unit) { x, y, shine ->
                    drawCircle(glow, TouchDots.SIZE / 2f * unit, Offset(x * unit, y * unit), (alpha * shine).coerceAtMost(1f))
                }
            }
        },
    )
}

/** The outline of the ribbon the trail has laid out, [half] units to each side where it is widest, with a round end under the finger. */
private fun Path.ribbon(trail: TouchTrail, points: Int, half: Float, unit: Float) {
    val x = trail.x
    val y = trail.y
    val ax = trail.acrossX
    val ay = trail.acrossY
    val wide = trail.wide
    rewind()
    for (j in 0 until points) {
        val h = half * wide[j]
        val px = (x[j] + ax[j] * h) * unit
        val py = (y[j] + ay[j] * h) * unit
        if (j == 0) moveTo(px, py) else lineTo(px, py)
    }
    val end = points - 1
    val h = half * wide[end]
    for (s in ROUND_COS.indices) {
        // From one side over the front to the other
        lineTo((x[end] + (ax[end] * ROUND_COS[s] + ay[end] * ROUND_SIN[s]) * h) * unit, (y[end] + (ay[end] * ROUND_COS[s] - ax[end] * ROUND_SIN[s]) * h) * unit)
    }
    for (j in end downTo 0) lineTo((x[j] - ax[j] * half * wide[j]) * unit, (y[j] - ay[j] * half * wide[j]) * unit)
    close()
}

/** The sparse dots that fade out towards every edge. They never change, so they are kept as one picture the marks are drawn over. */
@Composable
private fun DotField(color: Color, unit: Float) {
    Box(
        Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
            val shades = TouchDots.shades(size.width / unit, size.height / unit).map { shade -> shade.map { (x, y) -> Offset(x * unit, y * unit) } }
            onDrawBehind {
                shades.forEachIndexed { i, points ->
                    if (points.isNotEmpty()) drawPoints(points, PointMode.Points, color, TouchDots.SIZE * unit, StrokeCap.Round, alpha = (i + 1f) / shades.size)
                }
            }
        },
    )
}

/** Where the dots of the touch surface lie: a grid with one more dot in the middle of every four, strongest over the hints and gone before any edge. */
internal object TouchDots {
    const val STEP = 44f
    const val SIZE = 5.8f

    /** The steps their strength is drawn in, so that a few calls draw them all. */
    const val SHADES = 16

    /** The strength at [x], [y] of a surface of [width] x [height]: full in the middle third, then even down to nothing on an ellipse inside the edges. */
    fun strength(x: Float, y: Float, width: Float, height: Float): Float {
        val r = hypot((x - width * .5f) / (width * .5f), (y - height * .41f) / (height * .4f))
        return ((1f - r) / .7f).coerceIn(0f, 1f)
    }

    /** How far from a finger the dots take its glow's colour: well beyond the glow itself (owner, 2026-12-24). */
    const val LIT_RADIUS = 350f

    /**
     * The dots a finger at [cx], [cy] colours on a surface of [width] x [height], each with how much: all of it under the finger, evenly less
     * to nothing at [LIT_RADIUS], and never more than the dot's own [strength], so a dot that is not there does not appear.
     */
    inline fun lit(cx: Float, cy: Float, width: Float, height: Float, each: (x: Float, y: Float, shine: Float) -> Unit) {
        val half = STEP / 2f
        val left = (width / 2f) % half
        val rows = (height / half).toInt()
        for (row in ((cy - LIT_RADIUS) / half).toInt().coerceAtLeast(1)..((cy + LIT_RADIUS) / half).toInt().coerceAtMost(rows)) {
            val y = row * half
            if (y >= height) break
            // As in [shades]: every other row is moved by half a step
            val first = left + if (row % 2 == 1) 0f else half
            var x = first + ceil((cx - LIT_RADIUS - first) / STEP).coerceAtLeast(0f) * STEP
            while (x < width && x <= cx + LIT_RADIUS) {
                val shine = (1f - hypot(x - cx, y - cy) / LIT_RADIUS) * strength(x, y, width, height)
                if (shine > 0f) each(x, y, shine)
                x += STEP
            }
        }
    }

    /** The dots by their strength, the weakest first; the ones too weak to see are left out. */
    fun shades(width: Float, height: Float): List<List<Pair<Float, Float>>> {
        val shades = List(SHADES) { mutableListOf<Pair<Float, Float>>() }
        val half = STEP / 2f
        // The same distance to the left and the right edge
        val left = (width / 2f) % half
        var row = 0
        var y = half
        while (y < height) {
            var x = left + if (row % 2 == 0) 0f else half
            while (x < width) {
                val shade = (strength(x, y, width, height) * SHADES).roundToInt()
                if (shade > 0) shades[shade - 1] += x to y
                x += STEP
            }
            y += half
            row++
        }
        return shades
    }
}

private const val GLOW_RADIUS = 195f
private const val PRESSED_LIGHT = .1f

/** The trail is three ribbons over each other, a wide faint one to a narrow bright one. */
private val LAYER_WIDTH = floatArrayOf(96f, 54f, 18f)
private val LAYER_ALPHA = floatArrayOf(.14f, .26f, .85f)

private const val ROUND_STEPS = 9
private val ROUND_COS = FloatArray(ROUND_STEPS) { cos(PI * (it + 1) / (ROUND_STEPS + 1)).toFloat() }
private val ROUND_SIN = FloatArray(ROUND_STEPS) { sin(PI * (it + 1) / (ROUND_STEPS + 1)).toFloat() }
