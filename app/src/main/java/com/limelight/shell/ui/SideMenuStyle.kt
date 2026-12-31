package com.limelight.shell.ui

/**
 * Width of the side menu in stage pixels (the prototype's 620 plus room for the longest quick-setting row, Background
 * with Caustics, at the largest interface scale: the row's label and value need about 402 stage pixels at 130 % and
 * the panel leaves 680 - 248 = 432).
 */
internal const val SIDE_MENU_WIDTH = 680f

/** The gap between the side menu's edges and its content, on all four sides, stage pixels. */
internal const val SIDE_MENU_PADDING = 40f

/** The widest the side menu grows for its header's texts, as a share of the stage's width (never narrower than [SIDE_MENU_WIDTH]). */
internal const val SIDE_MENU_MAX_SHARE = .6f

/**
 * The side menu's width on this stage, stage pixels: [SIDE_MENU_WIDTH], or wider when the header's texts at their full size need more
 * ([need], from `sideMenuHeaderNeed`: a long streaming time, a long last-stream text, a long language, a large interface scale), up to
 * [SIDE_MENU_MAX_SHARE] of the stage (L5: the layout makes room, the text keeps its size).
 */
internal fun sideMenuWidth(need: Float, stageWidth: Float): Float {
    val wanted = need + 2 * SIDE_MENU_PADDING
    return wanted.coerceIn(SIDE_MENU_WIDTH, maxOf(SIDE_MENU_WIDTH, stageWidth * SIDE_MENU_MAX_SHARE))
}

/** How far the box slides as it comes and goes, a share of its own width. */
internal const val SIDE_BOX_SLIDE = .1f

/** The side menu panel's place on the stage, stage pixels from the stage's top left. */
data class SideMenuFrame(val left: Float, val top: Float, val width: Float, val height: Float) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
}

/**
 * The one look of the side menu on every device and window (owner, 2026-12-30: as on the iPad, no full-height panel any more): a rounded
 * glass box that floats inside the screen's edges. What does not fit scrolls inside it. Shared by Android and the desktop.
 */
object SideMenuStyle {
    /** The box's gap to the left, top and bottom edges beyond their safe areas, stage pixels (`SideMenuStyle.swift · inset`). */
    const val INSET = 48f

    /** The box's corner radius, stage pixels (`SideMenuStyle.swift · radius`). */
    const val RADIUS = 40f

    /** The box's scale when it begins to materialise and when it has gone back into the edge (`TopNav.swift · materialScale`). */
    const val FROM_SCALE = .9f

    /** How blurred the box is when it begins to materialise and when it has dissolved, stage pixels (`TopNav.swift · materialBlur`). */
    const val BLUR = 24f

    /**
     * The layer the box fades in, stage pixels from the stage's top left: a layer that is not fully opaque cuts off what lies outside it, so it
     * holds the whole box where [frame] puts it and the blur round it.
     */
    fun layer(frame: SideMenuFrame): SideMenuFrame = SideMenuFrame(0f, 0f, frame.right + INSET, frame.bottom + INSET)

    /** Under this height the header leaves the rows less than two and a half places, so it scrolls with them. */
    const val HEADER_STANDS = 600f

    /** The shorter side in dp from which a window is large, a tablet's (`Stage.swift · largeWindow`). */
    private const val LARGE_WINDOW_DP = 600f

    fun largeWindow(stage: StageMetrics): Boolean = minOf(stage.stageWidth, stage.stageHeight) * stage.dpPerPx >= LARGE_WINDOW_DP

    /**
     * The box's frame for a header that needs [need] (`sideMenuHeaderNeed`). The top and bottom gaps are [INSET] beyond the deeper of their
     * two safe areas, the left one beyond the deepest of all three: the same on three sides, but a phone's cutout on the left costs no height (a TV's frame counts whole).
     * [bottomReserve] is what the box keeps clear at the bottom (a compact stage's hint bar): it stands [INSET] above it. Never wider than the
     * stage leaves it.
     */
    fun frame(stage: StageMetrics, need: Float, bottomReserve: Float = 0f): SideMenuFrame {
        val gap = INSET + maxOf(stage.safe.top, stage.safe.bottom, stage.frame.left)
        val left = INSET + maxOf(stage.safe.left, stage.safe.top, stage.safe.bottom)
        val bottom = maxOf(gap, bottomReserve + INSET)
        val width = sideMenuWidth(need, stage.stageWidth).coerceAtMost(stage.stageWidth - left - INSET - stage.safe.right)
        return SideMenuFrame(left, gap, width, stage.stageHeight - gap - bottom)
    }
}
