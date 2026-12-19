package com.limelight.shell.ui

/**
 * The two-line labels pattern's line breaking (owner, 2026-12-19: the start screen broke "LIVING-ROOM-PC" inside its last word, as
 * "LIVING-ROOM-P / C", because the system's line breaker gave no break after its hyphens and so broke the word where it overflowed): a
 * label breaks only at a space or after a hyphen, never inside a word. Each line takes as many words as fit [width]; a word wider than
 * [width] on its own ends in an ellipsis on its line, and where the label needs more than [maxLines] lines the last one holds the rest
 * and ends in an ellipsis after its last whole word that fits. [measure] is a text's width as drawn, in the unit of [width]. Every line
 * it returns fits [width].
 */
internal object LabelWrap {
    const val ELLIPSIS = "…"

    fun lines(text: String, width: Float, maxLines: Int, measure: (String) -> Float): List<String> {
        val label = text.trim()
        if (label.isEmpty()) return emptyList()
        // Where a line may start: after a space (the space is dropped) or after a hyphen (it stays at the end of the line before)
        val breaks = (1 until label.length).filter { (label[it - 1] == ' ' || label[it - 1] == '-') && label[it] != ' ' } + label.length
        val lines = ArrayList<String>()
        var start = 0
        while (start < label.length) {
            if (lines.size == maxLines - 1) {
                lines += fit(label.substring(start).trim(), width, measure)
                break
            }
            val ends = breaks.filter { it > start }
            // The furthest break whose line fits; the first one where even a single word does not (it ends in an ellipsis)
            val end = ends.lastOrNull { measure(label.substring(start, it).trimEnd()) <= width } ?: ends.first()
            lines += fit(label.substring(start, end).trimEnd(), width, measure)
            start = end
            while (start < label.length && label[start] == ' ') start++
        }
        return lines
    }

    /**
     * [line] as it is where it fits [width], else its longest start that fits with an ellipsis after it: whole words where one fits
     * ("Workstation in…"), else the first word cut ("Supercali…").
     */
    private fun fit(line: String, width: Float, measure: (String) -> Float): String {
        if (measure(line) <= width) return line
        for (end in line.length - 1 downTo 1) {
            if (line[end - 1] != ' ' && line[end - 1] != '-') continue
            val words = line.substring(0, end).trimEnd() + ELLIPSIS
            if (measure(words) <= width) return words
        }
        var keep = line.length - 1
        while (keep > 0 && measure(line.substring(0, keep).trimEnd() + ELLIPSIS) > width) keep--
        return line.substring(0, keep).trimEnd() + ELLIPSIS
    }
}
