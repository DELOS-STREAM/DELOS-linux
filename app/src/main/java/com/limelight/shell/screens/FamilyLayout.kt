package com.limelight.shell.screens

import com.limelight.shell.ui.Breathing
import com.limelight.shell.ui.BreathingPair
import com.limelight.shell.ui.FocusGap
import com.limelight.shell.ui.FocusLook
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.SETTING_ROWS
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.compactScale
import com.limelight.shell.ui.StageShape

/*
 * The geometry of the settings family (Settings, per-game settings, Debug info, Artwork) that the user's layout rules can be computed for:
 * the description dock, the place of a tab row and the artwork grid. Pure functions in stage pixels (docs/GUI.md, "Screen shapes"), so
 * `FamilyLayoutTest` holds the rules on every stage size instead of the eye alone.
 */

/**
 * The description dock under the compact lists ([HelpDock]): about a quarter of the stage's height. Inside it the header (the icon disc, the
 * name and, when it fits, the legend of the impact chips) stays put and everything else is ONE area under it that scrolls as a whole.
 */
internal object HelpDockLayout {
    const val MIN_HEIGHT = 210f
    const val MAX_HEIGHT = 270f

    /** Stages under this height (the Pocket Micro's 722) trade dock height for list rows: the dock gives way down to [SHORT_MIN_HEIGHT]. */
    const val SHORT_STAGE = 800f
    const val SHORT_MIN_HEIGHT = 168f
    const val ROW_PEEK = 30f

    /** The room between the list and the dock, and between the header and the scrolling body. */
    const val LIST_GAP = 16f
    const val BODY_GAP = 14f

    /** The room between two rows of a list: the settings rows' focus spacing. */
    val ROW_GAP = SETTING_ROWS.gap

    const val PAD_X = 24f
    const val PAD_Y = 14f

    /** The header: the icon disc, the room to the name, and the least room between the name and the legend. */
    const val DISC = 48f
    const val TITLE_GAP = 14f
    const val LEGEND_GAP = 24f

    /** How far the body fades at an edge it continues behind. */
    const val FADE = 36f

    /** About a quarter of the stage's height. */
    fun height(stageHeight: Float): Float = (stageHeight * .25f).coerceIn(MIN_HEIGHT, MAX_HEIGHT)

    /**
     * The dock under a list whose first row may start at [rowsTop], over the hint bar's [bottom]: the quarter of the stage, less what three
     * whole rows [rowHeight] high need above it, but never under [MIN_HEIGHT]: the dock's height is the user's request, so a stage too short for
     * both (under about 950 px high) shows fewer whole rows, the next one fading over the dock.
     */
    fun height(stageHeight: Float, rowsTop: Float, bottom: Float, rowHeight: Float): Float {
        if (stageHeight < SHORT_STAGE) {
            // A short stage keeps two whole rows and a peek of the third over the dock, which gives way down to SHORT_MIN_HEIGHT (its body scrolls)
            val twoRowsAndPeek = 2f * rowHeight + 2f * ROW_GAP + ROW_PEEK
            return minOf(height(stageHeight), stageHeight - rowsTop - bottom - LIST_GAP - twoRowsAndPeek).coerceAtLeast(SHORT_MIN_HEIGHT)
        }
        val threeRows = 3f * rowHeight + 2f * ROW_GAP
        return minOf(height(stageHeight), stageHeight - rowsTop - bottom - LIST_GAP - threeRows).coerceAtLeast(MIN_HEIGHT)
    }

    /** How many whole rows [rowHeight] high the list above that dock shows from [rowsTop] down. */
    fun wholeRows(stageHeight: Float, rowsTop: Float, bottom: Float, rowHeight: Float): Int {
        val list = stageHeight - rowsTop - bottom - LIST_GAP - height(stageHeight, rowsTop, bottom, rowHeight)
        return ((list + ROW_GAP + .01f) / (rowHeight + ROW_GAP)).toInt()
    }

    /** What the scrolling body gets of a dock [dockHeight] high. */
    fun bodyHeight(dockHeight: Float): Float = dockHeight - 2f * PAD_Y - DISC - BODY_GAP

    /** Whether the legend sits at the right of the name ([innerWidth]: the dock's width less its padding); otherwise it goes into the body. */
    fun legendInHeader(innerWidth: Float, titleWidth: Float, legendWidth: Float): Boolean =
        DISC + TITLE_GAP + titleWidth + LEGEND_GAP + legendWidth <= innerWidth
}

