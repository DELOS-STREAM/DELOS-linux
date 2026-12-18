package com.limelight.shell.ui

/**
 * Where a [SettingRow]'s value stands in a narrow list ([LocalRowValueUnder]): beside its name at the right, exactly as in a wide list,
 * whenever the name and the value fit on one line of that row; under the name only when they do not (owner, 2026-12-18). Stage px at
 * interface size 1; the room keeps the row's side paddings, its icon and the gaps, so the focus air of the list (L11/L13) is untouched.
 */
internal object RowValueFit {
    /** The row's side padding, its icon column (a compact row's narrower) and the gap after the icon and between the name and the value. */
    const val PADDING = 26f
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

    /** The width the name and the value share in a row [rowWidth] wide: its side paddings, its icon and the gap after the icon taken off. */
    fun room(rowWidth: Float, compactScale: Float, compactRow: Boolean = false): Float =
        rowWidth - (2f * PADDING + (if (compactRow) ICON_COMPACT else ICON) + GAP) * compactScale

    /**
     * True when the name ([name] wide), [gap] ([GAP] × `compactScale`) and the value ([value], at its natural width) do not fit [room]: the
     * value goes under the name. Any one unit for all four.
     */
    fun under(room: Float, name: Float, value: Float, gap: Float): Boolean = name + gap + value > room
}
