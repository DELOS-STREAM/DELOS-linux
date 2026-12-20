// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.binding.input.virtual_controller

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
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
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.delosColors
import com.limelight.shell.ui.symbolsRegular
import com.limelight.shell.ui.systemAccentHue
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The look of the on-screen controls in the DELOS style (Android: binding/input/virtual_controller/OscStyle.kt, the same shapes,
 * alphas and proportions, drawn with Compose instead of an Android Canvas): thin light outlines over a faint dark glass, labels in
 * Figtree, and the profile's main color [accent] filling whatever is pressed (with its contrasting color [onAccent] for the label).
 * The opacity passed to each call is the element's (the on-screen controls opacity setting). [measurer] sets the labels; the overlay
 * gives it ([com.limelight.desktop.streaming.VirtualControllerOverlay]).
 */
class OscStyle private constructor(private val accent: Int, private val onAccent: Int) {
    var measurer: TextMeasurer? = null

    private fun alpha(color: Int, a: Float) = Color(color).copy(alpha = a.coerceIn(0f, 1f))

    private fun stroke(density: Float) = 1f * density

    /** Whatever is pressed shows clearly, however transparent the controls are set. */
    private fun pressedAlpha(opacity: Float) = max(opacity, .92f)

    /**
     * A button: a circle when it is about square (face buttons, L3 / R3), else a pill (shoulders, triggers, Back / Start), or a rounded
     * square ([square]). Pressed: filled with the main color. A [label] that is one icon glyph (a PlayStation stream's ✕ ○ □ △, Create,
     * Options, PS and touchpad) is drawn from the icon font.
     */
    fun drawButton(scope: DrawScope, label: String?, pressed: Boolean, opacity: Float, square: Boolean = false) = with(scope) {
        val s = stroke(density)
        val rect = Rect(s, s, size.width - s, size.height - s)
        val round = abs(size.width - size.height) < max(size.width, size.height) * .15f && !square
        val radius = when {
            square -> min(rect.width, rect.height) * .24f
            round -> min(rect.width, rect.height) / 2f
            else -> rect.height / 2f
        }
        val shape = RoundRect(rect, CornerRadius(radius))
        if (pressed) {
            // A soft halo of the main color around the pressed button
            drawPath(Path().apply { addRoundRect(shape) }, alpha(accent, .28f * opacity), style = Stroke(s * 3f))
        }
        val outline = Path().apply { addRoundRect(shape) }
        drawPath(outline, if (pressed) alpha(accent, pressedAlpha(opacity)) else alpha(GLASS, GLASS_ALPHA * opacity), style = Fill)
        drawPath(outline, if (pressed) alpha(accent, pressedAlpha(opacity)) else alpha(WHITE, LINE_ALPHA * opacity), style = Stroke(s))
        if (label.isNullOrEmpty()) return@with
        val color = if (pressed) alpha(onAccent, pressedAlpha(opacity)) else alpha(WHITE, .92f * opacity)
        if (isGlyph(label)) {
            // The icon fitted inside: on a face button about the size of its letters, in a pill about half of its height
            val probe = layout(label, symbolsRegular, FontWeight.Normal, rect.height) ?: return@with
            val bounds = probe.getPathForRange(0, label.length).getBounds()
            val target = if (round) min(rect.width, rect.height) * .36f else rect.height * .56f
            val k = min(target / max(1f, bounds.height), (if (round) target else rect.width * .7f) / max(1f, bounds.width))
            val fitted = layout(label, symbolsRegular, FontWeight.Normal, rect.height * k) ?: return@with
            val ink = fitted.getPathForRange(0, label.length).getBounds()
            drawText(fitted, color, Offset(rect.center.x - ink.center.x, rect.center.y - ink.center.y))
            return@with
        }
        // Letters about a third of a circle; longer labels smaller, fitted to the pill's width
        var textSize = if (round || label.length <= 2) min(rect.width, rect.height) * .32f else rect.height * .26f
        var text = layout(label, Figtree, FontWeight(600), textSize) ?: return@with
        val fit = rect.width * .64f
        if (text.size.width > fit) {
            textSize *= fit / text.size.width
            text = layout(label, Figtree, FontWeight(600), textSize) ?: return@with
        }
        // Centred on the font's ascent and descent, as Android's baseline (centreY - (descent + ascent) / 2)
        drawText(text, color, Offset(rect.center.x - text.size.width / 2f, rect.center.y - (text.getLineTop(0) + text.getLineBottom(0)) / 2f))
    }

    /** [text] at [px] pixels in [family]; null before the overlay gave a measurer. */
    private fun DrawScope.layout(text: String, family: FontFamily, weight: FontWeight, px: Float): TextLayoutResult? {
        val measurer = measurer ?: return null
        if (px <= 0f) return null
        return measurer.measure(text, TextStyle(fontFamily = family, fontWeight = weight, fontSize = (px / density / fontScale).sp),
            maxLines = 1, softWrap = false, constraints = Constraints(), density = this)
    }

    /** One private-use character: an icon of the icon font. */
    private fun isGlyph(label: String?) = label != null && label.length == 1 && label[0] in '\uE000'..'\uF8FF'

