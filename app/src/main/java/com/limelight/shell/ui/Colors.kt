package com.limelight.shell.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.Palette

/**
 * Color tokens of the new UI. Same formulas as applyTheme() in the prototype: everything is derived
 * from four hues (the background and the main, secondary and accent colors); Material You supplies the
 * wallpaper's main and tertiary hues.
 */
@Immutable
data class DelosColors(
    val dark: Boolean,
    val materialYou: Boolean,
    val baseHue: Float,
    val accentHue: Float,
    val accent2Hue: Float,
    val accent3Hue: Float,
    val bg: Color,
    val bg2: Color,
    val surface: Color,
    val surface2: Color,
    val surface3: Color,
    val line: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    val accent: Color,
    val accent2: Color,
    /** The palette's third color: small highlights (labels, progress) and the animated backgrounds. */
    val accent3: Color,
    val onAccent: Color,
    val glow: Color,
    val scrim: Color,
    /** The saturation of the backgrounds (the palette's), percent: what [inPalette] scales by. */
    val baseSat: Float = Palette.DELOS.baseSat,
)

/**
 * A fixed [navy] of the prototypes (a card, a glass tint: drawn in the DELOS palette) in this palette: turned by as much as the palette's
 * background is turned from DELOS's and as saturated, as light as before; the DELOS palette keeps the navy itself. Every dark surface
 * with a colour of its own takes it (owner, 2026-12-24: the facts card stayed blue in Seafoam).
 */
fun DelosColors.inPalette(navy: Color): Color {
    if (baseHue == Palette.DELOS.base && baseSat == Palette.DELOS.baseSat) return navy
    val high = maxOf(navy.red, navy.green, navy.blue)
    val low = minOf(navy.red, navy.green, navy.blue)
    val spread = high - low
    val light = (high + low) / 2f
    if (spread == 0f) return navy
    val hue = 60f * when (high) {
        navy.red -> (navy.green - navy.blue) / spread
        navy.green -> 2f + (navy.blue - navy.red) / spread
        else -> 4f + (navy.red - navy.green) / spread
    }
    val sat = spread / (1f - kotlin.math.abs(2f * light - 1f))
    return hsl(hue + baseHue - Palette.DELOS.base, sat * 100f * baseSat / Palette.DELOS.baseSat, light * 100f, navy.alpha)
}

/**
 * Visual weights of the three colors on a screen (a guide, not a formula): the main color [DelosColors.accent] about
 * 60 % (focus, on states, primary actions, selection), the secondary [DelosColors.accent2] about 35 % (icons, arrows,
 * gradient ends, section kickers, progress, hints) and the accent [DelosColors.accent3] about 15 % (state pills and
 * dots, ends of bars, check badges, thin rings, labels). docs/GUI.md lists where each is used.
 */

/** What sits on a [DelosColors.accent3] fill: dark on the light colors of the dark theme, white on the darker ones of the light theme. */
val DelosColors.onAccent3: Color get() = if (dark) onAccent else Color.White

/** A thin ring around panels and pills ([DelosColors.accent3], faint). */
val DelosColors.accent3Line: Color get() = accent3.copy(alpha = .34f)

/** The faint fill of a group inside a card ([InsetGroup]): white at 4.5 % on the dark theme, the text colour at 4.5 % on the light one. */
val DelosColors.insetFill: Color get() = (if (dark) Color.White else text).copy(alpha = .045f)

/** The accent3 for small icons on a dark overlay (a cover's badge), whatever the theme: always the dark theme's light shade. */
val DelosColors.accent3OnDark: Color get() = hsl(accent3Hue, 85f, 68f)

/**
 * The three state colours of status text and glyphs: fine, a warning, a problem. Fixed in every palette and theme (the approved
 * trio A of the prototypes' status-colors.css); they stay readable on dark glass over any picture. Everything that colours a
 * state uses these, so no second warning colour appears.
 */
object StatusColors {
    val ok = Color(0xFF9FEBBD)
    val warn = Color(0xFFFFD08A)
    val bad = Color(0xFFFFCDD4)

    /**
     * A setting that is risky to turn on ("Ignore benchmark limits"): the strong red-orange of its row's tint and ring (owner,
     * 2026-12-14: "clearly bad", like a custom game setting's violet but red). A row's frame only, never text.
     */
    val danger = Color(0xFFFF6A4D)
}

/** CSS-style hsl(): hue in degrees (any value), saturation and lightness in percent. */
fun hsl(h: Float, s: Float, l: Float, a: Float = 1f): Color =
    Color.hsl(((h % 360f) + 360f) % 360f, (s / 100f).coerceIn(0f, 1f), (l / 100f).coerceIn(0f, 1f), a.coerceIn(0f, 1f))

/** Shortest-path hue interpolation. */
fun lerpHue(a: Float, b: Float, k: Float): Float {
    val d = ((b - a + 540f) % 360f) - 180f
    return (a + d * k + 360f) % 360f
}

/** The system's (wallpaper) Material You hues on Android 12+: its main accent and its tertiary one. */
data class SystemHues(val accent: Float, val tertiary: Float)

