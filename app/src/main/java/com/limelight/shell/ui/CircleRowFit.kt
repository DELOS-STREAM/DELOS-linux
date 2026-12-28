package com.limelight.shell.ui

import kotlin.math.ceil

/**
 * The arithmetic of a row of circle items ([Circles]: Start, Devices, Pair a PC, Profile), stage pixels. One row, never wrapped and never
 * squeezed: the items keep their size, the gap between them is [GAP] while they all fit and [tightGap] on a compact stage when they do
 * not; what still does not fit scrolls sideways with a fade at the cut edges. Pure, covered by `CircleRowFitTest`.
 */
object CircleRowLayout {
    /** How far a status line under a circle may reach into the gaps beside its item, both sides together. */
    const val STATUS_SPILL = 28f

    /** A circle and a big one (Devices, Pair a PC) at the prototype's size; a compact stage scales both by its compactScale. */
    const val CIRCLE = 176f
    const val BIG_CIRCLE = 220f

    /** What a focused circle is scaled to. */
    const val FOCUS_SCALE = 1.16f

    /** A focused circle's look: [FOCUS_SCALE] and the row's gliding ring, a 5 px band 5 px outside its scaled bounds ([GlideRingHost]). */
    val LOOK = FocusLook(FOCUS_SCALE, outset = 5f, band = 5f, ringScales = false)

    /**
     * The gap between two items while they fit, on every shape: the prototype's 56 grown to the focus rule's for the big circle (a row
     * does not know its circles' size; a column of a smaller circle is wider than it, which only adds air).
     */
    val GAP = FocusGap(LOOK, BIG_CIRCLE, 64f)

    /** The least gap a compact stage's row uses when the items do not fit with [GAP]. */
    const val GAP_TIGHT = 44f

    /** The tight gap at the compact stage's [scale]: [GAP_TIGHT], but never under the focus rule's for a big circle that size. */
    fun tightGap(scale: Float): Float = ceil(maxOf(GAP_TIGHT, LOOK.minGap(BIG_CIRCLE * scale)))

    /**
     * An item's width on a full-size stage (the big circle's), which its label wraps in: at most [LABEL_LINES] lines broken between
     * words, an ellipsis only where even they do not hold it (a long PC name), so no word goes missing unseen (Fable's audit, 2026-12-15:
     * one clipped line lost "PC" of "Spárovat nové PC" at 120 %).
     */
    const val ITEM_WIDTH = 220f
    const val LABEL_LINES = 2

    /** The widest a label and its status line stand beside their circle ([CircleItem]'s `beside`; the start screen's variants). */
    const val BESIDE_TEXT = 300f

    /**
     * Where a row lined up with the status bar ([LogoRow]: the start screen's circles beside their labels and the avatar picker, every
     * shape; owner, 2026-12-15) starts: at its anchor the focused circle's ring ([LOOK] around a [side] px circle standing [inset] px
     * inside its item) reaches out to the DELOS logo's left edge ([StatusBarLayout.edge]). The row is centred while it fits with this
     * room at both ends.
     */
    fun logoStart(safeLeft: Float, side: Float, inset: Float = 0f): Float =
        StatusBarLayout.edge(safeLeft) + LOOK.reach(side) - inset

    /**
     * Where that row ends while it scrolls: the last item at the clock's right edge, with what its focus look reaches past its bounds
     * ([overhang]: a label slid beside its circle, [LABEL_SLIDE]; a ring wider than its item, [LOOK]'s reach less the item's inset).
     */
    fun clockEnd(safeRight: Float, overhang: Float): Float = StatusBarLayout.edge(safeRight) + overhang

    /** That row's start fade: the home row's ([AnchorRow.START_SOLID]), but never over the focused ring at the logo's edge. */
    fun logoStartFade(safeLeft: Float): Float = minOf(AnchorRow.START_SOLID, StatusBarLayout.edge(safeLeft))

    /**
     * The width of an item whose circle stands in a cell [width] wide (the avatar picker): the cell, a compact stage's at most
     * [COMPACT_CELL] (its label may run 15 px over each edge), never narrower than the [side] px circle.
     */
    fun cellWidth(width: Float, side: Float, compact: Boolean): Float = maxOf(if (compact) minOf(width, COMPACT_CELL) else width, side)
    const val COMPACT_CELL = 176f

    /** The widest label and status line of an item on a compact stage (a longer name is cut in its middle, a longer status wraps). */
    const val LABEL_MAX = 260f
    const val META_MAX = 240f

    /** The fade at a cut edge of a compact stage's row, and the air above and below the circles there (the ring next to the headline). */
    const val EDGE = Compact.MARGIN
    const val RING_AIR = 16f

    /**
     * The glow of a focused circle (`FocusGlow(26, 70, -16)` of [CircleItem]: a radial bloom from 16 px inside the circle's edge to 54 px
     * outside it, drawn in the scaled layer) and the room the scroll area keeps for it on every side: [glowReach] of the largest circle (220).
     */
    const val GLOW_BLUR = 70f
    const val GLOW_SPREAD = -16f
    const val GLOW_ROOM = 84f

    /** A focused circle keeps this far from the cut edges of a scrolling row, so the next item peeks in beside it. */
    const val FOCUS_MARGIN = 150f

    /** The least air between a focused circle's ring and a circle in the row of a grid below (the user's rule: the reach and 12 px). */
    const val FOCUS_AIR = 12f

