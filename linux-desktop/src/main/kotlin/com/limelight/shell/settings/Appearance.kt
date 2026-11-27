// SPDX-License-Identifier: GPL-3.0-or-later
// Port of shell/settings/AppearanceStore.kt (DELOS 1.3.3): Android resource labels and storage removed.
package com.limelight.shell.settings


enum class BackgroundKind {
    AURORA,
    TIDE,
    SILK,
    CONTOUR,
    // Shaders, Android 13 and later (Aurora below)
    NEBULA,
    PLASMA,
    LAVA,
    CAUSTICS,
    BOKEH,
    ORBIT,
    STILL;

}

/**
 * Color palettes used while Material You is off (with it on, the system's wallpaper colors are used):
 * the background's hue ([base]) and saturation ([baseSat]: the background is dark and muted, never the main
 * color) and the three colors, main ([accent]: buttons, focus, selection), secondary ([accent2]: rings,
 * pulses, gradients) and accent ([accent3]: small highlights and a third light in the animated backgrounds).
 * [soft] palettes use pastel accents (lower saturation, lighter) instead of the vivid ones. Names that no
 * longer exist fall back to Delos when read from storage.
 */
enum class Palette(
    val base: Float,
    val baseSat: Float,
    val accent: Float,
    val accent2: Float,
    val accent3: Float,
    val soft: Boolean = false,
) {
    DELOS(222f, 38f, 40f, 190f, 335f),
    EMBER(195f, 28f, 12f, 40f, 330f),
    ROSE(285f, 30f, 345f, 15f, 205f),
    ORCHID(258f, 36f, 305f, 270f, 48f),
    DUSK(232f, 12f, 268f, 205f, 330f, soft = true),
    IRIS(25f, 22f, 232f, 190f, 40f),
    GRAPHITE(220f, 7f, 205f, 175f, 45f, soft = true),
    MINT(190f, 22f, 150f, 190f, 330f, soft = true);

}

/** How the status bar shows the time. */
enum class ClockFormat {
    SYSTEM, H12, H24;

}

/**
 * Settings → Appearance of the native UI (docs/GUI.md). The defaults are the first-run look the owner chose on 2026-11-16: Delos palette,
 * dark theme, Contour background, game colors and game backgrounds on (blur 5, opacity 80 %), interface scale 100 %.
 */
data class Appearance(
    val dark: Boolean = true,
    /** The system's wallpaper colors; off, [palette] applies. */
    val materialYou: Boolean = false,
    val palette: Palette = Palette.DELOS,
    val clock: ClockFormat = ClockFormat.SYSTEM,
    /** The animated background takes on the main color of the focused game's background image (palettes only). */
    val matchGameColors: Boolean = true,
    val background: BackgroundKind = BackgroundKind.CONTOUR,
    val heroBackground: Boolean = true,
    /** Game background blur in stage pixels (0–40). */
    val heroBlur: Int = 5,
    /** Game background opacity in percent. */
    val heroOpacity: Int = 80,
    /** Interface scale in percent (100–130). */
    val uiScale: Int = 100,
    val reducedMotion: Boolean = false,
    val sounds: Boolean = true,
    val haptics: Boolean = true,
)
