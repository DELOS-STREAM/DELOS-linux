package com.limelight.shell.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.cos
import kotlin.math.sqrt
import kotlin.math.sin

/**
 * The light of every glass surface on screen (docs/DESIGN_SYSTEM.md G1): Haze's light position, which places the glass's specular
 * highlight on its rim. Haze lights the rim where it faces the light along the line through the light and the surface's middle, so a
 * light [GLASS_LIGHT_DISTANCE] above the middle lights the top and the bottom of every rim and leaves its sides faint, as on an iPad
 * lying flat. Where the device tilts, [position] turns round the middle toward the raised side ([glassTiltDirection]), as iOS 26
 * turns Liquid Glass's highlights with the device (a phone or handheld, Android only: see [rememberGlassLight]). One light for a whole
 * screen tree ([LocalGlassLight]); Haze reads [align] while it draws, so a tilt redraws the glass and recomposes nothing.
 */
@Stable
open class GlassLight : Alignment {
    /** Where the light is in each surface, in alignment bias (a surface spans −1..1, y down). */
    internal val position = mutableStateOf(glassLightAt(0f))

    /** Whether this light follows the device; only then does glass report itself [shown] and [hidden]. */
    open val moves: Boolean get() = false

    /** Glass using this light appeared: a tilt light listens to its sensor only while some is on screen. */
    open fun shown() = Unit

    /** Glass using this light went. */
    open fun hidden() = Unit

    override fun align(size: IntSize, space: IntSize, layoutDirection: LayoutDirection): IntOffset {
        val p = position.value
        return IntOffset(((space.width - size.width) * (1f + p.x) / 2f).roundToInt(), ((space.height - size.height) * (1f + p.y) / 2f).roundToInt())
    }
}

/** The light that never moves: a TV, reduced motion, DELOS for Linux, and every glass outside the shell's screens. */
val StaticGlassLight = GlassLight()

/** The light of the glass in this tree ([GlassLight]). */
val LocalGlassLight = staticCompositionLocalOf { StaticGlassLight }

/** How far above a surface's middle its light rests, in bias: the top and bottom of the rim light up, its sides stay faint. */
internal const val GLASS_LIGHT_DISTANCE = .2f

/** The tilt (from lying flat) at which the light has turned all the way toward the raised side: small tilts move it clearly. */
internal const val GLASS_TILT_FULL_DEGREES = 18f

/** The share of the way to a new reading the light moves per reading (about 50 a second): a low-pass of some 0.1 s. */
internal const val GLASS_TILT_SMOOTHING = .2f

/** The smallest move of the light that is drawn, in bias; below it a still device redraws no glass. */
internal const val GLASS_TILT_STEP = .004f

private const val STANDARD_GRAVITY = 9.80665f

/** The light turned [degrees] clockwise from straight above the middle, [GLASS_LIGHT_DISTANCE] from it. */
internal fun glassLightAt(degrees: Float): Offset {
    val a = Math.toRadians(degrees.toDouble())
    return glassLightToward(Offset(sin(a).toFloat(), -cos(a).toFloat()))
}

/** The light [GLASS_LIGHT_DISTANCE] from the middle toward [direction] (screen axes, y down; straight up when it has no length). */
internal fun glassLightToward(direction: Offset): Offset {
    val length = sqrt(direction.x * direction.x + direction.y * direction.y)
    return if (length < 1e-4f || !length.isFinite()) Offset(0f, -GLASS_LIGHT_DISTANCE) else direction * (GLASS_LIGHT_DISTANCE / length)
}

/**
 * Which way the light lies for a gravity reading [gx], [gy] (m/s² along the device's natural x and y axes, the sensor's convention:
 * lying flat both are 0, upright the up axis reads +9.8) on a display turned [quarterTurns] from its natural orientation, as a direction
 * in screen axes (y down): toward the raised side of the screen, as iOS turns Liquid Glass's highlights. Lying flat it is straight up
 * (the rest); the more the device tilts, the more it turns toward the raised side, all the way at [GLASS_TILT_FULL_DEGREES], so a
 * tilt either way, forward, back or sideways, moves the light round the glass.
 */
internal fun glassTiltDirection(gx: Float, gy: Float, quarterTurns: Int): Offset {
    // The raised side in the display's own axes (y up), as Android's coordinate remapping for each rotation
    val (sx, sy) = when (quarterTurns and 3) {
        1 -> -gy to gx
        2 -> -gx to -gy
        3 -> gy to -gx
        else -> gx to gy
    }
    if (!sx.isFinite() || !sy.isFinite()) return Offset(0f, -1f)
    val length = sqrt(sx * sx + sy * sy)
    if (length < 1e-4f) return Offset(0f, -1f)
    val weight = (length / STANDARD_GRAVITY / sin(Math.toRadians(GLASS_TILT_FULL_DEGREES.toDouble())).toFloat()).coerceAtMost(1f)
    // The raised side's angle, clockwise from straight up, scaled by how far the device tilts
    val turn = kotlin.math.atan2(sx, sy) * weight
    return Offset(sin(turn), -cos(turn))
}

/** Smooths gravity readings into the light's position and tells which moves are worth a redraw ([GLASS_TILT_STEP]). */
internal class GlassTiltFilter {
    private var direction = Offset(0f, -1f)
    private var shown = glassLightAt(0f)

    /** The light's position after this reading, or null while it has moved less than a step since the last one drawn. */
    fun feed(gx: Float, gy: Float, quarterTurns: Int): Offset? {
        direction += (glassTiltDirection(gx, gy, quarterTurns) - direction) * GLASS_TILT_SMOOTHING
        val at = glassLightToward(direction)
        if (abs(at.x - shown.x) < GLASS_TILT_STEP && abs(at.y - shown.y) < GLASS_TILT_STEP) return null
        shown = at
        return at
    }

    /** Back to rest, as when the sensor stops. */
    fun reset() {
        direction = Offset(0f, -1f)
        shown = glassLightAt(0f)
    }
}