/**
 * The description panel beside a list ([SettingsHelpPanel]: 16:9's 520 px panel, a compact stage's BESIDE column): [PAD] inside it (scaled with
 * the stage on a compact one, [COMPACT_PAD_X] at its sides), the [DISC] at the top, [GAP] under it and then the ONE area that scrolls: the
 * benchmark's result, the name, the per-game source box, the help, the chips' legend and the autosave note, in that order.
 */
internal object SettingsPanelLayout {
    const val PAD = 44f
    const val COMPACT_PAD_X = 36f
    const val DISC = 120f

    /**
     * The smallest the icon disc gets (stage px, L12 smaller before scrolling): where the scrolling area's content does not fit, the disc
     * gives it room first, down to this; only what still does not fit scrolls.
     */
    const val DISC_MIN = 56f

    /** A panel's name beside its smallest disc ([SettingsHelpPanel]'s last step before scrolling): this far from it; over the name in the head, this much padding. */
    const val TITLE_GAP = 14f
    const val TITLE_TOP = 8f

    /**
     * The disc's size (stage px) at [full] (its size on the stage) when the scrolling area's content is [overflow] px taller than the area
     * leaves it with the full disc (negative: it fits): [full] while it fits, smaller by the overflow, never under [DISC_MIN] (nor over [full]).
     */
    fun disc(full: Float, overflow: Float): Float = (full - overflow.coerceAtLeast(0f)).coerceIn(minOf(DISC_MIN, full), full)

    /** Between the panel's blocks. */
    const val GAP = 18f

    /** How far the scrolling area fades at an edge it continues behind (the panel's help faded as far before). */
    const val FADE = 24f

    /** The panel's help rests 3 s before it starts to travel, as before. */
    const val FIRST_PAUSE_MS = 3000L

    /** Above the help, beyond [GAP]: it starts as far under the name (or the source box) as it did. */
    const val HELP_TOP = 24f

    /** The least room above the legend and the note (the help's old bottom inset and [GAP]); while everything fits they rest at the bottom. */
    const val FOOT_GAP = 42f

    /** The scrolling area's height in a panel [panelHeight] high: all of it but the padding and the disc. */
    fun scrollHeight(stage: StageMetrics, panelHeight: Float): Float = panelHeight - 2f * PAD * stage.compactScale - DISC * stage.compactScale - GAP
}

/**
 * Where a row of tabs (its L1 / R1 badges included) sits: exactly centred on the stage, or with its outer edge exactly flush with the
 * content's edge; nothing in between. A row wider than the room between the content's edges neither tightens nor overhangs: it becomes
 * one row that scrolls inside that room (the selected tab kept in view, a fade at the cut edges). Any unit, as long as all values share
 * it (the callers pass raw pixels, so the rounding is the row's).
 */
internal object TabRowLayout {
    /**
     * How far a centred row may overhang the content's edges before it scrolls instead (stage px in all): the 16:9 settings' ten tabs are
     * 12 px wider than their content, which has always been centred, so L1 starts 6 px before the title.
     */
    const val OVERHANG = 12f

    /** A scrolling row on a TV keeps this much clear on both sides of the tab it brings into view, out of the fade at the cut edges. */
    const val SCROLL_SPARE = 56f

    /**
     * Where a row resting at [offset] goes so that its tab from [start] to [end] is seen whole with [spare] on both sides in [room]:
     * nowhere while it already is, else the shortest way, inside the row's [length]. A tab wider than that shows its start.
     */
    fun intoView(offset: Float, start: Float, end: Float, room: Float, spare: Float, length: Float): Float {
        var target = offset
        if (end + spare > target + room) target = end + spare - room
        if (start - spare < target) target = start - spare
        return target.coerceIn(0f, maxOf(length - room, 0f))
    }

    /** Half a pixel of the row's own rounding does not push a centred row out of the content. */
    const val ROUNDING = .5f

    /** Where a row goes: its [x], the [width] it is given (the room between the edges when it [scrolls]). */
    data class Placement(val x: Float, val width: Float, val scrolls: Boolean)

