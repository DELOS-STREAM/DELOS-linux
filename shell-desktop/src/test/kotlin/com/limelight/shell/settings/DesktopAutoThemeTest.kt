package com.limelight.shell.settings

import androidx.compose.runtime.SideEffect
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.platform.JsonSharedPreferences
import com.limelight.shell.platform.SystemTheme
import com.limelight.shell.ui.delosColors
import com.limelight.shell.ui.overVideoColors
import java.io.File
import java.nio.file.Files
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The Auto theme on the desktop, whose host tells the mode ([SystemTheme.update]), possibly after the interface shows (Android: AutoThemeTest). */
class DesktopAutoThemeTest {
    private val dir = Files.createTempDirectory("auto-theme").toFile()
    private val prefs = JsonSharedPreferences(File(dir, "p.json"))
    private val fixed = listOf(ThemeChoice.LIGHT, ThemeChoice.DARK)

    @AfterTest
    fun close() {
        SystemTheme.update(null)
        dir.deleteRecursively()
    }

    private fun read() = AppearanceStore { prefs }.appearance.value

    @Test
    fun `without a mode Auto is not offered and a stored one is dark`() {
        prefs.edit().putString("ui_theme", "AUTO").putBoolean("ui_dark", false).commit()
        assertEquals(fixed, ThemeChoice.offered)
        assertEquals(ThemeChoice.DARK, read().theme)
        assertTrue(read().dark)
    }

    @Test
    fun `a new profile follows a light desktop and a stored theme does not`() {
        SystemTheme.update(false)
        assertEquals(listOf(ThemeChoice.AUTO) + fixed, ThemeChoice.offered)
        assertEquals(ThemeChoice.AUTO, read().theme)
        assertFalse(read().dark)
        prefs.edit().putBoolean("ui_dark", true).commit()
        assertEquals(ThemeChoice.DARK, read().theme)
        assertTrue(read().dark)
    }

    @Test
    fun `an open settings row hears from the host's thread that there is a mode`() {
        prefs.edit().putString("ui_theme", "AUTO").commit()
        val appearance = read()
        val shown = mutableListOf<Pair<ThemeChoice, List<ThemeChoice>>>()
        val scene = ImageComposeScene(10, 10, Density(1f)) {
            val row = appearance.theme to ThemeChoice.offered
            SideEffect { shown += row }
        }
        try {
            scene.render(0)
            // Dark, as the stored Auto shows already: only the row changes
            thread { SystemTheme.update(true) }.join()
            scene.render(16_000_000)
            thread { SystemTheme.update(null) }.join()
            scene.render(32_000_000)
            assertEquals(listOf(ThemeChoice.DARK to fixed, ThemeChoice.AUTO to ThemeChoice.entries.toList(), ThemeChoice.DARK to fixed), shown)
        } finally {
            scene.close()
        }
    }

    @Test
    fun `a stored Auto follows the desktop from its first answer on`() {
        prefs.edit().putString("ui_theme", "AUTO").commit()
        val store = AppearanceStore { prefs }
        for ((mode, dark) in listOf(false to false, true to true, null to true)) {
            SystemTheme.update(mode)
            store.reload()
            assertEquals(dark, store.appearance.value.dark, "$mode")
        }
    }

    @Test
    fun `a light desktop leaves what lies over the video dark`() {
        SystemTheme.update(false)
        val auto = AppearanceStore { prefs }.run { update { it.withTheme(ThemeChoice.AUTO) }; appearance.value }
        assertFalse(delosColors(auto, null).dark)
        assertEquals(overVideoColors(Appearance(), null, PlatformSide.PC), overVideoColors(auto, null, PlatformSide.PC))
    }
}
