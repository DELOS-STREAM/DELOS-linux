// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import com.limelight.desktop.streaming.XboxStreams
import com.limelight.shell.Screen
import com.limelight.shell.XboxFakes
import com.limelight.shell.settings.ThemeChoice
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.xbox.XboxCloudPictures
import com.limelight.shell.xbox.XboxDebug
import com.limelight.shell.xbox.XboxDesktopStreams
import com.limelight.shell.xbox.XboxStep
import com.limelight.shell.xbox.XboxWant
import com.limelight.shell.xbox.XboxWorld
import com.limelight.xbox.XboxLibraryFake
import com.limelight.xbox.XboxTransports
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** The XBOX side of the real shell in both themes, with the invented consoles and games of Android's previews. */
class XboxShellTest : ShellSceneTest() {
    private val transport = XboxTransports.factory

    @Before fun install() {
        assumeTrue("the transport is Linux's", transport != null)
        XboxStreams.install(app)
        XboxDebug.demo = { XboxFakes("ready", walk = true) }
        XboxDebug.demoLibrary = { XboxLibraryFake(it, "ready") }
        XboxWorld.previewServers = XboxFakes.servers("all")
    }

    override fun close() {
        XboxDebug.showDemo(false)
        XboxCloudPictures.release()
        XboxDebug.on = false
        XboxDebug.demo = null
        XboxDebug.demoLibrary = null
        XboxWorld.preview = null
        XboxWorld.previewServers = null
        XboxDesktopStreams.launch = null
        XboxTransports.factory = transport
        super.close()
    }

    @Test fun theStartHasTheXboxSideWhereItsTransportLoads() {
        assertEquals(PlatformSide.XBOX, PlatformSide.shown.last())
        assertNull("the account, not the demo", XboxWorld.preview)
        assertNotNull(XboxDesktopStreams.launch)
        // A computer the library does not load on has no such side
        XboxTransports.factory = null
        XboxStreams.install(app)
        assertTrue(PlatformSide.XBOX !in PlatformSide.shown)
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
            val window = shellAt(Screen.XboxSettings("xbox_server"), DECK, theme, PlatformSide.XBOX)
            try {
                window.run(40)
                keep("xbox-server-row-${theme.name.lowercase()}", window)
                val closed = window.picture()
                // The first row of the page
                val row = androidx.compose.ui.geometry.Offset(DECK.width * .25f, DECK.height * .325f)
                window.pointer(androidx.compose.ui.input.pointer.PointerEventType.Press, row, true, androidx.compose.ui.input.pointer.PointerType.Touch)
                window.pointer(androidx.compose.ui.input.pointer.PointerEventType.Release, row, false, androidx.compose.ui.input.pointer.PointerType.Touch)
                window.run(30)
                keep("xbox-server-list-${theme.name.lowercase()}", window)
                assertTrue("the list lies over the page", changed(closed, window.picture()) > .1f)
            } finally {
                window.close()
            }
        }
    }

    /** The share of a grid's points that differ between two pictures of a window. */
    private fun changed(before: org.jetbrains.skia.Image, after: org.jetbrains.skia.Image): Float {
        val (a, b) = before.peekPixels()!! to after.peekPixels()!!
        val points = (0 until 40 * 25).map { before.width * (it % 40) / 40 to before.height * (it / 40) / 25 }
        return points.count { (x, y) -> a.getColor(x, y) != b.getColor(x, y) } / points.size.toFloat()
    }
}
