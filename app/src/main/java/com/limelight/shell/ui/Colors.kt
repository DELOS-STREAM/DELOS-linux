package com.limelight.shell.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import com.limelight.shell.settings.Appearance
import com.limelight.shell.settings.Palette
import com.limelight.shell.side.PlatformSide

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
    /** What sits on an [accent] fill ([Legibility.inkOn]). */
    val onAccent: Color,
    val glow: Color,
    val scrim: Color,
    /** The saturation of the backgrounds (the palette's), percent: what [inPalette] scales by. */
    val baseSat: Float = Palette.DELOS.baseSat,
    /** [accent], [accent2] and [accent3] as the colour of a text or an icon on the theme's surfaces; the tokens themselves are fills and lines ([legible]). */
    val accentText: Color = accent,
    val accent2Text: Color = accent2,
    val accent3Text: Color = accent3,
    /** A mark (a tick, a switch's knob) on an [accent2] fill or on the gradient from [fill] to it ([Legibility.markOn]). */
    val onAccent2: Color = onAccent,
    /** What sits on an [accent3] fill ([Legibility.inkOn]). */
    val onAccent3: Color = onAccent,
    /**
     * The solid fill of what is selected, on or the main action (the selected tab, a primary button, a switch): [accent], except where the
     * theme rings and fills in two colours (XBOX).
     */
    val fill: Color = accent,
    /** What sits on a [fill] ([Legibility.inkOn]). */
    val onFill: Color = onAccent,
    /** The far end of a slider's fill, which begins in [fill]. */
    val progress: Color = accent2,
    /** A second text that stands on the background itself, where a moving picture needs more than [text2] ([OnBackdrop]); unspecified: [text2], [text3]. */
    val backdropText: Color = Color.Unspecified,
    /** The fine shadow of the letters there; transparent: none. */
    val backdropShadow: Color = Color.Transparent,
    /** The third text there; unspecified: [text3]. */
    val backdropText3: Color = backdropText,
    /** How far the texts there have the look of [backdropShadow]: 0 or 1, between them only while the theme changes. */
    val backdropStrength: Float = if (backdropShadow.alpha > 0f) 1f else 0f,
    /** The colours of states (online, fine, a warning, a problem) on this theme's own surfaces. */
    val status: StatusInks = StatusInks(),
    /** The edge of a control that is off, where its track is as light as the row under it; transparent: none. */
    val offEdge: Color = Color.Transparent,
    /** The rest of a slider's track. */
    val track: Color = surface3,
    /** The soft shadow under a small glass element at rest ([restShadow]), where the ground is as light as the glass; transparent: none. */
    val restShadow: Color = Color.Transparent,
    /** The hairline just outside live glass, at its left and right ([glassHalo]). */
    val halo: Color = if (dark) GLASS_HALO else GLASS_HALO_LIGHT,
)

/**
 * The state colours a theme draws on its own surfaces: a device that is [online], a check's result ([ok], [warn], [bad]) and the ranges of a
 * slider past the safe one ([high], [over]). The defaults are every theme's but the PlayStation side's light one, whose ground is too pale for them.
 */
@Immutable
data class StatusInks(
    val online: Color = OnlineGreen,
    val ok: Color = StatusColors.ok,
    val warn: Color = StatusColors.warn,
    val bad: Color = StatusColors.bad,
    val high: Color = WarnOrange,
    val over: Color = LowRed,
)

/**
 * These colours with every text token readable ([Legibility.MIN_CONTRAST]) on every surface of the theme ([surface] to [surface3] over
 * [bg], [bg] and [bg2]): [text2], [text3] and the accents as text are lifted, lighter in a dark theme and darker in a light one, just as
 * far as they need, and what sits on the accent fills is the ink that reads there. A token that already passes keeps its colour.
 */
fun DelosColors.legible(): DelosColors =
    copy(
        onAccent = Legibility.inkOn(accent, onAccent, accentHue), onAccent2 = Legibility.markOn(listOf(fill, accent2), onAccent2, accentHue),
        onAccent3 = Legibility.inkOn(accent3, onAccent3, accentHue), onFill = Legibility.inkOn(fill, onFill, accentHue),
    ).readableOn(listOf(bg, bg2, surface.compositeOver(bg), surface2.compositeOver(bg), surface3.compositeOver(bg)))

