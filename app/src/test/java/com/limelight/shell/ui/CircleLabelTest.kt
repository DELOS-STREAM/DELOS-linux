package com.limelight.shell.ui

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A full-size circle's label (Fable's audit, 2026-12-15): one clipped line dropped its last words ("Spárovat nové PC" showed as
 * "Spárovat nové" at 120 %). Every label now wraps between words within [CircleRowLayout.LABEL_LINES] lines of the item's width.
 */
class CircleLabelTest {
    /**
     * The words of "Pair a new PC", "Add console" and the Profile screen's five labels in em, Figtree SemiBold, measured with the bundled
     * font file (fontTools). Ukrainian and the CJK languages are not here: the font has no glyphs for them (a fallback draws them).
     */
    private val labels = mapOf(
        "en" to listOf(floatArrayOf(1.731f, .524f, 1.930f, 1.317f), floatArrayOf(1.884f, 3.523f), floatArrayOf(3.522f, 2.870f), floatArrayOf(3.691f), floatArrayOf(3.176f, 2.962f), floatArrayOf(1.884f, 2.962f), floatArrayOf(2.977f, 2.962f)),
        "cs" to listOf(floatArrayOf(4.130f, 2.240f, 1.317f), floatArrayOf(2.716f, 3.211f), floatArrayOf(3.259f, 2.870f), floatArrayOf(5.808f), floatArrayOf(4.207f, 2.411f), floatArrayOf(2.716f, 2.411f), floatArrayOf(3.395f, 2.411f)),
        "de" to listOf(floatArrayOf(3.004f, 1.317f, 3.643f), floatArrayOf(3.623f, 5.083f), floatArrayOf(3.046f, 3.155f), floatArrayOf(6.069f), floatArrayOf(2.408f, 4.292f), floatArrayOf(2.408f, 5.083f), floatArrayOf(2.408f, 3.507f)),
        "fr" to listOf(floatArrayOf(3.921f, 1.128f, 3.890f, 1.317f), floatArrayOf(3.434f, 1.679f, 3.523f), floatArrayOf(3.885f, 3.666f), floatArrayOf(4.974f), floatArrayOf(3.885f, 1.143f, 2.411f), floatArrayOf(3.434f, 1.128f, 2.411f), floatArrayOf(4.757f, .787f, 2.411f)),
        "es" to listOf(floatArrayOf(4.657f, 1.128f, 1.317f, 2.802f), floatArrayOf(2.993f, 3.496f), floatArrayOf(3.839f, 2.870f), floatArrayOf(5.039f), floatArrayOf(3.839f, 1.143f, 2.381f), floatArrayOf(2.993f, 2.381f), floatArrayOf(3.640f, 2.381f)),
        "pt-BR" to listOf(floatArrayOf(2.919f, 1.427f, 2.268f, 1.317f), floatArrayOf(4.368f, 3.523f), floatArrayOf(3.130f, 2.870f), floatArrayOf(4.635f), floatArrayOf(2.947f, 1.143f, 2.381f), floatArrayOf(4.368f, 2.381f), floatArrayOf(3.059f, 2.381f)),
    )

    /** The lines [words] take at [size] px in [width] px, broken between words (a space is .242 em), or -1 where a word alone is wider. */
    private fun lines(words: FloatArray, size: Float, width: Float): Int {
        var count = 1
        var line = -1f
        for (word in words) {
            if (word * size > width) return -1
            val next = if (line < 0f) word else line + .242f + word
            if (line >= 0f && next * size > width) { count++; line = word } else line = next
        }
        return count
    }

    @Test
    fun everyLabelShowsAllItsWordsAtEveryInterfaceSize() {
        for ((language, list) in labels) for (words in list) for (s in listOf(1f, 1.2f, 1.3f)) {
            val n = lines(words, 26f * s, CircleRowLayout.ITEM_WIDTH)
            assertTrue("$language ${words.toList()} at $s: $n lines", n in 1..CircleRowLayout.LABEL_LINES)
        }
    }
}
