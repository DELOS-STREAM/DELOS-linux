package com.limelight.shell.ps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Which console?" on small screens: the card keeps the dialog's margins and its tiles room around their focus (L2, L13). */
class PsModelCardSizesTest {
    @Test
    fun aSmallStageKeepsTheMarginsAndTheTilesShareTheRest() {
        // A 3:2 stage of 1082 px: the card is the stage less 48 on each side, its padding 64, the tiles 28 apart
        val sizes = PsModelCardSizes.of(1082f, compact = true)
        assertEquals(986f, sizes.card)
        assertEquals(64f, sizes.padX)
        assertEquals((986f - 128f - 28f) / 2f, sizes.tile)
    }

    @Test
    fun aStandardStageKeepsThePrototypesCard() {
        assertEquals(PsModelCardSizes(1100f, 64f, 56f, 458f), PsModelCardSizes.of(1920f, compact = false))
    }

    @Test
    fun theCompactTileSetsItsContentSmallerWithRoomInside() {
        val small = ModelTileLook.of(compact = true)
        val full = ModelTileLook.of(compact = false)
        assertTrue(small.glyph < full.glyph && small.name < full.name && small.meta < full.meta)
        assertEquals(24, small.inside)
    }
}