    /**
     * The placement of a row [rowWidth] wide (natural) whose first and last visible edges sit [outset] inside it (the badges' outer padding)
     * between the content's [left] and [right] edges (what a title or a button beside it leaves). A [centred] row stays centred on the
     * stage while its visible ends stay inside the edges (or overhang them by [OVERHANG] in all); otherwise, and for rows that are not
     * [centred], its visible right edge is at [right]. A row that is wider than that scrolls in the room between the edges. With [spill] (not
     * compact) the row only scrolls when it does not fit the stage.
     */
    fun place(stageWidth: Float, rowWidth: Float, outset: Float, left: Float, right: Float, centred: Boolean = true, spill: Boolean = false): Placement {
        if (spill) {
            // A roomy stage (every shape but the compact one): the row is never clipped or scrolled while it fits the stage itself, centred
            // (the settings: both badges visible, as always) or flush with [right] (Artwork); the content's edges are guides, not a clip
            val x = if (centred) (stageWidth - rowWidth) / 2f else flushRight(rowWidth, outset, right)
            if (x >= 0f && x + rowWidth <= stageWidth) return Placement(x, rowWidth, scrolls = false)
        }
        val allowed = if (centred) OVERHANG else 0f
        if (rowWidth - 2f * outset > right - left + allowed + ROUNDING) {
            return Placement(left - outset, (right - left + 2f * outset).coerceAtLeast(0f), scrolls = true)
        }
        val x = if (centred) x(stageWidth, rowWidth, outset, left, right, allowed / 2f) else flushRight(rowWidth, outset, right)
        return Placement(x, rowWidth, scrolls = false)
    }

    /**
     * The x of a row [rowWidth] wide: centred on the stage when the visible row then stays inside [left]..[right] (less [slack] at each
     * end), otherwise its visible right edge is at [right].
     */
    fun x(stageWidth: Float, rowWidth: Float, outset: Float, left: Float, right: Float, slack: Float = 0f): Float {
        val centred = (stageWidth - rowWidth) / 2f
        return if (centred + outset >= left - slack - ROUNDING && centred + rowWidth - outset <= right + slack + ROUNDING) centred else flushRight(rowWidth, outset, right)
    }

    /**
     * The placement of a row [rowWidth] wide (natural, its visible ends [outset] inside it) on the status bar's line, between the bar's
     * clusters: its visible row stays inside [left]..[right] (the clusters' edges, their gap taken off), centred on the stage when it fits
     * there, else in the middle of the room ([placeBetween]); a row wider than the room scrolls in it.
     */
    fun between(stageWidth: Float, rowWidth: Float, outset: Float, left: Float, right: Float): Placement {
        val x = com.limelight.shell.ui.placeBetween(left, right, rowWidth - 2f * outset, stageWidth / 2f)
            ?: return Placement(left - outset, (right - left + 2f * outset).coerceAtLeast(0f), scrolls = true)
        return Placement(x - outset, rowWidth, scrolls = false)
    }

    /** The x of a row whose visible right edge is exactly at [right]. */
    fun flushRight(rowWidth: Float, outset: Float, right: Float): Float = right - rowWidth + outset
}

/**
 * One grid of the Artwork screen (stage px): its columns, the tile and the room between tiles and rows, with what the focused tile needs around it.
 * [overhang]: how far the grid reaches past each edge of the width it was laid out for (the rule's gaps come out of the side margins).
 */
internal data class ArtGrid(val columns: Int, val tileWidth: Float, val tileHeight: Float, val gapX: Float, val gapY: Float, val overhang: Float = 0f) {
    /** How far the focused tile's ring reaches beyond the tile's resting edge: above and below, and at the sides. */
    val ringY: Float get() = ArtGridLayout.ringReach(tileHeight)
    val ringX: Float get() = ArtGridLayout.ringReach(tileWidth)

    /** How far its glow (box-shadow 0 18 50 -12, drawn with the focus scale) reaches beyond the resting edge. */
    val glowSide: Float get() = ArtGridLayout.growth(tileWidth) + (ArtGridLayout.GLOW_BLUR + ArtGridLayout.GLOW_SPREAD) * ArtGridLayout.LOOK.scale
    val glowTop: Float get() = ArtGridLayout.growth(tileHeight) + (ArtGridLayout.GLOW_BLUR + ArtGridLayout.GLOW_SPREAD - ArtGridLayout.GLOW_OFFSET) * ArtGridLayout.LOOK.scale
    val glowBottom: Float get() = ArtGridLayout.growth(tileHeight) + (ArtGridLayout.GLOW_BLUR + ArtGridLayout.GLOW_SPREAD + ArtGridLayout.GLOW_OFFSET) * ArtGridLayout.LOOK.scale

