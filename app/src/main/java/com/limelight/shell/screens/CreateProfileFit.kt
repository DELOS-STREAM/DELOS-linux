package com.limelight.shell.screens

import com.limelight.shell.ui.CircleRowLayout
import com.limelight.shell.ui.FocusGap
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.PILL_HEIGHT
import kotlin.math.ceil

/**
 * How "Who's playing?" (create or edit a profile) fits its content area (owner, 2026-12-15; prototypes `build/layout-protos2/a/p3-profile.html`,
 * variant A, and `build/focus-air-protos/profile`, variant C; docs/DESIGN_SYSTEM.md L4–L6, L11). Today's layout (two rows of eight
 * avatars, a compact stage four rows of four in a scrolling column) stays wherever it fits; else all sixteen avatars in one row that
 * scrolls sideways ([Layout.ROW]), and where even that is too tall, the name and both buttons on one line ([Layout.ROW_LINE]); where neither
 * fits with the heading's note, the same without it (the title stays; Thor's lower screen at 130 %). Every gap keeps the focus air: the
 * column's design gap, never under the pills' [GAP] minGap, and above the avatars a focused avatar's reach and the air ([headGap]). The
 * parts are measured as drawn ([Parts]); text never shrinks. Stage pixels.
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

    /** The column's gap (prototype: 40; a compact stage scales it), never under the focus rule's for its pills with the focus air. */
    val GAP = FocusGap(FocusSpacing.PILL, PILL_HEIGHT, 40f)

    /** An avatar's circle on a standard stage (a compact one scales it). */
    const val AVATAR = 144f

    /**
     * Between a row of avatars of [side] and what stands above it (the names of the row above, the heading's note): a focused avatar's
     * growth and ring ([CircleRowLayout.LOOK]) and the focus air.
     */
    fun rowGap(side: Float): Float = ceil(CircleRowLayout.LOOK.reach(side) + FocusSpacing.AIR)

    /** Between two rows of avatars on a standard stage; the room a compact stage's scrolling column keeps above and under its content. */
    val ROW_GAP = rowGap(AVATAR)
    const val RING_ROOM = 24f

    /** Avatars in a row of today's layout: a standard stage's and a compact one's. */
    const val COLUMNS = 8
    const val COMPACT_COLUMNS = 4
    const val AVATARS = 16

    /** The name pill's width, and the least it narrows to when its row of pills is wider than the area (its value then ellipsizes). */
    const val NAME_PILL = 520f
    const val NAME_PILL_MIN = 360f

    /**
     * The parts as measured: the [heading] (title and note), the [title] alone, one row of avatars ([avatar]: a circle with its label),
     * the [name] row (the name pill and Change name, [nameWidth] wide), [create] (the button) and the one-line [actions] row
     * ([actionsWidth] wide), both rows with the name pill [NAME_PILL] wide.
     */
    data class Parts(
        val heading: Float, val title: Float, val avatar: Float, val name: Float, val nameWidth: Float, val create: Float, val actions: Float,
        val actionsWidth: Float,
    )

    /**
     * The stage: [compact], its [compactScale], the gap between a compact stage's rows of avatars ([compactRowGap]), the content area's
     * height without and with the buttons' focus reach ([areaToday], [area]: today's column is centred without it) and the room across
     * for a row of pills ([width]: the content area's width less the pills' focus reach at both ends).
     */
    data class Stage(val compact: Boolean, val compactScale: Float, val compactRowGap: Float, val areaToday: Float, val area: Float, val width: Float)

    /**
     * A layout, the column's [gap], the [headGap] above the avatars, whether the heading shows its [note], the [namePill]'s width, and
     * whether the column [scrolls] (only the last layout when none fits, L12: the Retroid Mini and the Pocket Micro, lead's call
     * 2026-12-18).
     */
    data class Fit(
        val layout: Layout, val gap: Float, val headGap: Float, val note: Boolean = true, val namePill: Float = NAME_PILL,
        val scrolls: Boolean = false,
    )

    /** The column's design gap on [stage]. */
    fun gap(stage: Stage): Float = maxOf(GAP.gap * (if (stage.compact) stage.compactScale else 1f), GAP.minGap)

    /** The heading → avatars gap on [stage]: the column's gap, at least a focused avatar's reach and the focus air from the note. */
    fun headGap(stage: Stage): Float = maxOf(gap(stage), rowGap(AVATAR * (if (stage.compact) stage.compactScale else 1f)))

    /** Today's column: two rows of eight on a standard stage, four rows of four in the compact stage's scrolling column. */
    fun todayHeight(parts: Parts, stage: Stage): Float {
        val fixed = parts.heading + parts.name + parts.create + headGap(stage) + 2f * gap(stage)
        return if (!stage.compact) fixed + 2f * parts.avatar + ROW_GAP
        else {
            val rows = AVATARS / COMPACT_COLUMNS
            fixed + rows * parts.avatar + (rows - 1) * stage.compactRowGap + 2f * RING_ROOM
        }
    }

    /** [layout]'s height (one row of avatars) with the column's [gap], the [headGap] and the heading with or without its [note]. */
    fun height(layout: Layout, parts: Parts, gap: Float, headGap: Float, note: Boolean = true): Float {
        val heading = if (note) parts.heading else parts.title
        return when (layout) {
            Layout.TODAY -> error("today is measured by todayHeight")
            Layout.ROW -> heading + headGap + parts.avatar + gap + parts.name + gap + parts.create
            Layout.ROW_LINE -> heading + headGap + parts.avatar + gap + parts.actions
        }
    }

    /** The width of [layout]'s widest row of pills with the name pill [NAME_PILL] wide. */
    private fun rowWidth(layout: Layout, parts: Parts): Float = when (layout) {
        Layout.TODAY -> 0f
        Layout.ROW -> parts.nameWidth
        Layout.ROW_LINE -> parts.actionsWidth
    }

    /** The name pill's width in [layout]: [NAME_PILL], narrower as far as its row is wider than the room across, at least [NAME_PILL_MIN]. */
    fun namePill(layout: Layout, parts: Parts, stage: Stage): Float =
        (NAME_PILL - (rowWidth(layout, parts) - stage.width).coerceAtLeast(0f)).coerceAtLeast(NAME_PILL_MIN)

    /** Whether [layout]'s widest row of pills fits across, the name pill narrowed to [NAME_PILL_MIN] at most. */
    fun fitsAcross(layout: Layout, parts: Parts, stage: Stage): Boolean =
        layout == Layout.TODAY || rowWidth(layout, parts) - (NAME_PILL - NAME_PILL_MIN) <= stage.width + .5f

    /**
     * The first layout that fits: today's, else [Layout.ROW] and [Layout.ROW_LINE] with the heading's note, then both without it. When none
     * fits, the one-row layout whose pills fit across, without the note, scrolling in the area (never squeezed).
     */
    fun choose(parts: Parts, stage: Stage): Fit {
        val gap = gap(stage)
        val head = headGap(stage)
        if (todayHeight(parts, stage) <= stage.areaToday + .01f) return Fit(Layout.TODAY, gap, head)
        val rows = listOf(Layout.ROW, Layout.ROW_LINE).filter { fitsAcross(it, parts, stage) }
        for (note in listOf(true, false)) for (layout in rows) {
            if (height(layout, parts, gap, head, note) <= stage.area + .01f) return Fit(layout, gap, head, note, namePill(layout, parts, stage))
        }
        val last = rows.lastOrNull() ?: Layout.ROW
        return Fit(last, gap, head, note = false, namePill = namePill(last, parts, stage),
            scrolls = height(last, parts, gap, head, note = false) > stage.area + .01f)
    }
}