/** These colours for text that stands on nothing but the [scrim] over the app's background (the stream result), readable there too ([legible]). */
fun DelosColors.onScrim(): DelosColors = readableOn(listOf(scrim.compositeOver(bg), scrim.compositeOver(bg2)))

/** These colours with the greys and the accent as text moved towards [text] as far as they need to read over a picture of [luminance] ([Legibility.toward]). */
fun DelosColors.overBackground(luminance: Float): DelosColors {
    fun Color.over() = Legibility.toward(this, text, luminance)
    return copy(text2 = text2.over(), text3 = text3.over(), accentText = accentText.over())
}

/** The text tokens lifted until they read on each of [surfaces]; the one nearest to the text decides: a dark theme's lightest, a light theme's darkest. */
internal fun DelosColors.readableOn(surfaces: List<Color>): DelosColors {
    val hardest = surfaces.map { it.luminance() }.let { if (dark) it.max() else it.min() }
    fun Color.lifted() = Legibility.lifted(this, hardest, lighter = dark)
    return copy(
        text2 = text2.lifted(), text3 = text3.lifted(),
        accentText = accentText.lifted(), accent2Text = accent2Text.lifted(), accent3Text = accent3Text.lifted(),
        backdropText3 = if (backdropText3.isSpecified) backdropText3.lifted() else backdropText3,
    )
}

/**
 * A fixed [navy] of the prototypes (a card, a glass tint: drawn in the DELOS palette) in this palette: turned by as much as the palette's
 * background is turned from DELOS's and as saturated, as light as before; the DELOS palette keeps the navy itself. Every dark surface
 * with a colour of its own takes it (owner, 2026-12-24: the facts card stayed blue in Seafoam).
 */
fun DelosColors.inPalette(navy: Color): Color {
    if (baseHue == Palette.DELOS.base && baseSat == Palette.DELOS.baseSat) return navy
    val (hue, sat, light) = navy.hsl()
    if (sat == 0f) return navy
    return hsl(hue + baseHue - Palette.DELOS.base, sat * baseSat / Palette.DELOS.baseSat, light, navy.alpha)
}

/** The hue in degrees and the saturation and lightness in percent of this color: what [hsl] makes it from. */
internal fun Color.hsl(): Triple<Float, Float, Float> {
    val high = maxOf(red, green, blue)
    val low = minOf(red, green, blue)
    val spread = high - low
    val light = (high + low) / 2f
    if (spread == 0f) return Triple(0f, 0f, light * 100f)
    val hue = 60f * when (high) {
        red -> (green - blue) / spread
        green -> 2f + (blue - red) / spread
        else -> 4f + (red - green) / spread
    }
    return Triple(hue, spread / (1f - kotlin.math.abs(2f * light - 1f)) * 100f, light * 100f)
}

/**
 * Visual weights of the three colors on a screen (a guide, not a formula): the main color [DelosColors.accent] about
 * 60 % (focus, on states, primary actions, selection), the secondary [DelosColors.accent2] about 35 % (icons, arrows,
 * gradient ends, section kickers, progress, hints) and the accent [DelosColors.accent3] about 15 % (state pills and
 * dots, ends of bars, check badges, thin rings, labels). docs/GUI.md lists where each is used. A text or an icon takes the
 * accent's text token ([DelosColors.accentText] and its siblings), a fill or a line the accent itself.
 */

/** A thin ring around panels and pills ([DelosColors.accent3], faint). */
val DelosColors.accent3Line: Color get() = accent3.copy(alpha = .34f)

/** The faint fill of a group inside a card ([InsetGroup]): white at 4.5 % on the dark theme, the text colour at 4.5 % on the light one. */
val DelosColors.insetFill: Color get() = (if (dark) Color.White else text).copy(alpha = .045f)

/** The accent3 for small icons on a dark overlay (a cover's badge), whatever the theme: always the dark theme's light shade. */
val DelosColors.accent3OnDark: Color get() = hsl(accent3Hue, 85f, 68f)

/**
 * The three state colours of status text and glyphs: fine, a warning, a problem (the approved trio A of the prototypes'
 * status-colors.css); they stay readable on dark glass over any picture. The app's own screens take them from the theme
 * ([DelosColors.status]), what lies over the video from here, so no second warning colour appears.
 */
