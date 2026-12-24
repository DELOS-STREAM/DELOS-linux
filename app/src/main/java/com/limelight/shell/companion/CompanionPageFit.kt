package com.limelight.shell.companion

import kotlin.math.ceil
import kotlin.math.floor

/*
 * What fits a page of the shell's companion (docs/DUAL_SCREEN.md, "No scrolling, ever"): pure functions, in the units of [CompanionCanvas], so what is kept,
 * cut and counted is tested with a fake [TextMetrics] at the lowest canvas (900 units). A text is cut at a sentence ([CompanionFit.summary]), a list is
 * counted, an icon gets smaller before a text loses anything; the pages only draw what these decide.
 */

/** A text of a page as it is drawn: the [text] that fits, its [size] and the [lines] it may take. */
internal data class Prose(val text: String, val size: Int, val lines: Int)

internal object ProseFit {
    /** Whole lines of a text of [size] with [lineHeight] in [height]. */
    fun capacity(height: Float, size: Int, lineHeight: Float): Int = floor((height + .5f) / (size * lineHeight)).toInt().coerceAtLeast(0)

    /**
     * [full] at the first of [sizes] (large to small) at which all of it fits [height] and [maxLines]; else at the smallest one its longest run of whole
     * sentences, [short] when not even the first fits, [last] when nothing does ([CompanionFit.summary]). [metrics] measures at a size.
     */
    fun fit(full: String, short: String, last: String, sizes: List<Int>, width: Float, height: Float, maxLines: Int, lineHeight: Float, metrics: (Int) -> TextMetrics): Prose {
        val whole = CompanionFit.sentences(full).joinToString(" ")
        if (whole.isEmpty()) return Prose("", sizes.first(), 0)
        for (size in sizes) {
            val lines = metrics(size).lines(whole, width)
            if (lines <= minOf(maxLines, capacity(height, size, lineHeight))) return Prose(whole, size, lines)
        }
        val size = sizes.last()
        val room = minOf(maxLines, capacity(height, size, lineHeight))
        if (room == 0) return Prose("", size, 0)
        val text = CompanionFit.summary(full, short, room, width, metrics(size), last)
        return Prose(text, size, metrics(size).lines(text, width).coerceAtMost(room))
    }
}

/** The message box of a page (`.mid`): what its icon and its text get of the box's height. */
internal object MessageFit {
    const val GAP = 26f
    const val ICON = 150f
    const val TITLE = 60
    const val TITLE_LINE = 1.15f
    const val TEXT = 38
    const val TEXT_LINE = 1.42f
    const val PAD_X = 60f

    /** The widest a line of the text is: longer ones are hard to follow. */
    const val TEXT_WIDTH = 960f
    const val PAD_Y = 30f

    /** At most this many lines of text: one or two sentences, never a wall. */
    const val TEXT_LINES = 5

    /** An icon smaller than this is left out. */
    const val ICON_MIN = 72f

    /** The height the text may take under a title of [titleLines] lines, with [extra] high content under it. */
    fun textRoom(height: Float, titleLines: Int, extra: Float): Float = height - titleLines * TITLE * TITLE_LINE - GAP - if (extra > 0f) extra + GAP else 0f

    /** The icon's size in what the title, [textLines] and [extra] leave of [height]; 0: no room for one. The icon gives way first (rule L12). */
    fun icon(height: Float, titleLines: Int, textLines: Int, extra: Float): Float {
        val text = if (textLines > 0) textLines * TEXT * TEXT_LINE + GAP else 0f
        val left = height - titleLines * TITLE * TITLE_LINE - text - (if (extra > 0f) extra + GAP else 0f) - GAP
        return if (left >= ICON_MIN) minOf(left, ICON) else 0f
    }
}

/** Facts in even rows: two columns for up to two or for four, three otherwise. */
internal fun factColumns(count: Int): Int = if (count <= 2) count.coerceAtLeast(1) else if (count == 4) 2 else 3

