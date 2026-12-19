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
import kotlin.math.sin

/**
 * The light of every glass surface on screen (docs/DESIGN_SYSTEM.md G1): Haze's light position, which places the glass's specular
 * highlight on its rim. Haze lights the rim where it faces the light along the line through the light and the surface's middle, so a
 * light [GLASS_LIGHT_DISTANCE] above the middle lights the top and the bottom of every rim and leaves its sides faint, as on an iPad
 * lying flat. Where the device tilts sideways, [position] turns round the middle toward the sky, up to [GLASS_TILT_MAX_DEGREES], as iOS 26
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

/** How far a full sideways tilt (the device on its side) turns the light round the middle. */
internal const val GLASS_TILT_MAX_DEGREES = 50f

/** The share of the way to a new reading the light moves per reading (about 50 a second): a low-pass of some 0.1 s. */
internal const val GLASS_TILT_SMOOTHING = .2f

/** The smallest move of the light that is drawn, in bias; below it a still device redraws no glass. */
internal const val GLASS_TILT_STEP = .004f

private const val STANDARD_GRAVITY = 9.80665f

/** The light turned [degrees] clockwise from straight above the middle, [GLASS_LIGHT_DISTANCE] from it. */
internal fun glassLightAt(degrees: Float): Offset {
    val a = Math.toRadians(degrees.toDouble())
    return Offset((GLASS_LIGHT_DISTANCE * sin(a)).toFloat(), (-GLASS_LIGHT_DISTANCE * cos(a)).toFloat())
}

/**
 * How far the light turns for a gravity reading [gx], [gy] (m/s² along the device's natural x and y axes, the sensor's convention:
 * lying flat both are 0, upright the up axis reads +9.8) on a display turned [quarterTurns] from its natural orientation: toward the
 * side the sky is on, in proportion to the sideways tilt. Tilting forward or back keeps it above the middle.
 */
internal fun glassTiltDegrees(gx: Float, gy: Float, quarterTurns: Int): Float {
    // The sky's sideways direction in the display's own axes, as Android's coordinate remapping for each rotation
    val side = when (quarterTurns and 3) {
        1 -> -gy
        2 -> -gx
        3 -> gy
        else -> gx
    }
    if (!side.isFinite()) return 0f
    return (side / STANDARD_GRAVITY).coerceIn(-1f, 1f) * GLASS_TILT_MAX_DEGREES
}

/** Smooths gravity readings into the light's turn and tells which moves are worth a redraw ([GLASS_TILT_STEP]). */
internal class GlassTiltFilter {
    private var degrees = 0f
    private var shown = glassLightAt(0f)

    /** The light's position after this reading, or null while it has moved less than a step since the last one drawn. */
    fun feed(gx: Float, gy: Float, quarterTurns: Int): Offset? {
        degrees += (glassTiltDegrees(gx, gy, quarterTurns) - degrees) * GLASS_TILT_SMOOTHING
        val at = glassLightAt(degrees)
        if (abs(at.x - shown.x) < GLASS_TILT_STEP && abs(at.y - shown.y) < GLASS_TILT_STEP) return null
        shown = at
        return at
    }

    /** Back to rest, as when the sensor stops. */
    fun reset() {
        degrees = 0f
        shown = glassLightAt(0f)
    }
}
