package com.limelight.shell.ui

import androidx.compose.ui.geometry.Rect
import com.limelight.shell.StreamMenuLayout
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/*
 * The pure parts of the touch popups of settings rows (issue #92), unit tested in RowPickerLogicTest: what a slider does when stepped,
 * typed into or held, and where the popup card lies. The composables are in RowPicker.kt.
 */

/** The stepping, display and typed input of a [RowValue.Slider]. Values are in the slider's own unit (the bitrate in kbit/s), [RowValue.Slider.divisor] makes them readable (Mbit/s). */
internal object SliderEdit {
    /** [raw] moved to the nearest point of the slider's grid (`min + n * step`), then into `min..max`. */
    fun snap(slider: RowValue.Slider, raw: Int): Int {
        val step = slider.step.coerceAtLeast(1)
        val n = Math.round((raw.toLong() - slider.min).toDouble() / step)
        return (slider.min + n * step).coerceIn(slider.min.toLong(), slider.max.toLong()).toInt()
    }

    /**
     * A slider of this many grid steps or more draws its track on a logarithmic scale: on a linear one the useful values crowd into its
     * first few pixels (Steam Deck, 2026-12-19: the bitrate's 1–1000 Mbit/s put 80 Mbit/s at 8 % of the track, the knob at its start).
     */
    const val LOG_STEPS = 500

    /** Whether [slider]'s track is logarithmic ([LOG_STEPS]). */
    fun logScale(slider: RowValue.Slider): Boolean = (slider.max - slider.min).toLong() / slider.step.coerceAtLeast(1) >= LOG_STEPS

    /**
     * Where [value] lies on [slider]'s track, 0 at its start and 1 at its end. Linear, or on a [logScale] slider ln(1 + steps from min) of
     * ln(1 + steps of the range): the bitrate's 10 Mbit/s at a third, 80 Mbit/s at 63 %, 500 Mbit/s at 90 %.
     */
    fun fraction(slider: RowValue.Slider, value: Int): Float {
        val range = (slider.max - slider.min).coerceAtLeast(1).toDouble()
        val from = (value.toDouble() - slider.min).coerceIn(0.0, range)
        if (!logScale(slider)) return (from / range).toFloat()
        val step = slider.step.coerceAtLeast(1).toDouble()
        return (kotlin.math.ln(1.0 + from / step) / kotlin.math.ln(1.0 + range / step)).toFloat()
    }

    /** The value at [fraction] of [slider]'s track ([fraction]'s inverse), on the slider's grid. */
    fun valueAt(slider: RowValue.Slider, fraction: Float): Int {
        val f = fraction.coerceIn(0f, 1f).toDouble()
        val range = (slider.max - slider.min).coerceAtLeast(1).toDouble()
        val step = slider.step.coerceAtLeast(1).toDouble()
        val from = if (logScale(slider)) step * (kotlin.math.exp(f * kotlin.math.ln(1.0 + range / step)) - 1.0) else f * range
        return snap(slider, Math.round(slider.min + from).toInt())
    }

    /** [steps] grid steps from [current] (negative: down), landing on the grid and inside the range. A value between two steps snaps to the grid. */
    fun step(slider: RowValue.Slider, current: Int, steps: Int): Int {
        val moved = current.toLong() + steps.toLong() * slider.step.coerceAtLeast(1)
        return snap(slider, moved.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt())
    }

    /** The number of [value] as the player reads it: whole in the readable unit when it is, else one decimal. */
    fun numberText(slider: RowValue.Slider, value: Int, locale: Locale): String =
        if (value % slider.divisor == 0) (value / slider.divisor).toString() else String.format(locale, "%.1f", value.toDouble() / slider.divisor)

    /** The row's text: the number with its unit, or [RowValue.Slider.minText] at the lowest value. */
    fun label(slider: RowValue.Slider, value: Int, locale: Locale): String =
        if (value == slider.min && slider.minText != null) slider.minText else numberText(slider, value, locale) + slider.unit

    /** The texts one of which is as wide as [label] gets on [slider] (its two ends), so a row that keeps their room never cuts a value. */
    fun longestLabels(slider: RowValue.Slider, locale: Locale): List<String> = listOf(label(slider, slider.min, locale), label(slider, slider.max, locale))

    /**
     * What the player typed ([text], in the readable unit: Mbit/s for the bitrate, a comma or a point for decimals) as the slider's value: validated,
     * rounded to the grid and clamped to the range, so typing 400 on a slider that ends at 150 applies 150. Null for text that is no number (empty,
     * letters, a lone separator).
     */
    fun parse(slider: RowValue.Slider, text: String): Int? {
        val number = text.trim().replace(',', '.').toBigDecimalOrNull() ?: return null
        val raw = number.multiply(BigDecimal(slider.divisor)).setScale(0, RoundingMode.HALF_UP)
        val inRange = raw.max(BigDecimal(slider.min)).min(BigDecimal(slider.max)).toInt()
        return snap(slider, inRange)
    }

