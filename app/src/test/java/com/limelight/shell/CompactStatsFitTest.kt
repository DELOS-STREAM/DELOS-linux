package com.limelight.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Compact notch's two-line layout on narrow stages (audit P1 #24, prototype variant B, build/audit-protos/stats-notch): today's
 * strip wherever its running row keeps 200 px, two lines on the narrow handhelds, the short pin labels only where the long ones do
 * not fit their line. The notch is at fixed stage px, so the interface size (100 / 120 / 130 %) never changes the result.
 */
class CompactStatsFitTest {
    private class Lang(val sign: String, val labels: List<String>, val short: List<String>)

    private val en = Lang("Stats", listOf("Drawn", "Ping", "Total latency", "Frame loss"), listOf("FPS", "Ping", "Latency", "Loss"))
    private val cs = Lang("Statistiky", listOf("Vykreslené", "Ping", "Celková latence", "Ztráta snímků"),
        listOf("FPS", "Ping", "Latence", "Ztráty"))
    private val de = Lang("Statistik", listOf("Gerendert", "Ping", "Gesamtlatenz", "Bildverlust"),
        listOf("FPS", "Ping", "Latenz", "Verlust"))

    /** Stage widths (the stage planner's stage px) of the shapes in docs/HANDHELD_DEVICES.md. */
    private val wide = mapOf("16:9" to 1920f, "16:10" to 1920f, "20:9" to 2400f, "4:3" to 1452f)
    private val narrow = mapOf("1:1" to 1051f, "thor" to 1099f, "micro" to 1082f, "retroid mini" to 1108f)

    private fun fit(stage: Float, lang: Lang, safe: Float = 0f) =
        compactStatsFit(stage - 2 * StreamMenuLayout.STATS_EDGE_INSET - safe, lang.sign, lang.labels, lang.short)

    @Test
    fun wideStagesKeepTodaysStripInEveryLanguage() {
        for ((name, w) in wide) for (lang in listOf(en, cs, de)) {
            val f = fit(w, lang)
            assertEquals("$name ${lang.sign}", CompactStatsFit.Strip, f)
            assertEquals(StreamMenuLayout.STATS_COMPACT_HEIGHT, f.height, 0f)
        }
    }

    @Test
    fun narrowHandheldsGetTwoLines() {
        for ((name, w) in narrow) for (lang in listOf(en, cs, de)) {
            val f = fit(w, lang)
            assertTrue("$name ${lang.sign}", f.twoLines)
            assertEquals(StreamMenuLayout.STATS_COMPACT_TWO_LINE_HEIGHT, f.height, 0f)
            assertEquals(StreamMenuLayout.STATS_COMPACT_TWO_LINE_RADIUS, f.radius, 0f)
        }
    }

    @Test
    fun czechAndGermanPinsTakeShortLabelsOnEveryNarrowHandheld() {
        // Their long labels cut the pins themselves today (the Frame loss reading left the notch)
        for ((name, w) in narrow) for (lang in listOf(cs, de)) assertTrue("$name ${lang.sign}", fit(w, lang).shortPins)
    }

    @Test
    fun englishKeepsItsLongLabelsWhereTheyFit() {
        assertFalse(fit(1099f, en).shortPins)
        assertFalse(fit(1082f, en).shortPins)
        assertFalse(fit(1108f, en).shortPins)
        assertTrue("1:1 is 10 px short", fit(1051f, en).shortPins)
    }

    @Test
    fun aSideCutoutNarrowsTheNotch() {
        assertFalse(fit(1452f, cs).twoLines)
        assertTrue(fit(1452f, cs, safe = 80f).twoLines)
    }
}
