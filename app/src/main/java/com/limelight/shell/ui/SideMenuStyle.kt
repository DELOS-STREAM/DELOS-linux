package com.limelight.shell.ui

import kotlin.math.min

/**
 * Width of the side menu in stage pixels (the prototype's 620 plus room for the longest quick-setting row, Background
 * with Caustics, at the largest interface scale: the row's label and value need about 402 stage pixels at 130 % and
 * the panel leaves 680 - 248 = 432).
 */
internal const val SIDE_MENU_WIDTH = 680f

/** The side menu's horizontal padding inside the panel, each side, stage pixels (in the box: on all four sides). */
internal const val SIDE_MENU_PADDING = 40f

/** The widest the side menu grows for its header's texts, as a share of the stage's width (never narrower than [SIDE_MENU_WIDTH]). */
internal const val SIDE_MENU_MAX_SHARE = .6f

/**
 * The side menu's width on this stage, stage pixels: [SIDE_MENU_WIDTH], or wider when the header's texts at their full size need more
 * ([need], from `sideMenuHeaderNeed`: a long streaming time, a long last-stream text, a long language, a large interface scale), up to
 * [SIDE_MENU_MAX_SHARE] of the stage (L5: the layout makes room, the text keeps its size); plus the room a display cutout on the left
 * edge takes (a phone's punch hole in landscape), so its rows stand beside the cutout with their full width.
 */
internal fun sideMenuWidth(need: Float, stageWidth: Float, safeLeft: Float): Float {
    val wanted = need + 2 * SIDE_MENU_PADDING
    return wanted.coerceIn(SIDE_MENU_WIDTH, maxOf(SIDE_MENU_WIDTH, stageWidth * SIDE_MENU_MAX_SHARE)) + safeLeft
}

/** The side menu panel's place on the stage, stage pixels from the stage's top left. */
data class SideMenuFrame(val left: Float, val top: Float, val width: Float, val height: Float) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
}

/**
 * How the side menu is presented, decided in one place for Android and the desktop (owner, 2026-12-20; a port of DELOS for Apple's
 * `SideMenuStyle.swift`): the full-height panel on the left edge ([EDGE]) or, on a TV and in a large window (a tablet, a large
 * Chromebook, DeX or desktop window), a rounded glass box floating with the same gap to the left, top and bottom edges of the
 * screen ([BOX]). The content, width and touch drag are the same.
 */
enum class SideMenuStyle {
    EDGE, BOX;

    /**
     * The panel's frame for a header that needs [need] (`sideMenuHeaderNeed`). The edge panel is flush with the left, top and bottom
     * edges and reaches under the cutout (its content keeps clear of it); the box keeps [gap] from the left, top and bottom edges, the
     * same on all three as the eye measures it. [bottomReserve] is what the panel keeps clear at the bottom (a compact stage's hint
     * bar, `SideMenuLayer`): the edge panel ends on it, the box keeps [BOX_INSET] above it when that is more than its gap.
     */
    fun frame(stage: StageMetrics, need: Float, bottomReserve: Float = 0f): SideMenuFrame = when (this) {
        EDGE -> SideMenuFrame(0f, 0f, sideMenuWidth(need, stage.stageWidth, stage.safe.left), stage.stageHeight - bottomReserve)
        BOX -> {
            val gap = gap(stage.safe)
            val bottom = maxOf(gap, bottomReserve + BOX_INSET)
            SideMenuFrame(gap, gap, sideMenuWidth(need, stage.stageWidth, 0f), stage.stageHeight - gap - bottom)
        }
    }

    /** The corner radius in stage pixels (0: square). */
    val cornerRadius: Float get() = if (this == BOX) BOX_RADIUS else 0f

    companion object {
        /** The floating box's gap to the left, top and bottom edges beyond the deepest of their safe areas, stage pixels (`SideMenuStyle.swift · inset`). */
        const val BOX_INSET = 48f

        /** The floating box's corner radius, stage pixels (`SideMenuStyle.swift · radius`). */
        const val BOX_RADIUS = 40f

        /**
         * The shorter side in dp from which a window is large (`Stage.swift · largeWindowSide`): every phone's window is under it,
         * a tablet's (and a 7-inch tablet's 600 dp, Android's own `sw600dp`) at or over it.
         */
        const val LARGE_WINDOW_DP = 600f

        /** The box's scale when it begins to materialise and when it has gone back into the edge (`TopNav.swift · materialScale`). */
        const val BOX_FROM_SCALE = .9f

        /** How blurred the box is when it begins to materialise and when it has dissolved, stage pixels (`TopNav.swift · materialBlur`). */
        const val BOX_BLUR = 24f

        /**
         * The style on [stage]: the box on a [tv] always, and in a [largeWindow] whose stage is at least [StagePlanner.COMPACT_STAGE_WIDTH]
         * wide (a narrow split screen or desktop window has no room for a floating box); the edge panel everywhere else. Decided by the
         * window, never the device kind, so it follows the window as it changes (unfolding a foldable, resizing a window).
         */
        fun of(tv: Boolean, stage: StageMetrics): SideMenuStyle = when {
            tv -> BOX
            largeWindow(stage) && stage.stageWidth >= StagePlanner.COMPACT_STAGE_WIDTH -> BOX
            else -> EDGE
        }

        /** The window's shorter side has at least [LARGE_WINDOW_DP] (`Stage.swift · largeWindow`). */
        fun largeWindow(stage: StageMetrics): Boolean = min(stage.stageWidth, stage.stageHeight) * stage.dpPerPx >= LARGE_WINDOW_DP

        /**
         * The box's gap to the left, top and bottom edges: [BOX_INSET] beyond the deepest cutout of the three, so a cutout on one edge
         * does not make that gap larger than the others (`SideMenuStyle.swift · gap`).
         */
        fun gap(safe: StageInsets): Float = BOX_INSET + maxOf(safe.left, safe.top, safe.bottom)
    }
}
