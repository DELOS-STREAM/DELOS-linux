package com.limelight.shell.ps

import com.limelight.shell.platform.Log
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlinx.coroutines.sync.withLock
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import com.limelight.BuildConfig
import com.limelight.shell.ui.EffectPace
import com.limelight.shell.ui.THEME_FADE
import com.limelight.shell.ui.hsl
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The animated background of the PlayStation mode, in place of the user's background kind: deep navy with a wandering blue
 * and a cooler glow and two slow light ribbons, and over them the light dust of [PsDust]: motes carried along two curved
 * streams, large out-of-focus lights drifting past and giant soft ones far behind. It follows the approved prototype
 * (variant "Drift"): the base at .82 of its light, everything through the prototype's tone curve (see [lit] and [PsDust]).
 *
 * Drawn on the same 960 × 540 canvas as the other backgrounds (one scale, extended along the longer axis); the dust works
 * in the prototype's picture px, two to a canvas unit. Repainted at about 60 Hz at most; reduced motion slows it like the
 * others. The dust is made off the main thread when the size is known; until then only the base shows. A debug build logs
 * once a minute how many motes exist, how many elements a frame drew and the drawing's CPU time (average and worst).
 *
 * A TV draws it still and without the dust (owner, 2026-11-30): the gradient, the glows and the two lines, rendered once
 * (docs/gui/PERFORMANCE.md).
 *
 * In the light theme ([dark] false) the same places and motion are drawn as [PsVeil] with its own colours of the dust; there reduced
 * motion shows the TV's still picture too. When the theme changes, the old picture fades out over the new one in the time of the colours.
 */
@Composable
fun PlayStationBackground(dark: Boolean, reducedMotion: Boolean, modifier: Modifier = Modifier) {
    val still = com.limelight.shell.ui.TvLook.on
    // How much of the dark picture shows: between 0 and 1 only while the theme changes
    val darkness = remember { Animatable(if (dark) 1f else 0f) }
    LaunchedEffect(dark) {
        val target = if (dark) 1f else 0f
        if (still) darkness.snapTo(target) else if (darkness.value != target) darkness.animateTo(target, tween(THEME_FADE))
    }
    val clock = remember { DoubleArray(1) }
    var tick by remember { mutableIntStateOf(0) }
    val speed by rememberUpdatedState(if (reducedMotion) .15 else 1.0)
    val moves = !still && (dark || !reducedMotion)
    if (moves) LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                val dt = if (last == 0L) 0.0 else min((now - last) / 1e9, .1)
                last = now
                clock[0] += dt * speed
                // 30 Hz is enough for the slow dust and halves its cost (owner, 2026-11-24: PC <-> PS still jerked a little)
                if (EffectPace.slow.draws(now, last)) tick++
            }
        }
    }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var dust by remember { mutableStateOf(PsDustCache.ready(viewSize)) }
    LaunchedEffect(viewSize) {
        if (still || viewSize.width == 0 || viewSize.height == 0) return@LaunchedEffect
        dust = PsDustCache.get(viewSize)
    }
    val path = remember { Path() }
    val fading = remember { Paint() }
    val cost = remember { LongArray(4) }
    // Its own layer: the lights add up inside it, and the whole (opaque) picture covers what is under it at the layer's opacity
    Canvas(modifier.fillMaxSize().onSizeChanged { viewSize = it }.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        @Suppress("UNUSED_VARIABLE")
        val redraw = tick // subscribes the drawing to the throttled clock
        val seconds = clock[0]
        val t = seconds.toFloat()
        val unit = min(size.width / W, size.height / H)
        val w = size.width / unit
        val h = size.height / unit
        fun DrawScope.picture(dark: Boolean) {
            if (dark) {
                drawRect(Brush.verticalGradient(0f to NAVY_TOP, 1f to NAVY_BOTTOM, endY = h), size = Size(w, h))
                drawGlow(w, h, t)
                drawRibbons(w, h, t, path)
            } else PsVeilPainter.draw(this, w, h, unit, t)
            val motes = (if (still || !dark && reducedMotion) null else dust) ?: return
            val began = System.nanoTime()
            drawIntoCanvas { canvas ->
                canvas.save()
                canvas.scale(1f / PICTURE, 1f / PICTURE)
                motes.draw(canvas, seconds, light = !dark)
                canvas.restore()
            }
            if (BuildConfig.DEBUG) logCost(cost, motes, began, System.nanoTime())
        }
        scale(unit, unit, pivot = Offset.Zero) {
            // A TV switches with the colours, in the same frame
            val share = if (still) (if (dark) 1f else 0f) else darkness.value
            if (share == 0f || share == 1f) return@scale picture(dark = share == 1f)
            // The new picture under the old one, which goes
            picture(dark)
            fading.alpha = if (dark) 1f - share else share
            drawIntoCanvas { canvas ->
                canvas.saveLayer(Rect(0f, 0f, w, h), fading)
                picture(!dark)
                canvas.restore()
            }
        }
    }
}

