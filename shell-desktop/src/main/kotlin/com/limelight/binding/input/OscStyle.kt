package com.limelight.binding.input

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.limelight.shell.data.ProfileStore
import com.limelight.shell.platform.Context
import com.limelight.shell.settings.AppearanceStore
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.overVideoColors
import com.limelight.shell.ui.symbolsRegular
import com.limelight.shell.ui.systemAccentHue
import kotlin.math.max
import kotlin.math.min

/**
 * The look of DELOS Geranos in the Delos style (OscStyle.kt's twin, the same shapes, alphas and proportions drawn with Compose): thin light
 * outlines over a faint dark glass, labels in Figtree, and the main color of the stream's platform filling whatever is pressed (with its
 * contrasting color for the label). `opacity` is the element's opacity; [measurer] sets the labels.
 */
class OscStyle private constructor(private val accent: Color, private val onAccent: Color) {
    var measurer: TextMeasurer? = null

    /** The labels as they were set last: a stream draws the same ones in every frame. */
    private val labels = HashMap<Pair<String, Int>, TextLayoutResult>()

    private fun Color.at(alpha: Float) = copy(alpha = alpha.coerceIn(0f, 1f))

    /** Whatever is pressed shows clearly, however transparent the controls are set. */
    private fun pressedAlpha(opacity: Float) = max(opacity, .92f)

    /** A round button at [center]; pressed: filled with the main color. A [label] that is one icon glyph ([isGlyph]) is drawn from the icon font. */
    fun drawButton(scope: DrawScope, center: Offset, outer: Float, label: String?, pressed: Boolean, opacity: Float) = with(scope) {
        val s = density
        val radius = outer - s
        if (radius <= 0f) return@with
        // A soft halo of the main color around the pressed button
        if (pressed) drawCircle(accent.at(.28f * opacity), radius, center, style = Stroke(s * 3f))
        drawCircle(if (pressed) accent.at(pressedAlpha(opacity)) else GLASS.at(GLASS_ALPHA * opacity), radius, center)
        drawCircle(if (pressed) accent.at(pressedAlpha(opacity)) else Color.White.at(LINE_ALPHA * opacity), radius, center, style = Stroke(s))
        if (label.isNullOrEmpty()) return@with
        val color = if (pressed) onAccent.at(pressedAlpha(opacity)) else Color.White.at(.92f * opacity)
        val side = radius * 2f
        if (isGlyph(label)) {
            // The icon fitted inside, about the size of a face button's letters
            val whole = layout(label, symbolsRegular, FontWeight.Normal, side)?.ink(label) ?: return@with
            val target = side * .36f
            val text = layout(label, symbolsRegular, FontWeight.Normal, side * min(target / max(1f, whole.height), target / max(1f, whole.width))) ?: return@with
            return@with drawText(text, color, center - text.ink(label).center)
        }
        // Letters about a third of the circle
        val text = layout(label, Figtree, FontWeight(600), side * .32f) ?: return@with
        drawText(text, color, center - Offset(text.size.width / 2f, (text.getLineTop(0) + text.getLineBottom(0)) / 2f))
    }

    private fun TextLayoutResult.ink(text: String) = getPathForRange(0, text.length).getBounds()

    /** [text] at [px] pixels in [family]; null before there is a measurer. */
    private fun DrawScope.layout(text: String, family: FontFamily, weight: FontWeight, px: Float): TextLayoutResult? {
        val measurer = measurer ?: return null
        // A quarter of a pixel is not seen, and a button that grows does not set a new label in every frame
        val quarters = (px * 4f).toInt()
        if (quarters <= 0) return null
        if (labels.size > MOST_LABELS) labels.clear()
        return labels.getOrPut(text to quarters) {
            measurer.measure(text, TextStyle(fontFamily = family, fontWeight = weight, fontSize = (quarters / 4f / density / fontScale).sp),
                maxLines = 1, softWrap = false, constraints = Constraints(), density = this)
        }
    }

    /** One private-use character: an icon of the icon font. */
    private fun isGlyph(label: String) = label.length == 1 && label[0] in '\uE000'..'\uF8FF'

    /** An analog stick at [center]: a thin ring for its reach and the knob at [at], which takes the main color while the stick is moved ([active]). */
    fun drawStick(scope: DrawScope, center: Offset, outer: Float, at: Offset, knob: Float, active: Boolean, opacity: Float) = with(scope) {
        val s = density
        drawCircle(GLASS.at(GLASS_ALPHA * .8f * opacity), outer - s, center)
        drawCircle(Color.White.at(LINE_ALPHA * opacity), outer - s, center, style = Stroke(s))
        if (active) drawCircle(accent.at(.28f * opacity), knob, at, style = Stroke(s * 3f))
        drawCircle(if (active) accent.at(pressedAlpha(opacity)) else GLASS.at(.5f * opacity), knob, at)
        drawCircle(if (active) accent.at(pressedAlpha(opacity)) else Color.White.at(.85f * opacity), knob, at, style = Stroke(s))
    }

    /** The arrow of a round direction button of [radius] at [center], pointing to ([dx], [dy]). */
    fun drawArrow(scope: DrawScope, center: Offset, radius: Float, dx: Float, dy: Float, pressed: Boolean, opacity: Float) = with(scope) {
        val tip = radius * .42f
        val back = radius * .26f
        val arrow = Path().apply {
            moveTo(center.x + dx * tip, center.y + dy * tip)
            lineTo(center.x - dx * back - dy * tip, center.y - dy * back - dx * tip)
            lineTo(center.x - dx * back + dy * tip, center.y - dy * back + dx * tip)
            close()
        }
        drawPath(arrow, if (pressed) onAccent.at(pressedAlpha(opacity)) else Color.White.at(.85f * opacity))
    }

    /** The ring around a round button that stays down by itself, at [center]. */
    fun drawLatch(scope: DrawScope, center: Offset, radius: Float, opacity: Float) = with(scope) {
        drawCircle(accent.at(pressedAlpha(opacity)), radius + density * 4f, center, style = Stroke(density * 2f))
    }

    companion object {
        private val GLASS = Color(0xFF0B1220)
        private const val GLASS_ALPHA = .34f
        private const val LINE_ALPHA = .72f
        private const val MOST_LABELS = 200

        /** With the main color of a stream of [side] (a PC's: the current profile's palette). */
        fun refresh(context: Context, side: PlatformSide): OscStyle {
            val appearance = AppearanceStore { ProfileStore.currentSettings(context) }.appearance.value
            val colors = overVideoColors(appearance, systemAccentHue(context), side)
            return OscStyle(colors.accent, colors.onAccent)
        }
    }
}
