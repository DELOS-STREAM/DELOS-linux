// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * How long the HDR stream window stays clear while the window manager opens it (DELOS-linux#7): KWin's scale-in follows its
 * animation speed, other Wayland desktops get a fixed time, gamescope and X11 none.
 */
class HdrRevealTest {
    @Test fun kwinsOpeningFollowsItsAnimationSpeed() {
        assertEquals(300, HdrReveal.delayMs("wayland", "KDE", null) { null })
        assertEquals(500, HdrReveal.delayMs("wayland", "KDE", null) { 2f })
        assertEquals(0, HdrReveal.delayMs("wayland", "KDE", null) { 0f })
    }

    @Test fun otherDesktopsGetAFixedTimeAndGamescopeNone() {
        assertEquals(350, HdrReveal.delayMs("wayland", "GNOME", null) { null })
        assertEquals(0, HdrReveal.delayMs("x11", "gamescope", "gamescope-0") { null })
        assertEquals(0, HdrReveal.delayMs("x11", "KDE", null) { 1f })
    }
}
