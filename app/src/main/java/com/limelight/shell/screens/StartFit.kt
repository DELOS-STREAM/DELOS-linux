package com.limelight.shell.screens

import com.limelight.shell.ui.CircleRowLayout
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import kotlin.math.ceil

/**
 * How the start screen's PC and PlayStation sides fit their content area (owner, 2026-12-15; prototype
 * `build/audit-protos/start/index.html`, variant B; docs/DESIGN_SYSTEM.md L10: the start screens never scroll). Today's column (the
 * heading, the 220 px circles with their labels under them, the pill with the notice under it) stays wherever it fits; else the labels
 * stand beside 176 px circles ([Layout.BESIDE]), then beside 144 px ones with the gaps at their floor ([Layout.BESIDE_SMALL]), then with
 * the notice beside the pill ([Layout.BESIDE_NOTICE]); where even that is too tall, that layout in a column that scrolls
 * ([Layout.SCROLL], accepted on Thor's lower screen at 120–130 % and on 1:1 at 130 %). The parts are measured as drawn on both sides
 * and the taller of each is used, so both sides always take the same layout and stand level (#179). Text never shrinks. Stage pixels.
 */
internal object StartFit {
    enum class Layout {
        /** Today's column: the labels under 220 px circles; a standard stage's notice hangs in [StartBlock.NOTICE_ROOM]. */
        TODAY,

        /** The labels beside 176 px circles, the notice under the pill. */
        BESIDE,

        /** The labels beside 144 px circles, the column's gaps at their floor. */
        BESIDE_SMALL,

        /** [BESIDE_SMALL] with the notice beside the pill. */
        BESIDE_NOTICE,

        /** [BESIDE_NOTICE] in a column that scrolls (the last resort). */
        SCROLL,
    }

    /** The circles beside their labels: the regular circle and the avatar picker's. */
    const val MID_CIRCLE = CircleRowLayout.CIRCLE
    const val SMALL_CIRCLE = 144f

    /** The notice beside the pill: at most this wide (and at least [NOTICE_BESIDE_MIN]), [NOTICE_BESIDE_GAP] from the pill. */
    const val NOTICE_BESIDE_MAX = 780f
    const val NOTICE_BESIDE_MIN = 360f
    const val NOTICE_BESIDE_GAP = 40f

    /** The column's gap (today's 48; a compact stage scales it) and the least gap a variant keeps between two blocks. */
    const val GAP = 48f
    const val FLOOR = 32f

    /** A compact stage's variants start this far under the PC | PlayStation switch (the content's first row). */
    const val SWITCH_GAP = 32f

    /** The heading's status line: its gap under the heading and today's room for one line of 20 px text. */
    const val STATUS_GAP = 16f
    const val STATUS_LINE = 28f

    /** The room the compact stage's scrolling column keeps above and under its content (`CENTER_RING_ROOM`). */
    const val RING_ROOM = 24f

    /** A pill's focus reach. */
    val PILL_REACH: Float = FocusSpacing.PILL.reach(PILL_HEIGHT)

    /**
     * The parts as measured, each the taller of the two sides: the [heading] (title and note), the PlayStation side's internet play
     * [status] line (0 without one), the texts of an item under its circle ([below]: the label lines and the status lines' box) and
     * beside it ([beside]), the notice under the pill ([notice]) and beside it ([noticeBeside], at [Fit.noticeWidth]).
     */
    data class Parts(val heading: Float, val status: Float, val below: Float, val beside: Float, val notice: Float, val noticeBeside: Float)

    /**
     * The stage: [compact] and its [compactScale], the content area's [area] height, the room a compact stage keeps for the PC |
     * PlayStation switch above its column ([inset], [StartBlock.compactInset]; 0 without a PlayStation side).
     */
    data class Stage(val compact: Boolean, val compactScale: Float, val area: Float, val inset: Float)

    /**
     * A layout with its circle's [side], the gaps between the heading and the circles ([gapTop]) and between the circles and the pill
     * ([gapPill]), the heading's [statusRoom], and the [height] of the block it was chosen by.
     */
    data class Fit(val layout: Layout, val side: Float, val gapTop: Float, val gapPill: Float, val statusRoom: Float, val height: Float) {
        /** The labels stand beside their circles. */
        val beside: Boolean get() = layout != Layout.TODAY

        /** The notice stands beside the pill. */
        val noticeBeside: Boolean get() = layout == Layout.BESIDE_NOTICE || layout == Layout.SCROLL
    }

    /** The notice's width beside a pill [pill] wide on a stage whose content is [width] wide (both sides use the wider pill). */
    fun noticeWidth(width: Float, pill: Float): Float =
        (width - pill - NOTICE_BESIDE_GAP - 2f * PILL_REACH).coerceIn(NOTICE_BESIDE_MIN, NOTICE_BESIDE_MAX)

