package com.limelight.shell.screens

import com.limelight.diag.shareFailedToast
import com.limelight.diag.shareRowDescription
import com.limelight.shell.platform.ShellText
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class DebugHardwareTest {
    private fun osRelease(vararg lines: String): File =
        Files.createTempFile("os-release", "").toFile().apply { deleteOnExit(); writeText(lines.joinToString("\n")) }

    @Test
    fun `the system row shows the distribution's name and release`() {
        assertEquals("SteamOS 3.7.13", osReleaseName(osRelease("NAME=\"SteamOS\"", "PRETTY_NAME=\"SteamOS 3.7.13\"", "ID=steamos")))
        assertEquals("Arch Linux", osReleaseName(osRelease("PRETTY_NAME='Arch Linux'")))
        assertNull(osReleaseName(osRelease("ID=foo", "PRETTY_NAME=\"\"")))
        assertNull(osReleaseName(File("/nonexistent/os-release")))
    }

    @Test
    fun `Debug info on the desktop names no Android in its system and share rows`() {
        for (language in listOf("en", "cs", "de", "es", "fr", "ja", "ko", "pt-BR", "uk", "zh-CN")) {
            val res = ShellText(language)
            val system = systemRow()
            assertFalse("Android" in system.name, language)
            assertFalse("Android" in res.getString(system.description), language)
            assertFalse("Android" in res.getString(shareRowDescription), language)
            assertFalse("Android" in res.getString(shareFailedToast), language)
        }
    }
}