/** Chips that wrap (`.ch`, `.m`): the labels in rows. */
internal object ChipFit {
    /**
     * [items] in at most [maxRows] rows of [width]; the ones that do not fit are counted in the last chip ([more]). A chip is as wide as its label and twice
     * [padding], [gap] apart.
     */
    fun rows(items: List<String>, width: Float, maxRows: Int, metrics: TextMetrics, padding: Float, gap: Float, more: (Int) -> String): List<List<String>> {
        fun wrap(labels: List<String>): List<List<String>> {
            val rows = ArrayList<MutableList<String>>()
            var used = 0f
            for (label in labels) {
                val w = metrics.width(label) + 2 * padding
                if (rows.isEmpty() || used + gap + w > width) {
                    rows += mutableListOf(label)
                    used = w
                } else {
                    rows.last() += label
                    used += gap + w
                }
            }
            return rows
        }
        for (shown in items.size downTo 0) {
            val rows = wrap(items.take(shown) + if (shown < items.size) listOf(more(items.size - shown)) else emptyList())
            if (rows.size <= maxRows) return rows
        }
        return emptyList()
    }
}

/** The source line's text after the fit: the bold [title], then the sentence around its bold [strong] part. */
internal data class SourceView(val title: String, val before: String, val strong: String, val after: String)

/** The debug details that fit: the lines to draw and how many were left out. */
internal data class DetailsView(val text: String, val hidden: Int)

internal object HelpFit {
    /** The sizes of a setting's description: it is the only place the text is shown, so a long one is set smaller before it is cut. */
    val BODY_SIZES = listOf(40, 36, 32)

    /** The lines the description gets at most: all the room, or three beside a background preview, the palette or debug details. */
    fun bodyLines(help: CompanionHelp): Int = if (help.details != null || help.swatches.isNotEmpty() || help.backdrop != null) 3 else Int.MAX_VALUE

    /** The width of one monospace character as a share of the font size. */
    private const val MONO_EM = .62f

    /**
     * The source sentence cut to [maxLines] of [width] at a sentence boundary behind its bold title; the title itself is always kept (the page never loses
     * where a per-game value comes from).
     */
    fun source(source: HelpSource, maxLines: Int, width: Float, metrics: TextMetrics): SourceView {
        val lead = source.before + source.strong
        val body = lead + source.after
        fun view(text: String): SourceView = when {
            text == body -> SourceView(source.title, source.before, source.strong, source.after)
            source.strong.isNotEmpty() && text.startsWith(lead) -> SourceView(source.title, source.before, source.strong, text.removePrefix(lead))
            else -> SourceView(source.title, text, "", "")
        }
        if (metrics.lines("${source.title} $body", width) <= maxLines) return view(body)
        var kept = ""
        for (sentence in CompanionFit.sentences(body)) {
            val candidate = if (kept.isEmpty()) sentence else "$kept $sentence"
            if (metrics.lines("${source.title} $candidate", width) <= maxLines) kept = candidate else break
        }
        return view(kept)
    }

    /**
     * A text row's current text (a name, a path) in [maxLines]: whole when it fits, else its END behind a leading ellipsis mark (the end is what tells
     * two paths or names apart). The only place an ellipsis stands for a cut, and for data, never for prose.
     */
    fun value(value: String, maxLines: Int, width: Float, metrics: TextMetrics): String {
        if (metrics.lines(value, width) <= maxLines) return value
        var low = 0
        var high = value.length
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (metrics.lines(ELLIPSIS + value.takeLast(mid), width) <= maxLines) low = mid else high = mid - 1
        }
        return ELLIPSIS + value.takeLast(low)
    }

    /** How many monospace characters of [size] a row of [width] holds. */
    fun charsPerRow(width: Float, size: Int): Int = (width / (size * MONO_EM)).toInt().coerceAtLeast(8)

    /**
     * The debug details in [maxRows] rows of [charsPerRow] characters (a long line wraps and takes more than one): whole lines only, and when some are
     * left out the last row is the count ([DetailsView.hidden]).
     */
    fun details(text: String, maxRows: Int, charsPerRow: Int): DetailsView {
        val lines = text.lines().filter { it.isNotBlank() }
        fun rows(line: String) = ceil(line.length / charsPerRow.toFloat()).toInt().coerceAtLeast(1)
        if (lines.sumOf { rows(it) } <= maxRows) return DetailsView(lines.joinToString("\n"), 0)
        val shown = ArrayList<String>()
        var used = 0
        for (line in lines) {
            if (used + rows(line) > maxRows - 1) break
            shown += line
            used += rows(line)
        }
        return DetailsView(shown.joinToString("\n"), lines.size - shown.size)
    }

    /**
     * A description ready to be cut at sentence boundaries: every line (the catalog puts the value's name on a line of its own, "Balanced" before its
     * explanation) that ends in a letter or a digit gets a full stop, so [CompanionFit.sentences] sees it as one and the cut text reads "Balanced.
     * Smooths ...". A line that ends in any mark keeps it.
     */
    fun prepare(body: String): String = body.lines().joinToString("\n") { line ->
        val text = line.trimEnd()
        val last = text.lastOrNull()
        when {
            last == null || !last.isLetterOrDigit() -> text
            Character.UnicodeScript.of(last.code) in CJK_SCRIPTS -> text + "\u3002"
            else -> "$text."
        }
    }

    private val CJK_SCRIPTS = setOf(Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA)
    private const val ELLIPSIS = "\u2026"
}