    /**
     * The room above the first row, from the compact toolbar's bottom edge: its focused tile's ring ends [ArtGridLayout.BLOCK_GAP] under
     * what is above the grid, and at least the focus spacing to the toolbar's pills (the tile's or the pill's, whichever reaches further).
     */
    val padTop: Float get() = maxOf(ArtGridLayout.BLOCK_GAP + ringY, ArtGridLayout.LOOK.minGap(tileHeight), FocusSpacing.PILL.minGap(ArtworkLayout.TOOLBAR_HEIGHT))

    /** The room under the last row: its focused tile's glow ends inside the viewport. */
    val padBottom: Float get() = glowBottom + 4f

    /** What a viewport needs to show the focused first row whole: its room above, the tile, and its glow or a peek of the next row under it. */
    val rowRoom: Float get() = padTop + tileHeight + maxOf(glowBottom, gapY + ArtGridLayout.PEEK)
}

/**
 * The Artwork grid. The room between two tiles is the focus spacing rule's ([gap]: the focused tile's growth and ring on both sides and
 * 8 px), along each axis from the tile's length on it. The tiles never get smaller than they were before that rule, when they were what
 * the columns left of the width with [SIZING_GAP] + 6 % of a tile between them ([tileWidth]): the wide stages keep those tiles and take
 * the rule's few px more out of their side margins ([ArtGrid.overhang], 150 px wide); the compact ones, whose 48 px margin has nothing to
 * give, fill the width with the rule's gaps ([fitWidth]) and take a column fewer where that would make the tiles smaller.
 */
internal object ArtGridLayout {
    /** The tile's focus: 1.06 and its `FocusRing(4, 4)`, drawn scaled with the tile. */
    val LOOK = FocusLook(scale = 1.06f, outset = 4f, band = 4f)

    /** The room the tiles are sized with, besides 6 % of a tile; never under [MIN_GAP]. */
    const val SIZING_GAP = 20f
    const val MIN_GAP = 28f

    /** Between neighbouring blocks: the ring of a focused first-row tile ends this far under the filter strip. */
    const val BLOCK_GAP = 24f

    /** The tile's `FocusGlow(18, 50, -12)`. */
    const val GLOW_OFFSET = 18f
    const val GLOW_BLUR = 50f
    const val GLOW_SPREAD = -12f

    /** How much of the next row shows under a focused row at least, so the grid reads as scrolling. */
    const val PEEK = 28f

    /** A stage too short for a row of the normal tiles may take tiles down to this share of the kind's smallest width (the Pocket Micro's 140 of 190). */
    const val SHORT_SHARE = .72f

    /** How far a focused tile of this size grows beyond its resting edge on each side. */
    fun growth(tile: Float): Float = tile * (LOOK.scale - 1f) / 2f

    /** The ring's outer edge beyond the resting edge (the ring is drawn scaled with the tile). */
    fun ringReach(tile: Float): Float = LOOK.reach(tile)

    /** The room between two tiles of this size (along the same axis): the focus spacing rule's, never under [MIN_GAP]. */
    fun gap(tile: Float): Float = maxOf(MIN_GAP, LOOK.minGap(tile))

    /** The tile width that [columns] tiles fill [width] with, [SIZING_GAP] and 6 % of a tile (at least [MIN_GAP]) between them. */
    fun tileWidth(width: Float, columns: Int): Float {
        if (columns <= 1) return width
        val byRule = (width - (columns - 1) * SIZING_GAP) / (columns + (columns - 1) * (LOOK.scale - 1f))
        return if (byRule * (LOOK.scale - 1f) + SIZING_GAP > MIN_GAP) byRule else (width - (columns - 1) * MIN_GAP) / columns
    }

    /** The tile width that [columns] tiles fill [width] with, the rule's [gap] between them. */
    fun fitWidth(width: Float, columns: Int): Float {
        if (columns <= 1) return width
        // The rule's gap is the larger of two lines in the tile (twice the reach and the clear space, the reach and the focus air):
        // the row is as wide as the larger of the two, so the tile is the smaller of the two that fill the width
        val base = LOOK.reach(0f)
        val slope = LOOK.reach(1f) - base
        fun filling(fixed: Float, share: Float) = (width - (columns - 1) * fixed) / (columns + (columns - 1) * share)
        val byRule = minOf(filling(2f * base + FocusSpacing.CLEAR, 2f * slope), filling(base + FocusSpacing.AIR, slope))
        return if (gap(byRule) > MIN_GAP) byRule else (width - (columns - 1) * MIN_GAP) / columns
    }

