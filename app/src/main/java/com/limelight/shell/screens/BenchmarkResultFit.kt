package com.limelight.shell.screens

import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import kotlin.math.floor

/**
 * How the device benchmark's result slide fits its content area (owner, 2026-12-14; prototypes `build/bench-fit-proto/a.html`, variant A
 * "range switch", and `build/bench-fit2-proto/` variants 1C and 2A; docs/DESIGN_SYSTEM.md L4–L6). Each [Layout] in turn is built ([build]:
 * its table's columns for the area) and measured as the slide would lay it out, every gap at its floor; the first that fits the slide's
 * area is shown ([choose]). Text never shrinks, so the breakpoints come from the measured slide (they grow with the interface size and the
 * fonts), not from numbers per device. When none fits, [choose] falls back to A3 or C2 (or the one reaching least past the area), every
 * block at its size and its gaps at their floors: it may run into the side margins, and a slide taller than its area scrolls ([scrolls]),
 * never squeezed. Stage pixels.
 */
internal object BenchmarkResultFit {
    /**
     * The layouts in the order they are tried. [oneRange]: the table shows one range at a time, one line per cell, and an SDR | HDR
     * switch picks it (when the display measured HDR too; otherwise the only range is SDR and there is no switch).
     */
    enum class Layout(val oneRange: Boolean) {
        /** The full table, SDR above HDR in each cell; the heat line under the table, Run again alone below. */
        E1(false),

        /** Side by side on very wide stages: heading, frame rates and Run again on the left, E1's table and the heat line on the right. */
        W(false),

        /**
         * 1C (owner, 2026-12-14; prototype `build/bench-fit2-proto/p1.html`): the title and the frame rates on one line (at least as wide
         * as the table), E1's table with its columns as wide as their widest cell, the note and the heat line stacked beside Run again.
         */
        P1C(false),

        /** One range at a time, one line per cell, E1's column widths; the switch right of the frame rates, the heat line beside Run again. */
        A1(true),

        /** A1 with narrow columns (the area's width shared, down to the widest cell). */
        A2(true),

        /** A2 with the switch beside Run again and the heat line back under the table. */
        A3(true),

        /**
         * 2A (owner, 2026-12-14; prototype `build/bench-fit2-proto/p2.html`): the small title, one size per page in a pager card (the tool
         * headings and the arrows fixed, SDR | HDR side by side on each page; D-pad ← → from Run again or the arrows turn it), the heat
         * line beside Run again.
         */
        P2A(false),

        /** 2A without the note: the time a frame has and the screen's refresh rate stacked over the heat line beside Run again. */
        P2A2(false),

        /**
         * 2A's pager beside the heading (a phone: wide and low): the small title, the frame rates and Run again on the left, the pager card
         * with the short note and the heat line under it on the right.
         */
        W2A(false),

        /**
         * The last resort (owner, 2026-12-14; prototype `c.html`, C2): no size column, each size a group (its size and tag on a line,
         * its three E1 cells under it), the tool headings fixed on top and the groups scrolling inside the card, which takes the height
         * left (whole groups and a peek of the next under a fade); D-pad ↑ / ↓ from Run again moves a plate over the groups.
         */
        C2(false);

        /** The layouts that show one size per page ([P2A], [P2A2], [W2A]). */
        val pager: Boolean get() = this == P2A || this == P2A2 || this == W2A

        /** The layouts side by side: the heading and Run again on the left, the table on the right. */
        val sideBySide: Boolean get() = this == W || this == W2A
    }

    /** The page dots above the slides and their gap to the slide: the slide's area is the content area less these. */
    const val DOTS = 56f
    const val DOTS_GAP = 22f
    const val SLIDE_TOP = DOTS + DOTS_GAP

    /** Inside the heading: title → note, note → frame rates. */
    const val TITLE_NOTE = 10f
    const val NOTE_TABS = 22f

    /** The note wraps at this width at most (and at the area's width). */
    const val NOTE_MAX = 1000f

    /** Floor of the gap heading → table (the heading's own spacing, L4). */
    const val FLOOR_HEAD = 22f

    /** Floor of the gap table (or heat) → Run again: the pill's focus clearance with the focus air (L4, L11: `reach + 24`). */
    val FLOOR_FOOT = FocusSpacing.PILL.minGap(PILL_HEIGHT)

    /** Table → heat line under it; heat (or the switch) → Run again in one row. */
    const val HEAT_GAP = 22f
    const val FOOT_GAP = 48f

    /** The thin divider between the frame rates and the switch, with its margins (26 + 1 + 26). */
    const val SWITCH_DIVIDER = 1f
    const val SWITCH_MARGIN = 26f

    /** 1C: least room between the title and the frame rates; the note above the heat line beside Run again. */
    const val HEADLINE_GAP = 48f
    const val FOOT_STACK = 6f