/** What the line under a game's title says: [told] as text, the [genres] and [hdr] as badges. */
internal data class GameFacts(val told: List<String>, val genres: List<String>, val hdr: String?)

internal object GameFit {
    /** The sizes of a game's name on its page and over the loader's steps, large to small. */
    val NAME_SIZES = listOf(96, 80, 64, 54)
    val LOADER_SIZES = listOf(78, 64, 52)

    /**
     * The first of [sizes] at which the [name] takes at most two lines, and how many it may take: the smallest gets three, which are no higher than two of the
     * largest. A name is data and the only thing that says which game this is, so one that is longer still ends in an ellipsis.
     */
    fun name(name: String, sizes: List<Int>, width: Float, metrics: (Int) -> TextMetrics): Pair<Int, Int> {
        for (size in sizes) {
            val lines = metrics(size).lines(name, width)
            if (lines <= 2) return size to lines
        }
        return sizes.last() to 3
    }

    const val TITLE = 118
    const val TITLE_LINE = 1.05f

    /** The share of its room a logo may fill: air on every side, or a wide logo runs from edge to edge. */
    const val TITLE_WIDTH = .8f
    const val LOGO_HEIGHT = .88f

    /** What a logo is decoded to at most, pixels: the room it gets on a panel of the canvas's size, with some to spare for a larger one. */
    const val LOGO_BOX_WIDTH = 1240f
    const val LOGO_BOX_HEIGHT = 620f
    const val GAP = 34f
    const val PAD_X = 30
    const val PAD_TOP = 26
    const val PAD_BOTTOM = 24
    const val FACT = 35
    const val FACT_HEIGHT = 60f
    const val BADGE_PAD = 22f
    const val BADGE_GAP = 14f

    /** Between the text and the first badge, on top of [BADGE_GAP]: as far as from one told fact to the next. */
    const val TOLD_GAP = 18f
    const val FACT_GAP = 20f
    const val FACT_DOT = 8f
    const val TEXT = 38
    const val TEXT_LINE = 1.4f
    const val TEXT_LINES = 2
    const val TEXT_HEIGHT = 108f
    const val PROGRESS_HEIGHT = 78f

    /** The name in place of a logo: at [TITLE] when that is one line as wide as a logo, else as [name] sizes it in the whole [width]. */
    fun title(name: String, width: Float, metrics: (Int) -> TextMetrics): Pair<Int, Int> =
        if (metrics(TITLE).lines(name, width * TITLE_WIDTH) <= 1) TITLE to 1 else name(name, NAME_SIZES, width, metrics)

    /**
     * The line under the title: the year and the studio as text, then the genres, HDR and the score ([scoreWidth] wide with its padding) as badges. While it is too
     * long the last genre goes, then the studio.
     */
    fun facts(year: String?, studio: String?, genres: List<String>, hdr: String?, scoreWidth: Float, width: Float, metrics: TextMetrics): GameFacts {
        var line = GameFacts(listOfNotNull(year, studio), genres, hdr)
        while (true) {
            val badges = line.genres + listOfNotNull(line.hdr)
            val told = line.told.sumOf { metrics.width(it).toDouble() } + maxOf(0, line.told.size - 1) * (2 * FACT_GAP + FACT_DOT)
            val marked = badges.sumOf { metrics.width(it).toDouble() + 2 * BADGE_PAD } + scoreWidth
            val groups = badges.size + (if (line.told.isEmpty()) 0 else 1) + (if (scoreWidth > 0) 1 else 0)
            if (told + marked + maxOf(0, groups - 1) * BADGE_GAP + TOLD_GAP <= width) return line
            line = when {
                line.genres.isNotEmpty() -> line.copy(genres = line.genres.dropLast(1))
                studio != null && studio in line.told -> line.copy(told = listOfNotNull(year))
                else -> return line
            }
        }
    }
}