    /**
     * The grid of [columns] tiles of [ratio] (width / height) across [width], the tiles [tileWidth] wide. A tile never grows over [maxTile]:
     * what the columns then leave of the width goes into the gaps between them, the room between rows stays the rule's. Gaps are never
     * under the rule's: the grid then reaches past the width by [ArtGrid.overhang] on each side.
     */
    fun grid(width: Float, ratio: Float, columns: Int, maxTile: Float = Float.MAX_VALUE): ArtGrid =
        layout(width, ratio, columns, maxTile, tileWidth(width, columns))

    /** The same grid with the tiles [fitWidth] wide: it fills [width] exactly, no overhang. */
    fun fitted(width: Float, ratio: Float, columns: Int, maxTile: Float = Float.MAX_VALUE): ArtGrid =
        layout(width, ratio, columns, maxTile, fitWidth(width, columns))

    private fun layout(width: Float, ratio: Float, columns: Int, maxTile: Float, natural: Float): ArtGrid {
        val tile = minOf(natural, maxTile)
        val height = tile / ratio
        val gapX = if (columns > 1) maxOf((width - columns * tile) / (columns - 1), gap(tile)) else gap(tile)
        val overhang = ((columns * tile + (columns - 1) * gapX - width) / 2f).coerceAtLeast(0f)
        return ArtGrid(columns, tile, height, gapX, if (natural > maxTile) gap(height) else maxOf(gapX, gap(height)), overhang)
    }

    /**
     * The compact grid: as many columns as keep the tile at [minTile] wide or more (and at [maxTile] at most); a [viewport] too short to
     * show a focused row of those whole ([ArtGrid.rowRoom]) takes more, smaller ones, down to [SHORT_SHARE] of [minTile]. Those are the
     * tiles of [tileWidth]; the grid fills the [width] with the rule's gaps ([fitted]) and a column fewer where its tiles would be smaller.
     */
    fun compact(width: Float, viewport: Float, ratio: Float, minTile: Float, maxTile: Float = Float.MAX_VALUE): ArtGrid {
        var columns = 1
        while (tileWidth(width, columns + 1) >= minTile) columns++
        while (grid(width, ratio, columns, maxTile).rowRoom > viewport && tileWidth(width, columns + 1) >= minTile * SHORT_SHARE) columns++
        val least = minOf(tileWidth(width, columns), maxTile)
        // Less than a stage pixel smaller is the same tile (the 1:1 stage's covers lose 0.3 px to the focus air, not a column)
        while (columns > 1 && minOf(fitWidth(width, columns), maxTile) < least - 1f) columns--
        return fitted(width, ratio, columns, maxTile)
    }
}

/**
 * The compact Artwork screen from top to bottom: the game chip and the tabs (flush right) on one row, the filter strip with the Search and
 * Filter pills on the next, the grid, the info strip. A stage too short to show a row of covers above the info strip has none. The first
 * row (the taller screen's header) starts at the settings family's top ([SettingsLayout.top]); the info strip ends at its bottom.
 */
internal object ArtworkLayout {
    const val TABS_HEIGHT = SettingsLayout.TABS_HEIGHT

    const val TOOLBAR_HEIGHT = 64f

    /**
     * Compact: the first row (the game chip and the tabs, touch only: a TV's full screen is never a compact stage) over the toolbar, a
     * breathing gap (docs/DESIGN_SYSTEM.md, "Breathing row"): while a toolbar pill has the focus the first row moves up by the opening
     * (it rests at the settings family's top, which keeps that room above it), so the toolbar and the grid under it stay.
     */
    val COMPACT_ROWS = BreathingPair(null, 0f, FocusSpacing.PILL, TOOLBAR_HEIGHT, 26f)
    val ROW_GAP: Float = COMPACT_ROWS.rest
    val TOOLBAR_BELOW_TABS: Float = TABS_HEIGHT + ROW_GAP

