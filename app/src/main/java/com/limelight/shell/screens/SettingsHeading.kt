package com.limelight.shell.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalFocusWaves
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx
import kotlin.math.roundToInt

/** A heading of a settings list: its name and its section's icon. */
@Immutable
internal data class RowHeading(val label: String, val icon: String)

/** The heading's measures, stage px (owner, 2026-12-30, prototype `build/nadpisy-2`, 9). */
internal object HeadingLayout {
    const val LINE = 46f
    /** Over a heading that is not the list's first, and under every one, besides the list's gap. */
    const val ABOVE = 34f
    const val BELOW = 6f
    const val SIDE = 10f
    const val TEXT = 28f
    const val ICON = 34f
    const val ICON_GAP = 16f
    /** Between the name and the rules; the rules' thickness; what a long name leaves each of them. */
    const val RULE_GAP = 28f
    const val RULE = 2f
    const val RULE_LEAST = 24f
}

/**
 * The heading of a section in a settings list, every list of the family: the section's icon and name in the middle of the row, between two rules that fade out
 * towards the sides. The section with the focus ([live]) lights up in the platform's colour, its rules from the name outwards; at once where focus borders stand
 * still ([LocalFocusWaves]: a TV, reduced motion, Battery Saver). [index]: its place among the list's headings; the first has no room over it.
 */
@Composable
internal fun SettingsHeading(heading: RowHeading, index: Int, live: () -> Boolean) {
    val colors = LocalDelosColors.current
    val now by rememberUpdatedState(live)
    val lit by remember { derivedStateOf { now() } }
    val light = animateFloatAsState(if (lit) 1f else 0f, if (LocalFocusWaves.current == null) snap() else tween(LIGHT_MS, easing = Motion.Ease), label = "headingLight")
    Row(
        Modifier.fillMaxWidth().padding(start = HeadingLayout.SIDE.px, end = HeadingLayout.SIDE.px, top = (if (index == 0) 0f else HeadingLayout.ABOVE).px, bottom = HeadingLayout.BELOW.px)
            .height(HeadingLayout.LINE.px).semantics { heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Rule(light, atStart = true, Modifier.weight(1f))
        val spare = (2 * (HeadingLayout.RULE_GAP + HeadingLayout.RULE_LEAST)).px
        Row(
            Modifier.layout { measurable, c ->
                val placeable = measurable.measure(c.copy(minWidth = 0, maxWidth = (c.maxWidth - spare.roundToPx()).coerceAtLeast(0)))
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            },
            horizontalArrangement = Arrangement.spacedBy(HeadingLayout.ICON_GAP.px), verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Symbol(heading.icon, HeadingLayout.ICON.tpx, { colors.text2 }, modifier = Modifier.graphicsLayer { alpha = 1f - light.value })
                Symbol(heading.icon, HeadingLayout.ICON.tpx, { colors.accentText }, filled = true, modifier = Modifier.graphicsLayer { alpha = light.value })
            }
            BasicText(heading.label, Modifier.graphicsLayer { alpha = QUIET + (1f - QUIET) * light.value }, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = HeadingLayout.TEXT.tpx))
        }
        Rule(light, atStart = false, Modifier.weight(1f))
    }
}

/** A rule beside the name, strongest at the name; on whole pixels, so that both look the same on every screen. */
@Composable
private fun Rule(light: State<Float>, atStart: Boolean, modifier: Modifier) {
    val colors = LocalDelosColors.current
    val gap = HeadingLayout.RULE_GAP.px
    val thick = HeadingLayout.RULE.px
    Box(
        modifier.fillMaxHeight().padding(start = if (atStart) 0.dp else gap, end = if (atStart) gap else 0.dp).drawWithCache {
            val high = thick.toPx().roundToInt().coerceAtLeast(1).toFloat()
            val top = ((size.height - high) / 2f).roundToInt().toFloat()
            fun fading(color: Color) = Brush.horizontalGradient(if (atStart) listOf(color.copy(alpha = 0f), color) else listOf(color, color.copy(alpha = 0f)))
            val quiet = fading(colors.text3.copy(alpha = .6f))
            val alight = fading(colors.accent)
            onDrawBehind {
                val on = size.width * light.value
                // Each stretch once: the quiet rule where the light has not come yet
                if (on < size.width) drawRect(quiet, Offset(if (atStart) 0f else on, top), Size(size.width - on, high))
                if (on > 0f) drawRect(alight, Offset(if (atStart) size.width - on else 0f, top), Size(on, high))
            }
        },
    )
}

private const val LIGHT_MS = 350

/** The name's strength while its section is not live. */
private const val QUIET = .78f
