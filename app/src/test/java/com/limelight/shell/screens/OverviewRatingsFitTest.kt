package com.limelight.shell.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The overview header's ratings (two rings and the age rating) on the stages that keep the header beside the cover: every item keeps
 * its own width and goes on the next line where it does not fit, instead of the last one being squeezed to a column a few pixels wide.
 */
class OverviewRatingsFitTest {
    /**
     * Per language: Critics and Players (Figtree Bold), then the subs of a game without reviews or an age rating (Figtree Regular): no
     * critic reviews, not rated yet, "12 ratings · few so far", Not rated, no age rating on IGDB. Em, figtree.ttf at weights 700 / 400
     * (fontTools advances, no kerning).
     */
    private val texts = mapOf(
        "en" to listOf(3.043f, 3.357f, 9.239f, 6.034f, 9.492f, 4.337f, 10.056f),
        "cs" to listOf(2.78f, 2.464f, 12.318f, 9.05f, 11.575f, 6.634f, 15.301f),
        "de" to listOf(3.443f, 3.202f, 8.693f, 9.316f, 14.203f, 7.348f, 13.339f),
        "es" to listOf(3.11f, 4.832f, 14.071f, 6.559f, 12.129f, 5.61f, 15.342f),
    )

    /** The header's text column: the stage less the two 150 sides, the 340 cover and its 72 gap. 16:9, 3:2 and 4:3 at 369 dpi, DDS top. */
    private val columns = mapOf("16:9" to 1920f - 712f, "3:2" to 1633.6f - 712f, "4:3" to 1452f - 712f, "dds top" to 1488.4f - 712f)

    /** A ring (104) and its 18 gap beside the wider of its label (22 px) and its line (18 px). */
    private fun ring(labelEm: Float, subEm: Float, ts: Float) = 104f + 18f + maxOf(labelEm * 22f * ts, subEm * 18f * ts)

    /** The empty age badge (54) and its 12 gap beside Not rated (22 px) over the reason (16 px, one line where it has room). */
    private fun age(titleEm: Float, reasonEm: Float, ts: Float) = 54f + 12f + maxOf(titleEm * 22f * ts, reasonEm * 16f * ts)

    @Test
    fun everyRatingKeepsItsWidthAndWrapsWhereTheRowIsFull() {
        for ((shape, width) in columns) for (ts in listOf(1f, 1.2f, 1.3f)) for ((lang, t) in texts) for (players in listOf(t[3], t[4])) {
            val items = listOf(ring(t[0], t[2], ts), ring(t[1], players, ts), age(t[5], t[6], ts))
            val lines = OverviewRatingsFit.lines(width, items)
            assertEquals("$lang $shape at $ts: every item on a line", items.indices.toList(), lines.flatten())
            for (line in lines) {
                val used = line.sumOf { items[it].toDouble() }.toFloat() + OverviewRatingsFit.GAP * (line.count() - 1)
                assertTrue("$lang $shape at $ts line $line: $used of $width", used <= width)
            }
        }
    }

    @Test
    fun aRowThatFitsStaysOneLine() {
        // English on the 16:9 stage at 100 %: the three side by side
        val t = texts.getValue("en")
        val items = listOf(ring(t[0], t[2], 1f), ring(t[1], t[3], 1f), age(t[5], t[6], 1f))
        assertEquals(listOf(0..2), OverviewRatingsFit.lines(1208f, items))
        // Spanish on 4:3: the age rating goes under the rings (the one row needed more than the 740 the column has)
        val es = texts.getValue("es")
        val esItems = listOf(ring(es[0], es[2], 1f), ring(es[1], es[3], 1f), age(es[5], es[6], 1f))
        assertTrue(esItems.sum() + 2 * OverviewRatingsFit.GAP > 740f)
        assertTrue(OverviewRatingsFit.lines(740f, esItems).size > 1)
    }
}
