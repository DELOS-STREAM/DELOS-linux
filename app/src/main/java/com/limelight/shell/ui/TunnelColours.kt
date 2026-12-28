package com.limelight.shell.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * What the launch tunnel is painted with, by role; a side gives its own ([com.limelight.shell.side.PlatformSide.tunnelColours]), the PCs'
 * comes from the player's palette ([of]). The classic tunnel takes [ground] to [line], each multiplied by its gain (light adds up in a
 * tunnel), the other scenes and the dust take the [shades]. The calm scene of reduced motion and the renderer before Android 13 take the
 * same colours.
 */
@Immutable
class TunnelColours(
    /** Behind everything, and what the clouds and the throat sink into. */
    val ground: Color,
    /** The walls' one tint, the glow of the throat, the clouds' lit rims. */
    val deep: Color,
    /** The walls' other tint, the ribs and a third of the streaks. */
    val body: Color,
    /** The travelling bands' lit edge and the rarest streaks. */
    val accent: Color,
    val shades: Shades,
    /** Another third of the streaks; the [body]'s where the side has no line of its own. */
    val line: Color = body,
    /** The one soft light of the calm scene (reduced motion). */
    val calm: Color = deep,
    deepGain: Float = HyperspaceConfig.ACCENT3_GAIN,
    bodyGain: Float = HyperspaceConfig.ACCENT2_GAIN,
    accentGain: Float = HyperspaceConfig.ACCENT_GAIN,
    lineGain: Float = bodyGain,
) {
    /** The five colours of the scenes: [deep] the dark of the walls, [main], [accent] and [third] of what shines, and nearly [white]. */
    @Immutable
    class Shades(val deep: Color, val main: Color, val accent: Color, val third: Color, val white: Color)

    internal val deepLight = deep.times(deepGain)
    internal val bodyLight = body.times(bodyGain)
    internal val accentLight = accent.times(accentGain)
    internal val lineLight = line.times(lineGain)

    private fun Color.times(gain: Float) = floatArrayOf(red * gain, green * gain, blue * gain)

    companion object {
        /** The theme's: the main and the second accent lead, the third stays a hint. */
        fun of(colors: DelosColors, shades: Shades = shades(colors)) =
            TunnelColours(ground = colors.bg, deep = colors.accent3, body = colors.accent2, accent = colors.accent, shades = shades)

        /** From the hues of the player's palette; with DELOS's own they are the prototype's colours. */
        private fun shades(colors: DelosColors) = Shades(deep = hsl(colors.baseHue, 62f, 24f), main = hsl(colors.accent2Hue, 85f, 58f), accent = hsl(colors.accentHue, 95f, 60f),
            third = hsl(colors.accent3Hue, 80f, 62f), white = Color(.93f, .97f, 1f))
    }
}
