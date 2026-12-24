package com.limelight.shell.screens

import com.limelight.shell.ui.RoomShare
import com.limelight.shell.ui.ScreenFooter
import com.limelight.shell.ui.ScreenHeader
import com.limelight.shell.ui.ScreenInsets
import com.limelight.shell.ui.StagePlanner
import com.limelight.shell.ui.contentArea

/**
 * Where the 16:9 home's title box and info row stand, stage pixels. Over the row (![beside]): the title box under the status bar and the
 * info row [titleGap] under the box; [titleTop] is where the box starts. [inkCentred] (U2): the box is exactly as tall as the title needs, so
 * the text title's ink, not its taller line, is centred on it. [beside] (B+): the title box and, [HomeStandard.BESIDE_GAP] right of it,
 * the info row's two-line form ([infoHeight] high) centred on each other, their block starting at [titleTop].
 */
internal class StandardInfo(
    val titleTop: Float, val titleBox: Float, val titleGap: Float, val infoHeight: Float, val beside: Boolean = false, val inkCentred: Boolean = beside,
    /** The tablet's grown row and info band ([HomeStandard.tablet]); null elsewhere. */
    val tablet: HomeTablet? = null,
)

/**
 * Home's tablet variant A, "Grown row" (owner, 2026-12-18, #306; prototype `build/tablet-proto/home.html`, A): the covers grow by the room
 * share ([coverScale], [RoomShare.COVER_CAP]); in the band above them ([bandTop], [band] high: the content area's top to
 * [HomeStandard.INFO_RING_GAP] above the focused cover's ring) a [column] wide left column holds the title box ([titleBox]), the info row
 * and [lines] lines of the game's description, and a [details] wide right column ([HomeStandard.DETAILS_WIDTH], or the room beside the left
 * column where that is less) the critics' and players' rings, the age rating and the facts (where they fit the band), both centred on the
 * band; the right column ends at the content's end ([HomeStandard.SIDE] from the stage's edge). Stage px.
 */
internal class HomeTablet(
    val coverScale: Float, val bandTop: Float, val band: Float, val titleBox: Float, val lines: Int, val column: Float, val details: Float,
)

/**
 * The 16:9 home (and the wide and tall shapes, which share its numbers): the covers'
 * row at the bottom of the content area (its focused ring [ScreenInsets.GAP_BOTTOM] above the hint glyphs, docs/DESIGN_SYSTEM.md L1), the info row
 * (the badges, scrolling, and the streaming-time block at its right end, [HomeCompact.INFO_ROW_HEIGHT] high) [INFO_RING_GAP] above
 * the focused cover's ring, and the title box of up to [TITLE_BOX] (a logo of [LOGO_HEIGHT] with 10 px of air) centred in the room
 * between the status bar's visible content and the row, at least [ScreenInsets.GAP_TOP] from both. There is no label.
 *
 * Where that box is lower than the title needs ([TITLE_NEED]: a low wide stage), the gap under the title gives way first (U2, owner
 * 2026-12-15; prototype `build/home-info-proto`): the box grows to what the title needs at its full size, stays [ScreenInsets.GAP_TOP]
 * under the bar, and the gap to the info row shrinks down to [HomeCompact.GAP_TITLE]; the info row and the covers stay where they are
 * (20:9). Only where even that floor leaves too little room the title and the info row share one band (B+): the title left, the info row
 * in its two-line form (the streaming time over the badges) beside it. The title never shrinks.
 */
internal object HomeStandard {
    /**
     * Where the title and the info row start, and how far the title and the badges stay from the right edge: a title over the info row has
     * the stage's width less both (1620 on 16:9), so a long name stays whole.
     */
    const val SIDE = 150f

    /** The widest a logo gets, and a text title beside the info row (B+). */
    const val TITLE_MAX_BESIDE = 900f

    /** The text title's size: a name over 13 letters is smaller, over 22 smaller still (a compact stage's set is smaller). */
    fun titleSize(name: String, compact: Boolean): Int = when {
        name.length > 22 -> if (compact) 44 else 56
        name.length > 13 -> if (compact) 50 else 68
        else -> if (compact) 60 else TITLE_SIZE.toInt()
    }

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

    /** The full-size title's size (a name over 13 letters is smaller, still within this). */
    const val TITLE_SIZE = 84f

    /**
     * How far a title line centred on its box sits lower than its ink centred there, per pixel of its size: the line's middle (ascent
     * 0.995, descent 0.245) is 0.0805 under the ink's (0.770 / 0.181). U2 and B+ lift the line by it, so the ink is centred.
     */
    const val TITLE_INK_SHIFT = .0805f

