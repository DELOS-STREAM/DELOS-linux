package com.limelight.shell.ui

import androidx.compose.runtime.Immutable

/**
 * The focus spacing rule (docs/GUI.md, "Focus spacing"): a focused element's ring, glow and lift never touch or overlap the
 * next focusable element. Two focusable siblings sit at least [FocusLook.minGap] apart: twice the [FocusLook.reach] of their
 * focus look plus [CLEAR] stage pixels of clear space, and never less than the reach plus [AIR] (the focus air). A group with a fixed
 * gap takes it from here (a [FocusGap] or [FocusLook.minGap]); rows and stacks of controls breathe instead ([Breathing]: they rest at
 * their own gap and open beside the focused element). FocusSpacingTest and BreathingTest check them against the looks.
 */
object FocusSpacing {
    /** Clear space that always stays between a focused element's look and its neighbour, stage pixels. */
    const val CLEAR = 8f

    /**
     * Focus air (docs/DESIGN_SYSTEM.md, owner 2026-12-15): a focused element's outer focus edge (its growth and ring, not the soft
     * glow) keeps at least this far from a neighbour at rest in the same row or column and from its own label. Stage pixels, so
     * 24 × the interface size on the screen.
     */
    const val AIR = 24f

    /** [focusEffects]' default look: 1.055, a 5 px band 5 px outside (the covers). */
    val TILE = FocusLook(scale = 1.055f, outset = 5f, band = 5f)

    /** A [PillButton]: 1.08, a 4 px band 4 px outside. */
    val PILL = FocusLook(scale = 1.08f, outset = 4f, band = 4f)

    /** The overview's shared ring: a 4 px band [RingStyle] pad outside the part's scaled bounds (screens/OverviewFocus.kt). */
    fun overview(scale: Float, pad: Float) = FocusLook(scale = scale, outset = pad, band = 4f, ringScales = false)
}

/**
 * How far a focused element's look reaches past its edge at rest: it grows to [scale] around its center and draws a ring
 * [band] wide, [outset] outside its edge (a negative outset: inside it). [ringScales]: the ring is drawn inside the element's
 * scaled layer and grows with it ([focusEffects]); otherwise it is drawn around the scaled bounds (a gliding ring or plate).
 * Sizes in stage pixels.
 */
@Immutable
data class FocusLook(val scale: Float, val outset: Float = 0f, val band: Float = 0f, val ringScales: Boolean = true, val drops: Float = Mercury.fitting(band)) {
    /** Its ring, as [focusEffects] and the hosts draw it. */
    val ring: FocusRing get() = FocusRing(band, outset, drops)

    /**
     * The [reach] with the border's highest drop on it ([Mercury]): it runs into the focus air, but leaves at least [Mercury.AIR] of it, and in
     * a dense group touches neither a neighbour nor the list's clip ([drops]: the share of a whole drop's height).
     */
    fun tip(size: Float): Float = reach(size) + if (band > 0f) Mercury.past((if (ringScales) scale else 1f) * band, drops) else 0f

    /** The reach toward a neighbour of an element [size] long along that axis (an inset ring: negative). */
    fun reach(size: Float): Float {
        val ring = if (band > 0f) outset + band else 0f
        return (scale - 1f) * size / 2f + (if (ringScales) scale else 1f) * ring
    }

    /**
     * The smallest gap between two such elements, the longer one [size] long along the axis: a focused one and one growing or
     * shrinking beside it keep [FocusSpacing.CLEAR] apart, and the focused one's edge keeps [FocusSpacing.AIR] from one at rest.
     */
    fun minGap(size: Float): Float = maxOf(clearGap(size), reach(size) + FocusSpacing.AIR)

    /**
     * The gap of a dense group that keeps only the clear space, not the focus air: a list whose rows share one gliding plate and a grid
     * of keys (docs/DESIGN_SYSTEM.md, "Focus air"; exempt until the owner decides).
     */
    fun clearGap(size: Float): Float = 2f * reach(size) + FocusSpacing.CLEAR

    /** What stays between the focused element's outer focus edge, [size] long along the axis, and a neighbour at rest [gap] away. */
    fun air(size: Float, gap: Float): Float = gap - reach(size)

    /**
     * The [reach] at the top of the focus spring ([EaseSpring] overshoots by [Motion.SPRING_PEAK] of its way): how far the edge gets
     * before it settles, also when the focus comes back while the element still springs back below its size at rest (from up to
     * SPRING_PEAK of the growth under it, the spring overshoots that much more). A breathing row opens by this ([Breathing.target]), so
     * its neighbours never follow the overshoot back.
     */
    fun peakReach(size: Float): Float {
        val p = Motion.SPRING_PEAK
        return copy(scale = 1f + (scale - 1f) * (1f + p + p * p)).reach(size)
    }
}

/** A group of focusable siblings with a fixed [gap]: their [look] and the longest of them, [size], along the axis. */
@Immutable
data class FocusGap(val look: FocusLook, val size: Float, val gap: Float) {
    val minGap: Float get() = look.minGap(size)

    /** The focus air of the group: what stays between the focused one's edge and its neighbour at rest. */
    val air: Float get() = look.air(size, gap)
}