    /** The pager card (2A, 2A2): its side padding, and the room before each page (a tone dot's glow of the next page stays out of view). */
    const val PAGER_PADDING = 28f
    const val PAGER_GUTTER = 16f

    /** W: between the two columns, and heading → Run again in the left one. */
    const val SPLIT_GAP = 96f
    const val SPLIT_STACK = 56f

    /** E1's table: size column, result columns and card padding (E1, W, A1). */
    const val WIDE_FIRST = 300f
    const val WIDE_COLUMN = 320f
    const val WIDE_PADDING = 40f

    /** The narrow table (A2, A3): size column and card padding; the result columns share the rest up to [WIDE_COLUMN]. */
    const val NARROW_FIRST = 200f
    const val NARROW_PADDING = 28f

    /** Air a column keeps beside its widest content. */
    const val COLUMN_AIR = 22f

    /** C2's scrolling body: the peek of the next group (at least, and at most this share of it) and its fades at the top and bottom. */
    const val PEEK_MIN = 40f
    const val PEEK_MAX = .6f
    const val FADE_TOP = 56f
    const val FADE_BOTTOM = 48f

    /**
     * The widest contents of the table's columns, measured: [sizeColumn] (a size or the own tag), [oneCell] (a one-line cell or a tool
     * heading), [bothCell] (an SDR / HDR line of an E1 cell or a tool heading; null with one range), [fixedColumn] (the pager's fixed
     * column: its arrows with the position bars, or a tool heading) and [sizeLine] (a size with its own tag on one line, a pager's page
     * heading).
     */
    data class Cells(val sizeColumn: Float, val oneCell: Float, val bothCell: Float?, val fixedColumn: Float, val sizeLine: Float)

    /**
     * A layout's table for an area: its [first] column, [columns] result columns [column] wide and [padding]; a pager's page is [gutter]
     * and its columns wide.
     */
    data class Fit(val layout: Layout, val first: Float, val column: Float, val padding: Float, val columns: Int = 3, val gutter: Float = 0f) {
        val tableWidth: Float get() = 2f * padding + first + gutter + columns * column
    }

    /**
     * A layout as measured with its gaps at their floors: the [width] and [height] it needs, and how much of that height it can [give]
     * when nothing fits (C2's body, down to one whole group).
     */
    data class Need(val fit: Fit, val width: Float, val height: Float, val give: Float = 0f)

    /**
     * [layout]'s table for an area [width] wide, or null when its fixed columns (E1, W, A1) are narrower than their widest cell (a long
     * translation, a large interface size). A2, A3 and C2 always build: columns narrower than their widest cell widen to it, and the
     * slide then no longer fits the width. C2 has no size column; its cells are E1's (both ranges) when there is HDR. 1C's columns are E1's
     * at least, as wide as their widest cell. A pager's columns are its ranges (SDR | HDR, or SDR alone), each the widest one-line cell
     * wide, its page at least its heading wide.
     */
    fun build(layout: Layout, cells: Cells, width: Float): Fit? = when (layout) {
        Layout.P1C -> Fit(layout, maxOf(WIDE_FIRST, cells.sizeColumn + COLUMN_AIR), maxOf(WIDE_COLUMN, (cells.bothCell ?: cells.oneCell) + COLUMN_AIR),
            WIDE_PADDING)
        Layout.P2A, Layout.P2A2, Layout.W2A -> {
            val ranges = if (cells.bothCell != null) 2 else 1
            val page = maxOf(ranges * (cells.oneCell + COLUMN_AIR), cells.sizeLine + COLUMN_AIR)
            Fit(layout, cells.fixedColumn + COLUMN_AIR, page / ranges, PAGER_PADDING, ranges, PAGER_GUTTER)
        }
        Layout.C2 -> {
            val shared = floor((width - 2f * NARROW_PADDING) / 3f)
            Fit(layout, 0f, minOf(WIDE_COLUMN, shared).coerceAtLeast((cells.bothCell ?: cells.oneCell) + COLUMN_AIR), NARROW_PADDING)
        }
        Layout.E1, Layout.W, Layout.A1 -> {
            val cell = if (layout.oneRange) cells.oneCell else cells.bothCell ?: cells.oneCell
            if (cell + COLUMN_AIR > WIDE_COLUMN) null
            else Fit(layout, maxOf(WIDE_FIRST, cells.sizeColumn + COLUMN_AIR), WIDE_COLUMN, WIDE_PADDING)
        }
        Layout.A2, Layout.A3 -> {
            val first = maxOf(NARROW_FIRST, cells.sizeColumn + COLUMN_AIR)
            val shared = floor((width - 2f * NARROW_PADDING - first) / 3f)
            Fit(layout, first, minOf(WIDE_COLUMN, shared).coerceAtLeast(cells.oneCell + COLUMN_AIR), NARROW_PADDING)
        }
    }

