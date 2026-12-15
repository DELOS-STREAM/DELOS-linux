package com.limelight.shell.screens

import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.ScreenInsets

/**
 * Where the 16:9 home's title box and info row stand, stage pixels. Over the row (![beside]): the title box is centred between the status
 * bar and the info row, [titleTop] is [titleGap] under the bar and the row starts [titleGap] under the box. [beside] (variant B): the title
 * box and, [HomeStandard.BESIDE_GAP] right of it, the info row's two-line form ([infoHeight] high) centred on each other, their block
 * starting at [titleTop].
 */
internal class StandardInfo(val titleTop: Float, val titleBox: Float, val titleGap: Float, val infoHeight: Float, val beside: Boolean = false)

/**
 * The 16:9 home (and the wide and tall shapes, which share its numbers), interface scale [scale] zooming the texts and the bars: the covers'
 * row at the bottom of the content area (its focused ring [ScreenInsets.GAP_BOTTOM] above the hint glyphs, docs/DESIGN_SYSTEM.md L1), the info row
 * (the badges, scrolling, and the streaming-time block at its right end, [HomeCompact.INFO_ROW_HEIGHT] x scale high) [INFO_RING_GAP] above
 * the focused cover's ring, and the title box of up to [TITLE_BOX] (a logo of [LOGO_HEIGHT] with 10 px of air) centred in the room
 * between the status bar's visible content and the row, at least [ScreenInsets.GAP_TOP] from both. There is no label.
 *
 * Where that box is lower than the title needs ([titleNeed]: a low wide stage, a large interface size), the title and the info row share
 * one band instead (owner, 2026-12-15; prototype `build/layout-protos2/a/p1-home.html`, variant B): the title left, the info row in its
 * two-line form (the streaming time over the badges) beside it. Nothing shrinks; only where the title and the info row stand changes.
 */
internal object HomeStandard {
    /** The row's padding above the covers (room for the focused cover's growth, ring and glow). */
    const val ROW_PAD = 90f

    /** The title box: the prototype's 200 with a 180 high logo and 10 px of air above and below it. */
    const val TITLE_BOX = 200f
    const val LOGO_PAD = 10f
    const val LOGO_HEIGHT = TITLE_BOX - 2f * LOGO_PAD

    /**
     * The ink of the title font (Unbounded Bold, the tallest letter's top to the deepest descender of "Hlg") per pixel of its size, from
     * the bundled font: H 0.750, l 0.770 over the baseline, g 0.181 under it. The breakpoint uses the font, never the game's name, so the
     * layout does not jump while browsing.
     */
    const val TITLE_INK = .951f

    /** The full-size title's size at interface scale 1 (a name over 13 letters is smaller, still within this). */
    const val TITLE_SIZE = 84f

    /**
     * How far a title line centred on its box sits lower than its ink centred there, per pixel of its size: the line's middle (ascent
     * 0.995, descent 0.245) is 0.0805 under the ink's (0.770 / 0.181). Variant B lifts the line by it, so the ink is centred.
     */
    const val TITLE_INK_SHIFT = .0805f

    /** Variant B: between the title and the info row beside it. */
    const val BESIDE_GAP = 48f

    /** What a title box must hold at [scale]: the title font's ink and a logo's [LOGO_PAD] above and below it. */
    fun titleNeed(scale: Float): Float = TITLE_INK * TITLE_SIZE * scale + 2f * LOGO_PAD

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

    /**
     * The band of variant B: from the content area's top ([ScreenInsets.GAP_TOP] under the status bar) to [INFO_RING_GAP] above the
     * focused cover's ring.
     */
    fun band(scale: Float, safeTop: Float = 0f, stageHeight: Float = DESIGN_HEIGHT, safeBottom: Float = 0f): Float =
        ringTop(scale, stageHeight, safeBottom) - INFO_RING_GAP - ScreenInsets.headerContent(ScreenHeader.STATUS_BAR, scale, safeTop) - ScreenInsets.GAP_TOP

    /** The layout at [scale]; [safeTop] and [safeBottom] are the display cutout. */
    fun layout(scale: Float, safeTop: Float = 0f, stageHeight: Float = DESIGN_HEIGHT, safeBottom: Float = 0f): StandardInfo {
        val statusBottom = ScreenInsets.headerContent(ScreenHeader.STATUS_BAR, scale, safeTop)
        val height = HomeCompact.blockHeight(scale)
        val room = infoTop(scale, stageHeight, safeBottom) - statusBottom
        // The box keeps its size unless the room is smaller than it and the content area's gap on both sides (L1); a smaller box shrinks the
        // logo (L7). Today's layout stays wherever its box holds the title (L6)
        val box = minOf(TITLE_BOX, room - 2f * ScreenInsets.GAP_TOP).coerceAtLeast(0f)
        if (box >= titleNeed(scale) - .01f) {
            val gap = (room - box) / 2f
            return StandardInfo(statusBottom + gap, box, gap, height)
        }
        // B: the title box as tall as the band (up to TITLE_BOX) and centred in it, the two-line info row centred on the box
        val band = band(scale, safeTop, stageHeight, safeBottom)
        val beside = minOf(TITLE_BOX, band).coerceAtLeast(0f)
        val info = HomeCompact.infoHeight(scale, above = true)
        val boxTop = statusBottom + ScreenInsets.GAP_TOP + (band - beside) / 2f
        val top = boxTop - (maxOf(beside, info) - beside) / 2f
        return StandardInfo(top, beside, top - statusBottom, info, beside = true)
    }
}
