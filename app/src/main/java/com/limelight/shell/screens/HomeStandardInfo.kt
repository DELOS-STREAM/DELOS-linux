package com.limelight.shell.screens

import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.ScreenInsets

/**
 * Where the 16:9 home's title box and info row stand, stage pixels. The title box is centred between the status bar and the info row:
 * [titleTop] is [titleGap] under the bar, and the row starts [titleGap] under the box.
 */
internal class StandardInfo(val titleTop: Float, val titleBox: Float, val titleGap: Float, val infoHeight: Float)

/**
 * The 16:9 home (and the wide and tall shapes, which share its numbers), interface scale [scale] zooming the texts and the bars: the covers'
 * row at the bottom of the content area (its focused ring [ScreenInsets.GAP_BOTTOM] above the hint glyphs, docs/DESIGN_SYSTEM.md L1), the info row
 * (the badges, scrolling, and the streaming-time block at its right end, [HomeCompact.INFO_ROW_HEIGHT] x scale high) [INFO_RING_GAP] above
 * the focused cover's ring, and the title box of up to [TITLE_BOX] (a logo of [LOGO_HEIGHT] with 10 px of air) centred in the room
 * between the status bar's visible content and the row, at least [ScreenInsets.GAP_TOP] from both. There is no label.
 */
internal object HomeStandard {
    /** The row's padding above the covers (room for the focused cover's growth, ring and glow). */
    const val ROW_PAD = 90f

    /** The title box: the prototype's 200 with a 180 high logo and 10 px of air above and below it. */
    const val TITLE_BOX = 200f
    const val LOGO_PAD = 10f
    const val LOGO_HEIGHT = TITLE_BOX - 2f * LOGO_PAD

    /** The air between the info row and the focused cover's ring (never under [HomeCompact.GAP_CHIPS]). */
    const val INFO_RING_GAP = 44f

    /** The 16:9 stage's height. */
    const val DESIGN_HEIGHT = 1080f

    /**
     * The row keeps its distance from the bottom of the stage on every stage height (owner's rule, 2026-11-16: the row is always at the
     * bottom with the same margin): the focused cover's ring ends at the content area's bottom, which the hint bar, the interface scale and
     * the cutout ([safeBottom]) move. On a taller stage (a 4:3 tablet is 1920 x 1440) the room above it grows and the title is centred in it.
     */
    fun rowTop(scale: Float, stageHeight: Float = DESIGN_HEIGHT, safeBottom: Float = 0f): Float {
        val cover = HomeCompact.COVER_HEIGHT
        return stageHeight - ScreenInsets.footerContent(ScreenFooter.HINT_BAR, scale, safeBottom) - ScreenInsets.GAP_BOTTOM - HomeCompact.ringReach(cover) - cover - ROW_PAD
    }

    /** Where the focused cover's ring begins (its growth and the 10 px ring included). */
    fun ringTop(scale: Float, stageHeight: Float = DESIGN_HEIGHT, safeBottom: Float = 0f): Float =
        rowTop(scale, stageHeight, safeBottom) + ROW_PAD - HomeCompact.ringReach(HomeCompact.COVER_HEIGHT)

    /** Where the info row begins. */
    fun infoTop(scale: Float, stageHeight: Float = DESIGN_HEIGHT, safeBottom: Float = 0f): Float =
        ringTop(scale, stageHeight, safeBottom) - INFO_RING_GAP - HomeCompact.blockHeight(scale)

    /** The layout at [scale]; [safeTop] and [safeBottom] are the display cutout. */
    fun layout(scale: Float, safeTop: Float = 0f, stageHeight: Float = DESIGN_HEIGHT, safeBottom: Float = 0f): StandardInfo {
        val statusBottom = ScreenInsets.headerContent(ScreenHeader.STATUS_BAR, scale, safeTop)
        val height = HomeCompact.blockHeight(scale)
        val room = infoTop(scale, stageHeight, safeBottom) - statusBottom
        // The box keeps its size unless the room is smaller than it and the content area's gap on both sides (L1); a smaller box shrinks the
        // logo (L7); a room too small for a readable logo needs a layout variant (L6)
        val box = minOf(TITLE_BOX, room - 2f * ScreenInsets.GAP_TOP).coerceAtLeast(0f)
        val gap = (room - box) / 2f
        return StandardInfo(statusBottom + gap, box, gap, height)
    }
}