    /**
     * The layout for an area [width] × [height] from the measured [needs] (in [Layout]'s order; read lazily, so the rest is not
     * measured once one fits): the first that fits. When none does (owner, 2026-12-14): A3 if its height fits (it reaches into the side
     * margins), else C2 if its height fits once its body gives up the peek, else the one that reaches least past the area on any edge
     * (half its excess width per side, or its excess height below), the earlier on a tie.
     */
    fun choose(needs: Sequence<Need>, width: Float, height: Float): Need {
        val tried = mutableListOf<Need>()
        for (need in needs) {
            if (need.width <= width && need.height <= height) return need
            tried += need
        }
        return tried.firstOrNull { it.fit.layout == Layout.A3 && it.height <= height }
            ?: tried.firstOrNull { it.fit.layout == Layout.C2 && it.height - it.give <= height }
            // Side by side only where it fits
            ?: tried.filterNot { it.fit.layout.sideBySide }.ifEmpty { tried }.minBy { maxOf((it.width - width) / 2f, it.height - it.give - height) }
    }

    /**
     * Whether the chosen [need] scrolls in a slide [height] high: only when no layout fits, its height (C2 with its body given up) past the
     * slide (L12; the Retroid Mini and the Pocket Micro, lead's call 2026-12-18). It opens at its end, Run again whole with its focus room.
     */
    fun scrolls(need: Need, height: Float): Boolean = need.height - need.give > height + .01f

    /** The page a pager of [count] sizes opens on: the own size ([own], -1 without one), else the first. */
    fun firstPage(own: Int, count: Int): Int = if (own in 0 until count) own else 0

    /** The page [by] pages on from [page] of [count], or null when there is none (the D-pad press then passes on to the focus). */
    fun turn(page: Int, by: Int, count: Int): Int? = (page + by).takeIf { by != 0 && it in 0 until count }

    /** C2's least body for groups [groups] high (their lines included): the first whole and [PEEK_MIN] of the next. */
    fun minBody(groups: List<Float>): Float = if (groups.size < 2) groups.sum() else groups[0] + minOf(PEEK_MIN, groups[1])

    /**
     * C2's body in [room] (stage px) for groups [groups] high: all of them when they fit, else whole groups and part of the next one
     * (at least [PEEK_MIN] of it, so it plainly continues, at most [PEEK_MAX] of it; the rest goes to the gaps), never less than the
     * first group (when the slide has less room it runs past the area instead).
     */
    fun body(groups: List<Float>, room: Float): Float {
        val ends = groups.runningReduce { a, b -> a + b }
        if (ends.isEmpty() || ends.last() <= room) return ends.lastOrNull() ?: 0f
        if (room <= ends[0]) return ends[0]
        var next = ends.indexOfFirst { it > room }
        var peek = room - ends[next - 1]
        if (peek < PEEK_MIN && next > 1) {
            next--
            peek = room - ends[next - 1]
        }
        return ends[next - 1] + minOf(peek, PEEK_MAX * groups[next])
    }

    /**
     * The two gaps of a stacked layout (heading → table, table → Run again) in an area [height] high, for a slide that needs [need]
     * with both at their floors: the free height shared equally (as `SpaceBetween`), neither below its floor.
     */
    fun gaps(need: Float, height: Float): Pair<Float, Float> {
        val total = FLOOR_HEAD + FLOOR_FOOT + (height - need).coerceAtLeast(0f)
        val half = total / 2f
        return when {
            half < FLOOR_FOOT -> (total - FLOOR_FOOT) to FLOOR_FOOT
            half < FLOOR_HEAD -> FLOOR_HEAD to (total - FLOOR_HEAD)
            else -> half to half
        }
    }
}

/**
 * The running page's column (audit P1 #19, owner 2026-12-15: prototype `build/audit-protos/benchmark` variant A "orbit scales"): the
 * 500 px orbit with the mark, then the kicker, the step row, the bar and the percentage [RUNNING_GAPS] apart. Only the orbit and the mark
 * scale (decorative, L7); texts, bar and gaps keep their size.
 */
internal object BenchmarkRunning {
    const val ORBIT = 500f
    const val STEP_ROW = 44f
    const val BAR = 6f
    const val MIN_SCALE = .5f

    /** Orbit → kicker, kicker → step row, step row → bar, bar → percentage: today's drawn positions on 16:9 (its old offsets made real). */
    val GAPS = floatArrayOf(6f, 22f, 28f, 14f)

    /** Everything in the column but the orbit, for the kicker's, the step row's and the percentage row's measured heights. */
    fun rest(kicker: Float, stepRow: Float, percent: Float): Float = kicker + maxOf(STEP_ROW, stepRow) + BAR + percent + GAPS.sum()
}

/** The orbit's scale in a content area [areaHeight] high when the rest of the column needs [restHeight] ([BenchmarkRunning.rest]). */
internal fun runningOrbitScale(areaHeight: Float, restHeight: Float): Float =
    ((areaHeight - restHeight) / BenchmarkRunning.ORBIT).coerceIn(BenchmarkRunning.MIN_SCALE, 1f)