    /** The circle's diameter in [layout] on [stage]. */
    fun side(layout: Layout, stage: Stage): Float = stage.compactScale * when (layout) {
        Layout.TODAY -> CircleRowLayout.BIG_CIRCLE
        Layout.BESIDE -> MID_CIRCLE
        else -> SMALL_CIRCLE
    }

    /** Today's 48 px gap, scaled on a compact stage. */
    private fun gap(stage: Stage): Float = GAP * (if (stage.compact) stage.compactScale else 1f)

    /**
     * Today's row of circles: its items and, on a compact stage, the air above and below it ([CircleRowLayout.RING_AIR]). Beside their
     * labels the circles need none: the gaps above and below them keep their focus reach.
     */
    private fun row(item: Float, stage: Stage): Float = item + if (stage.compact) 2f * CircleRowLayout.RING_AIR else 0f

    /**
     * Today's block, heading to pill; a compact stage's holds the notice under the pill (its column scrolls when this is taller than
     * the column's viewport).
     */
    fun todayHeight(parts: Parts, stage: Stage): Float {
        val side = side(Layout.TODAY, stage)
        val item = side + CircleRowLayout.labelGap(side) + parts.below
        val block = parts.heading + STATUS_GAP + STATUS_LINE + 2f * gap(stage) + row(item, stage) + PILL_HEIGHT
        return if (stage.compact) block + StartBlock.NOTICE_GAP + parts.notice else block
    }

    /**
     * Whether today's column fits: a standard stage's block centred above [StartBlock.NOTICE_ROOM] with its heading in the area and its
     * hanging notice ending in it; a compact stage's column (with its ring room) inside its viewport under the switch, so it does not scroll.
     */
    fun todayFits(parts: Parts, stage: Stage): Boolean {
        val block = todayHeight(parts, stage)
        if (stage.compact) return block + 2f * RING_ROOM <= stage.area - stage.inset - StartBlock.COMPACT_LIFT + .5f
        val air = (stage.area - StartBlock.NOTICE_ROOM - block) / 2f
        return air >= -.5f && air + block + StartBlock.NOTICE_GAP + parts.notice <= stage.area + .5f
    }

    /** The room a variant's column has: the area, on a compact stage under the switch and [SWITCH_GAP]. */
    fun region(stage: Stage): Float = stage.area - if (stage.compact && stage.inset > 0f) stage.inset + SWITCH_GAP else 0f

    /** [layout]'s geometry and the height of its block on [stage] (a variant: the labels beside the circles). */
    fun fit(layout: Layout, parts: Parts, stage: Stage): Fit {
        val side = side(layout, stage)
        if (layout == Layout.TODAY) return Fit(layout, side, gap(stage), gap(stage), STATUS_LINE, todayHeight(parts, stage))
        val reach = CircleRowLayout.LOOK.reach(side)
        val floor = layout != Layout.BESIDE
        val floorTop = maxOf(FLOOR, ceil(reach + FocusSpacing.CLEAR))
        val gapTop = if (floor) floorTop else maxOf(gap(stage), floorTop)
        // The circle is the row's lowest part: above the pill it keeps both focus reaches and the clear 8 px
        val gapPill = if (floor) maxOf(FLOOR, ceil(reach + PILL_REACH + FocusSpacing.CLEAR)) else gap(stage)
        val statusRoom = maxOf(STATUS_LINE, parts.status)
        val pill = if (layout == Layout.BESIDE_NOTICE || layout == Layout.SCROLL) {
            val line = maxOf(PILL_HEIGHT, parts.noticeBeside)
            // The pill stands in the middle of the notice's lines: its focus reach must not leave the area under them
            line + maxOf(0f, PILL_REACH - (line - PILL_HEIGHT) / 2f)
        } else PILL_HEIGHT + StartBlock.NOTICE_GAP + parts.notice
        val height = parts.heading + STATUS_GAP + statusRoom + gapTop + maxOf(side, parts.beside) + gapPill + pill
        return Fit(layout, side, gapTop, gapPill, statusRoom, height)
    }

    /** The first layout that fits; [Layout.SCROLL] when none does. */
    fun choose(parts: Parts, stage: Stage): Fit {
        if (todayFits(parts, stage)) return fit(Layout.TODAY, parts, stage)
        for (layout in listOf(Layout.BESIDE, Layout.BESIDE_SMALL, Layout.BESIDE_NOTICE)) {
            val fit = fit(layout, parts, stage)
            if (fit.height <= region(stage) + .5f) return fit
        }
        return fit(Layout.SCROLL, parts, stage)
    }
}
