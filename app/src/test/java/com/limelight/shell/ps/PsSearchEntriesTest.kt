package com.limelight.shell.ps

import com.limelight.shell.screens.ConsoleRow
import com.limelight.shell.screens.consoleSearchEntries
import com.limelight.R
import com.limelight.shell.ui.RowValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PsSearchEntriesTest {
    private fun row(key: String, summary: String = "", detail: String = "") =
        ConsoleRow(key, "", key, summary, detail, RowValue.Info(""))

    private val text: (Int) -> String = { id ->
        when (id) {
            R.string.settings_tab_stream -> "Stream"
            R.string.ps_settings_tab_network -> "Network"
            R.string.settings_section_video -> "Video quality"
            R.string.settings_section_network -> "Network"
            else -> "?"
        }
    }

    @Test fun `a result opens its own tab with its row`() {
        val opened = mutableListOf<Pair<PsSettingsTab, String>>()
        val entries = consoleSearchEntries(
            mapOf(PsSettingsTab.STREAM to listOf(row("list_fps")), PsSettingsTab.NETWORK to listOf(row("ps_video_queue"))),
            text, { null }) { tab, key -> opened += tab to key }
        entries.single { it.key == "ps_video_queue" }.open()
        entries.single { it.key == "list_fps" }.open()
        assertEquals(listOf(PsSettingsTab.NETWORK to "ps_video_queue", PsSettingsTab.STREAM to "list_fps"), opened)
    }

    @Test fun `an entry names its tab and section`() {
        val entry = consoleSearchEntries(mapOf(PsSettingsTab.STREAM to listOf(row("list_fps"))), text, { null }) { _, _ -> }.single()
        assertEquals("Stream", entry.place)
        assertEquals("Video quality", entry.section)
    }

    @Test fun `a row is found by its help and the catalog's terms, a PlayStation-only row by its help alone`() {
        val entries = consoleSearchEntries(
            mapOf(PsSettingsTab.STREAM to listOf(row("list_fps", "Frames each second", "Smoother motion"), row("ps_auto_bitrate", "Adapts"))),
            text, { key -> if (key == "list_fps") "fps refresh" else null }) { _, _ -> }
        val fps = entries.single { it.key == "list_fps" }.text
        assertTrue("Frames each second" in fps && "Smoother motion" in fps && "refresh" in fps)
        val auto = entries.single { it.key == "ps_auto_bitrate" }.text
        assertTrue("Adapts" in auto)
        assertFalse("null" in auto)
    }
}
