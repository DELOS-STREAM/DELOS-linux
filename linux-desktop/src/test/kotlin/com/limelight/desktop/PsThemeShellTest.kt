// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.BuildConfig
import com.limelight.shell.Screen
import com.limelight.shell.ShellTheme
import com.limelight.shell.platform.SystemTheme
import com.limelight.shell.ps.PsDesktopStreams
import com.limelight.shell.settings.ThemeChoice
import com.limelight.shell.side.PlatformSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The PlayStation side of the real shell in both themes. */
class PsThemeShellTest : ShellSceneTest() {
    @Test fun theStartSideAndItsSettingsFollowTheThemeOnEveryShape() {
        for (theme in listOf(ThemeChoice.LIGHT, ThemeChoice.DARK)) for ((shape, size) in listOf("16x9" to WIDE, "deck" to DECK)) {
            val name = "${theme.name.lowercase()}-$shape"
            val window = shellAt(Screen.Start, size, theme)
            try {
                window.run(60)
                assertEquals(Screen.Start, shell.screen)
                keep("start-$name", window)
                assertTheme("start $name", theme, window.light())
                onUi { shell.navigate(Screen.PsSettings(ps5 = true)) }
                window.run(40)
                keep("settings-$name", window)
                assertTheme("settings $name", theme, window.light())
            } finally {
                window.close()
            }
        }
    }

    @Test fun autoFollowsTheDesktopAndFadesFromOneThemeToTheOther() {
        SystemTheme.update(true)
        val window = shellAt(Screen.Start, theme = ThemeChoice.AUTO)
        try {
            window.run(60)
            assertEquals(Screen.Start, shell.screen)
            val dark = window.light()
            assertTheme("Auto on a dark desktop", ThemeChoice.DARK, dark)
            SystemTheme.update(false)
            val steps = List(10) { i -> window.run(2); keep("auto-fade-$i", window); window.light() }
            println("[theme] brightness from dark to light, every 96 ms: $dark $steps")
            assertTrue("no jump: $steps", steps.first() < dark + 90)
            assertTrue("no flash: $steps", steps.zipWithNext().all { (a, b) -> b >= a - 2 })
            window.run(10)
            assertTheme("Auto on a light desktop", ThemeChoice.LIGHT, window.light())
        } finally {
            window.close()
        }
    }

    @Test fun theSignInsLoadingScreenWearsThePlayersTheme() {
        for (theme in listOf(ThemeChoice.LIGHT, ThemeChoice.DARK)) {
            shellAt(Screen.Start, theme = theme).close()
            val feedback = silent()
            val window = Window(WIDE) { Locals { ShellTheme(look, feedback) { LinuxPsSignIn.LoadingContent(it, onCancel = {}) } } }
            try {
                window.run(40)
                keep("sign-in-${theme.name.lowercase()}", window)
                assertTheme("sign-in", theme, window.light())
            } finally {
                window.close()
            }
            // The page's own window until Sony's page draws
            assertTheme("page", theme, (LinuxPsSignIn.ground(theme == ThemeChoice.DARK).brightness * 255).toInt())
        }
    }

    /** The PlayStation side is there once its streams have a window (the XBOX side: XboxShellTest). */
    @Test fun theStartScreenHasThePlayStationSideWithItsStreams() {
        PsDesktopStreams.launch = { _, _, _ -> }
        assertEquals(System.getProperty("delos.debugBuild") == "true", BuildConfig.DEBUG)
        assertEquals(listOf(PlatformSide.PC, PlatformSide.PLAYSTATION), PlatformSide.shown - PlatformSide.XBOX)
        PsDesktopStreams.launch = null
        assertEquals(listOf(PlatformSide.PC), PlatformSide.shown - PlatformSide.XBOX)
    }
}
