package com.limelight.shell.screens

import com.limelight.shell.ui.MarginBringIntoView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A settings list fades alike at its top and bottom (owner, 2026-12-15), and the focused row it brings into view stays clear of both
 * fades, at least 20 px from where each fade ends, on the tall lists and the compact ones.
 */
class SettingsListFadeTest {
    private val container = 688f
    private val row = 90f

    /** Where a row at [offset] lies once the list has brought it into view. */
    private fun shown(offset: Float, compact: Boolean): Float {
        val room = SettingsLayout.listRoom(compact)
        return offset - MarginBringIntoView.distance(offset, row, container, room, room)
    }

    @Test
    fun aRowFocusedUnderEitherFadeIsBroughtClearOfIt() {
        for (compact in listOf(false, true)) {
            val fade = SettingsLayout.listFade(compact)
            // From under the top fade (going up) and from under the bottom fade (going down)
            for (offset in listOf(-40f, 0f, fade / 2, container - fade / 2 - row, container - row, container + 40f)) {
                val at = shown(offset, compact)
                assertTrue("compact $compact, from $offset: top $at", at >= fade + 20f)
                assertTrue("compact $compact, from $offset: bottom ${at + row}", at + row <= container - fade - 20f)
            }
        }
    }

    @Test
    fun aRowClearOfTheFadesStaysWhereItIs() {
        for (compact in listOf(false, true)) {
            val room = SettingsLayout.listRoom(compact)
            assertEquals(room, shown(room, compact))
            assertEquals(container - room - row, shown(container - room - row, compact))
        }
    }
}
