package com.limelight.shell.ps

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The PlayStation find step on a compact stage gets smaller before its column scrolls (L12): the full layout while it fits, the normal
 * circles with the step line close over the heading while that absorbs the overflow, then no step line.
 */
class FindVariantTest {
    @Test
    fun aColumnThatFitsKeepsTheFullLayout() {
        assertEquals(FindVariant.FULL, findVariant(0f, .75f))
    }

    @Test
    fun aSmallOverflowTakesTheTightLayoutWithTheStepLine() {
        // At compact scale .75 the tight layout saves (220 − 176) · .75 + (44 · .75 − 18) = 48 stage px
        assertEquals(FindVariant.TIGHT, findVariant(1f, .75f))
        assertEquals(FindVariant.TIGHT, findVariant(48f, .75f))
    }

    @Test
    fun anOverflowTheTightLayoutCannotAbsorbDropsTheStepLine() {
        assertEquals(FindVariant.NO_STEPS, findVariant(49f, .75f))
    }

    @Test
    fun aScaleTooSmallForTheGapStillSavesTheCircles() {
        // 44 · .3 is under the tight gap: only the circles' 13.2 px are saved, never a negative gap
        assertEquals(FindVariant.TIGHT, findVariant(13f, .3f))
        assertEquals(FindVariant.NO_STEPS, findVariant(14f, .3f))
    }
}