/** Material You on a device without a wallpaper palette (Android 11 and older): Seafoam's main hue. */
private const val FALLBACK_SYSTEM_HUE = 150f

fun delosColors(appearance: Appearance, systemHue: SystemHues?): DelosColors {
    val my = appearance.materialYou
    val palette = appearance.palette
    var base = palette.base
    var acc = palette.accent
    var acc2 = palette.accent2
    var acc3 = palette.accent3
    if (my) {
        // Material You: only the system's (wallpaper) colors
        val h = systemHue?.accent ?: FALLBACK_SYSTEM_HUE
        base = h; acc = h; acc2 = (h + 52f) % 360f
        acc3 = systemHue?.tertiary ?: (h + 150f) % 360f
    }
    val soft = !my && palette.soft
    return if (appearance.dark) {
        val sat = if (my) 30f else palette.baseSat
        // Surfaces and text keep a floor/ceiling so the muted palettes (Glacier, Twilight) stay almost neutral
        val surf = { drop: Float -> if (my) sat - drop else maxOf(2f, sat - drop) }
        val txt = { cap: Float -> if (my) cap else minOf(cap, sat) }
        DelosColors(
            dark = true, materialYou = my, baseSat = sat, baseHue = base, accentHue = acc, accent2Hue = acc2, accent3Hue = acc3,
            bg = hsl(base, sat, 7f), bg2 = hsl(base, sat - 4f, 11f),
            surface = hsl(base, surf(10f), 14f, .72f), surface2 = hsl(base, surf(12f), 19f, .84f), surface3 = hsl(base, surf(14f), 23f, .94f),
            line = hsl(base, 35f, 70f, .14f), text = hsl(base, txt(30f), 96f), text2 = hsl(base, txt(16f), 76f), text3 = hsl(base, txt(12f), 58f),
            accent = if (my) hsl(acc, 78f, 72f) else if (soft) hsl(acc, 70f, 70f) else hsl(acc, 95f, 62f),
            accent2 = if (my) hsl(acc2, 70f, 66f) else if (soft) hsl(acc2, 62f, 68f) else hsl(acc2, 85f, 62f),
            accent3 = if (my) hsl(acc3, 70f, 70f) else if (soft) hsl(acc3, 60f, 72f) else hsl(acc3, 85f, 68f),
            onAccent = hsl(acc, 55f, 12f),
            glow = if (my) hsl(acc, 80f, 60f, .42f) else hsl(acc, if (soft) 70f else 95f, 58f, .45f),
            scrim = hsl(base, 50f, 3f, .62f),
        )
    } else {
        val sat = if (my) 45f else palette.baseSat + 2f
        DelosColors(
            dark = false, materialYou = my, baseSat = if (my) 30f else palette.baseSat, baseHue = base, accentHue = acc, accent2Hue = acc2, accent3Hue = acc3,
            bg = hsl(base, sat, 95f), bg2 = hsl(base, if (my) sat - 6f else palette.baseSat - 4f, 90f),
            surface = hsl(base, 60f, 99f, .74f), surface2 = hsl(base, 50f, 99f, .9f), surface3 = hsl(base, 40f, 98f, .97f),
            line = hsl(base, 30f, 30f, .13f), text = hsl(base, 40f, 12f), text2 = hsl(base, 18f, 32f), text3 = hsl(base, 12f, 46f),
            accent = if (my) hsl(acc, 58f, 40f) else if (soft) hsl(acc - 6f, 65f, 46f) else hsl(acc - 6f, 92f, 52f),
            accent2 = if (my || soft) hsl(acc2, 55f, 40f) else hsl(acc2, 80f, 40f),
            accent3 = if (my) hsl(acc3, 55f, 42f) else if (soft) hsl(acc3, 50f, 44f) else hsl(acc3, 75f, 44f),
            onAccent = if (my) Color.White else hsl(acc, 60f, 12f),
            glow = hsl(acc, 85f, 50f, .34f),
            scrim = hsl(base, 30f, 20f, .35f),
        )
    }
}

val LocalDelosColors = staticCompositionLocalOf<DelosColors> { error("DelosColors not provided") }

/**
 * Cross-fades every token when the theme changes (the prototype's 0.6 s color transition); [animate] false switches at once.
 * The palette is a static composition local, so every frame of a cross-fade recomposes the whole interface.
 */
@Composable
fun animateDelosColors(target: DelosColors, animate: Boolean = true): DelosColors {
    @Composable
    fun anim(c: Color) = animateColorAsState(c, if (animate) tween(600) else snap(), label = "theme").value
    return target.copy(
        bg = anim(target.bg), bg2 = anim(target.bg2), surface = anim(target.surface), surface2 = anim(target.surface2),
        surface3 = anim(target.surface3), line = anim(target.line), text = anim(target.text), text2 = anim(target.text2),
        text3 = anim(target.text3), accent = anim(target.accent), accent2 = anim(target.accent2), accent3 = anim(target.accent3),
        onAccent = anim(target.onAccent), glow = anim(target.glow), scrim = anim(target.scrim),
    )
}
