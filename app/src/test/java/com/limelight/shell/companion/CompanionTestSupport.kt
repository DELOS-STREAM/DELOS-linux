package com.limelight.shell.companion

/** Text for the fit tests: a flat 15 px per character at the body size (a little wider than Figtree's average) and 21 px in the title face. */
internal object FakeMetrics : TextMetrics {
    private fun char(kind: FitText) = if (kind == FitText.BODY) 15f else 21f

    override fun lines(text: String, width: Float, kind: FitText): Int {
        // Greedy word wrap; a word wider than a line counts as impossible (a huge number)
        var lines = 1
        var current = 0f
        for (word in text.split(' ')) {
            val w = word.length * char(kind)
            if (w > width) return 1000
            val next = if (current == 0f) w else current + char(kind) + w
            if (next > width) {
                lines++
                current = w
            } else current = next
        }
        return lines
    }

    override fun width(text: String, kind: FitText): Float = text.length * char(kind)
}
