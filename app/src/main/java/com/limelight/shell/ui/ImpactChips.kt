package com.limelight.shell.ui

import androidx.annotation.StringRes
import com.limelight.shell.platform.stringResource
import com.limelight.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import com.limelight.shell.settings.ImpactLevel
import com.limelight.shell.settings.SettingImpact
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer

/** The three impact axes in the order the chips and the legend show them: label, glyph. */
internal val IMPACT_AXES: List<Pair<Int, String>> = listOf(R.string.impact_axis_gpu to Symbols.GPU, R.string.impact_axis_latency to Symbols.TIMER, R.string.impact_axis_network to Symbols.WIFI)

@StringRes
private fun impactLevelWord(level: ImpactLevel): Int = when (level) {
    ImpactLevel.NONE -> R.string.impact_level_none
    ImpactLevel.LOW -> R.string.impact_level_low
    ImpactLevel.MEDIUM -> R.string.impact_level_medium
    ImpactLevel.HIGH -> R.string.impact_level_high
}

internal fun SettingImpact.levels(): List<ImpactLevel> = listOf(gpu, latency, network)

/** Low is the palette's secondary color, Medium its main color and High the app's warm red (the low-battery red). */
@Composable
internal fun impactColor(level: ImpactLevel): Color {
    val colors = LocalDelosColors.current
    return when (level) {
        ImpactLevel.NONE -> colors.text3
        ImpactLevel.LOW -> colors.accent2
        ImpactLevel.MEDIUM -> colors.accent
        ImpactLevel.HIGH -> LowRed
    }
}

/**
 * Three tiny chips on their own line above a row's title (issue #40): a glyph for GPU, latency and network, each with a 3-step bar
 * indicator filled to the level in [impactColor]. A level of none dims its chip. One tight line; the row reserves it
 * (see `IMPACT_ROW_MIN_HEIGHT` in Rows.kt). Touch and focus behave as for the row.
 */
@Composable
internal fun ImpactChips(impact: SettingImpact, focused: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val axes = IMPACT_AXES.indices.map {
        stringResource(R.string.impact_axis_level, stringResource(IMPACT_AXES[it].first), stringResource(impactLevelWord(impact.levels()[it])))
    }
    val description = stringResource(R.string.impact_axes_joined, axes[0], axes[1], axes[2])
    Row(
        modifier.clearAndSetSemantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(26.px),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IMPACT_AXES.forEachIndexed { i, (_, glyph) ->
            ImpactChip(glyph, impact.levels()[i], if (focused) colors.text2 else colors.text3)
        }
    }
}

/** One glyph with its bars: the level fills 1, 2 or 3 of them. */
@Composable
internal fun ImpactChip(glyph: String, level: ImpactLevel, glyphColor: Color, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    val fill = impactColor(level)
    Row(modifier.alpha(if (level == ImpactLevel.NONE) .4f else 1f), horizontalArrangement = Arrangement.spacedBy(5.px), verticalAlignment = Alignment.CenterVertically) {
        Symbol(glyph, 25.tpx, glyphColor)
        Row(Modifier.size(width = 24.px, height = 21.px), horizontalArrangement = Arrangement.spacedBy(3.px), verticalAlignment = Alignment.Bottom) {
            for (step in 1..3) {
                Box(Modifier.size(width = 6.px, height = (9 + (step - 1) * 6).px).clip(RoundedCornerShape(2.px))
                    .background(if (step <= level.ordinal) fill else colors.text3.copy(alpha = .3f)))
            }
        }
    }
}

/**
 * The legend of the chips, shown under the help text while a row with chips is focused: the three glyphs and what the bars mean.
 * [sentence] false leaves out the explanation (the compact dock sets it apart, see [ImpactLegendSentence]).
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ImpactLegend(modifier: Modifier = Modifier, sentence: Boolean = true, wrap: Boolean = false) {
    val colors = LocalDelosColors.current
    val small = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 18.tpx)
    val axes: @Composable () -> Unit = {
        IMPACT_AXES.forEach { (name, glyph) ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.px), verticalAlignment = Alignment.CenterVertically) {
                Symbol(glyph, 22.tpx, colors.text2)
                BasicText(stringResource(name), style = small, maxLines = 1)
            }
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.px)) {
        // [wrap]: a narrow panel (the compact settings' panel beside the list) breaks the three names onto more lines instead of cutting them
        if (wrap) FlowRow(horizontalArrangement = Arrangement.spacedBy(20.px), verticalArrangement = Arrangement.spacedBy(6.px)) { axes() }
        else Row(horizontalArrangement = Arrangement.spacedBy(20.px), verticalAlignment = Alignment.CenterVertically) { axes() }
        if (sentence) ImpactLegendSentence()
    }
}

/** What the bars of the chips mean, in one sentence. */
@Composable
internal fun ImpactLegendSentence() {
    BasicText(stringResource(R.string.impact_legend), style = TextStyle(color = LocalDelosColors.current.text3, fontFamily = Figtree, fontSize = 18.tpx))
}

/**
 * The width in stage px of the legend's row (the three glyphs and names of [ImpactLegend], without its sentence), for a layout that has to
 * know whether it fits beside something else (the compact dock's header).
 */
@Composable
internal fun impactLegendWidth(): Float {
    val stage = LocalStage.current
    val measurer = rememberTextMeasurer()
    val k = stage.dpPerPx * LocalDensity.current.density
    val small = TextStyle(fontFamily = Figtree, fontSize = 18.tpx)
    val names = IMPACT_AXES.map { stringResource(it.first) }
    val text = remember(names, small, k) { names.sumOf { measurer.measure(it, small, maxLines = 1).size.width } / k }
    // Each glyph is a square of its 22 px text size, 6 px before its name; 20 px between the three
    return text + IMPACT_AXES.size * (22f * stage.textScale + 6f) + (IMPACT_AXES.size - 1) * 20f
}
