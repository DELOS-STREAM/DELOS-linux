package com.limelight.shell.screens

import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT

/**
 * How the device page (Settings → About → Device details, the device benchmark's device slide) fits its content area (owner, 2026-12-15;
 * prototypes `build/layout-protos2/a/p2-device.html`, variant A, and `build/focus-air-protos/details`, variant B; docs/DESIGN_SYSTEM.md
 * L4–L6, L11). Each [Layout] in turn is composed as it would be shown and measured; the first that fits the area is shown ([choose]), else
 * the last one, never squeezed. Today's layout stays wherever it fits; text never shrinks, so the breakpoints follow the measured page
 * (the fonts, the facts, the interface size). Stage pixels.
 */
internal object DeviceDetailsFit {
    /** The layouts in the order they are tried. [pages]: the table shows its rows a page at a time (D-pad ← →). */
    enum class Layout(val pages: Boolean) {
        /** F2: the title, the note on one line, the table and OK, centred. */
        TODAY(false),

        /** A start-aligned column (the title, the note wrapping in it, OK) left of the unchanged table. */
        SIDE(false),

        /** The title, the note, the table in pages of [PAGE_ROWS] rows under a strip (‹ position bars ›), OK. */
        PAGES(true),

        /** [PAGES] with the note beside OK (a low compact stage). */
        PAGES_FOOT(true),

        /**
         * [PAGES_FOOT] with the small title (`Heading(small = true)`'s size, as the benchmark's result slide on the same stage; owner,
         * 2026-12-15, prototype `build/focus-air-protos/details`, B): Thor's lower screen at 130 %, and a title too wide for one line.
         */
        PAGES_SMALL(true),

        /**
         * [SIDE] with lower rows and the value column in the width left (a phone: wide and low). Only where it fits: when nothing does,
         * [PAGES_SMALL] scrolls.
         */
        SIDE_LOW(false),
    }

    /** The title → note gap, and F2's design gaps: heading → table, table → OK. */
    const val TITLE_NOTE = 10f
    const val HEAD = 30f
    const val FOOT = 36f

    /** The gaps' floors (L4): the heading's own spacing, and above a pill its focus clearance with the focus air (L11, `reach + 24`). */
    const val FLOOR_HEAD = 22f
    val FLOOR_FOOT = FocusSpacing.PILL.minGap(PILL_HEIGHT)

    /** [Layout.SIDE]: between the heading column and the table; the column is at least this wide (else the title's width). */
    const val SIDE_GAP = 64f
    const val HEAD_MIN = 460f

    /** [Layout.SIDE_LOW]'s table: the label column, the card's padding, the rows' least height, and how narrow its value column may get. */
    const val LOW_LABEL = 250f
    const val LOW_PAD = 28f
    const val LOW_ROW = 58f
    const val LOW_VALUE_MIN = 400f

    /** [Layout.SIDE_LOW]'s value column beside a heading [head] wide in an area [area] wide, at most [most]. */
    fun lowValue(area: Float, head: Float, most: Float): Float =
        minOf(maxOf(area - head - SIDE_GAP - LOW_LABEL - 2f * LOW_PAD, LOW_VALUE_MIN), most)

    /** [Layout.PAGES_FOOT]: between the note and OK; the row is at least this wide (else the card's width). */
    const val FOOT_GAP = 48f
    const val FOOT_MIN = 700f

    /** Rows on a page: the device itself (device, platform, processor, graphics chip), then its graphics and screen. */
    const val PAGE_ROWS = 4

    /** The pager's strip at the card's top (its arrows and a position bar per page). */
    const val STRIP = 56f

    /** A layout as measured ([HEAD] / [FOOT] for [Layout.TODAY] and [Layout.SIDE], the floors for the pages): its [width] and [height]. */
    data class Need(val layout: Layout, val width: Float, val height: Float)

    /** The first of [needs] that fits an area [width] × [height]; when none does, the last stacked one. */
    fun choose(needs: Sequence<Need>, width: Float, height: Float): Need {
        var last: Need? = null
        for (need in needs) {
            if (need.width <= width + .01f && need.height <= height + .01f) return need
            if (last == null || need.layout != Layout.SIDE_LOW) last = need
        }
        return checkNotNull(last)
    }

    /**
     * Whether the chosen [need] scrolls in an area [height] high: only the last layout when none fits (L12; the Retroid Mini and the Pocket
     * Micro, lead's call 2026-12-18). It opens at its end, OK whole with its focus room.
     */
    fun scrolls(need: Need, height: Float): Boolean = need.height > height + .01f

    /**
     * The gaps heading → table and table → foot of a stacked page that needs [need] with both at their floors, in an area [height] high:
     * the room left grows them back towards [HEAD] and [FOOT] (half of it to the first), never under the floors.
     */
    fun gaps(need: Float, height: Float): Pair<Float, Float> {
        val extra = (height - need).coerceAtLeast(0f)
        val head = minOf(HEAD - FLOOR_HEAD, extra / 2f)
        val foot = minOf(FOOT - FLOOR_FOOT, extra - head)
        return FLOOR_HEAD + head to FLOOR_FOOT + foot
    }

    /** The pages of a table of [rows] rows. */
    fun pageCount(rows: Int): Int = (rows + PAGE_ROWS - 1) / PAGE_ROWS

    /** [Layout.PAGES_FOOT]'s row: as wide as the [card] (at least [FOOT_MIN]), never wider than the [area] less OK's focus [reach] at both ends. */
    fun footWidth(area: Float, card: Float, reach: Float): Float = minOf(area - 2f * reach, maxOf(card, FOOT_MIN))
}
