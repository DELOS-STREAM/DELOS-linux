package com.limelight.shell.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The fitting function of the companion's pages (Rule 0: nothing scrolls): the sentence cut and the chip rows. */
class CompanionFitTest {
    private val metrics = FakeMetrics
    private val genres = listOf("Action", "Adventure", "Role-playing", "Strategy", "Simulation", "Puzzle", "Platformer", "Racing", "Sport", "Arcade")

    // ---- Sentences ----

    @Test fun sentencesKeepTheirMarksAndSplitOnlyAtASpaceAfterThem() {
        assertEquals(listOf("One.", "Two!", "Three?"), CompanionFit.sentences("One. Two! Three?"))
        // A mark inside a number, a version or an ellipsis-free name is not an end
        assertEquals(listOf("Needs v2.0.1 or 1.5x scaling.", "Done."), CompanionFit.sentences("Needs v2.0.1 or 1.5x scaling. Done."))
        assertEquals(listOf("No mark at all"), CompanionFit.sentences("No mark at all"))
        assertEquals(listOf("Line one.", "Line two"), CompanionFit.sentences("Line one.\nLine two"))
        assertEquals(listOf("He said \"stop.\"", "Then left."), CompanionFit.sentences("He said \"stop.\" Then left."))
        assertEquals(emptyList<String>(), CompanionFit.sentences("   "))
    }

    @Test fun cjkSentencesEndWithoutASpace() {
        assertEquals(listOf("設定を選びます。", "続けます。"), CompanionFit.sentences("設定を選びます。続けます。"))
    }

    // ---- Summary: complete sentences, else the short form, else the last resort ----

    @Test fun summaryTakesTheLongestRunOfCompleteLeadingSentences() {
        val text = CompanionFit.summary("First one. Second one. Third one.", "short", 1, 330f, metrics, "last")
        assertEquals("First one. Second one.", text)
        // Never a prefix of a sentence: every result is a concatenation of whole sentences
        assertTrue(text.endsWith("."))
    }

    @Test fun summaryFallsBackToTheShortFormThenToTheLastResort() {
        val long = "This one sentence is far too long for a single narrow line of text."
        assertEquals("Short.", CompanionFit.summary(long, "Short.", 1, 300f, metrics, "last"))
        assertEquals("last", CompanionFit.summary(long, long, 1, 300f, metrics, "last"))
        assertEquals("last", CompanionFit.summary("", "", 1, 300f, metrics, "last"))
    }

    @Test fun aLongNameHasAnAliasOfItsId() {
        assertEquals("PC \u00b7 7C2A", CompanionFit.alias("PC", "3f9a-c4b1-7c2a"))
    }
}
