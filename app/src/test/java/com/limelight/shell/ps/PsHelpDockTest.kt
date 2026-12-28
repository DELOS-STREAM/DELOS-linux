package com.limelight.shell.ps

import com.limelight.shell.screens.ConsoleRow
import com.limelight.shell.screens.consoleHelpDetail
import com.limelight.shell.screens.consoleHelpDockEntry
import com.limelight.shell.settings.ImpactLevel
import com.limelight.shell.settings.SettingImpact
import com.limelight.shell.ui.RowValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the compact help dock of the PlayStation settings shows (and measures for its one height) of a row and of nothing focused. */
class PsHelpDockTest {
    private fun row(detail: String, impact: SettingImpact? = null) = ConsoleRow("ps_key", "icon", "Name", "summary", detail, RowValue.Info(""), impact = impact)

    @Test fun nothingFocusedShowsTheTabOverTheConsoleNote() {
        val entry = consoleHelpDockEntry(null, "tab-icon", "Video", "note")
        assertEquals("tab-icon", entry.icon)
        assertEquals("Video", entry.title)
        assertEquals(null to "note", entry.identity)
        assertFalse(entry.legend)
    }

    @Test fun aRowShowsItsOwnNameAndHelpAndItsLegendWithChips() {
        val entry = consoleHelpDockEntry(row("Its help", SettingImpact(ImpactLevel.LOW, ImpactLevel.MEDIUM, ImpactLevel.HIGH)), "tab-icon", "Video", "note")
        assertEquals("icon", entry.icon)
        assertEquals("Name", entry.title)
        assertEquals("ps_key" to "Its help", entry.identity)
        assertTrue(entry.legend)
    }

    @Test fun aRowWithoutHelpShowsTheConsoleNote() {
        assertEquals("note", consoleHelpDetail(row("  "), "note"))
        assertEquals("ps_key" to "note", consoleHelpDockEntry(row(""), "tab-icon", "Video", "note").identity)
    }
}