object StatusColors {
    val ok = Color(0xFF9FEBBD)
    val warn = Color(0xFFFFD08A)
    val bad = Color(0xFFFFCDD4)

    /** [warn] as a text on a theme's own background: a dark amber in a light theme. */
    fun warnText(dark: Boolean): Color = if (dark) warn else Color(0xFF8A5200)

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
        ).legible()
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
            onAccent = if (my) Color.White else hsl(acc, 60f, 12f), onAccent3 = Color.White,
            glow = hsl(acc, 85f, 50f, .34f),
            scrim = hsl(base, 30f, 20f, .35f),
        ).legible()
    }
}

/**
 * The colours of everything drawn over the stream's video (the stream menu, the statistics, toasts, hints, the volume dial, the on-screen
 * keyboard and controls): always the dark variant of the player's palette, whatever the theme. The video is a picture, not a surface of
 * the app, so what lies on it cannot follow the app's light theme: dark text on it was lost over any picture (a player, 2026-12-24).
 * A console's stream wears its [side]'s theme. The one place that decides it: every host of such a layer takes its colours here.
 */
fun overVideoColors(appearance: Appearance, systemHue: SystemHues?, side: PlatformSide = PlatformSide.PC): DelosColors =
    side.videoColors(appearance, systemHue)

/** These dark colours with text that also reads on [OVER_VIDEO_PLATE] of the background over a white picture ([legible]). */
fun DelosColors.overVideo(): DelosColors = readableOn(listOf(bg.copy(alpha = OVER_VIDEO_PLATE).compositeOver(Color.White)))

/**
 * How much of the picture the dark behind a text over the video covers at least: the statistics' plates, and the stream menu's gradient
 * under the tiles' labels. Over a white picture less left the smaller text without contrast.
 */
const val OVER_VIDEO_PLATE = .72f

val LocalDelosColors = staticCompositionLocalOf<DelosColors> { error("DelosColors not provided") }

/**
 * Cross-fades every token when the theme changes (the prototype's 0.6 s color transition); [animate] false switches at once, in the frame
 * that draws [target] first.
 * The palette is a static composition local, so every frame of a cross-fade recomposes the whole interface.
 */
@Composable
fun animateDelosColors(target: DelosColors, animate: Boolean = true): DelosColors {
    @Composable
    fun anim(c: Color): Color {
        val shown = animateColorAsState(c, if (animate) tween(THEME_FADE) else snap(), label = "theme")
        return if (animate) shown.value else c
    }
    val strength = animateFloatAsState(target.backdropStrength, if (animate) tween(THEME_FADE) else snap(), label = "backdropStrength")
    val text3 = anim(target.text3)
    // A side whose light theme alone has a third text of its own on the background gets there from the plain one and back
    val backdropText3 = anim(if (target.backdropText3.isSpecified) target.backdropText3 else target.text3)
    return target.copy(
        bg = anim(target.bg), bg2 = anim(target.bg2), surface = anim(target.surface), surface2 = anim(target.surface2),
        surface3 = anim(target.surface3), line = anim(target.line), text = anim(target.text), text2 = anim(target.text2),
        text3 = text3, accent = anim(target.accent), accent2 = anim(target.accent2), accent3 = anim(target.accent3),
        onAccent = anim(target.onAccent), glow = anim(target.glow), scrim = anim(target.scrim),
        accentText = anim(target.accentText), accent2Text = anim(target.accent2Text), accent3Text = anim(target.accent3Text),
        onAccent2 = anim(target.onAccent2), onAccent3 = anim(target.onAccent3),
        fill = anim(target.fill), onFill = anim(target.onFill), progress = anim(target.progress), halo = anim(target.halo),
        // [backdropText] belongs to a side and changes with it at once
        backdropShadow = anim(target.backdropShadow), offEdge = anim(target.offEdge), track = anim(target.track), restShadow = anim(target.restShadow),
        backdropText3 = if (target.backdropText3.isSpecified || backdropText3 != text3) backdropText3 else Color.Unspecified,
        backdropStrength = if (animate) strength.value else target.backdropStrength,
        status = StatusInks(
            anim(target.status.online), anim(target.status.ok), anim(target.status.warn), anim(target.status.bad), anim(target.status.high), anim(target.status.over),
        ),
    )
}

/** How long the colours (and a side's own background) take from one theme to the other, milliseconds. */
internal const val THEME_FADE = 600
