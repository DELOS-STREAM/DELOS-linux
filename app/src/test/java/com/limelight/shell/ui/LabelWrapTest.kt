package com.limelight.shell.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The two-line labels' line breaking (owner, 2026-12-19: "LIVING-ROOM-PC" showed as "LIVING-ROOM-P / C" on the start screen): a label
 * breaks only at a space or after a hyphen, never inside a word, and a word that does not fit ends in an ellipsis. Widths in characters
 * (every character, the ellipsis too, is 1 wide).
 */
class LabelWrapTest {
    private fun lines(text: String, width: Int, maxLines: Int = 2) = LabelWrap.lines(text, width.toFloat(), maxLines) { it.length.toFloat() }

    @Test fun aHyphenatedNameBreaksAfterAHyphenNeverInsideAWord() {
        assertEquals(listOf("LIVING-ROOM-", "PC"), lines("LIVING-ROOM-PC", 13))
        assertEquals(listOf("LIVING-", "ROOM-PC"), lines("LIVING-ROOM-PC", 11))
        assertEquals(listOf("LIVING-ROOM-PC"), lines("LIVING-ROOM-PC", 14))
    }

    @Test fun wordsBreakAtSpacesAndTheRestEndsInAnEllipsis() {
        assertEquals(listOf("Pair a new PC"), lines("Pair a new PC", 20))
        assertEquals(listOf("Pair a", "new PC"), lines("Pair a new PC", 8))
        assertEquals(listOf("Meiton's Workstation", "in the Upstairs Home…"), lines("Meiton's Workstation in the Upstairs Home Office", 21))
        assertEquals(listOf("Meiton's", "Workstation in…"), lines("Meiton's Workstation in the Upstairs Home Office", 15))
    }

    @Test fun aWordTooWideAloneEndsInAnEllipsisOnItsOwnLine() {
        assertEquals(listOf("Supercali…"), lines("Supercalifragilistic", 10))
        assertEquals(listOf("My", "Supercali…"), lines("My Supercalifragilistic PC", 10))
        assertEquals(listOf("Supercali…", "PC"), lines("Supercalifragilistic PC", 10))
    }

    /** Japanese and Chinese have no spaces: "Pair a new PC" lost its end on the Devices page. */
    @Test fun aLabelWithoutSpacesBreaksBetweenItsCharacters() {
        assertEquals(listOf("新しいPCを", "ペアリング"), lines("新しいPCをペアリング", 9))
        assertEquals(listOf("配对新的", "电脑"), lines("配对新的电脑", 4))
        // Never before a small kana or a long vowel mark
        assertEquals(listOf("アドレス", "キーボード"), lines("アドレスキーボード", 5))
    }

    @Test fun everyLineFitsAndNoWordIsCut() {
        val labels = listOf("LIVING-ROOM-PC", "Meiton's Workstation in the Upstairs Home Office", "Spárovat nové PC", "GAMING-PC", "A - B")
        for (label in labels) for (width in 6..30) {
            val shown = lines(label, width)
            assertTrue("$label at $width: $shown", shown.size in 1..2 && shown.all { it.length <= width })
            // A line without an ellipsis ends where a word ends: at the label's end, before a space or after a hyphen
            var at = 0
            for (line in shown) {
                if (line.endsWith(LabelWrap.ELLIPSIS)) break
                val start = label.indexOf(line, at)
                val end = start + line.length
                assertTrue("$label at $width: $shown", start >= 0 && (end == label.length || label[end] == ' ' || label[end - 1] == '-'))
                at = end
            }
        }
    }
}
