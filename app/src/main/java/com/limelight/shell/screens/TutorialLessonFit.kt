package com.limelight.shell.screens

import kotlin.math.max
import kotlin.math.min

/**
 * A compact tutorial lesson page's layout (audit P1 #18, owner 2026-12-15: prototype `build/audit-protos/tutorial` variant C with
 * fallback A2). [TODAY]: the text with the try pill over the lit stage, the element at its own size. [C]: stacked without the try pill
 * (the hint bar names the lesson's button and action; "Nice!" shows as a chip on the stage), the element scaled to the stage. [A2]: the
 * text left (no try pill), the lit stage right. [SIDE]: a standard stage's page, the text column ([LessonFit.textWidth], with or without
 * the try pill) left of the 720 px lit stage ([standardLessonFit]).
 */
internal enum class LessonLayout { TODAY, C, A2, SIDE }

/**
 * The chosen layout: [textFraction] the text column's share of the width (A2), [elementScale] the element's scale (L7, 1 at its own
 * size), [psColumns] the PlayStation rows in one or two columns.
 */
internal data class LessonFit(
    val layout: LessonLayout, val textFraction: Float = 0f, val elementScale: Float = 1f, val psColumns: Int = 1,
    val textWidth: Float = LessonSize.TEXT_WIDTHS[0], val pill: Boolean = layout == LessonLayout.TODAY,
) {
    companion object {
        val Today = LessonFit(LessonLayout.TODAY)
        val Side = LessonFit(LessonLayout.SIDE, pill = true)
    }
}

/**
 * What a lesson's element needs on the lit stage at its own size (stage px): [width] × [height] (0: the element takes any width, a
 * row that scrolls), [reach] of room on each side (the focus reach), [minScale] the least it may scale to (L7). [todayExtra]: what
 * today's layout spends besides (the cover row's 90 px paddings instead of the reach). [twoColumns]: the arrangement to try when this one
 * does not fit (the PlayStation rows).
 */
internal data class SceneNeed(
    val width: Float, val height: Float, val minScale: Float, val reach: Float = LessonSize.REACH, val todayExtra: Float = 0f,
    val twoColumns: SceneNeed? = null,
)

internal object LessonSize {
    /** A standard stage's text column, tried in order (L6): today's 700, then wider while the text is taller than the area. */
    val TEXT_WIDTHS = floatArrayOf(700f, 820f)
    const val WIDEST_TEXT = 960f
    /** A standard stage's lit stage at its tallest, and the room under the text and the stage for the progress dots. */
    const val LIT_HEIGHT = 720f
    const val PROGRESS_ROOM = 54f
    /** A standard stage's page: 140 px before the text, 70 between it and the lit stage, 110 after it. */
    const val SIDE_START = 140f
    const val SIDE_BETWEEN = 70f
    const val SIDE_END = 110f

    /** Between the text, the lit stage and the progress (stacked). */
    const val GAP = 36f
    /** Between the text column and the lit stage (side by side). */
    const val SIDE_GAP = 40f
    /** The focus reach round the element on its stage, in place of the cover row's 90 px paddings. */
    const val REACH = 24f
    /** The side-by-side text column's shares of the width, tried in order: the narrowest that holds the text. */
    val FRACTIONS = floatArrayOf(.46f, .5f, .55f, .6f, .65f, .7f)

    /** The cover lessons: Home's cover at [TutorialCovers.ROW] (234 × 351), down to 0.5 of Home's; today 90 px above and below. */
    val COVERS = SceneNeed(0f, HomeCompact.COVER_HEIGHT * TutorialCovers.ROW, .5f / TutorialCovers.ROW,
        todayExtra = 2 * 90f - 2 * REACH)

    /** The DualSense touchpad, down to half its size. */
    val TOUCHPAD = SceneNeed(800f, 440f, .5f)

    /** The game frame (16:9), at least 220 high. */
    val GAME = SceneNeed(800f, 450f, 220f / 450f)

    /** The hold lesson's game frame; where it would be lower than [GAME]'s least, the 170 px ring stands alone. */
    val HOLD = SceneNeed(800f, 450f, 170f / 450f)

    /** The game frame's least height: under it the hold lesson shows its ring alone. */
    const val GAME_MIN_HEIGHT = 220f

    /** The PlayStation rows: 780 wide in one column, [rowsHeight] high (measured); two columns (each ≥ 380) [gridHeight] high. */
    fun psRows(rowsHeight: Float, gridHeight: Float) =
        SceneNeed(780f, rowsHeight, 1f, twoColumns = SceneNeed(2 * PS_COLUMN_MIN + PS_GRID_GAP, gridHeight, 1f))

    const val PS_COLUMN_MIN = 380f
    const val PS_GRID_GAP = 12f
    const val PS_GRID_MAX = 980f
}

/** The element's scale on a stage [width] × [height], or null when it would go under its least ([SceneNeed.minScale]). */
private fun SceneNeed.scaleIn(width: Float, height: Float): Float? {
    val byHeight = (height - 2 * reach) / this.height
    val byWidth = if (this.width > 0f) (width - 2 * reach) / this.width else Float.MAX_VALUE
    val scale = min(1f, min(byHeight, byWidth))
    return scale.takeIf { it >= minScale - 1e-4f }
}

/** The element's placement on a stage: its scale and columns, or null when no arrangement fits. */
private fun SceneNeed.placeIn(width: Float, height: Float): Pair<Float, Int>? =
    scaleIn(width, height)?.let { it to 1 } ?: twoColumns?.scaleIn(width, height)?.let { it to 2 }