    /** True while [text] can still become a number by typing more: only digits and one decimal separator (the keyboard shows no other keys; pasted text is filtered by this). */
    fun typable(text: CharSequence): Boolean = text.count { it == '.' || it == ',' } <= 1 && text.all { it.isDigit() || it == '.' || it == ',' }
}

/** Holding a ◀ or ▶ button of the slider popup repeats it, faster the longer it is held (the same acceleration as a held key on the row). */
internal object HoldRepeat {
    /** The pause before the first repeat, and the pause between repeats, milliseconds. */
    const val FIRST_DELAY_MS = 380L
    const val INTERVAL_MS = 55L

    /** The steps of the [repeat]th repeat (counted from 1): [sliderAcceleration] of the key repeat with the same count. */
    fun steps(slider: RowValue.Slider, repeat: Int): Int = sliderAcceleration(slider, repeat)
}

/**
 * The card of a row's popup, stage pixels: its body ([x], [y], [width], [height]; the caret excluded) and its caret, which points sideways into the
 * row. The caret lies on the card's right edge when [caretRight], else on its left edge, [caretY] below the card's top, its tip at [tipX] on the stage
 * ([Float.NaN] caretY: no row to point at, no caret).
 */
internal data class PickerPlacement(
    val x: Float, val y: Float, val width: Float, val height: Float, val list: Float,
    val caretRight: Boolean = true, val caretY: Float = Float.NaN, val tipX: Float = Float.NaN,
) {
    val hasCaret: Boolean get() = !caretY.isNaN()
}

/**
 * The geometry of the contextual popover of a settings row, in stage pixels: the stream menu's popover card (glass, one outline with its caret) grown
 * out of the tapped row. The card is vertically centred on the row (kept inside the stage by margins) and grows out of its caret TO THE RIGHT: the caret
 * sits on the card's left edge, pointing left into the row at the right part of the row, [VALUE_AREA] from its right edge (left of the value's text), or
 * further left when the card needs the room, so it covers the right side of the screen. Only when the right side has no room does it flip: the caret on the
 * card's right edge, the card to the left of it; the card is narrowed last. A long options list scrolls.
 */
internal object PickerLayout {
    /** The options' card and the slider popup's: the slider's is about twice as wide, its buttons and number are for a finger. */
    const val OPTIONS_WIDTH = 560f
    const val VALUE_WIDTH = 1040f
    /** A list whose entries have a detail and a measured value. */
    const val LIVE_WIDTH = 760f
    const val CORNER = StreamMenuLayout.POPOVER_RADIUS
    const val CARET_HEIGHT = StreamMenuLayout.CARET_HEIGHT
    const val CARET_WIDTH = StreamMenuLayout.CARET_WIDTH
    const val PAD = 20f
    const val TITLE = 36f
    const val OPTION = 64f
    const val GAP = 4f

    /** A focused option: it does not grow, its [OPTION_RING] lies around its edge. */
    val OPTION_RING = FocusRing(width = 3f, gap = 0f, drops = .33f)
    val OPTION_LOOK = FocusLook(1f, outset = OPTION_RING.gap, band = OPTION_RING.width, drops = OPTION_RING.drops)

    /** Between two options: both rings (3 px each) and the clear space. [GAP] stays the room under the title. */
    val OPTIONS = FocusGap(OPTION_LOOK, OPTION, 14f)

    /** Where the caret's tip enters the row, from its right edge: the right part of the row, left of the value's text. */
    const val VALUE_AREA = 360f

    /** The caret's tip stays this far inside the row's edges. */
    const val TIP_INSET = 120f

    /** The card keeps this far from the stage's sides, and inside the content area ([ContextMenuLayout.area]) or the limits the shell passes in. */
    const val SIDE_MARGIN = 24f

    /** What the card has besides its options: padding above and below, the title and the gap under it. */
    const val CHROME = 2 * PAD + TITLE + GAP

    /**
     * The room around the list: the focused option's 3 px ring plus what keeps it [FocusSpacing.AIR] from the card's edge (L13): beside
     * it, and under the last option together with [PAD]. The scrolling list never cuts the ring.
     */
    const val LIST_ROOM = 3f + FocusSpacing.AIR - PAD
    const val LIST_SIDE = 3f + FocusSpacing.AIR
    /** Where a longer list goes on behind an edge, its entries fade over this. */
    const val LIST_FADE = 36f

