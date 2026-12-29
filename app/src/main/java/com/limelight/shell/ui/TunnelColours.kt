package com.limelight.shell.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * What the launch tunnel is painted with, by role; a side gives its own ([com.limelight.shell.side.PlatformSide.tunnelColours]), the PCs'
 * comes from the player's palette ([of]). The scenes and their particles take the [shades]; the calm scene of reduced motion and the
 * renderer before Android 13 take [ground] to [calm].
 */
@Immutable
class TunnelColours(
    /** Behind everything. */
    val ground: Color,
    /** The moon and every other pulse of the renderer before Android 13. */
    val body: Color,
    /** Its other pulses. */
    val accent: Color,
    /** The one soft light of the calm scene (reduced motion). */
    val calm: Color,
    val shades: Shades,
    /** What the scenes' light is multiplied by: a darker blue or green needs a little more of it to be as bright. */
    val gain: Float = 1f,
    /** The share of the finest particles that are glints. */
    val glints: Float = .24f,
) {
    /**
     * The colours of the scenes: [deep] the dark of the walls, [main], [accent] and [third] of what shines, and nearly [white]. [glint]: a
     * role of its own for a rare flash or one thin line; it covers what lies under it, so gold over blue never turns green.
     */
    @Immutable
    class Shades(val deep: Color, val main: Color, val accent: Color, val third: Color, val white: Color, val glint: Color = accent)

    companion object {
        /** The theme's; [shades] from the player's palette where a side has none of its own. */
        fun of(colors: DelosColors, shades: Shades = shades(colors), gain: Float = 1f, glints: Float = .24f) =
            TunnelColours(ground = colors.bg, body = colors.accent2, accent = colors.accent, calm = colors.accent3, shades = shades, gain = gain, glints = glints)

        /** From the hues of the player's palette; with DELOS's own they are the prototype's colours. */
        private fun shades(colors: DelosColors) = Shades(deep = hsl(colors.baseHue, 62f, 24f), main = hsl(colors.accent2Hue, 85f, 58f), accent = hsl(colors.accentHue, 95f, 60f),
            third = hsl(colors.accent3Hue, 80f, 62f), white = Color(.93f, .97f, 1f))
    }
}