/**
 * The dust is made once per view size and kept for the process: switching PC <-> PlayStation composes the background anew,
 * and making ~49 000 motes then (with the garbage it leaves) jerked the cross-fade. [prewarm] makes it early, off the main
 * thread, while the PC start screen shows.
 */
internal object PsDustCache {
    private var size = IntSize.Zero
    @Volatile private var dust: PsDust? = null
    private val lock = kotlinx.coroutines.sync.Mutex()

    fun ready(viewSize: IntSize): PsDust? = dust?.takeIf { size == viewSize }

    suspend fun get(viewSize: IntSize): PsDust = lock.withLock {
        ready(viewSize) ?: withContext(Dispatchers.Default) {
            val unit = min(viewSize.width / W, viewSize.height / H)
            PsDust(viewSize.width / unit * PICTURE, viewSize.height / unit * PICTURE, unit / PICTURE)
        }.also { dust = it; size = viewSize }
    }

    suspend fun prewarm(viewSize: IntSize) {
        if (viewSize.width > 0 && viewSize.height > 0) get(viewSize)
    }
}

private const val W = 960f
private const val H = 540f

/** Picture px (the prototype's 1920 × 1080) per canvas unit. */
private const val PICTURE = 2f

/** The share of the base's light under the dust. */
private const val BASE = .82f

/** [colour] at [strength] of its light, at the base's share, through the prototype's tone curve 1 − exp(−1.35 c). */
private fun lit(colour: Color, strength: Float = 1f): Color {
    val gain = -1.35f * BASE * strength
    return Color(1f - exp(gain * colour.red), 1f - exp(gain * colour.green), 1f - exp(gain * colour.blue))
}

private val NAVY_TOP = lit(hsl(222f, 82f, 7f))
private val NAVY_BOTTOM = lit(hsl(226f, 88f, 3f))
private val GLOW_BLUE = lit(hsl(214f, 100f, 50f), .24f)
private val GLOW_CYAN = lit(hsl(192f, 90f, 55f), .16f)
// The first line's colour as the prototype shows it (the line over its own glow, toned): a light teal blue
private val RIBBON_LINE = lit(hsl(196f, 85f, 64f), .62f)
// The second line is gold (prototype `ps-zlata-1`): it covers what is under it, for gold added to the blue turns white
private val RIBBON_GOLD = Color(.97f, .77f, .38f, .85f)
private val RIBBON_GLOW = arrayOf(lit(hsl(196f, 85f, 60f), .1f), lit(Color(1f, .68f, .3f), .12f))

/** Adds one frame's drawing time to [cost] (sum, worst, frames, last log; ns) and logs the minute's figures when it is over. */
private fun logCost(cost: LongArray, dust: PsDust, began: Long, ended: Long) {
    val took = ended - began
    cost[0] += took
    if (took > cost[1]) cost[1] = took
    cost[2]++
    if (cost[3] == 0L) cost[3] = ended
    if (ended - cost[3] < 60_000_000_000L) return
    Log.d("PsBackground", "dust: ${dust.candidates} motes, frame drew ${dust.drawnPoints} points, ${dust.drawnSprites} sprites, " +
        "${dust.drawnGlints} glint lines; CPU ${"%.2f".format(cost[0] / 1e6 / cost[2])} ms average, ${"%.2f".format(cost[1] / 1e6)} ms worst over ${cost[2]} frames") // l10n-ignore
    cost[0] = 0; cost[1] = 0; cost[2] = 0; cost[3] = ended
}