    /**
     * The slider popup for a finger (stage pixels; 72 is 56 dp): padding, title, the number's field and the row of ◀ track ▶, with a gap between them.
     * The buttons are [VALUE_BUTTON] wide, the track is as high as the row of controls.
     */
    const val VALUE_FIELD = 88f
    const val VALUE_BUTTON = 96f
    const val VALUE_CONTROLS = 96f
    const val VALUE_GAP = 20f
    const val VALUE_SIDE = 36f
    const val VALUE_HEIGHT = 2 * PAD + TITLE + VALUE_FIELD + VALUE_CONTROLS + 2 * VALUE_GAP

    /** The height of the list of [count] options when nothing limits it. */
    fun listHeight(count: Int): Float = if (count <= 0) 0f else count * OPTION + (count - 1) * OPTIONS.gap + 2 * LIST_ROOM

    /** The card of an options list: [selected] lies over the row ([anchor], stage pixels; null: centred on the stage). */
    fun options(
        anchor: Rect?, count: Int, selected: Int, stageW: Float, stageH: Float,
        top: Float = ContextMenuLayout.area(stageH).top, bottom: Float = ContextMenuLayout.area(stageH).bottom, side: Float = SIDE_MARGIN, width: Float = OPTIONS_WIDTH,
    ): PickerPlacement {
        val room = (stageH - top - bottom - CHROME).coerceAtLeast(OPTION)
        val list = listHeight(count).coerceAtMost(room)
        return card(anchor, CHROME + list, list, width, stageW, stageH, top, bottom, side)
    }

    /** The card of the slider popup, its middle over the row. */
    fun value(
        anchor: Rect?, stageW: Float, stageH: Float,
        top: Float = ContextMenuLayout.area(stageH).top, bottom: Float = ContextMenuLayout.area(stageH).bottom, side: Float = SIDE_MARGIN,
    ): PickerPlacement =
        card(anchor, VALUE_HEIGHT, 0f, VALUE_WIDTH, stageW, stageH, top, bottom, side)

    /**
     * A card of [height] centred vertically on the row, inside the margins. Its caret's tip lies [VALUE_AREA] from the row's right edge, moved left as
     * far as the card's [wanted] width needs to fit to the right of it (never beyond [TIP_INSET] inside the row's left edge); where that fails the card flips
     * to the left of a tip [TIP_INSET] inside the row's right edge; where that fails too it takes the side with more room, narrowed to it.
     */
    private fun card(anchor: Rect?, height: Float, list: Float, wanted: Float, stageW: Float, stageH: Float, top: Float, bottom: Float, side: Float): PickerPlacement {
        val h = height.coerceAtMost((stageH - top - bottom).coerceAtLeast(OPTION))
        val limit = (stageW - 2 * side).coerceAtLeast(OPTION)
        if (anchor == null) {
            val width = wanted.coerceAtMost(limit)
            return PickerPlacement((stageW - width) / 2f, ((stageH - h) / 2f).coerceIn(top, (stageH - bottom - h).coerceAtLeast(top)), width, h, list)
        }
        val farRight = stageW - side
        val minTip = anchor.left + TIP_INSET
        val maxTip = anchor.right - TIP_INSET
        // Right: the tip as far right as VALUE_AREA allows, moved left until the card fits
        val tipRight = minOf(anchor.right - VALUE_AREA, farRight - wanted - CARET_HEIGHT)
        val rightFits = tipRight >= minTip
        // Left: the tip near the value, the card ending a caret before it
        val tipLeft = maxTip
        val leftFits = tipLeft - CARET_HEIGHT - wanted >= side
        val roomRight = farRight - CARET_HEIGHT - minTip
        val roomLeft = maxTip - CARET_HEIGHT - side
        val onRight = if (rightFits) true else if (leftFits) false else roomRight >= roomLeft
        val width = if (rightFits && onRight || leftFits && !onRight) wanted else wanted.coerceAtMost(if (onRight) roomRight else roomLeft).coerceAtLeast(OPTION)
        val tip = if (onRight) (if (rightFits) tipRight else minTip) else tipLeft
        val x = (if (onRight) tip + CARET_HEIGHT else tip - CARET_HEIGHT - width).coerceIn(side, (stageW - side - width).coerceAtLeast(side))
        val y = (anchor.center.y - h / 2f).coerceIn(top, (stageH - bottom - h).coerceAtLeast(top))
        // The caret stays on the straight part of the edge, clear of the rounded corners
        val edge = (CORNER + CARET_WIDTH / 2f).coerceAtMost(h / 2f)
        val caretY = (anchor.center.y - y).coerceIn(edge, h - edge)
        return PickerPlacement(x, y, width, h, list, caretRight = !onRight, caretY = caretY, tipX = if (onRight) x - CARET_HEIGHT else x + width + CARET_HEIGHT)
    }
}
