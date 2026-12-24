package com.limelight.shell.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit

private val iconLineHeight = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both)

/**
 * A Phosphor icon ([Symbols] code point). [filled] cross-fades from Regular to Fill over [fadeMillis],
 * preserving the prototype's focus effect. Both bundled subsets use the same code points and metrics.
 */
@Composable
fun Symbol(
    icon: String,
    size: TextUnit,
    color: Color,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    fadeMillis: Int = 350,
) = Symbol(icon, size, remember(color) { ColorProducer { color } }, modifier, filled, fadeMillis)

/**
 * The same with a [color] that is read while drawing: pass an animated one as `{ state.value }`, not its value. The colour's animation and
 * the cross-fade of [filled] then redraw the glyph; the icon is composed again only when one of its two glyphs comes or goes
 * (docs/gui/PERFORMANCE.md).
 */
@Composable
fun Symbol(
    icon: String,
    size: TextUnit,
    color: ColorProducer,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    fadeMillis: Int = 350,
) {
    val fill = animateFloatAsState(if (filled) 1f else 0f, tween(fadeMillis, easing = EaseOut), label = "fill")
    val regular by remember(fill) { derivedStateOf { fill.value < 1f } }
    val solid by remember(fill) { derivedStateOf { fill.value > 0f } }
    Box(modifier, contentAlignment = Alignment.Center) {
        if (regular) BasicText(icon, style = iconStyle(size, symbolsRegular), color = { color().let { it.copy(alpha = it.alpha * (1f - fill.value)) } })
        // The filled check is a tick in a square; the filled variant should be the tick in a circle
        if (solid) BasicText(if (icon == Symbols.CHECK) Symbols.CHECK_CIRCLE else icon, style = iconStyle(size, symbolsFill),
            color = { color().let { it.copy(alpha = it.alpha * fill.value) } })
    }
}

private fun iconStyle(size: TextUnit, family: FontFamily) =
    TextStyle(fontSize = size, lineHeight = size, lineHeightStyle = iconLineHeight, fontFamily = family)