    /** B+: between the title and the info row beside it. */
    const val BESIDE_GAP = 48f

    /** What a title box must hold: the title font's ink and a logo's [LOGO_PAD] above and below it. */
    const val TITLE_NEED = TITLE_INK * TITLE_SIZE + 2f * LOGO_PAD

    /** The air between the info row and the focused cover's ring (never under [HomeCompact.GAP_CHIPS]). */
    const val INFO_RING_GAP = 44f

    /** The 16:9 stage's height. */
    const val DESIGN_HEIGHT = 1080f

    /** Tablet (A): between the title box, the info row and the description. */
    const val TABLET_GAP = 28f

    /** Tablet (A): the description's text size, its line (1.5) and its most lines. */
    const val ABOUT_SIZE = 26f
    const val ABOUT_LINE = ABOUT_SIZE * 1.5f
    const val ABOUT_LINES = 3

    /**
     * Tablet (A): the right column's width comes from this share of the room between the sides (at most [COLUMN_MAX]); the left
     * column then takes all the room beside it, [COLUMNS_GAP] from it, so on a wider stage the info row's badges and the description
     * get the room instead of an empty gap (owner, 2026-12-21: the badges scrolled beside free room on a 16:9 TV).
     */
    const val COLUMN_SHARE = .58f
    const val COLUMN_MAX = 1240f
    const val COLUMNS_GAP = 96f

    /** Tablet (A): between the ratings and the facts in the right column. */
    const val DETAILS_GAP = 40f

    /**
     * Tablet (A): the height of the whole right column: the rings, [DETAILS_GAP] and the facts card with its three rows, one of them with
     * a value in two lines.
     */
    const val DETAILS_NEED = 494f

    /** [DETAILS_NEED] with no text under [textFloor] stage pixels ([StageMetrics.textPx] of 0; a TV's 24): what the tiles' lines grow by. */
    fun detailsNeed(textFloor: Float): Float {
        fun rows(floor: Float): Float {
            val label = maxOf(FactTile.LABEL.toFloat(), floor) * FactTile.LINE + FactTile.VALUE_TOP
            val value = maxOf(FactTile.VALUE.toFloat(), floor) * FactTile.LINE
            return 2f * maxOf(FactTile.DISC, label + value) + maxOf(FactTile.DISC, label + 2f * value)
        }
        return DETAILS_NEED + rows(textFloor) - rows(0f)
    }

    /** Tablet (A): the least height of a facts card: one row of tiles. */
    const val FACTS_MIN = 134f

    /**
     * Tablet (A): the right column's width (the ratings and the facts card, which fills it whatever its text): the prototype's on the iPad
     * Pro stage it was drawn for (2405 wide: the room beside the left column), less only where the room beside the left column is less.
     */
    const val DETAILS_WIDTH = 788f

    /**
     * The row keeps its distance from the bottom of the stage on every stage height (owner's rule, 2026-11-16: the row is always at the
     * bottom with the same margin): the focused cover's ring ends at the content area's bottom, which the hint bar and the cutout
     * ([safeBottom]) move. On a taller stage (a 4:3 tablet is 1920 x 1440) the room above it grows and the title is centred in it.
     */
    fun rowTop(stageHeight: Float = DESIGN_HEIGHT, safeBottom: Float = 0f, scale: Float = 1f): Float {
        val cover = HomeCompact.COVER_HEIGHT * scale
        return stageHeight - ScreenInsets.footerContent(ScreenFooter.HINT_BAR, safeBottom) - ScreenInsets.GAP_BOTTOM - HomeCompact.ringReach(cover) - cover - ROW_PAD
    }

    /** Where the focused cover's ring begins (its growth and the 10 px ring included), covers [scale] times the prototype's. */
    fun ringTop(stageHeight: Float = DESIGN_HEIGHT, safeBottom: Float = 0f, scale: Float = 1f): Float =
        rowTop(stageHeight, safeBottom, scale) + ROW_PAD - HomeCompact.ringReach(HomeCompact.COVER_HEIGHT * scale)

    /** Where the info row begins. */
    fun infoTop(stageHeight: Float = DESIGN_HEIGHT, safeBottom: Float = 0f): Float =
        ringTop(stageHeight, safeBottom) - INFO_RING_GAP - HomeCompact.blockHeight

    /**
     * The band of variant B: from the content area's top ([ScreenInsets.GAP_TOP] under the status bar) to [INFO_RING_GAP] above the
     * focused cover's ring.
     */
    fun band(safeTop: Float = 0f, stageHeight: Float = DESIGN_HEIGHT, safeBottom: Float = 0f): Float =
        ringTop(stageHeight, safeBottom) - INFO_RING_GAP - ScreenInsets.headerContent(ScreenHeader.STATUS_BAR, safeTop) - ScreenInsets.GAP_TOP

