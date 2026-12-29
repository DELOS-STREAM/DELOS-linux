package com.limelight.shell.ps

import androidx.compose.ui.graphics.Color
import com.limelight.shell.ui.hsl

/**
 * "Závoj", the PlayStation side's background in the light theme (owner, 2026-12-27; prototype `ps-light-proto`, background B): the dark side's
 * picture on a pale ground. The gradient, the two wandering glows and the two lines stand and move exactly as [PlayStationBackground] has
 * them, but light is mixed in instead of added, and each line is the white edge of a soft blue sheet that falls away under it. The light
 * dust ([PsDust]) goes over it.
 *
 * It is laid out in the backgrounds' 960 × 540 units; the widths of the lines are measured in pixels, so their edges are as sharp on every
 * screen. It answers to nothing on the screen: no focus, text or press changes it.
 */
internal object PsVeil {
    /** How strong the two glows, a line and the soft shade along it are. */
    const val GLOW_BLUE = .4f
    const val GLOW_CYAN = .36f
    val LINE = floatArrayOf(.5f, .95f)
    const val SHADE = .1f

    /** The sheet under a line: its strength at the line and how far it reaches, in units. */
    const val SHEET = .54f
    const val SHEET_REACH = 64f

    /** The white upper edge: its strength and half its width, in units; the shade's spread and half the line's width. */
    const val EDGE = .95f
    const val EDGE_HALF = 1.6f
    const val SHADE_SPREAD = 9f
    val LINE_HALF = floatArrayOf(.7f, 1.05f)

    /** The lines come in over this share of the half width from the screen's sides. */
    const val ENDS = .55f

    val top = hsl(208f, 100f, 98.5f)
    val bottom = hsl(213f, 80f, 92f)
    val glowBlue = hsl(212f, 96f, 80f)
    val glowCyan = hsl(195f, 88f, 82f)
    /** The first line and its sheet are blue, the second gold and stronger. */
    val line = arrayOf(hsl(210f, 100f, 46f), Color(.74f, .53f, .10f))
    val sheet = arrayOf(hsl(212f, 94f, 72f), Color(1f, .87f, .6f))

    /** What does not change from frame to frame: the uniforms by name. */
    val SHAPE: Map<String, FloatArray> = mapOf(
        "cTop" to rgb(top), "cBottom" to rgb(bottom), "cGlowBlue" to rgb(glowBlue), "cGlowCyan" to rgb(glowCyan),
        "cLine0" to rgb(line[0]), "cLine1" to rgb(line[1]), "cSheet0" to rgb(sheet[0]), "cSheet1" to rgb(sheet[1]),
        "uLook" to floatArrayOf(GLOW_BLUE, GLOW_CYAN, SHADE),
        "uSheet" to floatArrayOf(SHEET, SHEET_REACH, EDGE, ENDS),
        "uWidth" to floatArrayOf(EDGE_HALF, SHADE_SPREAD),
        "uLine0" to floatArrayOf(LINE[0], LINE_HALF[0]), "uLine1" to floatArrayOf(LINE[1], LINE_HALF[1]),
    )

    private fun rgb(color: Color) = floatArrayOf(color.red, color.green, color.blue)

    /** The program (AGSL on Android 13+, SkSL on the desktop), drawn on a canvas in units; `unit` is a unit's size in pixels. */
    const val PROGRAM = """
uniform float2 size;
uniform float unit;
uniform float time;
uniform float3 cTop; uniform float3 cBottom; uniform float3 cGlowBlue; uniform float3 cGlowCyan;
uniform float3 cLine0; uniform float3 cLine1; uniform float3 cSheet0; uniform float3 cSheet1;
uniform float3 uLook; uniform float4 uSheet; uniform float2 uWidth; uniform float2 uLine0; uniform float2 uLine1;

float curve(float x, float i) {
    float sp = 0.16 + i * 0.07;
    return size.y * (0.58 + i * 0.16) + sin(x * 0.0052 + time * sp + i * 2.1) * 52.0 + sin(x * 0.011 - time * sp * 1.4) * 16.0;
}
float slope(float x, float i) {
    float sp = 0.16 + i * 0.07;
    return cos(x * 0.0052 + time * sp + i * 2.1) * 52.0 * 0.0052 + cos(x * 0.011 - time * sp * 1.4) * 16.0 * 0.011;
}
float3 veil(float3 c, float2 p, float i, float3 ink, float3 sheet, float2 line, float fade) {
    float g = slope(p.x, i);
    // Pixels from the line, positive under it
    float s = (p.y - curve(p.x, i)) / sqrt(1.0 + g * g) * unit;
    float d = abs(s);
    float under = s > 0.0 ? exp(-s / (uSheet.y * unit)) : 0.0;
    c = mix(c, sheet, under * smoothstep(-0.8, 0.8, s) * uSheet.x * fade);
    float w = uWidth.y * unit;
    c = mix(c, ink, exp(-d * d / (2.0 * w * w)) * uLook.z * fade);
    c = mix(c, float3(1.0), clamp(uWidth.x * unit - abs(s + uWidth.x * unit) + 0.5, 0.0, 1.0) * uSheet.z * fade);
    return mix(c, ink, clamp(line.y * unit - d + 0.5, 0.0, 1.0) * line.x * fade);
}
half4 main(float2 p) {
    float3 c = mix(cTop, cBottom, p.y / size.y);
    float a = max(0.0, 1.0 - length(p - size * float2(0.62 + 0.14 * sin(time * 0.07), 0.42 + 0.12 * cos(time * 0.05))) / (size.x * 0.55));
    float b = max(0.0, 1.0 - length(p - size * float2(0.22 + 0.1 * cos(time * 0.06), 0.8 + 0.08 * sin(time * 0.08))) / (size.x * 0.42));
    c = mix(c, cGlowBlue, a * a * (3.0 - 2.0 * a) * uLook.x);
    c = mix(c, cGlowCyan, b * b * (3.0 - 2.0 * b) * uLook.y);
    float fade = smoothstep(0.0, uSheet.w, 1.0 - abs(p.x / size.x * 2.0 - 1.0));
    c = veil(c, p, 0.0, cLine0, cSheet0, uLine0, fade);
    c = veil(c, p, 1.0, cLine1, cSheet1, uLine1, fade);
    // The pale gradients would show their steps without it
    float grain = fract(sin(dot(p * unit, float2(12.9898, 78.233))) * 43758.5453) - 0.5;
    return half4(half3(clamp(c + grain / 255.0, 0.0, 1.0)), 1.0);
}"""
}
