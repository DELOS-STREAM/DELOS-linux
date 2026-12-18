package com.limelight.shell.ui

import kotlin.math.max
import kotlin.math.min

/**
 * Free room (docs/DESIGN_SYSTEM.md L7 / L15; owner, 2026-12-18, #306, prototype `build/tablet-proto`): how much more room than the Odin's a
 * full-size stage gives its large parts, and whether a screen takes its tablet variant. One share for every screen, capped per part
 * (covers [COVER_CAP]); text and gaps keep their size (L5). Stage px.
 */
object RoomShare {
    /** The Odin's content area height (status bar to hint bar, both zoomed): 766.8 on its 1920 × 1080 stage. */
    val odinArea: Float get() = contentArea(StagePlanner.STAGE_HEIGHT, 0f, 0f, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR).height

    /**
     * A screen takes its tablet variant where its content area is at least this share of the Odin's height (a 16:10 11 in tablet: 1.27,
     * the 11 in iPad Pro: 1.40; a 1920 × 1200 stage: 1.16, 21:9: 1.0) and the stage is not compact.
     */
    const val TABLET_AREA = 1.25f

    /** The covers' and pictures' cap (Home's cover row, Game info's header cover, the start screen's circles). */
    const val COVER_CAP = 1.25f

    /** The share of the Odin's room a stage [stageWidth] wide with a content area [areaHeight] high has: its narrower axis, never under 1. */
    fun share(stageWidth: Float, areaHeight: Float): Float =
        max(1f, min(stageWidth / StagePlanner.STAGE_WIDTH, areaHeight / odinArea))

    /** [share] capped for one part at [cap]. */
    fun of(stageWidth: Float, areaHeight: Float, cap: Float): Float = min(share(stageWidth, areaHeight), cap)

    /** Whether a screen with a content area [areaHeight] high on a stage that is not [compact] takes its tablet variant. */
    fun tablet(compact: Boolean, areaHeight: Float): Boolean = !compact && areaHeight >= TABLET_AREA * odinArea
}