    /** The D-pad: a cross of four arms, the pressed ones (one or two) filled with the main color. */
    fun drawDpad(scope: DrawScope, up: Boolean, down: Boolean, left: Boolean, right: Boolean, opacity: Float) = with(scope) {
        val s = stroke(density)
        val size = min(this.size.width, this.size.height) - s * 2f
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val arm = size * .34f
        val half = size / 2f
        val r = arm * .28f
        fun bar(l: Float, t: Float, rr: Float, b: Float) = Path().apply { addRoundRect(RoundRect(l, t, rr, b, CornerRadius(r))) }
        // The cross outline: the union of two rounded bars, so no lines cross the middle
        val cross = Path().apply {
            op(bar(cx - arm / 2f, cy - half, cx + arm / 2f, cy + half), bar(cx - half, cy - arm / 2f, cx + half, cy + arm / 2f), PathOperation.Union)
        }
        drawPath(cross, alpha(GLASS, GLASS_ALPHA * opacity), style = Fill)
        // Pressed arms, as one shape (a diagonal presses two)
        var pressed = Path()
        fun arm(l: Float, t: Float, rr: Float, b: Float) {
            pressed = Path().apply { op(pressed, bar(l, t, rr, b), PathOperation.Union) }
        }
        if (up) arm(cx - arm / 2f, cy - half, cx + arm / 2f, cy - arm / 2f + r)
        if (down) arm(cx - arm / 2f, cy + arm / 2f - r, cx + arm / 2f, cy + half)
        if (left) arm(cx - half, cy - arm / 2f, cx - arm / 2f + r, cy + arm / 2f)
        if (right) arm(cx + arm / 2f - r, cy - arm / 2f, cx + half, cy + arm / 2f)
        drawPath(pressed, alpha(accent, pressedAlpha(opacity)), style = Fill)
        drawPath(cross, alpha(WHITE, LINE_ALPHA * opacity), style = Stroke(s, cap = StrokeCap.Round, join = StrokeJoin.Round))
        // A small chevron in each arm
        val c = arm * .2f
        val d = half - arm * .42f
        fun chevron(x: Float, y: Float, dx: Float, dy: Float, on: Boolean) {
            val path = Path().apply {
                moveTo(x - dy * c - dx * c * .6f, y - dx * c - dy * c * .6f)
                lineTo(x + dx * c * .4f, y + dy * c * .4f)
                lineTo(x + dy * c - dx * c * .6f, y + dx * c - dy * c * .6f)
            }
            drawPath(path, if (on) alpha(onAccent, pressedAlpha(opacity)) else alpha(WHITE, .8f * opacity),
                style = Stroke(s * 1.1f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        chevron(cx, cy - d, 0f, -1f, up)
        chevron(cx, cy + d, 0f, 1f, down)
        chevron(cx - d, cy, -1f, 0f, left)
        chevron(cx + d, cy, 1f, 0f, right)
    }

    /**
     * An analog stick: a thin ring for its reach, a faint ring for the dead zone and the knob at ([knobX], [knobY]); the knob takes the
     * main color while the stick is moved ([active]), the ring while it is clicked ([clicked], L3 / R3).
     */
    fun drawStick(scope: DrawScope, cx: Float, cy: Float, outer: Float, deadZone: Float, knobX: Float, knobY: Float, knob: Float,
                  active: Boolean, clicked: Boolean, opacity: Float) = with(scope) {
        val s = stroke(density)
        val center = Offset(cx, cy)
        drawCircle(alpha(GLASS, GLASS_ALPHA * .8f * opacity), outer - s, center, style = Fill)
        drawCircle(if (clicked) alpha(accent, pressedAlpha(opacity)) else alpha(WHITE, LINE_ALPHA * opacity), outer - s, center, style = Stroke(s))
        if (deadZone > s * 2f) drawCircle(alpha(WHITE, .22f * opacity), deadZone, center, style = Stroke(s))
        val knobCenter = Offset(knobX, knobY)
        if (active) drawCircle(alpha(accent, .28f * opacity), knob, knobCenter, style = Stroke(s * 3f))
        drawCircle(if (active) alpha(accent, pressedAlpha(opacity)) else alpha(GLASS, .5f * opacity), knob, knobCenter, style = Fill)
        drawCircle(if (active) alpha(accent, pressedAlpha(opacity)) else alpha(WHITE, .85f * opacity), knob, knobCenter, style = Stroke(s))
    }

    /** Android's R.drawable.ic_settings on the gear button: the settings icon in white at [alpha]. */
    fun drawGear(scope: DrawScope, alpha: Float) = with(scope) {
        val gear = layout(com.limelight.shell.ui.Symbols.SETTINGS, symbolsRegular, FontWeight.Normal, size.height) ?: return@with
        val ink = gear.getPathForRange(0, 1).getBounds()
        drawText(gear, alpha(WHITE, alpha), Offset(size.width / 2f - ink.center.x, size.height / 2f - ink.center.y))
    }

    /** A filled rectangle over the element (AnalogStickFree's area while the layout is edited) and its side's letter. */
    fun drawArea(scope: DrawScope, color: Int, letter: String) = with(scope) {
        drawRect(Color(color), Offset.Zero, Size(size.width, size.height))
        val text = layout(letter, FontFamily.Default, FontWeight.Normal, min(size.width, size.height) / 2f) ?: return@with
        // Android draws the letter from its left baseline at the middle
        drawText(text, Color.White, Offset(size.width / 2f, size.height / 2f - text.firstBaseline))
    }

    companion object {
        private const val GLASS = 0xFF0B1220.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()
        private const val GLASS_ALPHA = .34f
        private const val LINE_ALPHA = .72f

        /** The current profile's main color and its contrasting color, in the dark palette (Android: refresh). */
        fun refresh(context: Context): OscStyle = runCatching {
            val appearance = AppearanceStore { ProfileStore.currentSettings(context) }.appearance.value
            val colors = delosColors(appearance.copy(dark = true), systemAccentHue(context))
            OscStyle(colors.accent.toArgb(), colors.onAccent.toArgb())
        }.getOrElse { OscStyle(0xFFF5B83D.toInt(), 0xFF1A1405.toInt()) }
    }
}
