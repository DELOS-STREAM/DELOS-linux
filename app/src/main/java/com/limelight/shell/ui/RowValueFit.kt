package com.limelight.shell.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf

/**
 * Where a [SettingRow]'s value stands in a narrow list ([LocalRowValueUnder]): beside its name at the right, exactly as in a wide list,
 * whenever the name and the value fit on one line of that row; under the name only when they do not (owner, 2026-12-18). Stage px at
 * interface size 1; the room keeps the row's side paddings, its icon and the gaps, so the focus air of the list (L11/L13) is untouched.
 */
internal object RowValueFit {
    /**
     * The row's side padding ([PADDING] × `compactScale`), its top and bottom padding ([VERTICAL_PADDING] × `compactScale`), its icon column
     * (a compact row's narrower) and the gap after the icon and between the name and the value. A stacked row's bottom inset is [PADDING]
     * too, the same as its trailing inset, so the pill has as much room under it as to its right inside the focus ring (owner, 2026-12-19).
     */
    const val PADDING = 26f
    const val VERTICAL_PADDING = 14f
    const val ICON = 52f
    const val ICON_COMPACT = 44f
    const val GAP = 22f

    /**
     * A choice: its two arrows (a 30 px glyph each) 12 px from its label. In a wide list the label is at most [CHOICE_LABEL] (a compact
     * stage [CHOICE_LABEL_TIGHT]); in a narrow list it has its natural width, beside the name or under it, never cut where the row has room.
     */
    const val ARROW = 30f
    const val VALUE_GAP = 12f
    const val CHOICE_LABEL = 360f
    const val CHOICE_LABEL_TIGHT = 260f

    /** A slider: its track ([SLIDER_TRACK] × `compactScale`), 12 px, then its number ([SLIDER_NUMBER], a compact stage [SLIDER_NUMBER_TIGHT]). */
    const val SLIDER_TRACK = 220f
    const val SLIDER_NUMBER = 160f
    const val SLIDER_NUMBER_TIGHT = 130f

    /**
     * A row that does not fit one line stacks (owner, 2026-12-19; prototype `build/stacked-row-proto`, variant A "selector pill"): the name,
     * [STACK_GAP] under it the value in a full-width pill [PILL_HEIGHT] high with [PILL_PADDING] inside its ends (a choice's arrows at the
     * ends, a slider's track inset [PILL_TRACK_INSET] more so the focused knob's halo stays inside), [STACK_GAP] under it the impact chips.
     * The pill's fill is the text colour at [PILL_FILL] ([PILL_FILL_FOCUSED] on the focused row), its edge the line colour (accent2 at
     * [PILL_EDGE_FOCUSED] on the focused row). Stage px, not scaled with a compact stage: the pill holds 25 px text and 30 px arrows.
     */
    const val PILL_HEIGHT = 56f
    const val PILL_PADDING = 14f
    const val PILL_TRACK_INSET = 14f
    const val STACK_GAP = 10f
    const val PILL_FILL = .06f
    const val PILL_FILL_FOCUSED = .10f
    const val PILL_EDGE_FOCUSED = .45f

    /**
     * A stacked row's inset is [PADDING] on all four sides (owner, 2026-12-19), measured to what the eye sees: from the top edge to the
     * topmost ink (the name's tallest letters, or a controller's reset pill on the name's line), from the bottom edge to the last line,
     * from the right edge to the pill's end, from the left edge to the icon's ink. [STACK_BOTTOM] is what the row adds to [VERTICAL_PADDING]
     * over and under its content; [NAME_INK] is how far the 28 px name's line keeps its tallest letters under its top (Figtree: ascent
     * 950, ascenders and capitals about 735 of 1000), [ICON_INK] the side bearing of a 34 px Phosphor glyph, measured on the Odin.
     */
    const val STACK_BOTTOM = PADDING - VERTICAL_PADDING
    const val NAME_INK = 6f
    const val ICON_INK = 3f

    /**
     * A switch or an action's chevron keeps its small fixed place at the right, so a name too long for the room beside it wraps between
     * words onto at most this many lines (the two-line labels pattern; lead's decision 2026-12-19): text never shrinks, never scrolls or
     * fades, the switch stays on the name block's centre line and the row grows by the added line only; an ellipsis ends what even two
     * lines cannot hold. Choice and slider rows keep their one scrolling line and stack instead ([under]).
     */
    const val NAME_LINES = 2

    /** The empty room the impact chips' line keeps under its bars (its 2 px padding and the glyphs' line), part of the bottom inset when the chips are the last line. */
    const val CHIPS_INK = 3f

    /** The width the name and the value share in a row [rowWidth] wide: its side paddings, its icon and the gap after the icon taken off. */
    fun room(rowWidth: Float, compactScale: Float, compactRow: Boolean = false): Float =
        rowWidth - (2f * PADDING + (if (compactRow) ICON_COMPACT else ICON) + GAP) * compactScale

    /**
     * True when the name ([name] wide), [gap] ([GAP] × `compactScale`) and the value ([value], at its natural width) do not fit [room]: the
     * value goes under the name. Any one unit for all four.
     */
    fun under(room: Float, name: Float, value: Float, gap: Float): Boolean = name + gap + value > room

    /** True when a custom row's reset pill with its word ([pill] wide) stands [gap] after the text ([text] wide) in the [room] left of the value. */
    fun wholeReset(room: Int, text: Int, gap: Int, pill: Int): Boolean = text + gap + pill <= room

    /** Where a one-line row puts its parts ([oneLine]): its [height], the text block's top and the value's top, all from the row's top. */
    data class OneLine(val height: Int, val blockTop: Int, val valueTop: Int)

    /**
     * A one-line [SettingRow]'s vertical placement (owner, 2026-12-19): the text block (the chips, the name, what stands under it; [block]
     * high, its name's lines after the first adding [extra]) and the value ([value] high: its arrows, a slider, a switch, a reset pill) are
     * both centred on the row, never the value on the name's line. The row is at least [minHeight] and as tall as the block or the value;
     * a name on two lines adds only its second line to the least content height [lineMin]. Pixels.
     */
    fun oneLine(block: Int, value: Int, extra: Int, lineMin: Int, minHeight: Int): OneLine {
        val base = if (extra > 0) maxOf(block - extra, lineMin, minHeight) + extra else maxOf(block, minHeight)
        val height = maxOf(base, value)
        return OneLine(height, (height - block) / 2, (height - value) / 2)
    }
}

/**
 * One settings list's stacking (lead's decision 2026-12-19, after the owner's review: stacked and one-line rows side by side looked as
 * chaotic as the old wrap): each value row of a narrow list reports whether it has to stack at its width ([RowValueFit.under]); while any
 * of them has to, every value row of the list stacks. A list where every row fits stays on one line. Switches and an action's chevron
 * never report and stay on one line. A row that leaves the list takes its report with it.
 */
@Stable
class RowStack {
    private val needs = mutableStateMapOf<Any, Boolean>()

    /** True while any value row of the list has to stack. */
    val stacked: Boolean get() = needs.values.any { it }

    fun report(row: Any, need: Boolean) {
        if (needs[row] != need) needs[row] = need
    }

    fun leave(row: Any) {
        needs.remove(row)
    }
}
