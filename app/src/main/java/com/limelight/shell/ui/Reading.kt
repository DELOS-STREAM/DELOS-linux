package com.limelight.shell.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/**
 * A value that is measured while the player looks. [text]: null while it is on its way; [silent]: it says that no answer came. [widest]: the longest texts
 * it may have; it always takes the room of the longest, so nothing beside it moves.
 */
@Immutable
data class Reading(val text: String?, val silent: Boolean = false, val widest: List<String>)

/**
 * The orbit, the small loading circle in a line of text, and its change into the value (owner, 2026-12-29; prototype `build/kolecko-1`, variant B): a function of
 * time alone. Lengths in em of the text.
 */
internal object Orbit {
    private const val AT = 24f
    const val SIZE = 22 / AT
    const val STROKE = 1.75f / AT
    const val PATH = 11 / AT
    const val DOT = 3.6f / AT
    const val PERIOD_MS = 1_800L
    /** Where the dot starts, and rests when nothing moves; degrees, clockwise from three o'clock. */
    const val REST = -34f
    /** The change into the value is over. */
    const val DONE_MS = 520

    /** [ring], [dot], [text]: how much of each is seen. */
    data class Look(val angle: Float, val scale: Float, val ring: Float, val dot: Float, val text: Float)

    /** [nowMs]: one clock for every circle on the screen. [ageMs]: since the answer came, null while it is on its way. [calm]: the light look or reduced motion. */
    fun look(nowMs: Long, ageMs: Float?, silent: Boolean, calm: Boolean): Look {
        val angle = if (calm) REST else REST + nowMs % PERIOD_MS * 360f / PERIOD_MS
        if (ageMs == null) return Look(angle, 1f, 1f, 1f, 0f)
        fun part(delay: Int, length: Int) = Motion.Ease.transform(((ageMs - delay) / length).coerceIn(0f, 1f))
        return when {
            calm -> (1f - part(0, Motion.INFO_OUT)).let { Look(angle, 1f, it, it, part(Motion.INFO_IN_DELAY, Motion.FADE)) }
            silent -> (1f - part(Motion.INFO_OUT, Motion.INFO_OUT)).let { Look(angle, 1f, it, it * (1f - part(0, Motion.INFO_OUT)), part(200, Motion.FADE)) }
            else -> (1f - part(40, 140)).let { Look(angle, Motion.lerp(1f, .6f, part(0, 200)), it, it, part(130, Motion.FADE)) }
        }
    }
}

/** Draws [reading] at the end of its room: the [Orbit] until its text is there, then the text. */
@Composable
fun ReadingView(reading: Reading, style: TextStyle, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val calm = LocalReducedMotion.current || TvLook.on
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val figures = style.copy(fontFeatureSettings = "tnum")
    val em = with(density) { style.fontSize.toPx() }
    val rooms = remember(reading.widest, figures, density) { reading.widest.map { measurer.measure(it, figures, maxLines = 1, softWrap = false) } }
    val width = maxOf(ceil(Orbit.SIZE * em).toInt(), rooms.maxOf { it.size.width })
    // The digits' own middle, not the line's
    val middle = rooms.first().firstBaseline - .35f * em

    // A value that was there from the start simply stands there
    var age by remember { mutableStateOf(if (reading.text != null) Orbit.DONE_MS.toFloat() else null) }
    val now = remember { mutableLongStateOf(0L) }
    val waits = reading.text == null
    LaunchedEffect(waits) {
        if (waits) age = null
        else if (age == null) animate(0f, Orbit.DONE_MS.toFloat(), animationSpec = tween(Orbit.DONE_MS, easing = LinearEasing)) { value, _ -> age = value }
    }
    val turns = !calm && age.let { it == null || it < Orbit.DONE_MS }
    if (turns) LaunchedEffect(Unit) { inEffectFrames { while (true) withFrameNanos { now.longValue = it / 1_000_000 } } }

    Box(modifier.size(with(density) { width.toDp() }, with(density) { rooms.maxOf { it.size.height }.toDp() }), contentAlignment = Alignment.TopEnd) {
        if (age.let { it == null || it < Orbit.DONE_MS }) Canvas(Modifier.fillMaxSize()) {
            val look = Orbit.look(now.longValue, age, reading.silent, calm)
            if (look.ring <= 0f) return@Canvas
            val centre = Offset(size.width - Orbit.SIZE / 2 * em, middle)
            val stroke = Orbit.STROKE * em
            drawCircle(colors.text2.copy(alpha = colors.text2.alpha * (if (colors.dark) .90f else .68f) * look.ring), (Orbit.SIZE * em - stroke) / 2 * look.scale, centre, style = Stroke(stroke * look.scale))
            val at = look.angle * PI.toFloat() / 180
            drawCircle(colors.accent.copy(alpha = colors.accent.alpha * look.dot), Orbit.DOT * em * look.scale, centre + Offset(cos(at), sin(at)) * (Orbit.PATH * em * look.scale))
        }
        if (reading.text != null) BasicText(reading.text, Modifier.graphicsLayer { alpha = Orbit.look(0L, age ?: 0f, reading.silent, calm).text }, maxLines = 1, softWrap = false, style = figures)
    }
}
