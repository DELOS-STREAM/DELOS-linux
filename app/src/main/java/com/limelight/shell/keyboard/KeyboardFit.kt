package com.limelight.shell.keyboard

import com.limelight.shell.ui.BUTTON_INK_FRACTION
import com.limelight.shell.ui.Compact
import com.limelight.shell.ui.HintDetail
import com.limelight.shell.ui.HintFitItem
import com.limelight.shell.ui.StagePlanner
import com.limelight.shell.ui.StageShape
import com.limelight.shell.ui.fitHints
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/** The rows the keys are arranged in ([KeyboardFit]). */
enum class KeyboardArrangement {
    /** The keyboard's six rows ([FullKeyboardKeys.rows]): every shape where they fit. */
    SIX_ROWS,

    /** Seven rows, the function row in two ([FullKeyboardKeys.sevenRows]): compact stages where six do not fit (1:1, the Thor's lower screen). */
    SEVEN_ROWS;

    val rows: List<List<KeyDef>>
        get() = when (this) {
            SIX_ROWS -> FullKeyboardKeys.rows
            SEVEN_ROWS -> FullKeyboardKeys.sevenRows
        }

    internal val grid: KeyGrid
        get() = when (this) {
            SIX_ROWS -> KeyGrid.standard
            SEVEN_ROWS -> KeyGrid.sevenRows
        }
}

/** The stage the keyboard lays out on ([dpPerPx], dp per stage pixel) and its measures there. */
data class KeyboardStage(val dpPerPx: Float, val metrics: KeyboardMetrics)

/**
 * How the Full keyboard fits a window (layout prototype `layout-protos2/b/p4-keyboard.html`, variant C, approved 2026-12-15).
 *
 * Standard, tall and wide stages (16:9, 16:10, 4:3, 20:9, 21:9), and every stage with the custom size, keep the keyboard as it always
 * was: its own stage `min(w / 1920, h / 1080)` and [keyboardMetrics]. That stage has no legibility floor, so on a compact stage (1:1,
 * the Thor's lower screen) it shrank the 16:9 keyboard to 0.57 and its legends to 14.6 px. There the keyboard takes the shell's
 * stage ([StagePlanner], floored) and the 16:9 key ([KEY], legends 25.5); each key needs at least [Compact.MIN_TARGET] and its legend
 * [LEGEND_PAD] clear of both edges, the rest of a row goes by the weights ([tracks]). The first arrangement whose rows all meet that
 * applies: six rows, else seven. The keys keep their size whatever the interface size (the keyboard never followed it).
 */
object KeyboardFit {
    /** The 16:9 keyboard's key: 1840 × 3.65 % = 67.16. */
    const val KEY = KeyboardMetrics.MAX_BODY_WIDTH * KeyboardMetrics.WIDTH_PER_KEY

    /** A legend's least air to each edge of its key: the ring (1 + 4 px inside the key) and 6 px. */
    const val LEGEND_PAD = 11f

    /** The two words under the Hide key's cross. */
    const val HIDE_LABEL = "HIDE"

    /**
     * The keyboard in a window [widthDp] × [heightDp]. [measure] gives the width in stage px of a legend drawn at a size in stage px:
     * in the legend face, or the Hide key's (bold, wide spacing) when its third argument is true. It is called only on compact stages.
     */
    fun stage(widthDp: Float, heightDp: Float, prefs: KeyboardPrefs, measure: (text: String, size: Float, hide: Boolean) -> Float): KeyboardStage {
        val plan = StagePlanner.plan(widthDp, heightDp)
        if (plan.shape != StageShape.COMPACT || prefs.autoFitDisabled) {
            val dpPerPx = min(widthDp / StagePlanner.STAGE_WIDTH, heightDp / StagePlanner.STAGE_HEIGHT)
            return KeyboardStage(dpPerPx, keyboardMetrics(widthDp / dpPerPx, prefs, dpPerPx))
        }
        val body = min(plan.stageWidth - 2f * KeyboardMetrics.SIDE, KeyboardMetrics.MAX_BODY_WIDTH).coerceAtLeast(1f)
        val fontSize = KEY * KeyboardMetrics.FONT_PER_KEY
        return KeyboardStage(plan.dpPerPx, arrange(body) { legendWidth(it, fontSize, measure) })
    }

    /**
     * The first arrangement whose every row fits [bodyWidth] with each key at its [need], laid out by [tracks]. When not even seven rows
     * do (a stage narrower than any the keyboard runs on), seven rows by their weights alone.
     */
    fun arrange(bodyWidth: Float, legendWidth: (KeyDef) -> Float): KeyboardMetrics {
        for (arrangement in KeyboardArrangement.entries) {
            val rows = arrangement.rows.map { tracks(it, bodyWidth, legendWidth) }
            if (rows.all { it != null }) return KeyboardMetrics(bodyWidth, KEY, arrangement, rows.map { it!! })
        }
        return KeyboardMetrics(bodyWidth, KEY, KeyboardArrangement.SEVEN_ROWS)
    }

