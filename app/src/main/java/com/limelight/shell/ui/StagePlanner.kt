package com.limelight.shell.ui

import androidx.compose.runtime.Immutable
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** How the window's shape relates to the 16:9 the approved prototype is drawn for. */
enum class StageShape {
    /** Wider than 16:9 (20:9 phones in a grip, 21:9). */
    WIDE,

    /** 16:9 within [StagePlanner.STANDARD_TOLERANCE]: the prototype. */
    STANDARD,

    /** Narrower than 16:9 down to 4:3 (16:10, 3:2, 5:3, 4:3). */
    TALL,

    /**
     * Too few stage pixels across or down for the prototype's layout (the legibility floor shrank the stage: a phone in landscape, a
     * low window), or squarish.
     */
    COMPACT,
}

/** What [StagePlanner.plan] decides for one window. */
@Immutable
data class StagePlan(
    /** Dp per stage pixel. */
    val dpPerPx: Float,
    /** Size of the stage in stage pixels: the window divided by [dpPerPx]. 1920 × 1080 at 16:9 when nothing is floored. */
    val stageWidth: Float,
    val stageHeight: Float,
    val shape: StageShape,
    /** A TV's title-safe frame in stage pixels ([StagePlanner.TV_FRAME_X], [StagePlanner.TV_FRAME_Y]); zero on every other device. */
    val frame: StageInsets = StageInsets.None,
    /** The smallest text and icon size, dp: a TV's ([StagePlanner.TV_MIN_TEXT]) or, on every other device, [StagePlanner.minText]. */
    val minTextDp: Float = 0f,
) {
    /**
     * The stage of a window planned like this whose display cutout is [cutout]. Every stage DELOS draws on comes from here (the shell's, the
     * stream menu's, the statistics', the volume dial's), so a TV's frame and smallest text are the same in all of them.
     */
    fun metrics(cutout: StageInsets = StageInsets.None): StageMetrics =
        StageMetrics(dpPerPx, stageWidth, stageHeight, shape, cutout.atLeast(frame), frame = frame, minTextDp = minTextDp)
}

/** What sizes the stage besides the window: the panel's physical size and Settings → Appearance → Interface size. */
@Immutable
data class StageSizing(
    /**
     * Millimetres per dp on the window's panel ([panelMmPerDp]); null where it is unknown, implausible or not a panel held in the
     * hands (a TV, a monitor): the stage then follows dp alone, as before.
     */
    val mmPerDp: Float? = null,
    /** The interface size: 1 is Automatic, 0.8–1.2 a smaller or larger interface ([com.limelight.shell.settings.InterfaceSize]). */
    val size: Float = 1f,
    /** The window is a TV's: its stage pixel takes [TV_FIT_SHARE] of the window's fit, and the plan has a TV's frame and smallest text. */
    val tv: Boolean = TvLook.on,
) {
    companion object {
        /**
         * A TV is the largest screen DELOS runs on: its stage holds 2807 × 1579 stage pixels, so inside its title-safe frame
         * ([StagePlanner.TV_FRAME_X]) every screen takes its tablet layout with all of its information, as on an iPad (owner, 2026-12-24).
         * Apple TV has the same number (Stage.swift · StageSizing.tvFitShare).
         */
        const val TV_FIT_SHARE = .684f
    }
}

