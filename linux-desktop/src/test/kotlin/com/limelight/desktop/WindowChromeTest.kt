// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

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
}