    /**
     * The filter sheet's header (its pills) over its options at rest, a breathing gap (docs/DESIGN_SYSTEM.md, "Breathing row"): it opens
     * by up to [SHEET_HEADER_BREATH] under the focused pill, room the sheet keeps for it.
     */
    val SHEET_HEADER = BreathingPair(FocusSpacing.PILL, TOOLBAR_HEIGHT, ChipFocus.LOOK, ChipFocus.HEIGHT, 32f)
    val SHEET_HEADER_BREATH: Float = Breathing.target(FocusSpacing.PILL, TOOLBAR_HEIGHT, SHEET_HEADER.rest)

    /**
     * Between the strip or the game chip and the two toolbar pills, and between the pills, at rest: the focus air; the pills breathe
     * apart and the row keeps its end ([com.limelight.shell.ui.BreathAnchor.END]).
     */
    const val TOOLBAR_GAP = FocusSpacing.AIR

    /**
     * The taller (not compact) screen: the header with the tabs beside it ([WIDE_TABS_BELOW_HEAD] lower), the toolbar, the filter strip
     * ([STRIP_HEIGHT]) under it, the focus spacing of the toolbar's pills (the taller ones) apart, and the grid 4 px under the strip, which
     * pads its first row by [WIDE_GRID_PAD]. Distances from the header's top and the toolbar's top. The header grows with the tab row
     * ([TABS_HEIGHT] 76), so the tabs keep their 12 px under the header's top for the opening and a focused tab's ring.
     */
    const val WIDE_TOOLBAR_BELOW_HEAD = 112f
    const val STRIP_HEIGHT = 44f

    /**
     * The taller screen's tabs (flush right) over the toolbar's pills, a breathing gap resting at the focus air: it opens while a pill or a
     * TV's tab has the focus, and the tabs move up (the toolbar, the strip and the grid stay; the tabs rest [WIDE_TABS_BELOW_HEAD] under
     * the family's top, which holds the opening and a focused tab's ring).
     */
    val WIDE_TABS = BreathingPair(TabFocus.LOOK, TABS_HEIGHT, FocusSpacing.PILL, TOOLBAR_HEIGHT, FocusSpacing.AIR)
    val WIDE_TABS_BELOW_HEAD: Float = WIDE_TOOLBAR_BELOW_HEAD - TABS_HEIGHT - WIDE_TABS.rest

    /** The toolbar over the filter strip at rest; it opens under the focused pills (the strip moves down) and over a focused strip chip. */
    val WIDE_STRIP_GAP = BreathingPair(FocusSpacing.PILL, TOOLBAR_HEIGHT, ChipFocus.LOOK, STRIP_HEIGHT, 31f)
    val WIDE_STRIP_BELOW_TOOLBAR = TOOLBAR_HEIGHT + WIDE_STRIP_GAP.rest
    val WIDE_GRID_BELOW_TOOLBAR = WIDE_STRIP_BELOW_TOOLBAR + STRIP_HEIGHT + 4f
    const val WIDE_GRID_PAD = 46f

    /** The standard filter sheet drops this far under the toolbar's bottom edge. */
    const val WIDE_SHEET_BELOW_TOOLBAR = 10f

    /** The first row's top (compact: the chip and the tabs; taller: the header). */
    fun top(stage: StageMetrics): Float = SettingsLayout.top(stage)

    /** The toolbar's top. */
    fun toolbarY(stage: StageMetrics): Float = top(stage) + if (stage.shape == StageShape.COMPACT) TOOLBAR_BELOW_TABS else WIDE_TOOLBAR_BELOW_HEAD

    /** Where the grid's room starts: the toolbar's bottom edge (compact), or under the filter strip. */
    fun gridY(stage: StageMetrics): Float = toolbarY(stage) + if (stage.shape == StageShape.COMPACT) TOOLBAR_HEIGHT else WIDE_GRID_BELOW_TOOLBAR

    /** The filter sheet's rows of chips: [SHEET_ROW_PAD] above and below each, [SHEET_ROW_SPACING] on both sides of the 1 px line between two. */
    const val SHEET_ROW_PAD = 6f
    const val SHEET_ROW_SPACING = ChipFocus.BASE_GAP / 2f
    val SHEET_ROWS = FocusGap(ChipFocus.LOOK, ChipFocus.HEIGHT, 2f * SHEET_ROW_PAD + 2f * SHEET_ROW_SPACING + 1f)