/**
 * Turns the size of the window in dp into the stage every screen is laid out on: how many stage pixels fit across and down,
 * what one stage pixel is in dp, and which [StageShape] layout family applies.
 *
 * The stage grows with the window, as before: `dpPerPx = min(w / 1920, h / 1080)` fits the 1920 × 1080 prototype inside the
 * window, and the other axis simply holds more stage pixels (4:3 = 1920 × 1440, 21:9 = 2520 × 1080).
 *
 * **Legibility floor** ([MIN_DP_PER_PX]): on a window that is small in dp that rule would shrink text below what is readable,
 * because the scale follows the pixel count, not the physical size. The reference is the AYN Odin 2 Portal, the device the UI was
 * designed on: 1920 × 1080 px at the density Android reports for it, 369 dpi (2.306 px per dp), is 1920 / 2.306 = 832.5 × 468.3 dp,
 * so one stage pixel is 832.5 / 1920 = 0.4336 dp there (body text of 21 stage px = 9.1 dp). Android's reported density is the
 * only size information an app gets, and it is what every other dp in the system is relative to, so a window whose stage pixel
 * would be smaller than 0.4336 dp has text that is smaller than on the Odin. The floor is 0.43, a hair (0.8 %) below the Odin's
 * 0.4336, so the Odin and every window at least as large in dp (16:9 and 825.6 dp wide or more) keep `min(w / 1920, h / 1080)`
 * exactly; below it the scale stays at 0.43 and the stage shrinks (fewer stage pixels across), which is real reflow, not scaling.
 *
 * **Physical size** (owner, 2026-12-18): a reported density is the vendor's choice, so the same dp is a different size on different
 * panels (the Odin reports 369 dpi for a 319 ppi panel; a 3.5 in handheld's text came out at 64 % of the Odin's). Where the panel's real
 * size is known ([StageSizing.mmPerDp]), a stage pixel is as large as on the Odin, [REFERENCE_MM_PER_PX]: the text is the Odin's size
 * on every handheld, phone and tablet. A window with more room grows the stage as before, up to [maxPhysical] of that size: a handheld's
 * text at most 120 % ([MAX_PHYSICAL]), a tablet's, held further away, at most 145 % ([MAX_PHYSICAL_TABLET]; owner, 2026-12-18, #306);
 * beyond it the stage holds more stage pixels. The stage never gets smaller than [MIN_STAGE_WIDTH] ×
 * [MIN_STAGE_HEIGHT], the room the compact layouts are built for: below it the text gets smaller instead (a 3.5 in 960 × 640 panel:
 * 86 % of the Odin's). [StageSizing.size] scales the whole result, the stage reflowing with it.
 */
object StagePlanner {
    const val STAGE_WIDTH = 1920f
    const val STAGE_HEIGHT = 1080f

    /** Minimum dp per stage pixel where the panel's size is unknown: 0.43, 0.8 % below the Odin 2 Portal's 832.5 dp / 1920 = 0.4336. */
    const val MIN_DP_PER_PX = 0.43f

    /** A stage pixel on the Odin 2 Portal's panel (1920 px across 152.9 mm, xdpi 318.976): millimetres. */
    const val REFERENCE_MM_PER_PX = 25.4f / 318.976f

    /**
     * The largest physical size of a stage pixel when the window has room for more, as a share of [REFERENCE_MM_PER_PX]: a handheld's
     * (under [TABLET_RAMP_FROM] inches across).
     */
    const val MAX_PHYSICAL = 1.2f

    /** [MAX_PHYSICAL] of a tablet ([TABLET_INCHES] across and more): it is held further away than a handheld (owner, 2026-12-18, #306). */
    const val MAX_PHYSICAL_TABLET = 1.45f

    /**
     * Between these diagonals (inches) the cap rises linearly from [MAX_PHYSICAL] to [MAX_PHYSICAL_TABLET], so no panel size makes the
     * text jump.
     */
    const val TABLET_RAMP_FROM = 8f
    const val TABLET_INCHES = 9f

    private const val MM_PER_INCH = 25.4f

    /**
     * How far under [REFERENCE_MM_PER_PX] a stage pixel may be before the stage shrinks: 1 %, so the Odin itself (its x and y dpi
     * differ by 0.6 %, their average gives a stage of 1914 px) and panels within a hair of it keep the exact 1920 × 1080 fit and its layouts.
     */
    const val PHYSICAL_TOLERANCE = .99f

    /**
     * The smallest stage, stage pixels: the compact layouts' verified room (the 3:2 Pocket Micro's 1080 × 720). Smaller windows shrink the
     * text instead.
     */
    const val MIN_STAGE_WIDTH = 1080f
    const val MIN_STAGE_HEIGHT = 720f

    /** A stage narrower than this (stage pixels) is [StageShape.COMPACT]. */
    const val COMPACT_STAGE_WIDTH = 1500f

