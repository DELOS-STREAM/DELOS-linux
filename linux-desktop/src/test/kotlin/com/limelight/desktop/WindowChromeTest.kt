// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowChromeTest {
    @Test fun bigPictureAndGameModeForceFullscreen() {
        assertTrue(WindowChrome.forcedFullscreen(mapOf("SteamGamepadUI" to "1")))
        assertTrue(WindowChrome.forcedFullscreen(mapOf("SteamTenfoot" to "1")))
        assertTrue(WindowChrome.forcedFullscreen(mapOf("GAMESCOPE_WAYLAND_DISPLAY" to "gamescope-0")))
        assertTrue(WindowChrome.forcedFullscreen(mapOf("XDG_CURRENT_DESKTOP" to "gamescope")))
    }

    @Test fun aDesktopSessionOrDesktopSteamKeepsTheWindow() {
        assertFalse(WindowChrome.forcedFullscreen(mapOf("XDG_CURRENT_DESKTOP" to "KDE", "SteamEnv" to "1", "SteamGamepadUI" to "0")))
        assertFalse(WindowChrome.forcedFullscreen(emptyMap()))
    }

    @Test fun windowButtonsFollowTheSystem() {
        val mac = WindowChrome.readButtonLayout(emptyMap(), "Mac OS X")
        assertTrue(mac.atStart)
        assertEquals(WindowChrome.Button.CLOSE, mac.order.first())
        val kdeLeft = WindowChrome.readButtonLayout(mapOf("XDG_CURRENT_DESKTOP" to "KDE"), "Linux",
            kwinrc = "[org.kde.kdecoration2]\nButtonsOnLeft=XIA\nButtonsOnRight=\n")
        assertTrue(kdeLeft.atStart)
        assertEquals(listOf(WindowChrome.Button.CLOSE, WindowChrome.Button.MINIMIZE, WindowChrome.Button.FULLSCREEN), kdeLeft.order)
        val kdeDefault = WindowChrome.readButtonLayout(mapOf("XDG_CURRENT_DESKTOP" to "KDE"), "Linux", kwinrc = "")
        assertFalse(kdeDefault.atStart)
        assertEquals(WindowChrome.Button.CLOSE, kdeDefault.order.last())
        val gnomeLeft = WindowChrome.readButtonLayout(mapOf("XDG_CURRENT_DESKTOP" to "ubuntu:GNOME"), "Linux", gnomeLayout = "'close,minimize,maximize:'")
        assertTrue(gnomeLeft.atStart)
        val gnomeClose = WindowChrome.readButtonLayout(mapOf("XDG_CURRENT_DESKTOP" to "GNOME"), "Linux", gnomeLayout = "'appmenu:close'")
        assertFalse(gnomeClose.atStart)
        assertEquals(listOf(WindowChrome.Button.MINIMIZE, WindowChrome.Button.FULLSCREEN, WindowChrome.Button.CLOSE), gnomeClose.order)
        val xfce = WindowChrome.readButtonLayout(mapOf("XDG_CURRENT_DESKTOP" to "XFCE"), "Linux", gnomeLayout = "CHM|O")
        assertTrue(xfce.atStart)
    }
}
