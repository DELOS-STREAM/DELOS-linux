package com.limelight.shell.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The companion's stream tiles are the stream menu's bar: what a PC stream and a console stream offer on the second panel. */
class CompanionTilesTest {
    @Test fun aPcStreamHasTheMenuBarInItsOrder() {
        assertEquals(
            listOf(
                listOf(CompanionTile.RESUME, CompanionTile.KEYBOARD, CompanionTile.OVERLAY),
                listOf(CompanionTile.BITRATE, CompanionTile.UPSCALER, CompanionTile.FRAME_GEN),
                listOf(CompanionTile.MORE, CompanionTile.DISCONNECT, CompanionTile.QUIT),
            ),
            companionTileRows(playStation = false),
        )
        assertFalse("brightness is a More row on a PC", CompanionTile.BRIGHTNESS in companionTileRows(false).flatten())
    }

    @Test fun aConsoleTakesNoKeyboardKeepsItsBitrateAndEndsWithRestMode() {
        val tiles = companionTileRows(playStation = true)
        val all = tiles.flatten()
        assertFalse(CompanionTile.KEYBOARD in all)
        assertFalse("a console keeps its bitrate for the session", CompanionTile.BITRATE in all)
        assertTrue(CompanionTile.BRIGHTNESS in all)
        assertEquals(listOf(CompanionTile.DISCONNECT, CompanionTile.QUIT), tiles.last())
        assertEquals(8, all.size)
    }

    @Test fun bothOfferFrameGenerationAndNoTileTwice() {
        for (ps in listOf(false, true)) {
            val all = companionTileRows(ps).flatten()
            assertTrue(CompanionTile.FRAME_GEN in all)
            assertEquals(all.size, all.toSet().size)
            assertTrue(companionTileRows(ps).all { it.size <= 3 })
        }
    }
}
