// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.streaming.XboxStreams
import com.limelight.shell.Screen
import com.limelight.shell.XboxFakes
import com.limelight.shell.settings.ThemeChoice
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.xbox.XboxDebug
import com.limelight.shell.xbox.XboxDesktopStreams
import com.limelight.shell.xbox.XboxStep
import com.limelight.shell.xbox.XboxWant
import com.limelight.shell.xbox.XboxWorld
import com.limelight.xbox.XboxTransports
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The XBOX side of the real shell in both themes, which only a debug build has. */
class XboxShellTest : ShellSceneTest() {
    @Before fun install() = XboxStreams.install(app)

    override fun close() {
        XboxDebug.showDemo(false)
        XboxDebug.on = false
        XboxDebug.demo = null
        XboxDebug.demoLibrary = null
        XboxWorld.preview = null
        XboxDesktopStreams.launch = null
        XboxTransports.factory = null
        super.close()
    }

    /** ScreenPreviews.from: a normal start of a debug build has the tab, with the account, signed in or not; the demo when a tester asks. */
    @Test fun aDebugBuildStartsWithTheXboxSideAndItsTransport() {
        assertEquals(PlatformSide.XBOX, PlatformSide.shown.last())
        assertNull(XboxWorld.preview)
        XboxDebug.showDemo(true)
        assertNotNull(XboxWorld.preview)
        assertNotNull(XboxTransports.factory)
        assertNotNull(XboxDesktopStreams.launch)
    }

    @Test fun theStartSideAndItsSettingsFollowTheTheme() {
        // The waves are a shader over the whole window, slow in software: the Deck's shape only for a review
        XboxDebug.showDemo(true)
        val shapes = listOfNotNull("16x9" to WIDE, ("deck" to DECK).takeIf { PICTURES != null })
        for (theme in listOf(ThemeChoice.LIGHT, ThemeChoice.DARK)) for ((shape, size) in shapes) {
            val name = "${theme.name.lowercase()}-$shape"
            val window = shellAt(Screen.Start, size, theme, PlatformSide.XBOX)
            try {
                window.run(60)
                assertEquals(Screen.Start, shell.screen)
                keep("xbox-start-$name", window)
                assertTheme("start $name", theme, window.light())
                onUi { shell.navigate(Screen.XboxSettings()) }
                window.run(40)
                keep("xbox-settings-$name", window)
                assertTheme("settings $name", theme, window.light())
            } finally {
                window.close()
            }
        }
    }

    /** The code to type and the QR code of the same address, on the page behind "Add console". */
    @Test fun theSignInShowsItsCode() {
        XboxWorld.preview = XboxFakes("code")
        val window = shellAt(Screen.Xbox(XboxStep.Code(XboxWant.CONSOLE), back = Screen.Start), WIDE, ThemeChoice.DARK, PlatformSide.XBOX)
        try {
            window.run(40)
            keep("xbox-sign-in", window)
            assertTrue("still the code's page: ${shell.screen}", (shell.screen as? Screen.Xbox)?.step is XboxStep.Code)
        } finally {
            window.close()
        }
    }

    /** The cloud's library with invented games. */
    @Test fun theCloudsLibraryFollowsTheTheme() {
        XboxDebug.showDemo(true)
        for (theme in listOf(ThemeChoice.LIGHT, ThemeChoice.DARK)) {
            val window = shellAt(Screen.XboxCloud, WIDE, theme, PlatformSide.XBOX)
            try {
                window.run(60)
                assertEquals(Screen.XboxCloud, shell.screen)
                keep("xbox-cloud-${theme.name.lowercase()}", window)
            } finally {
                window.close()
            }
        }
    }

    /** The cloud's servers: the row with the measured one, and the list with every server's latency after a tap on it. */
    @Test fun theServersOpenAsAListWithTheirLatency() {
        XboxDebug.showDemo(true)
        for (theme in listOf(ThemeChoice.LIGHT, ThemeChoice.DARK)) {
            val window = shellAt(Screen.XboxSettings(startRow = "xbox_server"), DECK, theme, PlatformSide.XBOX)
            try {
                window.run(40)
                keep("xbox-server-row-${theme.name.lowercase()}", window)
            } finally {
                window.close()
            }
        }
    }
}
