package com.limelight.shell.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The filter modal's focused chip stays in its scroll area, clear of the fades (Fable's audit, 2026-12-15). */
class LibraryFilterLayoutTest {
    private val l = LibraryFilterLayout
    private val reach = ChipFocus.LOOK.reach(ChipFocus.HEIGHT)

    @Test
    fun theFocusedChipStaysInAShortScrollArea() {
        // The Pocket Micro's chip area at interface size 1, 1.2 and 1.3: a fixed 150 px above the chip put it into the bottom fade at 1.0,
        // 15.7 of its 60 px in view at 1.2 and none at 1.3
        for (viewport in listOf(209f, 166f, 144f)) {
            val (before, after) = l.bringMargins(viewport)
            assertTrue("$viewport: before $before", before >= l.FADE_TOP + reach - .001f)
            assertTrue("$viewport: after $after", after >= l.FADE_BOTTOM + reach - .001f)
            assertTrue("$viewport: $before + chip + $after", before + ChipFocus.HEIGHT + after <= viewport + .001f)
        }
    }

    @Test
    fun aTallScrollAreaKeepsTheHeadingAboveTheChip() {
        // Every other shape leaves 243 px and more
        for (viewport in listOf(266f, 400f, 700f)) assertEquals(l.BRING_BEFORE to l.BRING_AFTER, l.bringMargins(viewport))
        val (before, after) = l.bringMargins(243f)
        assertEquals(l.BRING_AFTER, after, 0f)
        assertEquals(243f - ChipFocus.HEIGHT - l.BRING_AFTER, before, .001f)
    }
}