    /**
     * A stage lower than this (stage pixels) is [StageShape.COMPACT] too (owner, 2026-12-18): the standard header and tabs leave a
     * phone in landscape (16:9 about 1523 × 856, 20:9 about 2128 × 956) two settings rows; the compact layouts are built for that.
     */
    const val COMPACT_STAGE_HEIGHT = 960f

    /** Relative tolerance around 16:9 that still counts as [StageShape.STANDARD] (1920 × 1056 with a bar; up to 1.83:1). */
    const val STANDARD_TOLERANCE = 0.03f

    /** The lower end of [StageShape.TALL]: 4:3, with the same tolerance. Narrower (5:4, 1:1) is [StageShape.COMPACT]. */
    const val TALL_LIMIT = 4f / 3f

    private const val STANDARD_ASPECT = 16f / 9f

    /**
     * A TV's title-safe frame, which content keeps within: a TV may cut the edges of the picture off (overscan). Shares of the window's
     * width (each side) and height (above and below): 45 and 30 dp of a 960 × 540 dp window, as Apple TV's 90 and 60 of 1920 × 1080 points
     * (owner, 2026-12-24; Stage.swift · tvTitleSafeArea).
     */
    const val TV_FRAME_X = 45f / 960f
    const val TV_FRAME_Y = 30f / 540f

    /**
     * A TV's smallest text and icon size, stage pixels at the Automatic interface size: the captions of the design, which was made for a
     * handheld (14 to 23), are hard to read from the sofa and are raised to it ([tpx]). A fixed size on the screen: the interface size does
     * not change it (Stage.swift · tvMinimumText).
     */
    const val TV_MIN_TEXT = 24f

    /**
     * The smallest text and icon size of every device but a TV: 11 dp, each 1/160 inch on the panel, Apple's 11 points (owner's rule for
     * small text, 2026-12-24, after a player found it "teeny tiny"; Stage.swift · minimumText). 21.9 stage px on the Odin.
     */
    const val MIN_TEXT = 11f

    /**
     * [MIN_TEXT] never makes a text larger than this, stage pixels: where a stage pixel is smaller than on the Odin (a 3.5 in panel, a small
     * interface size) a larger one would break the compact layouts and leave no difference between a note and the row it belongs to.
     */
    const val MAX_MIN_TEXT = 26f

    /** The nominal size of a dp, 1/160 inch: millimetres. */
    private const val MM_PER_NOMINAL_DP = MM_PER_INCH / 160f

    fun plan(widthDp: Float, heightDp: Float, sizing: StageSizing = StageSizing()): StagePlan {
        if (widthDp <= 0f || heightDp <= 0f) return StagePlan(1f, STAGE_WIDTH, STAGE_HEIGHT, StageShape.STANDARD)
        val fit = min(widthDp / STAGE_WIDTH, heightDp / STAGE_HEIGHT)
        // The window's diagonal in inches: the panel's, as the shell always runs in full screen
        val inches = sizing.mmPerDp?.let { hypot(widthDp, heightDp) * it / MM_PER_INCH } ?: 0f
        val share = if (sizing.tv) StageSizing.TV_FIT_SHARE else 1f
        val dpPerPx = minOf(automatic(fit, sizing.mmPerDp, inches, share) * sizing.size, widthDp / MIN_STAGE_WIDTH, heightDp / MIN_STAGE_HEIGHT)
        // The limiting axis is 1920 or 1080 stage pixels exactly, not w / (w / 1920) with its rounding error
        val stageWidth = snap(widthDp / dpPerPx, STAGE_WIDTH)
        val stageHeight = snap(heightDp / dpPerPx, STAGE_HEIGHT)
        val shape = classify(stageWidth, stageHeight)
        if (!sizing.tv) return StagePlan(dpPerPx, stageWidth, stageHeight, shape, minTextDp = minText(dpPerPx, sizing.mmPerDp, inches))
        val x = widthDp * TV_FRAME_X / dpPerPx
        val y = heightDp * TV_FRAME_Y / dpPerPx
        return StagePlan(dpPerPx, stageWidth, stageHeight, shape, StageInsets(x, y, x, y), TV_MIN_TEXT * automatic(fit, sizing.mmPerDp, inches, share))
    }

