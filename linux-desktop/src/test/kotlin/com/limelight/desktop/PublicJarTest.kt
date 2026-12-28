// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.shell.Layer
import com.limelight.shell.Screen
import com.limelight.shell.settings.ThemeChoice
import com.limelight.shell.side.PlatformSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.zip.ZipFile

/** The jar a public build ships (build.gradle.kts, publicJarTest): it holds nothing of what is not announced, and the shell runs without it. */
class PublicJarTest : ShellSceneTest() {
    private val jar = System.getProperty("delos.publicJar")

    @Test fun thePublicJarHasNeitherTheProtocolNorTheScreensNorTheirTexts() {
        assumeTrue(jar != null)
        ZipFile(jar).use { zip ->
            val names = zip.entries().asSequence().filter { !it.isDirectory }.map { it.name }.toList()
            assertTrue("the shell is there", "com/limelight/shell/ShellKt.class" in names)
            assertEquals(listOf("CloudNote", "XboxCloudBar", "XboxCloudSheet", "XboxColorsKt", "XboxSideMenuKt", "XboxStart", "XboxSupportKt"),
                names.filter { it.endsWith(".class") && ("/xbox/" in it || it.substringAfterLast('/').startsWith("Xbox") || "CompanionXbox" in it) }
                    .map { it.substringAfterLast('/').removeSuffix(".class").substringBefore('$') }.filter { it != "XboxStreams" }.distinct().sorted())
            assertFalse(names.any { "libdelos-xbox" in it || "datachannel" in it })
            val texts = names.filter { it.startsWith("delos/strings/") }
            assertEquals(11, texts.size)
            for (name in texts) zip.getInputStream(zip.getEntry(name)).reader().use { it.readText() }.let { text ->
                assertFalse(name, "Game Pass" in text || "Cloud Gaming" in text || "\"xbox_" in text || "hint_xbox" in text)
                assertTrue("the other texts stay in $name", "settings_back_game_bar_title" in text)
            }
        }
    }

    @Test fun theShellRunsFromThePublicJar() {
        assumeTrue(jar != null)
        assertTrue("from the jar", Screen::class.java.protectionDomain.codeSource.location.path.endsWith(".jar"))
        for (side in listOf(PlatformSide.PC, PlatformSide.PLAYSTATION)) {
            val window = shellAt(Screen.Start, WIDE, ThemeChoice.DARK, side)
            try {
                window.run(20)
                assertEquals(listOf(PlatformSide.PC, PlatformSide.PLAYSTATION), PlatformSide.shown)
                onUi { shell.openLayer(Layer.Side, com.limelight.shell.FocusTracker()) }
                window.run(15)
                onUi { shell.closeLayer() }
                for (screen in listOf(Screen.Settings, Screen.SettingsSearch, Screen.PsSettings(ps5 = true), Screen.DeviceDetails)) {
                    onUi { shell.navigate(screen) }
                    window.run(10)
                }
            } finally {
                window.close()
            }
        }
    }
}
