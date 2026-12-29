package com.limelight.shell.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow

/**
 * Where the launch tunnel steps back behind the information: the block's middle and half its size, in heights of the screen from the
 * screen's middle. The tunnel makes room, never the text: it is darkened there as a whole, so its lines and colours stay, down to the light
 * at which even its white leaves the dimmest line [CONTRAST] : 1 ([ceiling]); a particle keeps [DUST] of its light. Measured
 * (`TunnelTextInstrumentation`).
 *
 * The place has no shape to see ([behind]): whole under the lines, nothing at its bounds, eased in and out between them without a bend. It is one
 * fall up and down times one to the sides, so its border rounds off by itself and every column of the picture has the whole height of the fall.
 * Over the hole, the tunnel's heart, the fall upwards is short: it begins within the title, whose large white needs less of it. From there to
 * the text's ends it grows long, or the bright walls beside the title would end in a level line.
 */
@Immutable
internal data class TunnelText(val x: Float, val y: Float, val halfWidth: Float, val halfHeight: Float) {
    /** [share] of the way to [target]. */
    fun towards(target: TunnelText, share: Float) = TunnelText(x + (target.x - x) * share, y + (target.y - y) * share,
        halfWidth + (target.halfWidth - halfWidth) * share, halfHeight + (target.halfHeight - halfHeight) * share)

    /** How far the tunnel steps back at ([px], [py]), 1 under the lines and exactly 0 from its bounds on: the shaders' `textShade`, for tests. */
    fun behind(px: Float, py: Float): Float {
        val aside = abs(px - x)
        val up = y - py
        val ends = ((aside - HOLE) / (halfWidth - HOLE)).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
        val from = halfHeight * TOP * (1f - ends * ENDS_LOWER)
        val fall = if (up > 0f) (up - from) / (halfHeight + REACH_TOP + ends * ENDS_HIGHER - from) else (-up - halfHeight) / REACH_BOTTOM
        fun ease(t: Float) = 1f - HyperspaceTimeline.smootherstep(t.coerceIn(0f, 1f))
        return ease(fall) * ease((aside - halfWidth) / REACH_SIDE)
    }

    companion object {
        /** Above the block's middle it is whole up to here, a share of half the block: up to the title. */
        private const val TOP = .68f

        /** How far beyond the block the tunnel is wholly itself again, in heights of the screen. */
        private const val REACH_SIDE = .30f
        private const val REACH_TOP = .085f
        private const val REACH_BOTTOM = .26f

        /** Beside the hole, this far from the block's middle, the fall upwards begins to grow; at the text's ends it starts lower by this share and ends higher. */
        private const val HOLE = .08f
        private const val ENDS_LOWER = .65f
        private const val ENDS_HIGHER = .075f

        /**
         * The same for every shader that draws a tunnel or its particles, with [vec] and [vec4] as the language calls them. `textShade`: [behind]
         * for a block, gone as the exit begins.
         */
        fun shade(vec: String, vec4: String) = """
float textEase(float t){t=clamp(t,0.,1.);return 1.-t*t*t*(t*(t*6.-15.)+10.);}
float textShade($vec raw,$vec4 block,float opening){
 float aside=abs(raw.x-block.x),up=block.y-raw.y,ends=smoothstep($HOLE,block.z,aside),from=block.w*$TOP*(1.-ends*$ENDS_LOWER);
 float fall=up>0.?(up-from)/(block.w+$REACH_TOP+ends*$ENDS_HIGHER-from):(-up-block.w)/$REACH_BOTTOM;
 return textEase(fall)*textEase((aside-block.z)/$REACH_SIDE)*(1.-smoothstep(0.,.34,clamp(opening,0.,1.)));}
"""

        const val CONTRAST = 4.5f
        const val DUST = .008f

        /** What the scene leaves for particles that lie over each other, a share of white as the screen's values count it. */
        private const val DUST_ROOM = .026f
        private const val PADDING = .015f

        /** No narrower than this to each side, whatever the lines say. */
        private const val HALF_WIDTH = .2f

        /** The time in which the place follows a block that grows or shrinks, in seconds. */
        private const val FOLLOWS = .15f

        /** Until the block is measured: a title, the lines, the bar and the percentage on a 1920 × 1080 stage. */
        val Usual = TunnelText(0f, .312f, .3f, .11f)

        /** The place of the information at [block] in a scene of [width] × [height]. */
        fun of(block: Rect, width: Float, height: Float): TunnelText {
            if (height <= 0f || block.height <= 0f) return Usual
            return TunnelText((block.center.x - width / 2f) / height, block.center.y / height - .5f,
                max(HALF_WIDTH, block.width / height / 2f + PADDING), block.height / height / 2f + PADDING)
        }

        /** How much of the way to a new place one frame of [dt] seconds goes. */
        fun follow(dt: Float) = 1f - exp(-dt.coerceIn(0f, HyperspaceTravel.MAX_STEP) / FOLLOWS)

        /** The brightest (luminance) the scene may be behind the information whose dimmest line is [ink]. */
        fun ceiling(ink: Color): Float {
            val whole = max((ink.luminance() + .05f) / CONTRAST - .05f, 0f)
            return max(whole.pow(1f / 2.2f) - DUST_ROOM, .05f).pow(2.2f)
        }
    }
}