    /**
     * The tablet variant A ([HomeTablet]) on a stage [stageHeight] high and [stageWidth] wide between a TV's frame, whose content area is clearly taller than the Odin's
     * ([RoomShare.tablet]); null elsewhere or where the band does not hold its left column: the title box gives way first, down to what the
     * title needs ([TITLE_NEED]), then the description's lines, down to one (L12). [textFloor]: the stage's smallest text.
     */
    fun tablet(stageWidth: Float, stageHeight: Float, safeTop: Float = 0f, safeBottom: Float = 0f, textFloor: Float = 0f): HomeTablet? {
        val area = contentArea(stageHeight, safeTop, safeBottom, ScreenHeader.STATUS_BAR, ScreenFooter.HINT_BAR)
        if (!RoomShare.tablet(compact = false, area.height)) return null
        val grown = RoomShare.of(stageWidth, area.height, RoomShare.COVER_CAP)
        fun bandAt(scale: Float) = ringTop(stageHeight, safeBottom, scale) - INFO_RING_GAP - area.top
        // The covers give up some of their growth where that lets the whole right column in (L12; owner, 2026-12-24: a 16:9 TV)
        val need = detailsNeed(textFloor)
        var scale = grown
        while (scale > 1f && bandAt(scale) < need) scale = maxOf(1f, scale - .01f)
        if (bandAt(scale) < need) scale = grown
        val band = bandAt(scale)
        val room = stageWidth - 2f * SIDE
        val details = minOf(DETAILS_WIDTH, room - minOf(COLUMN_MAX, room * COLUMN_SHARE) - COLUMNS_GAP)
        val column = room - COLUMNS_GAP - details
        for (lines in ABOUT_LINES downTo 1) {
            val box = minOf(TITLE_BOX, band - 2f * TABLET_GAP - HomeCompact.blockHeight - lines * ABOUT_LINE)
            if (box >= TITLE_NEED - .01f) return HomeTablet(scale, area.top, band, box, lines, column, details)
        }
        return null
    }

    /**
     * The layout; [safeTop] and [safeBottom] are the display cutout. A tablet's ([tablet], first in the chain) where it applies, else the
     * standard one on a stage [stageHeight] high.
     */
    fun layout(safeTop: Float = 0f, stageHeight: Float = DESIGN_HEIGHT, safeBottom: Float = 0f, stageWidth: Float = StagePlanner.STAGE_WIDTH, textFloor: Float = 0f): StandardInfo {
        tablet(stageWidth, stageHeight, safeTop, safeBottom, textFloor)?.let {
            return StandardInfo(it.bandTop, it.titleBox, TABLET_GAP, HomeCompact.blockHeight, tablet = it)
        }
        val statusBottom = ScreenInsets.headerContent(ScreenHeader.STATUS_BAR, safeTop)
        val height = HomeCompact.blockHeight
        val room = infoTop(stageHeight, safeBottom) - statusBottom
        // The box keeps its size unless the room is smaller than it and the content area's gap on both sides (L1); a smaller box shrinks the
        // logo (L7). Today's layout stays wherever its box holds the title (L6)
        val box = minOf(TITLE_BOX, room - 2f * ScreenInsets.GAP_TOP).coerceAtLeast(0f)
        val need = TITLE_NEED
        if (box >= need - .01f) {
            val gap = (room - box) / 2f
            return StandardInfo(statusBottom + gap, box, gap, height)
        }
        // U2: the box as tall as the full-size title needs, the content area's gap above it; the gap under it gives way down to its floor
        val under = room - ScreenInsets.GAP_TOP - need
        if (under >= HomeCompact.GAP_TITLE - .01f) return StandardInfo(statusBottom + ScreenInsets.GAP_TOP, need, under, height, inkCentred = true)
        // B+: the title box as tall as the band (up to TITLE_BOX) and centred in it, the two-line info row centred on the box
        val band = band(safeTop, stageHeight, safeBottom)
        val beside = minOf(TITLE_BOX, band).coerceAtLeast(0f)
        val info = HomeCompact.infoHeight(above = true)
        val boxTop = statusBottom + ScreenInsets.GAP_TOP + (band - beside) / 2f
        val top = boxTop - (maxOf(beside, info) - beside) / 2f
        return StandardInfo(top, beside, top - statusBottom, info, beside = true)
    }
}
