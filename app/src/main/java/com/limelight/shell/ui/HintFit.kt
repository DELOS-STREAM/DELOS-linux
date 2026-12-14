package com.limelight.shell.ui

/** How much of a hint a compact hint bar shows: only its button, its short label, or its full label. Ordered by width. */
enum class HintDetail { BARE, SHORT, FULL }

/**
 * Whether a hint bar too narrow for all its hints may leave a hint out, and in which order: the one place that decides it. Lowest first;
 * [fitHintBar] drops [REDUNDANT], then [SCROLL], then [SECONDARY] hints, and never an [ESSENTIAL] one while any other is left.
 */
enum class HintKeep {
    /** The page's focused element already shows this button (a plain "A Select" under a focused button that shows its A). */
    REDUNDANT,

    /** Scrolling: the content itself shows that it scrolls. */
    SCROLL,

    /** Every other secondary action: tabs, switches, filters, the menu buttons. The least important ([hintRank]) goes first. */
    SECONDARY,

    /** The primary action and the way back (B, or a page's Skip): always shown. */
    ESSENTIAL,
}

/** How much the bar needs [hint]: its explicit [Hint.keep], else by its button (A and B are essential, the vertical D-pad scrolls). */
fun hintKeep(hint: Hint): HintKeep = hint.keep ?: when {
    hint.glyph == Glyph.DPAD_VERTICAL || hint.glyph == Glyph.Cap(InputCap.ARROWS_VERTICAL) -> HintKeep.SCROLL
    hintRank(hint.glyph) <= 1 -> HintKeep.ESSENTIAL
    else -> HintKeep.SECONDARY
}

/**
 * One hint as the fit sees it: how important it is ([rank], 0 most) and how wide it is at each detail, in pixels. [short] is null when the
 * hint has no shorter label (or the shorter one is not narrower). Hints with the same non-null [group] always get the same detail (the
 * two tab hints are either both worded or both buttons). [keep]: whether and when the bar may leave it out ([HintKeep]).
 */
class HintFitItem(val rank: Int, val bare: Int, val short: Int?, val full: Int, val group: Int? = null, val keep: HintKeep = HintKeep.ESSENTIAL) {
    fun width(detail: HintDetail): Int = when (detail) {
        HintDetail.BARE -> bare
        HintDetail.SHORT -> short ?: full
        HintDetail.FULL -> full
    }
}

/**
 * The result of [fitHintBar]: which note variant is drawn ([note] is an index into the offered widths, null for no note) and each hint's
 * detail, null for a hint left out. The drawn hints, [HintFitItem.width] at their detail and the gaps between them, always fit.
 */
class HintBarFit(val note: Int?, val details: List<HintDetail?>)

/**
 * How important a hint is, judged by its button: the primary action A first, then Back (B), then the screen's own actions (X, Y, adjust),
 * then the tab hints (L1, R1), then the menu buttons. Lower is more important.
 */
fun hintRank(glyph: Glyph): Int = when (glyph) {
    Glyph.A, Glyph.TAP, Glyph.CLICK, Glyph.Cap(InputCap.RETURN) -> 0
    Glyph.B, Glyph.Cap(InputCap.ESCAPE) -> 1
    Glyph.L1, Glyph.R1, Glyph.Cap(InputCap.LEFT_BRACKET), Glyph.Cap(InputCap.RIGHT_BRACKET) -> 3
    Glyph.MENU_LEFT, Glyph.MENU_RIGHT, Glyph.Cap(InputCap.TAB), Glyph.SECONDARY_CLICK -> 4
    else -> 2
}

/** The tab hints (L1 and R1, or their keys) belong together, every other hint stands alone ([HintFitItem.group]). */
fun hintGroup(glyph: Glyph): Int? = hintRank(glyph).takeIf { it == 3 }