    /**
     * The gap between a circle (176 px and up, or any on a compact stage) and its label: the focused circle's reach ([LOOK]) and
     * 16 px (the label's line has about 6 px of air above its capitals, so the ring stays about 20 px from the letters; owner,
     * 2026-11-29: 8 px still looked tight).
     */
    fun labelGap(side: Float): Float = LOOK.reach(side) + LABEL_AIR
    const val LABEL_AIR = 16f

    /**
     * How far a focused circle's label slides away from it, down under the circle or right beside it (owner, 2026-12-15, L11): at rest it
     * stands [labelGap] from the circle, [LABEL_AIR] from where the focused ring will reach; focused, it gets [FocusSpacing.AIR] stage px
     * (the same at every interface size) from the ring. Only the focused item's label moves, drawn moved, so nothing else shifts; beside
     * its circle it moves into the gap after it ([GAP] keeps the next circle's reach and [FocusSpacing.CLEAR] clear of it).
     */
    val LABEL_SLIDE = Breathing.labelSlide(LABEL_AIR)

    /** How strong the name of a circle without the focus is, and its strength when it is [lit] (focused or selected) by 0 to 1: the same on every side. */
    const val LABEL_REST = .55f
    fun labelStrength(lit: Float): Float = LABEL_REST + (1f - LABEL_REST) * lit

    /** The gap between two rows of a grid of circles (the avatar picker) on a compact stage: the reach of a focused circle and [FOCUS_AIR] above it. */
    fun rowGap(side: Float): Float = LOOK.reach(side) + FOCUS_AIR

    /** An item is as wide as the widest of its circle, its label and its status line, the texts capped. */
    fun itemWidth(side: Float, label: Float, meta: Float): Float = maxOf(side, minOf(label, LABEL_MAX), minOf(meta, META_MAX))

    /** The gap of a row whose items add up to [sum] in [room]: [wide] while they fit with it, else [tight]. */
    fun gap(sum: Int, count: Int, room: Int, wide: Int, tight: Int): Int = if (sum + wide * (count - 1).coerceAtLeast(0) <= room) wide else tight

    /** The outer margin of a compact stage's row (the circle's own edge: its growth and ring come on top, so the ring keeps 48 or more), the least part of the next item (or the one before) that shows at a cut edge, and the widest gap that makes room for it. */
    const val SIDE = Compact.SIDE
    const val PEEK = 60f
    const val MAX_GAP = 120f

    /** The cut item shows at most this much less than its whole width: an item that is all but whole does not tell that the row goes on. */
    const val CUT = 40f

    /**
     * How much of the first item that is cut by [limit] (the room from the first item's left edge to the stage's edge) shows when [sizes] stand
     * [gap] apart from 0; -1 when none is cut, or when it is cut by less than [CUT] (it looks whole and the next one is out of sight).
     */
    fun cutPeek(sizes: FloatArray, gap: Float, limit: Float): Float {
        var x = 0f
        for (w in sizes) {
            if (x + w > limit + .5f) return if (limit - x > w - CUT) -1f else limit - x
            x += w + gap
        }
        return -1f
    }

    /**
     * The gap that shows at least [peek] of the cut item at both ends of a row that scrolls: at its start (the first items from the left) and
     * at its end (the last ones from the right, the same reckoning backwards). The least gap from [tight] up to [maxGap] that does; the
     * one that shows the most when none does. [limit] is the room from the first item's left edge to the stage's edge.
     */
    fun peekGap(sizes: FloatArray, limit: Float, tight: Float, peek: Float = PEEK, maxGap: Float = MAX_GAP): Float {
        val backwards = sizes.reversedArray()
        var best = tight
        var bestScore = -Float.MAX_VALUE
        var g = tight
        while (g <= maxGap) {
            val score = minOf(cutPeek(sizes, g, limit), cutPeek(backwards, g, limit))
            if (score >= peek) return g
            if (score > bestScore) {
                bestScore = score
                best = g
            }
            g += 1f
        }
        return best
    }

    /**
     * The left edges of items [sizes] wide in a row [total] wide (pixels): centred while they fit, from the start when the row is only as
     * wide as they are (it scrolls then). [wide] and [tight] are the two gaps. With the stage's [viewport] width and the outer margin [pad]
     * (pixels; 0 for neither) a row that does not fit inside the margins scrolls with the gap [peekGap] picks, so the item at the cut edge
     * shows [peek] pixels at the start and at the end; returns how much wider than with [tight] the row got (0 where it fits).
     */
    fun arrange(sizes: IntArray, total: Int, wide: Int, tight: Int, out: IntArray, viewport: Int = 0, pad: Int = 0, peek: Int = 0, maxGap: Int = 0): Int {
        val sum = sizes.sum()
        val n = sizes.size
        if (viewport > 0 && n > 1 && sum + tight * (n - 1) > viewport - 2 * pad) {
            val gap = Math.round(peekGap(FloatArray(n) { sizes[it].toFloat() }, (viewport - pad).toFloat(), tight.toFloat(), peek.toFloat(), maxGap.toFloat()))
            var x = 0
            for (i in sizes.indices) {
                out[i] = x
                x += sizes[i] + gap
            }
            return (gap - tight) * (n - 1)
        }
        val gap = gap(sum, n, total, wide, tight)
        var x = ((total - sum - gap * (n - 1).coerceAtLeast(0)) / 2).coerceAtLeast(0)
        for (i in sizes.indices) {
            out[i] = x
            x += sizes[i] + gap
        }
        return 0
    }
}
