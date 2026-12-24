package com.limelight.shell.companion

/*
 * Rule 0 of the companion screen (docs/DUAL_SCREEN.md, "No scrolling, ever"): every state fits completely in its panel. Long texts are cut at a SENTENCE
 * boundary (never in the middle of one, never with an ellipsis) and lists show the first entries and a count. Pure, no Compose; the measuring of text is
 * the only thing it asks the caller for ([TextMetrics]).
 */

/** What a kind of text measures with: the body face at the companion's minimum size, or a heading in the display face. */
internal enum class FitText { BODY, TITLE }

/** How the page measures text: the number of lines [text] needs in [width] stage px, and how wide it is on one line. */
internal interface TextMetrics {
    fun lines(text: String, width: Float, kind: FitText = FitText.BODY): Int
    fun width(text: String, kind: FitText = FitText.BODY): Float
}

internal object CompanionFit {
    /**
     * The sentences of [text], each with its closing mark (and a closing quote after it). Line breaks end a sentence too; a text without a
     * mark is one sentence.
     */
    fun sentences(text: String): List<String> {
        val out = ArrayList<String>()
        for (paragraph in text.split('\n')) {
            val p = paragraph.trim()
            if (p.isEmpty()) continue
            var start = 0
            var i = 0
            while (i < p.length) {
                if (p[i] in ENDINGS) {
                    var end = i + 1
                    while (end < p.length && p[end] in ENDINGS) end++
                    if (end < p.length && p[end] in CLOSERS) end++
                    // A mark ends the sentence only when a space (or the end) follows it: "1.5x" and "v2.0.1" stay whole
                    if (end >= p.length || p[end].isWhitespace() || p[end - 1] in CJK_ENDINGS) {
                        out += p.substring(start, end).trim()
                        start = end
                    }
                    i = end
                } else i++
            }
            if (start < p.length) out += p.substring(start).trim()
        }
        return out.filter { it.isNotEmpty() }
    }

    /**
     * The longest run of complete leading sentences of [full] that fits [maxLines] in [width]; else [short] when that fits; else [last] (an
     * authored "see the main screen" sentence). Never cuts a sentence.
     */
    fun summary(full: String, short: String, maxLines: Int, width: Float, metrics: TextMetrics, last: String): String {
        var result = ""
        for (sentence in sentences(full)) {
            val candidate = if (result.isEmpty()) sentence else "$result $sentence"
            if (metrics.lines(candidate, width) <= maxLines) result = candidate else break
        }
        if (result.isNotEmpty()) return result
        if (short.isNotBlank() && metrics.lines(short, width) <= maxLines) return short
        return last
    }

    /** A short name for a PC whose own name does not fit: the last four characters of its id. */
    fun alias(prefix: String, uuid: String): String = "$prefix \u00b7 ${uuid.filter { it.isLetterOrDigit() }.takeLast(4).uppercase()}"

    private val ENDINGS = charArrayOf('.', '!', '?', '\u2026', '\u3002', '\uff01', '\uff1f')
    private val CLOSERS = charArrayOf('"', '\'', '\u201d', '\u2019', ')', '\u300d')
}

private val CJK_ENDINGS = charArrayOf('\u3002', '\uff01', '\uff1f')