/**
 * Chooses how much of each hint fits in [available] pixels, [gap] apart. The most important hint gets the most text: in order of rank
 * (the list order breaks ties) every hint (or group of hints) takes the fullest label that still fits when all the hints after it are
 * only buttons. So the labels of the least important hints go first, a shorter label saves its hint before its label is dropped, and
 * the buttons alone are the last resort (also when even they do not fit, so the bar never grows past what the buttons need).
 */
fun fitHints(items: List<HintFitItem>, gap: Int, available: Int): List<HintDetail> {
    val details = MutableList(items.size) { HintDetail.BARE }
    fun total() = items.indices.sumOf { items[it].width(details[it]) } + gap * (items.size - 1).coerceAtLeast(0)
    val byImportance = items.indices.sortedWith(compareBy({ items[it].rank }, { it }))
    val done = mutableSetOf<Int>()
    for (i in byImportance) {
        if (i in done) continue
        val members = items.indices.filter { it == i || (items[i].group != null && items[it].group == items[i].group) }
        done += members
        for (detail in listOf(HintDetail.FULL, HintDetail.SHORT)) {
            if (detail == HintDetail.SHORT && members.all { items[it].short == null }) continue
            members.forEach { details[it] = detail }
            if (total() <= available) break
            members.forEach { details[it] = HintDetail.BARE }
        }
    }
    return details
}

/**
 * The whole bar: a note ([noteWidths], widest, fullest variant first) at the left of the hints, which never overlap the note or each
 * other. While the hints do not all fit with a label ([shortenLabels]: the compact bar's shortened labels count, see [fitHints];
 * otherwise only full labels), in this order:
 * 1. the next, shorter note variant, then no note;
 * 2. the hints are left out by [HintKeep], lowest first ([REDUNDANT][HintKeep.REDUNDANT], [SCROLL][HintKeep.SCROLL], and on a full-size
 *    bar also [SECONDARY][HintKeep.SECONDARY]), among equals the least important ([hintRank]) and then the later one first;
 * 3. the labels go ([fitHints]; a compact bar then also leaves out its secondary hints while even the buttons do not fit);
 * 4. as a last resort, when even the essential buttons alone are too wide, the least important of them are left out too.
 */
fun fitHintBar(noteWidths: List<Int>, noteGap: Int, items: List<HintFitItem>, hintGap: Int, available: Int, shortenLabels: Boolean = true): HintBarFit {
    fun width(shown: List<Int>, details: List<HintDetail>) =
        shown.indices.sumOf { items[shown[it]].width(details[it]) } + hintGap * (shown.size - 1).coerceAtLeast(0)
    fun result(note: Int?, shown: List<Int>, details: List<HintDetail>) =
        HintBarFit(note, items.indices.map { i -> shown.indexOf(i).takeIf { it >= 0 }?.let { details[it] } })
    // The details of the shown hints when each keeps a label in [room], or null
    fun worded(shown: List<Int>, room: Int): List<HintDetail>? {
        if (room < 0) return null
        val details = if (shortenLabels) fitHints(shown.map { items[it] }, hintGap, room) else List(shown.size) { HintDetail.FULL }
        return details.takeIf { it.none { d -> d == HintDetail.BARE } && width(shown, it) <= room }
    }
    val all = items.indices.toList()
    for ((i, noteWidth) in noteWidths.withIndex()) {
        worded(all, available - noteWidth - if (items.isEmpty()) 0 else noteGap)?.let { return result(i, all, it) }
    }
    val drops = items.indices.sortedWith(compareBy({ items[it].keep }, { -items[it].rank }, { -it }))
    val wordedDrops = if (shortenLabels) HintKeep.SECONDARY else HintKeep.ESSENTIAL
    val shown = all.toMutableList()
    var next = 0
    while (true) {
        worded(shown, available)?.let { return result(null, shown, it) }
        if (next == drops.size || items[drops[next]].keep >= wordedDrops) break
        shown.remove(drops[next++])
    }
    while (true) {
        val details = fitHints(shown.map { items[it] }, hintGap, available)
        if (shown.isEmpty() || width(shown, details) <= available) return result(null, shown, details)
        shown.remove(drops[next++])
    }
}
