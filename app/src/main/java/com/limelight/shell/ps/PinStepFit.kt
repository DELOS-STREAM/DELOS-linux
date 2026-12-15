package com.limelight.shell.ps

import com.limelight.shell.platform.ShellKeys
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * The PIN step's layout (audit P1 #20, owner 2026-12-15: prototype variant B with C as its fallback, build/audit-protos/ps-pin).
 * [TODAY]: the text column with the eight boxes beside the 3 × 4 pad. [ONE_COLUMN]: the compact steps, the text at full width, the
 * boxes in one row and the pad as two rows of six keys across the width. [SCROLL]: the pad right, sized to the area, and the text in a
 * column that scrolls beside it.
 */
internal enum class PinLayout { TODAY, ONE_COLUMN, SCROLL }

/**
 * The chosen layout and its keys ([keyWidth] × [keyHeight], stage px). [titleBesideSteps]: ONE_COLUMN's tight head (the title in the
 * steps' row, no eyebrow). [stepsAtEnd]: SCROLL's steps after the note, so the boxes stay in the first view. [boxGrid]: SCROLL's boxes in
 * 2 × 4. [lineBeside]: ONE_COLUMN's line (hint, "Pairing…", an error) beside the boxes.
 */
internal data class PinFit(
    val layout: PinLayout, val keyWidth: Float, val keyHeight: Float, val titleBesideSteps: Boolean = false,
    val stepsAtEnd: Boolean = false, val boxGrid: Boolean = false, val lineBeside: Boolean = false,
)

/**
 * The texts' measured sizes, stage px: heights at a given width for the wrapping ones (Compose's own measurement), single-line sizes for
 * the rest. [stepsWidth]: today's full steps line; [stepsMiniWidth]: the compact steps line (done steps as discs). [status]: the line under
 * the boxes says "Pairing…" or an error (ONE_COLUMN keeps it then even where it is not beside the boxes; the hint bar has the hint).
 */
internal data class PinTexts(
    val stepsWidth: Float,
    val stepsMiniWidth: Float,
    val eyebrow: Float,
    val title: (Float) -> Float,
    val note: (Float) -> Float,
    val line: (Float) -> Float,
    val status: Boolean = false,
)

internal object PinStepSize {
    const val BOX_W = 72f
    const val BOX_H = 92f
    const val BOX_GAP = 14f
    /** Eight boxes 14 apart and the 14 px spacer between the two groups. */
    const val BOX_ROW = 8 * BOX_W + 7 * BOX_GAP + BOX_GAP
    const val BOX_GRID_W = 4 * BOX_W + 3 * BOX_GAP
    const val BOX_GRID_H = 2 * BOX_H + BOX_GAP
    /** The boxes' own space above them. */
    const val BOX_TOP = 10f
    const val STEP_DISC = 42f
    const val EYEBROW_TOP = 18f
    const val TODAY_GAP = 26f
    const val TODAY_SPLIT = 80f
    const val ONE_COLUMN_GAP = 22f
    /** ONE_COLUMN: the widest the pad's rows get, and the room the line needs beside the boxes. */
    const val ONE_COLUMN_PAD_MAX = 1100f
    const val LINE_BESIDE_MIN = 300f
    const val BESIDE_GAP = 32f
    const val ONE_COLUMN_LOOSE_FLOOR = 80f
    const val SCROLL_GAP = 18f
    const val SCROLL_SPLIT = 48f
    /** The scrolling column's bottom fade. */
    const val SCROLL_FADE = 40f
    /** Keys never go under this height (MIN_TARGET, L7). */
    const val KEY_MIN = 64f

    fun padWidth(columns: Int, keyWidth: Float): Float = 2 * PinKey.PAD + columns * keyWidth + (columns - 1) * PinKey.KEYS.gap
    fun padHeight(columns: Int, keyHeight: Float): Float {
        val rows = 12 / columns
        return 2 * PinKey.PAD + rows * keyHeight + (rows - 1) * PinKey.KEYS.gap
    }
}

/**
 * The layout of the PIN step in a content area [width] × [height] (stage px; the width less the sides) for [texts]: today wherever its
 * column holds the eight boxes in a row and everything fits the area, else ONE_COLUMN (keys 92 → 80 high, then the title beside the
 * steps and keys down to 64), else SCROLL.
 */
internal fun pinStepFit(width: Float, height: Float, texts: PinTexts): PinFit = with(PinStepSize) {
    val column = width - TODAY_SPLIT - padWidth(3, PinKey.WIDTH)
    val today = STEP_DISC + TODAY_GAP + EYEBROW_TOP + texts.eyebrow + TODAY_GAP + texts.title(column) + TODAY_GAP + texts.note(column) +
        TODAY_GAP + BOX_TOP + BOX_H + TODAY_GAP + texts.line(column)
    if (BOX_ROW <= column && texts.stepsWidth <= column && today <= height && padHeight(3, PinKey.HEIGHT) <= height) {
        return PinFit(PinLayout.TODAY, PinKey.WIDTH, PinKey.HEIGHT)
    }
    oneColumn(width, height, texts)?.let { return it }
    return scroll(width, height, texts)
}