/**
 * The layout of a compact lesson page in a content area [width] × [height] (stage px): [text] the text's height with the try pill and
 * [textNoPill] without it at the full width, [progress] the progress dots' height, [sideText] the text's height (no pill) at a share of
 * the width (null where the kicker would not stay on one line or the title's longest word would not fit), [scene] the element's need
 * (null: a lesson whose element is the shell's own and keeps today's page). Only a [compact] stage changes its page.
 */
internal fun lessonFit(
    compact: Boolean, width: Float, height: Float, text: Float, textNoPill: Float, progress: Float, sideText: (Float) -> Float?, scene: SceneNeed?,
): LessonFit {
    if (!compact || scene == null) return LessonFit.Today
    val litToday = height - text - 2 * LessonSize.GAP - progress
    if (scene.width + 2 * scene.reach <= width && scene.height + 2 * scene.reach + scene.todayExtra <= litToday) return LessonFit.Today
    val litC = height - textNoPill - 2 * LessonSize.GAP - progress
    scene.placeIn(width, litC)?.let { (scale, columns) -> return LessonFit(LessonLayout.C, elementScale = scale, psColumns = columns) }
    var last: LessonFit? = null
    for (fraction in LessonSize.FRACTIONS) {
        val side = sideText(fraction) ?: continue
        val stageWidth = width - width * fraction - LessonSize.SIDE_GAP
        val placed = scene.placeIn(stageWidth, height)
        last = LessonFit(LessonLayout.A2, fraction, placed?.first ?: scene.minScale, placed?.second ?: 1)
        if (placed != null && side + LessonSize.GAP + progress <= height) return last
    }
    // Nothing fits (the PlayStation rows on the Pocket Micro at 130 %): the widest stage, the element clipped in it
    return last ?: LessonFit(LessonLayout.A2, LessonSize.FRACTIONS.last(), scene.minScale)
}

/**
 * A standard stage's lesson page in a content area [width] × [height] (stage px, the area under the edge and over the page's hint bar):
 * the text column at the first of [LessonSize.TEXT_WIDTHS] where its text ([textAt]: the height at a width, with or without the try pill)
 * fits over the progress, the try pill kept while it fits, and the lit stage beside it holds the [scene]'s element; where no column fits
 * (a long text at 130 %), the compact chain ([compactChain], stacked or side by side without the pill). Text never shrinks (L5).
 */
internal fun standardLessonFit(width: Float, height: Float, textAt: (Float, Boolean) -> Float, scene: SceneNeed?, compactChain: () -> LessonFit): LessonFit {
    val room = height - LessonSize.PROGRESS_ROOM
    for (pill in listOf(true, false)) for (column in if (pill) LessonSize.TEXT_WIDTHS else LessonSize.TEXT_WIDTHS + LessonSize.WIDEST_TEXT) {
        if (textAt(column, pill) > room) continue
        val litWidth = width - LessonSize.SIDE_START - LessonSize.SIDE_BETWEEN - LessonSize.SIDE_END - column
        val placed = if (scene == null) 1f to 1 else scene.placeIn(litWidth, minOf(LessonSize.LIT_HEIGHT, room)) ?: continue
        return LessonFit(LessonLayout.SIDE, elementScale = placed.first, psColumns = placed.second, textWidth = column, pill = pill)
    }
    return compactChain()
}

/** The tutorial's end page (audit P1 #22): [A] the check and gaps × the compact scale, [C] the 64 px check in the kicker's row. */
internal enum class EndLayout { A, C }

/** The end page's layout, its check's size and the factor of its gaps (stage px). */
internal data class EndFit(val layout: EndLayout, val check: Float, val gapScale: Float)

internal object EndSize {
    const val CHECK = 200f
    const val CHECK_SMALL = 64f
    const val KICKER_GAP = 40f
    const val TITLE_GAP = 20f
    const val NOTE_GAP = 22f
    const val BUTTON_GAP = 60f
    const val BUTTON_GAP_MIN = 32f
    const val BUTTON_GAP_SMALL = 40f
    const val SMALL_ROW_GAP = 20f
    const val NOTE_MAX = 1100f
    /** The Start button's capsule; on a compact stage its focus reach ([BUTTON_REACH]) is the content area's, elsewhere it keeps today's room round it ([BUTTON_ROOM]). */
    const val BUTTON = 86f
    const val BUTTON_REACH = 9f
    const val BUTTON_ROOM = 44f
}

/**
 * The end page in a content area [height] high (stage px) at [compactScale] (1 on standard stages), for the measured [kicker], [title]
 * and [note] heights and the button's [buttonRoom] on each side: A with the check and gaps × [compactScale]; otherwise the 64 px check in the kicker row.
 */
internal fun endPageFit(height: Float, compactScale: Float, kicker: Float, title: Float, note: Float, buttonRoom: Float): EndFit = with(EndSize) {
    val normal = EndFit(EndLayout.A, CHECK * compactScale, compactScale)
    return if (endPageHeight(normal, kicker, title, note, buttonRoom) <= height) normal else EndFit(EndLayout.C, CHECK_SMALL, 1f)
}

internal fun endPageHeight(fit: EndFit, kicker: Float, title: Float, note: Float, buttonRoom: Float): Float = with(EndSize) {
    val f = fit.gapScale
    val small = fit.layout == EndLayout.C
    val mark = if (small) max(kicker, fit.check) else fit.check + KICKER_GAP * f + kicker
    val buttonGap = if (small) BUTTON_GAP_SMALL else max(BUTTON_GAP_MIN, BUTTON_GAP * f)
    mark + TITLE_GAP * f + title + NOTE_GAP * f + note + buttonGap + BUTTON + 2 * buttonRoom
}

