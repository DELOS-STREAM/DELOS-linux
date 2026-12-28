package com.limelight.shell.screens

import com.limelight.shell.ui.CircleRowLayout
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import com.limelight.shell.ui.RoomShare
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
        /**
         * A tablet (owner, 2026-12-18, #306; prototype `build/tablet-proto/start.html`, B "Focused PC card"): today's column with the
         * circles × the room share and, between them and the pill, a card about the focused PC ([cardHeight] high), [TABLET_GAP] apart.
         */
        TABLET,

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
     * The least circle of a layout with the labels beside it (L12): [SMALL_CIRCLE] as the smallest stage (the Pocket Micro's 720 px height) draws it,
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

    /**
     * Tablet: the column's gaps (heading, circles, card, pill; the notice's under the pill too), [TABLET_GAP_SMALL] and then [FLOOR] where
     * the column is taller than the area, and the room an item takes beside its grown circle for its label.
     */
    const val TABLET_GAP = 56f
    const val TABLET_GAP_SMALL = 40f
    const val TABLET_ITEM_PAD = 40f

    /**
     * Tablet: the focused PC's card, one height for every PC (it follows the focus without moving the column): its 36 px padding, an
     * eyebrow line ([CARD_EYEBROW], room for every script's 14 px line) [CARD_GAP] over its tallest part, the recent games' covers,
     * 120 × 180 ([CARD_COVER_H]), 96 × 144 ([CARD_COVER_SMALL]) with the smaller gaps and 80 × 120 ([CARD_COVER_LEAST], the three lines
     * of the video settings still fit beside them) at the gaps' floor (L12).
     */
    const val CARD_PAD = 36f
    const val CARD_EYEBROW = 24f
    const val CARD_GAP = 14f
    const val CARD_COVER_H = 180f
    const val CARD_COVER_SMALL = 144f
    const val CARD_COVER_LEAST = 120f

    /** The column's gap, the card's covers and whether the notice stands beside the pill, giving way in this order (L12). */
    private val TABLET_STEPS = listOf(
        Triple(TABLET_GAP, CARD_COVER_H, false), Triple(TABLET_GAP_SMALL, CARD_COVER_SMALL, false),
        Triple(FLOOR, CARD_COVER_LEAST, false), Triple(FLOOR, CARD_COVER_LEAST, true),
    )

    /** The card's height with covers [cover] high. */
    fun cardHeight(cover: Float): Float = 2f * CARD_PAD + CARD_EYEBROW + CARD_GAP + cover

    /** Tablet: an item's width around its grown circle [side] (its label wraps in it). */
    fun tabletItem(side: Float): Float = maxOf(CircleRowLayout.ITEM_WIDTH, side + TABLET_ITEM_PAD)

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
     * The stage: [compact] and its [compactScale], the content area's [area] height (the whole of it: the PC | PlayStation switch
     * stands in the header), the stage's [width].
     */
    data class Stage(val compact: Boolean, val compactScale: Float, val area: Float, val width: Float = StagePlanner.STAGE_WIDTH)

    /**
     * A layout with its circle's [side], the gaps between the heading and the circles ([gapTop]) and between the circles and the pill
     * ([gapPill]), the heading's [statusRoom], and the [height] of the block it was chosen by.
     */
    data class Fit(
        val layout: Layout, val side: Float, val gapTop: Float, val gapPill: Float, val statusRoom: Float, val height: Float,
        /** Today's column gap before a compact stage scales it: [GAP], or less down to [FLOOR] where that keeps today's column ([todayGap]). */
        val todayGap: Float = GAP,
        /** [Layout.TABLET]: the card's covers' height ([CARD_COVER_H] or [CARD_COVER_SMALL]). */
        val cardCover: Float = CARD_COVER_H,
        /** The notice's gap under the pill ([StartBlock.NOTICE_GAP], today's tightened [todayGap]) and the room a standard stage keeps for it. */
        val noticeGap: Float = StartBlock.NOTICE_GAP,
        val noticeRoom: Float = StartBlock.NOTICE_ROOM,
        /** [Layout.TABLET]'s last step: the notice beside the pill. */
        val tabletNoticeBeside: Boolean = false,
    ) {
        /** The labels stand beside their circles. */
        val beside: Boolean get() = layout != Layout.TODAY && layout != Layout.TABLET

        /** The notice stands beside the pill. */
        val noticeBeside: Boolean get() = layout == Layout.BESIDE_NOTICE || layout == Layout.SCROLL || tabletNoticeBeside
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
        if (stage.compact) return block + 2f * RING_ROOM <= stage.area - StartBlock.COMPACT_LIFT + .5f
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

    /** The room a variant's column has: the whole content area (the PC | PlayStation switch stands in the header). */
    fun region(stage: Stage): Float = stage.area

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
     * [Layout.TABLET] on a stage that is not compact whose content area is clearly taller than the Odin's ([RoomShare.tablet]); null
     * elsewhere or where its column does not fit the area. Its circles grow by the room share up to [RoomShare.COVER_CAP], the labels
     * under them in an item [tabletItem] wide; the notice stands under the pill, the column's gap down; where that is too tall the gaps
     * and the card's covers give way ([TABLET_STEPS]), last the notice goes beside the pill.
     */
    fun tablet(parts: Parts, stage: Stage): Fit? {
        if (!RoomShare.tablet(stage.compact, stage.area)) return null
        val side = CircleRowLayout.BIG_CIRCLE * RoomShare.of(stage.width, stage.area, RoomShare.COVER_CAP)
        val statusRoom = maxOf(STATUS_LINE, parts.status)
        val item = side + CircleRowLayout.labelGap(side) + parts.below
        // The gaps and the card's covers give way together before the layout changes (L12); the gap above the circles keeps the focused
        // ring's reach and the clear 8 px from the heading, the one above the pill the pill's from the card
        val ringClear = ceil(CircleRowLayout.LOOK.reach(side) + FocusSpacing.CLEAR)
        val pillClear = ceil(PILL_REACH + FocusSpacing.CLEAR)
        // The pill with the notice under it, or (the last step) beside it, its line holding the pill's focus reach
        val line = maxOf(PILL_HEIGHT, parts.noticeBeside)
        val pillBeside = line + maxOf(0f, PILL_REACH - (line - PILL_HEIGHT) / 2f)
        for ((gap, cover, beside) in TABLET_STEPS) {
            val gapTop = maxOf(gap, ringClear)
            val gapPill = maxOf(gap, pillClear)
            val pill = if (beside) pillBeside else PILL_HEIGHT + gap + parts.notice
            val height = parts.heading + STATUS_GAP + statusRoom + gapTop + item + gap + cardHeight(cover) + gapPill + pill
            if (height <= region(stage) + .5f) {
                return Fit(Layout.TABLET, side, gapTop, gapPill, statusRoom, height, noticeGap = gap, cardCover = cover, tabletNoticeBeside = beside)
            }
        }
        return null
    }

    /**
     * The first layout that fits, a tablet's first ([tablet]); then [Layout.BESIDE_NOTICE], else [Layout.BESIDE_SMALL] (a long notice is
     * lower under the pill than beside it), with the largest whole circle down to [MIN_CIRCLE] that fits (L12); [Layout.SCROLL] when none does.
     */
    fun choose(parts: Parts, stage: Stage): Fit {
        tablet(parts, stage)?.let { return it }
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
        for (layout in listOf(Layout.BESIDE_NOTICE, Layout.BESIDE_SMALL)) {
            var side = ceil(side(layout, stage)) - 1f
            while (side >= MIN_CIRCLE) {
                val fit = fit(layout, parts, stage, side)
                if (fit.height <= region(stage) + .5f) return fit
                side -= 1f
            }
        }
        return fit(Layout.SCROLL, parts, stage)
    }

    /**
     * A way to stand a page of circles ([row]) that has no pill under them: its [heading]'s height, its circles' own size ([circle], before
     * the compact scale) and the height of the tallest texts under them ([below]).
     */
    data class RowStep(val heading: Float, val circle: Float, val below: Float)

    /** The [step] a page of circles takes, its circle's [side], whether the labels stand beside the circles and whether even that [scrolls]. */
    data class RowFit(val step: Int, val side: Float, val beside: Boolean, val scrolls: Boolean = false)

    /**
     * A compact page that is a heading over circles (Devices, Pair a PC, the PlayStation find step), the column's gap [gap] before the
     * compact scale: the first of [steps] that fits with its circles at their own size; else the last one with the largest whole circle down
     * to [MIN_CIRCLE] (L12); else its labels, [beside] high at most, beside circles from [SMALL_CIRCLE] down to [MIN_CIRCLE]. What even that
     * does not fit scrolls.
     */
    fun row(steps: List<RowStep>, beside: Float, gap: Float, stage: Stage): RowFit {
        val room = stage.area - 2f * RING_ROOM + .5f
        val between = gap * stage.compactScale
        fun fits(step: RowStep, side: Float) =
            step.heading + between + side + CircleRowLayout.labelGap(side) + step.below + 2f * CircleRowLayout.RING_AIR <= room
        steps.forEachIndexed { i, step ->
            val side = step.circle * stage.compactScale
            if (fits(step, side)) return RowFit(i, side, beside = false)
        }
        val last = steps.last()
        fun largest(full: Float, fits: (Float) -> Boolean) = generateSequence(full) { ceil(it) - 1f }.takeWhile { it >= MIN_CIRCLE }.firstOrNull(fits)
        largest(last.circle * stage.compactScale) { fits(last, it) }?.let { return RowFit(steps.lastIndex, it, beside = false) }
        val side = largest(maxOf(SMALL_CIRCLE * stage.compactScale, MIN_CIRCLE)) { last.heading + between + maxOf(it, beside) <= room }
        return RowFit(steps.lastIndex, side ?: MIN_CIRCLE, beside = true, scrolls = side == null)
    }
}
