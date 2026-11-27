package com.limelight.shell.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import com.limelight.shell.ui.*

/** First launch (`#scr-boot`): the logo, the wordmark and "Get started"; [onSkip] when PCs are paired already. */
@Composable
fun BootContent(tagline: String, beginLabel: String, skipLabel: String, onBegin: () -> Unit, onSkip: (() -> Unit)?) {
    val colors = LocalDelosColors.current
    val begin = remember { FocusRequester() }
    InitialFocus(begin)
    CenterColumn(gap = 28f) {
        BootLogo(Modifier.padding(bottom = 8.px), LocalStage.current.compactScale)
        // margin-left .24em balances the letter spacing after the last letter
        BasicText(
            "DELOS",
            style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = (if (LocalStage.current.compact) 96 else 132).tpx, letterSpacing = .24.em),
            modifier = Modifier.padding(start = (if (LocalStage.current.compact) 22 else 30).px),
        )
        BasicText(tagline, style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 28.tpx))
        FocusRow(FocusSpacing.PILL, gap = if (LocalStage.current.compact) Compact.BUTTON_GAP else 24f, Modifier.padding(top = 26.px)) {
            PillButton(beginLabel, Symbols.ARROW_FORWARD, onBegin, Modifier.focusRequester(begin), primary = true)
            if (onSkip != null) PillButton(skipLabel, Symbols.FAST_FORWARD, onSkip)
        }
    }
}
/** `.boot-logo`: the Delos ring with its glow, the island inside and the moon circling it (7 s a turn). */
@Composable
private fun BootLogo(modifier: Modifier = Modifier, scale: Float = 1f) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val turn by rememberInfiniteTransition(label = "orbit").animateFloat(0f, 360f, infiniteRepeatable(tween(7000, easing = LinearEasing)), label = "orbitTurn")
    Canvas(modifier.size((210f * scale).px)) {
        val k = stage.dpPerPx * density * scale
        val glow = 160f * k
        drawCircle(Brush.radialGradient(0f to colors.glow, .66f to colors.glow.copy(alpha = colors.glow.alpha * .4f), 1f to Color.Transparent, center = center, radius = glow), radius = glow)
        drawCircle(colors.accent, radius = 101f * k, style = Stroke(8f * k))
        val isle = 37f * k
        // radial-gradient(circle at 35% 30%, text, accent-3): the third color tints the island's shadow side
        val light = Offset(center.x - isle * .3f, center.y - isle * .4f)
        drawCircle(Brush.radialGradient(0f to colors.text, 1f to colors.accent3, center = light, radius = isle * 1.6f), radius = isle, alpha = .92f)
        // The moon sits at the orbit's top right (top 18, right 30 in a 262 px box)
        rotate(turn) {
            val moon = center + Offset(87f * k, -99f * k)
            drawCircle(Brush.radialGradient(0f to colors.accent2.copy(alpha = .6f), 1f to Color.Transparent, center = moon, radius = 44f * k), radius = 44f * k, center = moon)
            drawCircle(colors.accent2, radius = 14f * k, center = moon)
        }
    }
}