    /** The width a key with a legend [legendWidth] wide needs: the legend [LEGEND_PAD] clear of both edges, at least the touch target. */
    fun need(legendWidth: Float): Float = max(Compact.MIN_TARGET, legendWidth + 2f * LEGEND_PAD)

    /**
     * The track of each key of [row] in a row [width] wide ([KeyGrid.layoutSpans] with floors): the weights share what the gaps leave,
     * a key whose share is under its [need] (plus its margins) gets that and the others share the rest by weight. A track includes the
     * key's margins. Null when even the needs do not fit.
     */
    fun tracks(row: List<KeyDef>, width: Float, legendWidth: (KeyDef) -> Float): List<Float>? {
        val required = row.map { need(legendWidth(it)) + (if (it.marginStart) KeyboardMetrics.SEP else 0f) + (if (it.marginEnd) KeyboardMetrics.SEP else 0f) }
        val free = width - KeyboardMetrics.GAP * (row.size - 1)
        if (required.sum() > free + .01f) return null
        val floored = BooleanArray(row.size)
        while (true) {
            var rest = free
            var weight = 0f
            row.forEachIndexed { i, key -> if (floored[i]) rest -= required[i] else weight += key.weight }
            val tracks = row.mapIndexed { i, key -> if (floored[i]) required[i] else rest * key.weight / weight }
            var under = false
            tracks.forEachIndexed { i, track ->
                if (!floored[i] && track < required[i] - .001f) {
                    floored[i] = true
                    under = true
                }
            }
            if (!under) return tracks
        }
    }

    /**
     * The widest legend [key] shows, Shift down or not, with legends [fontSize] tall ([measure] as in [stage]): the drawn arrows and the
     * Hide cross are as wide as they are tall (× 1.1, × 1.05), the space bar has none.
     */
    fun legendWidth(key: KeyDef, fontSize: Float, measure: (text: String, size: Float, hide: Boolean) -> Float): Float = when (key.glyph) {
        KeyGlyph.SPACE -> 0f
        KeyGlyph.ARROW -> fontSize * 1.1f
        KeyGlyph.HIDE -> max(fontSize * 1.05f, measure(HIDE_LABEL, fontSize * .52f, true))
        KeyGlyph.STACKED -> listOf(false, true).maxOf { shift ->
            val label = keyLabel(key, shift, caps = false)
            max(measure(label.secondary.orEmpty(), fontSize * .7f, false), measure(label.primary, fontSize, false))
        }
        KeyGlyph.TEXT -> {
            val size = if (key.small) fontSize * .8f else fontSize
            listOf(false, true).maxOf { shift -> measure(keyLabel(key, shift, caps = false).primary, size, false) }
        }
    }
}

/**
 * How the hint strip under the keys stays one line, in stage px: the title shows only where it has [TITLE_GAP] after the last hint; where
 * the hints alone are wider than the keys (long translations on a narrow stage or a small custom width), the labels of the least important
 * ones go and their caps stay ([fitHints]), as in the shell's hint bar.
 */
object HintStripFit {
    /** A cap's visible size. The font's caps carry [CAP_AIR] of air on each side, so a cap is [CAP] wide. */
    const val GLYPH = 36
    const val CAP = GLYPH / BUTTON_INK_FRACTION
    const val CAP_AIR = (CAP - GLYPH) / 2f

    /** Between L1 and R1, between a cap and its label (12 visible) and between two hints (30 visible). */
    const val PAIR_GAP = 4f
    const val LABEL_GAP = 6f
    const val HINT_GAP = 24f
    const val TITLE_GAP = 30f

    /** A hint: how wide its label is, whether it has a second cap and how important its label is ([rank], 0 most). */
    class Item(val label: Float, val pair: Boolean, val rank: Int)

    /** Whether each hint has its label, and whether the title shows. */
    class Fit(val labels: List<Boolean>, val title: Boolean)

    fun fit(width: Float, hints: List<Item>, title: Float): Fit {
        val items = hints.map {
            val caps = if (it.pair) 2 * CAP + PAIR_GAP else CAP
            HintFitItem(it.rank, ceil(caps).toInt(), null, ceil(caps + LABEL_GAP + it.label).toInt())
        }
        val labels = fitHints(items, HINT_GAP.toInt(), width.toInt()).map { it == HintDetail.FULL }
        val full = items.sumOf { it.full } + HINT_GAP * (items.size - 1)
        return Fit(labels, full + TITLE_GAP + title <= width)
    }
}
