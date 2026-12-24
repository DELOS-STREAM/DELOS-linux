package com.limelight.shell.screens

import org.junit.Assert.assertEquals
import org.junit.Test

/** The stat block never shrinks: it gives up the last-streamed column, then the long unit, then scrolls. */
class PlaytimeFitTest {
    private val asked = mutableListOf<PlaytimeFit>()

    private fun pick(available: Int, full: Int = 500, statOnly: Int = 300, short: Int = 200) = PlaytimeFit.pick(available) {
        asked += it
        when (it) {
            PlaytimeFit.FULL -> full
            PlaytimeFit.STAT_ONLY -> statOnly
            else -> short
        }
    }

    @Test fun fullWhileEverythingFits() {
        assertEquals(PlaytimeFit.FULL, pick(900))
        assertEquals(PlaytimeFit.FULL, pick(500))
    }

    @Test fun dropsTheLastStreamedColumnFirst() {
        assertEquals(PlaytimeFit.STAT_ONLY, pick(499))
        assertEquals(PlaytimeFit.STAT_ONLY, pick(300))
    }

    @Test fun thenTheShortUnit() {
        assertEquals(PlaytimeFit.SHORT, pick(299))
        assertEquals(PlaytimeFit.SHORT, pick(200))
    }

    @Test fun thenItScrolls() {
        assertEquals(PlaytimeFit.SCROLL, pick(199))
        assertEquals(PlaytimeFit.SCROLL, pick(0))
    }

    @Test fun anAlreadyShortFormIsNotShortened() {
        // Without a last-streamed value the full form is as wide as the stat alone
        assertEquals(PlaytimeFit.FULL, pick(300, full = 300))
    }

    /** Each form is composed and measured to know its width, at every focus move on Home. */
    @Test fun aShorterFormIsMeasuredOnlyWhenTheLongerOneDoesNotFit() {
        pick(500)
        assertEquals(listOf(PlaytimeFit.FULL), asked)
        asked.clear()
        pick(300)
        assertEquals(listOf(PlaytimeFit.FULL, PlaytimeFit.STAT_ONLY), asked)
    }

    @Test fun theBadgesKeepTheirWidthWhileTheyFitBesideTheBlock() {
        assertEquals(BadgesFit.NATURAL, BadgesFit.pick(natural = 900, room = 900))
        assertEquals(BadgesFit.SCROLL, BadgesFit.pick(natural = 901, room = 900))
        assertEquals(BadgesFit.SCROLL, BadgesFit.pick(natural = 1, room = 0))
    }
}