    /**
     * The compact grid's room starts at the toolbar's bottom edge ([gridY]; [ArtGrid.padTop] is measured from there); its scrolling viewport
     * starts [GRID_INSET] lower, so rows scrolled away dissolve under the toolbar instead of ending at its pills.
     */
    const val GRID_INSET = 8f
    const val INFO_HEIGHT = 84f

    /**
     * The info strip's height on [stage]: [INFO_HEIGHT] and what the device's smallest text adds to its badges' line. A compact stage has no
     * room to give: its strip keeps its height and its badges less air ([infoAir]).
     */
    fun infoHeight(stage: StageMetrics): Float = INFO_HEIGHT + if (stage.shape == StageShape.COMPACT) 0f else (stage.textPx(14f) - 14f) * 1.2f

    /** The air between the info strip's title and its badges, and over and under a badge's word, stage pixels. */
    fun infoAir(stage: StageMetrics): Pair<Float, Float> = if (stage.shape == StageShape.COMPACT) 1f to 1f else 4f to 3f
    const val INFO_GAP = 16f

    /**
     * The compact grid's fades, shorter than the 30 / 70 px of the tall 16:9 grid. They show only where rows continue; a focused row that
     * has rows above it keeps its ring under the top one.
     */
    const val FADE_TOP = 28f
    const val FADE_BOTTOM = 40f

    /** The filter sheet's padding above its header: the glow of a focused header pill (a circle of 70 px around the pill's centre, times 1.08) ends inside the sheet. */
    const val SHEET_PAD_TOP = 44f

    /** A cover under this width that is in use and animated shows "In use" as its check alone, beside the animation's icon. */
    const val COVER_BADGES_MIN = 175f

    /** The other kinds show "In use" as words from this tile width (a check alone under it: the tile's own name sits under the badge). */
    const val IN_USE_LABEL_MIN = 300f

    /** The other kinds label their "Animated" badge from this tile width, and beside "In use" from [BOTH_LABELS_MIN]. */
    const val ANIMATED_LABEL_MIN = 190f
    const val BOTH_LABELS_MIN = 310f

    /** The compact grid's covers (2:3): 190 to 210 stage px wide (the room left over goes into the gaps); the other kinds: [WIDE_MIN], [HERO_MIN], [LOGO_MIN]. */
    const val COVER_MIN = 190f
    const val COVER_MAX = 210f
    const val COVER_RATIO = 600f / 900f
    const val WIDE_MIN = 210f
    const val HERO_MIN = 290f
    const val LOGO_MIN = 190f

    /** The game chip keeps this much of the first row beside the tabs, so its name stays readable (the tabs scroll instead). */
    const val CHIP_MIN = 300f

    /** From the game chip to the L1 badge's visible edge on the compact header row ([SettingsHeader]'s `gap`). */
    const val CHIP_TAB_GAP = 24f

    /** The compact grid's height with ([info]) or without the info strip under it, down to the content area's bottom. */
    fun viewport(stage: StageMetrics, info: Boolean): Float =
        (stage.stageHeight - SettingsLayout.bottom(stage) - (if (info) infoHeight(stage) + INFO_GAP else 0f) - gridY(stage)).coerceAtLeast(0f)

    /**
     * Whether the info strip fits: with it, a focused row of the covers (the tallest tiles) still shows whole at their least width the short
     * stages take ([ArtGridLayout.SHORT_SHARE] of [COVER_MIN]).
     */
    fun hasInfo(width: Float, stage: StageMetrics): Boolean {
        val viewport = viewport(stage, info = true)
        val grid = ArtGridLayout.compact(width, viewport, COVER_RATIO, COVER_MIN, COVER_MAX)
        return grid.rowRoom <= viewport
    }
}

/** What the Artwork toolbar gives up when it is short of room, in this order: the chip's image count, the Search pill's long label, the game's name. */
internal object ArtToolbarLayout {
    /** Whether the game chip shows the image count: only when the whole name still fits beside it ([inner]: the chip's room for both). */
    fun showsCount(inner: Float, nameWidth: Float, countWidth: Float, gap: Float): Boolean = nameWidth + gap + countWidth <= inner

    /** The first of [labels] (their widths, longest first) that fits [available] beside the [fixed] rest of the row; the last one when none does. */
    fun label(available: Float, fixed: Float, labels: List<Float>): Int =
        labels.indexOfFirst { fixed + it <= available }.let { if (it < 0) labels.lastIndex else it }
}
