package com.limelight.shell.xbox

import androidx.compose.ui.graphics.Color
import com.limelight.shell.ui.DelosColors
import com.limelight.shell.ui.TunnelColours
import com.limelight.shell.ui.hsl
import com.limelight.shell.ui.legible

/** The launch tunnel in the greens of the side's wave ([XboxWave]) and its white lines (owner, 2026-12-28; prototype `build/loader-proto`). */
internal val XBOX_TUNNEL = TunnelColours(
    ground = Color(0xFF050805), deep = Color(0xFF4F9A12), body = Color(0xFF1C9A1C), accent = Color(0xFF8CC00A), line = Color.White, deepGain = .9f, lineGain = 1.5f,
    shades = TunnelColours.Shades(deep = Color(0xFF0A4F0A), main = Color(0xFF1A9A1A), accent = Color(0xFFA6DC12), third = Color(0xFF5DB015), white = Color(.95f, 1f, .88f)),
)

/**
 * The XBOX theme (owner, 2026-12-27; prototype `xbox-proto`), in the player's [dark] or light theme: XBOX green #107C10 fills with
 * white ink; the ring, the glow and progress are its highlight #9BF00B in the dark theme and the fill's own green in the light one. The surfaces are as clear as the other sides', for the glass.
 */
fun xboxColors(dark: Boolean): DelosColors = if (dark) DARK else LIGHT

private val GREEN = Color(0xFF107C10)

private val DARK = DelosColors(
    dark = true, materialYou = false, baseHue = 115f, accentHue = 82f, accent2Hue = 97f, accent3Hue = 82f, baseSat = 9f,
    bg = Color(0xFF050805), bg2 = Color(0xFF0B0F0B),
    surface = Color(0xFF1D221C).copy(alpha = .72f), surface2 = Color(0xFF262B25).copy(alpha = .84f), surface3 = hsl(115f, 8f, 20f, .94f),
    line = hsl(110f, 16f, 78f, .16f), text = Color(0xFFF5F8F4), text2 = Color(0xFFC6CDC4), text3 = Color(0xFF9AA398),
    accent = Color(0xFF9BF00B), accent2 = Color(0xFF5DC21E), accent3 = Color(0xFF9BF00B), onAccent = Color(0xFF0A1604),
    glow = Color(0xFF5DC21E).copy(alpha = .42f), scrim = Color(0xFF020402).copy(alpha = .68f),
    fill = GREEN, onFill = Color.White, progress = Color(0xFF9BF00B),
).legible()

private val LIGHT = DelosColors(
    dark = false, materialYou = false, baseHue = 110f, accentHue = 120f, accent2Hue = 120f, accent3Hue = 120f, baseSat = 14f,
    bg = Color(0xFFF3F6F1), bg2 = Color(0xFFE7ECE4),
    surface = Color(0xFFFAFCF9).copy(alpha = .74f), surface2 = Color(0xFFFDFEFC).copy(alpha = .9f), surface3 = hsl(110f, 24f, 99f, .97f),
    line = hsl(110f, 14f, 26f, .16f), text = Color(0xFF0D140C), text2 = Color(0xFF374135), text3 = Color(0xFF525C50),
    accent = GREEN, accent2 = Color(0xFF0E700E), accent3 = Color(0xFF0A4F0A), onAccent = Color.White,
    glow = GREEN.copy(alpha = .28f), scrim = hsl(110f, 14f, 18f, .4f),
    fill = GREEN, onFill = Color.White, progress = GREEN,
).legible()
