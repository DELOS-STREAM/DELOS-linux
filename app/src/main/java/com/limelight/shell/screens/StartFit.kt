package com.limelight.shell.screens

import com.limelight.shell.ui.CircleRowLayout
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.StagePlanner
import kotlin.math.ceil

/**
 * How the start screen's PC and PlayStation sides fit their content area (owner, 2026-12-15; prototype
 * `build/audit-protos/start/index.html`, variant B; docs/DESIGN_SYSTEM.md L10: the start screens never scroll). Today's column (the
 * heading, the 220 px circles with their labels under them, the pill with the notice under it) stays wherever it fits; else the labels
 * stand beside 176 px circles ([Layout.BESIDE]), then beside 144 px ones with the gaps at their floor ([Layout.BESIDE_SMALL]), then with
 * the notice beside the pill ([Layout.BESIDE_NOTICE]), its circles smaller down to [MIN_CIRCLE] (L12: smaller before scrolling); where
 * even that is too tall, that layout in a column that scrolls ([Layout.SCROLL], accepted on Thor's lower screen at 120–130 % and on 1:1
 * at 130 %). The parts are measured as drawn on both sides and the taller of each is used, so both sides always take the same layout and
 * stand level (#179). Text never shrinks. Stage pixels.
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

    /**
     * The least circle of [Layout.BESIDE_NOTICE] (L12): [SMALL_CIRCLE] as the smallest stage (the Pocket Micro's 720 px height) draws it,
     * 96 px. Smaller than that, the column scrolls.
     */
    const val MIN_CIRCLE = SMALL_CIRCLE * StagePlanner.MIN_STAGE_HEIGHT / StagePlanner.STAGE_HEIGHT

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
    data class Fit(
        val layout: Layout, val side: Float, val gapTop: Float, val gapPill: Float, val statusRoom: Float, val height: Float,
        /** Today's column gap before a compact stage scales it: [GAP], or less down to [FLOOR] where that keeps today's column ([todayGap]). */
        val todayGap: Float = GAP,
        /** The notice's gap under the pill ([StartBlock.NOTICE_GAP], today's tightened [todayGap]) and the room a standard stage keeps for it. */
        val noticeGap: Float = StartBlock.NOTICE_GAP,
        val noticeRoom: Float = StartBlock.NOTICE_ROOM,
    ) {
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

    /** Today's gap [base] (48 px unless [todayGap] tightens it), scaled on a compact stage. */
    private fun gap(stage: Stage, base: Float = GAP): Float = base * (if (stage.compact) stage.compactScale else 1f)

    /**
     * Today's row of circles: its items and, on a compact stage, the air above and below it ([CircleRowLayout.RING_AIR]). Beside their
     * labels the circles need none: the gaps above and below them keep their focus reach.
     */
    private fun row(item: Float, stage: Stage): Float = item + if (stage.compact) 2f * CircleRowLayout.RING_AIR else 0f

    /**
     * Today's block, heading to pill; a compact stage's holds the notice under the pill (its column scrolls when this is taller than
     * the column's viewport).
     */
    fun todayHeight(parts: Parts, stage: Stage, base: Float = GAP): Float {
        val side = side(Layout.TODAY, stage)
        val item = side + CircleRowLayout.labelGap(side) + parts.below
        val block = parts.heading + STATUS_GAP + STATUS_LINE + 2f * gap(stage, base) + row(item, stage) + PILL_HEIGHT
        return if (stage.compact) block + noticeGap(base) + parts.notice else block
    }

    /** The notice's gap under today's pill: [StartBlock.NOTICE_GAP], tightened with today's gap [base]. */
    private fun noticeGap(base: Float): Float = if (base >= GAP) StartBlock.NOTICE_GAP else base

    /**
     * The room a standard stage keeps under today's block for the notice: [StartBlock.NOTICE_ROOM] (set on the Odin with its ink
     * slack) at today's gap, else exactly the tightened gap and the notice.
     */
    fun noticeRoom(parts: Parts, base: Float = GAP): Float = if (base >= GAP) StartBlock.NOTICE_ROOM else base + parts.notice

    /**
     * Whether today's column fits: a standard stage's block centred above [StartBlock.NOTICE_ROOM] with its heading in the area and its
     * hanging notice ending in it; a compact stage's column (with its ring room) inside its viewport under the switch, so it does not scroll.
     */
    fun todayFits(parts: Parts, stage: Stage, base: Float = GAP): Boolean {
        val block = todayHeight(parts, stage, base)
        if (stage.compact) return block + 2f * RING_ROOM <= stage.area - stage.inset - StartBlock.COMPACT_LIFT + .5f
        val air = (stage.area - noticeRoom(parts, base) - block) / 2f
        return air >= -.5f && air + block + noticeGap(base) + parts.notice <= stage.area + .5f
    }

    /**
     * Today's column gap on [stage]: [GAP] where today's column fits with it, else the largest whole gap down to [FLOOR] that keeps it
     * (L4: a gap gives way to its floor before the layout changes, L6; owner, 2026-12-18: the Odin keeps its labels under the circles
     * with the larger bars); null where not even the floor does.
     */
    fun todayGap(parts: Parts, stage: Stage): Float? {
        var base = GAP
        while (base >= FLOOR) {
            if (todayFits(parts, stage, base)) return base
            base -= 1f
        }
        return null
    }

    /** The room a variant's column has: the area, on a compact stage under the switch and [SWITCH_GAP]. */
    fun region(stage: Stage): Float = stage.area - if (stage.compact && stage.inset > 0f) stage.inset + SWITCH_GAP else 0f

    /** [layout]'s geometry and the height of its block on [stage] (a variant: the labels beside the circles) with circles [side] across. */
    fun fit(layout: Layout, parts: Parts, stage: Stage, side: Float = side(layout, stage)): Fit {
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

    /**
     * The first layout that fits; then [Layout.BESIDE_NOTICE] with the largest whole circle down to [MIN_CIRCLE] that fits (L12); [Layout.SCROLL]
     * when none does.
     */
    fun choose(parts: Parts, stage: Stage): Fit {
        todayGap(parts, stage)?.let { base ->
            val gap = gap(stage, base)
            return Fit(
                Layout.TODAY, side(Layout.TODAY, stage), gap, gap, STATUS_LINE, todayHeight(parts, stage, base),
                todayGap = base, noticeGap = noticeGap(base), noticeRoom = noticeRoom(parts, base),
            )
        }
        for (layout in listOf(Layout.BESIDE, Layout.BESIDE_SMALL, Layout.BESIDE_NOTICE)) {
            val fit = fit(layout, parts, stage)
            if (fit.height <= region(stage) + .5f) return fit
        }
        var side = ceil(side(Layout.BESIDE_NOTICE, stage)) - 1f
        while (side >= MIN_CIRCLE) {
            val fit = fit(Layout.BESIDE_NOTICE, parts, stage, side)
            if (fit.height <= region(stage) + .5f) return fit
            side -= 1f
        }
        return fit(Layout.SCROLL, parts, stage)
    }
}
