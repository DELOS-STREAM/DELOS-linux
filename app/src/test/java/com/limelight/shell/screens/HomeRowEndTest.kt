package com.limelight.shell.screens

import org.junit.Assert.assertEquals
import org.junit.Test

/** The Home cover row's end: the last cover, focused, rests in the right corner, as far from the right edge as the first game from the left. */
class HomeRowEndTest {
    /** The standard row (the Odin): about 97 stage px after the last cover, mirroring the focused first game's left margin. */
    @Test
    fun theStandardRowEndsWhereTheFocusedLastCoverMirrorsTheFirst() {
        val covers = StandardCovers
        val s = HomeCompact.FOCUS_SCALE
        // The focused first (wide) cover grows to the left only, the last one about its centre
        val firstLeft = covers.start - covers.wide * (s - 1f)
        val lastRight = covers.endPadding - covers.tile * (s - 1f) / 2f
        assertEquals(firstLeft, lastRight, .01f)
        assertEquals(97f, covers.endPadding, 10f)
    }

    /** A scaled row (a compact or tablet stage) ends the same way. */
    @Test
    fun aScaledRowEndsTheSameWay() {
        val covers = CoverGeometry(.7f, 60f)
        val s = HomeCompact.FOCUS_SCALE
        assertEquals(covers.start - covers.wide * (s - 1f), covers.endPadding - covers.tile * (s - 1f) / 2f, .01f)
    }
}