/** A wide PlayStation-blue light that wanders slowly behind the content, a cooler one opposite it. */
private fun DrawScope.drawGlow(w: Float, h: Float, t: Float) {
    val a = Offset(w * (.62f + .14f * sin(t * .07f)), h * (.42f + .12f * cos(t * .05f)))
    drawRect(Brush.radialGradient(0f to GLOW_BLUE, 1f to GLOW_BLUE.copy(alpha = 0f), center = a, radius = w * .55f), size = Size(w, h), blendMode = BlendMode.Plus)
    val b = Offset(w * (.22f + .1f * cos(t * .06f)), h * (.8f + .08f * sin(t * .08f)))
    drawRect(Brush.radialGradient(0f to GLOW_CYAN, 1f to GLOW_CYAN.copy(alpha = 0f), center = b, radius = w * .42f), size = Size(w, h), blendMode = BlendMode.Plus)
}

/** The height of line [i] at [x]. */
private fun ribbon(x: Float, y0: Float, sp: Float, t: Float, i: Int) = y0 + sin(x * .0052f + t * sp + i * 2.1f) * 52f + sin(x * .011f - t * sp * 1.4f) * 16f

/** Two thin lines of light that sweep across the screen in long waves (owner, 2026-11-23: no wide blue band), a blue one and a gold one over a wide soft light. */
private fun DrawScope.drawRibbons(w: Float, h: Float, t: Float, path: Path) {
    for (i in 0 until 2) {
        val y0 = h * (.58f + i * .16f)
        val sp = .16f + i * .07f
        path.rewind()
        var x = -40f
        path.moveTo(x, y0)
        while (x <= w + 40f) {
            path.lineTo(x, ribbon(x, y0, sp, t, i))
            x += 16f
        }
        val glow = RIBBON_GLOW[i]
        drawPath(path, Brush.horizontalGradient(0f to glow.copy(alpha = 0f), .5f to glow, 1f to glow.copy(alpha = 0f), startX = 0f, endX = w),
            style = Stroke(7f), blendMode = BlendMode.Plus)
        if (i == 0) drawPath(path, Brush.horizontalGradient(0f to RIBBON_LINE.copy(alpha = 0f), .5f to RIBBON_LINE, 1f to RIBBON_LINE.copy(alpha = 0f), startX = 0f, endX = w),
            style = Stroke(1.4f), blendMode = BlendMode.Plus)
        else {
            drawPath(path, Brush.horizontalGradient(0f to RIBBON_GOLD.copy(alpha = 0f), .435f to RIBBON_GOLD, .565f to RIBBON_GOLD, 1f to RIBBON_GOLD.copy(alpha = 0f), startX = 0f, endX = w),
                style = Stroke(1.6f))
            drawIntoCanvas { PsGoldLight.draw(it, w) { x -> ribbon(x, y0, sp, t, i) } }
        }
    }
}

/**
 * The wide soft gold light along the second line (prototype `ps-zlata-1`): one texture of its fall across the line, drawn as sheared strips
 * in one vertex draw, stronger towards the middle of the screen.
 */
private object PsGoldLight {
    /** How far it reaches over and under the line, and a strip's width, units: narrow enough that two neighbours differ by one step of colour at most. */
    private const val UP = 24f
    private const val DOWN = 300f
    private const val STEP = 8f
    private const val STRENGTH = .34f
    private const val TEXTURE = 512
    private val COLOUR = lit(Color(.97f, .7f, .3f))
    private val renderer = PsDustRenderer(1f, 1f)
    private val fall = ByteArray(TEXTURE * TEXTURE) { at ->
        val s = (at / TEXTURE + .5f) / TEXTURE * (UP + DOWN) - UP
        // To exactly nothing at the lower edge
        val light = if (s > 0f) exp(-s / 70f) - exp(-DOWN / 70f) * s / DOWN else exp(-s * s / 60f)
        (light.coerceIn(0f, 1f) * 255f).roundToInt().toByte()
    }.let { psDustSprite(TEXTURE, it) }

    inline fun draw(canvas: androidx.compose.ui.graphics.Canvas, w: Float, line: (Float) -> Float) {
        var x = 0f
        var y = line(0f)
        while (x < w) {
            val next = x + STEP
            val nextY = line(next)
            val light = STRENGTH * (1f - abs((x + next) / w - 1f)).coerceAtLeast(0f)
            renderer.band(fall, x, y, next, nextY, UP, DOWN, Color(COLOUR.red * light, COLOUR.green * light, COLOUR.blue * light).toArgb())
            x = next
            y = nextY
        }
        renderer.finish(canvas, add = true)
    }
}
