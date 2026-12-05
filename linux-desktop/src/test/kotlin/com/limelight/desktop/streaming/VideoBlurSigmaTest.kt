// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The menu's blur in the HDR stream window (DELOS-linux#7): the presenter's Gaussian has the standard deviation Skia blurs the DELOS
 * window's video layer with for the same Compose BlurEffect radius, so the picture behind the menu is as soft in both windows.
 */
class VideoBlurSigmaTest {
    @Test fun noBlurIsNoSigma() {
        assertEquals(0f, videoBlurSigma(0f))
        assertEquals(0f, videoBlurSigma(-3f))
    }

    @Test fun aRadiusIsSkiasSigmaForIt() {
        // The menu's full blur on a 1280 × 800 window: radius 50 × 800 / 1080 (StreamMenu.blurRadius)
        val radius = 50f * 800f / 1080f
        assertEquals(21.8833f, videoBlurSigma(radius), 1e-3f)
        // The backdrop's animation passes small radii on its way: a hair of blur stays a hair (the presenter draws below 0.75 as none)
        assertEquals(0.5577f, videoBlurSigma(0.1f), 1e-3f)
    }
}