private fun oneColumn(width: Float, height: Float, texts: PinTexts): PinFit? = with(PinStepSize) {
    val keyWidth = minOf(PinKey.WIDTH, floor((minOf(width, ONE_COLUMN_PAD_MAX) - 2 * PinKey.PAD - 5 * PinKey.KEYS.gap) / 6))
    val besideRoom = width - BOX_ROW - BESIDE_GAP
    val beside = besideRoom >= LINE_BESIDE_MIN
    val boxRow = if (beside) maxOf(BOX_TOP + BOX_H, texts.line(besideRoom)) else BOX_TOP + BOX_H
    val lineUnder = if (!beside && texts.status) ONE_COLUMN_GAP + texts.line(width) else 0f
    for (tight in listOf(false, true)) {
        val head = if (tight) maxOf(STEP_DISC, texts.title(width - texts.stepsMiniWidth - BESIDE_GAP))
            else STEP_DISC + ONE_COLUMN_GAP + EYEBROW_TOP + texts.eyebrow + ONE_COLUMN_GAP + texts.title(width)
        fun need(keyHeight: Float) = head + ONE_COLUMN_GAP + texts.note(width) + ONE_COLUMN_GAP + boxRow + lineUnder + ONE_COLUMN_GAP +
            padHeight(6, keyHeight)
        val over = need(PinKey.HEIGHT) - height
        val keyHeight = if (over > 0) maxOf(if (tight) KEY_MIN else ONE_COLUMN_LOOSE_FLOOR, PinKey.HEIGHT - ceil(over / 2)) else PinKey.HEIGHT
        if (need(keyHeight) <= height + .5f) return PinFit(PinLayout.ONE_COLUMN, keyWidth, keyHeight, titleBesideSteps = tight, lineBeside = beside)
    }
    return null
}

private fun scroll(width: Float, height: Float, texts: PinTexts): PinFit = with(PinStepSize) {
    // The keys keep their proportions (L7) and never go under 64 high
    val keyHeight = maxOf(KEY_MIN, minOf(PinKey.HEIGHT, floor((height - 2 * PinKey.PAD - 3 * PinKey.KEYS.gap) / 4)))
    val keyWidth = (PinKey.WIDTH * keyHeight / PinKey.HEIGHT).roundToInt().toFloat()
    val column = width - SCROLL_SPLIT - padWidth(3, keyWidth)
    val grid = column < BOX_ROW
    val boxes = BOX_TOP + if (grid) BOX_GRID_H else BOX_H
    // The steps go to the column's end when the boxes would leave the first view
    val stepsAtEnd = STEP_DISC + SCROLL_GAP + texts.title(column) + SCROLL_GAP + boxes > height + .5f
    return PinFit(PinLayout.SCROLL, keyWidth, keyHeight, stepsAtEnd = stepsAtEnd, boxGrid = grid)
}

/**
 * The PIN step's entry: the digits typed so far, whether the console is being paired ([busy]: no typing, erasing or clearing then) and
 * the last failure ([error], gone with the next digit or a clear). The eighth digit makes it [complete]; a failed pairing empties it.
 */
internal data class PinEntry(val pin: String = "", val busy: Boolean = false, val error: String? = null) {
    /** All [LENGTH] digits are in and nothing is pairing yet: pair now. */
    val complete: Boolean get() = pin.length == LENGTH && !busy

    fun type(digit: Char): PinEntry = if (busy || pin.length >= LENGTH || digit !in '0'..'9') this else copy(pin = pin + digit, error = null)
    fun erase(): PinEntry = if (busy) this else copy(pin = pin.dropLast(1))
    fun clear(): PinEntry = if (busy) this else copy(pin = "", error = null)
    fun pairing(): PinEntry = copy(busy = true)
    fun paired(): PinEntry = copy(busy = false)
    fun failed(message: String): PinEntry = PinEntry(error = message)

    /** A keyboard key [code]: a digit types, Backspace erases; null for any other key (not the step's). */
    fun key(code: Int): PinEntry? = when (code) {
        in ShellKeys.KEYCODE_0..ShellKeys.KEYCODE_9 -> type('0' + (code - ShellKeys.KEYCODE_0))
        ShellKeys.KEYCODE_DEL -> erase()
        else -> null
    }

    companion object {
        const val LENGTH = 8
    }
}

/** The pad's rows: 1–9 and Clear, 0, erase in three columns; 1–5 Clear and 6–0 erase in six (C: Clear, ⌫: erase). */
internal fun pinPadKeys(columns: Int): List<String> = (if (columns == 3) "123456789C0⌫" else "12345C67890⌫").chunked(columns)
