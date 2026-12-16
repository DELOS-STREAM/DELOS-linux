package com.limelight.shell.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import kotlin.math.pow

/**
 * The intro's shockwave (owner, 2026-11-24): when the logo's ring closes, a pulse runs out from it and bends what lies under it (the
 * shell's animated background) like a lens. It leaves fast over its first fifth, then eases out along a smooth curve, slowing until it
 * reaches every corner of the screen, and fades on the way. The ring's dust rides it out (WelcomeIntro). [progress] is 0 to 1 while it
 * runs, below 0 otherwise; [center] and [start] (the ring's centre and radius) are window pixels. Where the platform runs shaders (Android 13+, desktop Skia).
 */
object Shockwave {
    const val DURATION_MS = 3600f

    /** How far past the farthest corner the front runs before it ends, in pixels, so nothing is left at the edge. */
    const val OVERSHOOT = 160f

    /** The pixels from [c] to the farthest corner of a [width] by [height] box plus [OVERSHOOT]. */
    fun reach(c: Offset, width: Float, height: Float): Float =
        kotlin.math.hypot(maxOf(c.x, width - c.x), maxOf(c.y, height - c.y)) + OVERSHOOT

    /** The front's radius at [p] (0..1) from [c] in a [width] by [height] box. */
    fun radius(p: Float, c: Offset, width: Float, height: Float): Float = start + (reach(c, width, height) - start) * front(p)

    /**
     * [center] in the coordinates of the layout [coords] belongs to. A layer or canvas that is not at the window's origin (a
     * letterboxed or simulated stage, a square screen's centred stage) draws in its own pixels: the window pixels would put the
     * pulse beside the ring.
     */
    fun localCenter(coords: LayoutCoordinates?): Offset = coords?.takeIf { it.isAttached }?.windowToLocal(center) ?: center

    var progress by mutableFloatStateOf(-1f)
    var center by mutableStateOf(Offset.Zero)
    var start by mutableFloatStateOf(0f)

    /** The front's share of the way to the farthest corner at [p] (0..1): a fast start over the first fifth, then a smooth slowing. */
    fun front(p: Float): Float = if (p < .2f) .38f * (p / .2f) else .38f + .62f * (1f - (1f - (p - .2f) / .8f).pow(2.4f))

    /** The warp on a full-stage layer while the pulse runs, centred on the ring in the layer's own pixels. */
    fun Modifier.shockwave(): Modifier {
        var coords: LayoutCoordinates? = null
        return onGloballyPositioned { coords = it }.graphicsLayer {
            val p = progress
            renderEffect = if (p < 0f || p > 1f) null else {
                val fade = (1f - p).pow(1.4f)
                val c = localCenter(coords)
                shockwaveEffect(c, radius(p, c, size.width, size.height), lensWidth = 90f + 220f * p, strength = 90f * fade, light = .14f * fade, size = size)
            }
        }
    }

    internal const val SHADER = """
        uniform shader content;
        uniform float2 center;
        uniform float radius;
        uniform float width;
        uniform float strength;
        uniform float light;
        // The layer's size: a sample bent past its edge is taken from the edge, never from outside the layer, where nothing is
        // drawn (Skia on the desktop reads transparent there and the background's edges waved over black)
        uniform float2 size;
        half4 main(float2 p) {
            float2 d = p - center;
            float dist = length(d);
            float x = (dist - radius) / width;
            // A lens profile: pushes outward just ahead of the front, pulls inward behind it
            float bend = x * exp(-x * x) * 1.65;
            float2 dir = dist > 0.001 ? d / dist : float2(0.0);
            half4 c = content.eval(clamp(p - dir * bend * strength, float2(0.5), size - 0.5));
            c.rgb += half3(exp(-x * x * 2.0) * light);
            return c;
        }
    """
}
