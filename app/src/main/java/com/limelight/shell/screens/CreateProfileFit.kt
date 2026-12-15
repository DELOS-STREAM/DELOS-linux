package com.limelight.shell.screens

import com.limelight.shell.ui.FocusGap
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT

/**
 * How "Who's playing?" (create or edit a profile) fits its content area (owner, 2026-12-15; prototype `build/layout-protos2/a/p3-profile.html`,
 * variant A; docs/DESIGN_SYSTEM.md L4–L6). Today's layout (two rows of eight avatars, a compact stage four rows of four in a scrolling
 * column) stays wherever it fits; else all sixteen avatars in one row that scrolls sideways ([Layout.ROW]), and where even that is too tall,
 * the name and both buttons on one line ([Layout.ROW_LINE]). The column's gap is the design's while there is room and the focus floor when
 * needed. The parts are measured as drawn ([Parts]); text never shrinks. Stage pixels.
 */
internal object CreateProfileFit {
    enum class Layout {
        /** The heading, the avatars in rows (8, a compact stage 4 in a scrolling column), the name with Change name, Create / Save. */
        TODAY,

        /** The heading, all avatars in one row scrolling sideways, the name with Change name, Create / Save. */
        ROW,

        /** [ROW] with the name, Change name and Create / Save on one line. */
        ROW_LINE,
    }

    /** The column's gap (prototype: 40; a compact stage scales it), never under the focus rule's for its pills ([FLOOR]). */
    val GAP = FocusGap(FocusSpacing.PILL, PILL_HEIGHT, 40f)
    val FLOOR: Float get() = GAP.minGap

    /** Between two rows of avatars on a standard stage; the room a compact stage's scrolling column keeps above and under its content. */
    const val ROW_GAP = 26f
    const val RING_ROOM = 24f

    /** Avatars in a row of today's layout: a standard stage's and a compact one's. */
    const val COLUMNS = 8
    const val COMPACT_COLUMNS = 4
    const val AVATARS = 16

    /**
     * The parts as measured: the [heading] (title and note), one row of avatars ([avatar]: a circle with its label), the [name] row (the
     * name pill and Change name, [nameWidth] wide), [create] (the button) and the one-line [actions] row ([actionsWidth] wide).
     */
    data class Parts(val heading: Float, val avatar: Float, val name: Float, val nameWidth: Float, val create: Float, val actions: Float, val actionsWidth: Float)

    /**
     * The stage: [compact], its [compactScale], the gap between a compact stage's rows of avatars ([compactRowGap]), the content area's
     * height without and with the buttons' focus reach ([areaToday], [area]: today's column is centred without it) and the room across
     * for a row of pills ([width]: the content area's width less the pills' focus reach at both ends).
     */
    data class Stage(val compact: Boolean, val compactScale: Float, val compactRowGap: Float, val areaToday: Float, val area: Float, val width: Float)

    /** A layout and the column's [gap]. */
    data class Fit(val layout: Layout, val gap: Float)

    /** The column's design gap on [stage]. */
    fun gap(stage: Stage): Float = maxOf(GAP.gap * (if (stage.compact) stage.compactScale else 1f), FLOOR)

    /** Today's column: two rows of eight on a standard stage, four rows of four in the compact stage's scrolling column. */
    fun todayHeight(parts: Parts, stage: Stage): Float {
        val gap = gap(stage)
        val fixed = parts.heading + parts.name + parts.create + 3f * gap
        return if (!stage.compact) fixed + 2f * parts.avatar + ROW_GAP
        else {
            val rows = AVATARS / COMPACT_COLUMNS
            fixed + rows * parts.avatar + (rows - 1) * stage.compactRowGap + 2f * RING_ROOM
        }
    }

    /** [layout]'s height with the column's [gap] (one row of avatars). */
    fun height(layout: Layout, parts: Parts, gap: Float): Float = when (layout) {
        Layout.TODAY -> error("today is measured by todayHeight")
        Layout.ROW -> parts.heading + parts.avatar + parts.name + parts.create + 3f * gap
        Layout.ROW_LINE -> parts.heading + parts.avatar + parts.actions + 2f * gap
    }

    /** Whether [layout]'s widest row of pills fits across. */
    fun fitsAcross(layout: Layout, parts: Parts, stage: Stage): Boolean = when (layout) {
        Layout.TODAY -> true
        Layout.ROW -> parts.nameWidth <= stage.width + .5f
        Layout.ROW_LINE -> parts.actionsWidth <= stage.width + .5f
    }

    /**
     * The first layout that fits: today's, else [Layout.ROW] and [Layout.ROW_LINE], each with the design gap and then the floor. When none
     * fits, the one-row layout whose pills fit across at the floor (it runs past the area, never squeezed).
     */
    fun choose(parts: Parts, stage: Stage): Fit {
        val design = gap(stage)
        if (todayHeight(parts, stage) <= stage.areaToday + .01f) return Fit(Layout.TODAY, design)
        val rows = listOf(Layout.ROW, Layout.ROW_LINE)
        for (layout in rows) {
            if (!fitsAcross(layout, parts, stage)) continue
            for (gap in listOf(design, FLOOR)) if (height(layout, parts, gap) <= stage.area + .01f) return Fit(layout, gap)
        }
        return Fit(rows.lastOrNull { fitsAcross(it, parts, stage) } ?: Layout.ROW, FLOOR)
    }
}