    /**
     * Dp per stage pixel at the Automatic interface size for a window whose 1920 × 1080 fit is [fit]: on a panel of known size, [inches]
     * across, the Odin's physical stage pixel, growing with the window up to [maxPhysical] of it; otherwise the fit, never under
     * [MIN_DP_PER_PX], times [fitShare].
     */
    fun automatic(fit: Float, mmPerDp: Float?, inches: Float, fitShare: Float = 1f): Float {
        if (mmPerDp == null || mmPerDp <= 0f) return max(fit, MIN_DP_PER_PX) * fitShare
        val reference = REFERENCE_MM_PER_PX / mmPerDp
        return fit.coerceIn(reference * PHYSICAL_TOLERANCE, reference * maxPhysical(inches))
    }

    /**
     * The smallest text on a stage of [dpPerPx], dp: [MIN_TEXT] at its physical size where the panel's is known, as much larger on a tablet as
     * its text is ([maxPhysical]), at most [MAX_MIN_TEXT] stage pixels. Like a TV's it is a fixed size on the screen, whatever the interface size.
     */
    fun minText(dpPerPx: Float, mmPerDp: Float?, inches: Float): Float {
        val dp = if (mmPerDp == null || mmPerDp <= 0f) MIN_TEXT else MIN_TEXT * MM_PER_NOMINAL_DP / mmPerDp * maxPhysical(inches) / MAX_PHYSICAL
        return min(dp, MAX_MIN_TEXT * dpPerPx)
    }

    /**
     * How large a stage pixel may grow on a panel [inches] across, as a share of [REFERENCE_MM_PER_PX]: [MAX_PHYSICAL] on a handheld,
     * [MAX_PHYSICAL_TABLET] from [TABLET_INCHES] up, a linear ramp between [TABLET_RAMP_FROM] and [TABLET_INCHES].
     */
    fun maxPhysical(inches: Float): Float {
        val t = ((inches - TABLET_RAMP_FROM) / (TABLET_INCHES - TABLET_RAMP_FROM)).coerceIn(0f, 1f)
        return MAX_PHYSICAL + (MAX_PHYSICAL_TABLET - MAX_PHYSICAL) * t
    }

    private fun snap(value: Float, target: Float) = if (abs(value - target) < 0.01f) target else value

    fun classify(stageWidth: Float, stageHeight: Float): StageShape {
        val aspect = stageWidth / stageHeight
        return when {
            stageWidth < COMPACT_STAGE_WIDTH || stageHeight < COMPACT_STAGE_HEIGHT -> StageShape.COMPACT
            abs(aspect - STANDARD_ASPECT) <= STANDARD_ASPECT * STANDARD_TOLERANCE -> StageShape.STANDARD
            aspect > STANDARD_ASPECT -> StageShape.WIDE
            aspect >= TALL_LIMIT * (1f - STANDARD_TOLERANCE) -> StageShape.TALL
            else -> StageShape.COMPACT
        }
    }

    /**
     * A cutout inset (pixels, as WindowInsets reports it) in stage pixels: pixels → dp by [density] (pixels per dp) → stage pixels
     * by [dpPerPx]. Zero stays exactly zero, so a device without a cutout is untouched.
     */
    fun insetToStage(pixels: Int, density: Float, dpPerPx: Float): Float =
        if (pixels <= 0 || density <= 0f || dpPerPx <= 0f) 0f else pixels / density / dpPerPx
}

/** The display cutout, or a TV's title-safe frame, in stage pixels on each edge: status bar, hint bar and edge-anchored content keep clear of it. */
@Immutable
data class StageInsets(val left: Float = 0f, val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f) {
    /** The same insets in a stage whose pixel is [factor] times as big (the zoomed bars of the interface scale). */
    fun dividedBy(factor: Float): StageInsets =
        if (factor == 1f || factor <= 0f) this else StageInsets(left / factor, top / factor, right / factor, bottom / factor)

    /** These insets, on each edge at least [other]'s. */
    fun atLeast(other: StageInsets): StageInsets =
        if (other == None) this else StageInsets(maxOf(left, other.left), maxOf(top, other.top), maxOf(right, other.right), maxOf(bottom, other.bottom))

    companion object {
        val None = StageInsets()
    }
}
