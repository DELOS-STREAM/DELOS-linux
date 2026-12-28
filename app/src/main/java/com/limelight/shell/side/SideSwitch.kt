package com.limelight.shell.side

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.CompositionLocalProvider
import com.limelight.shell.ui.HeaderStep
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.onBackdrop
import com.limelight.shell.ui.HeaderTabs
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import com.limelight.shell.platform.stringResource
import com.limelight.shell.screens.SHOULDER_OUTSET
import com.limelight.shell.screens.SettingsLayout
import com.limelight.shell.screens.ShoulderLabel
import com.limelight.shell.screens.TabPill
import com.limelight.shell.screens.TabRow
import com.limelight.shell.screens.shoulderBadgeText
import com.limelight.shell.ui.BarZoom
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.GlyphRole
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.LocalStatusBarEdges
import com.limelight.shell.ui.StatusBarLayout
import com.limelight.shell.ui.onStatusBarLine
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx

/**
 * The tabs of the start screen's [sides] at its top (prototype F, from variant B): the Settings tab row itself, with its L1 / R1 badges
 * at the sides and its gliding selection plate, centred on the stage at [y]. L1 / R1 switch too (the shell's shoulder hook).
 * [onBar]: [y] is on the status bar's line, so the row stays between the bar's clusters ([LocalStatusBarEdges]) with the navigation's
 * air ([StatusBarLayout.MIN_GAP], zoomed with the bar): centred while that leaves it, else in the middle of the room (a desktop window's
 * buttons beside the clock make the right cluster wider). Where the row is wider than that room the header gives way step by step
 * ([HeaderStep]), the labels of the tabs that are not selected first ([TabPill]'s `collapse`); the selected tab is always whole.
 */
@Composable
internal fun SideSwitch(sides: List<PlatformSide>, current: PlatformSide, onPick: (PlatformSide) -> Unit, y: Float, onBar: Boolean = false) {
    val stage = LocalStage.current
    val edges = LocalStatusBarEdges.current?.takeIf { onBar && it.leftEndPx >= 0 && it.rightStartPx >= 0 }
    val k = stage.dpPerPx * LocalDensity.current.density
    val gap = StatusBarLayout.MIN_GAP * BarZoom.factor
    val labels = sides.map { stringResource(it.label) }
    val measurer = rememberTextMeasurer()
    val tabStyle = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = SettingsLayout.TAB_LABEL.tpx)
    val shoulderStyle = TextStyle(fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = SettingsLayout.TAB_SHOULDER.tpx)
    val bar = LocalStatusBarEdges.current
    if (onBar && bar != null) {
        fun width(text: String, style: TextStyle) = measurer.measure(text, style).size.width / k
        val names = labels.map { width(it, tabStyle) }
        // The wider of the two badges as they are named now (the badges follow the controller: LB / RB, L1 / R1, [ / ])
        val shoulder = listOf(GlyphRole.LEFT_SHOULDER, GlyphRole.RIGHT_SHOULDER).maxOf { role -> width(shoulderBadgeText(role) ?: "", shoulderStyle) }
        val need = HeaderTabs(SideSwitchWidth.row(names, shoulder) * k, SideSwitchWidth.icons(names, shoulder) * k, SideSwitchWidth.icons(names, null) * k, gap * k,
            last = if (sides.size > 2) HeaderStep.entries.last() else HeaderStep.ICONS)
        SideEffect { bar.tabs = need }
        DisposableEffect(bar) { onDispose { bar.tabs = null } }
    }
    val step = if (edges != null) edges.step else HeaderStep.FULL
    val collapse = step >= HeaderStep.ICONS
    // One call for both cases: the row keeps its state when the bar's edges come in (the bar is laid out after the screen)
    CompositionLocalProvider(LocalDelosColors provides onBackdrop()) { TabRow(
        y, SettingsLayout.TABS_HEIGHT.px,
        left = if (edges != null) edges.leftEndPx / k + gap else 0f,
        right = if (edges != null) edges.rightStartPx / k - gap else stage.stageWidth,
        between = edges != null,
    ) {
        // Like every tab row, the tabs are switched with L1 / R1, a tap or a click, and are never a D-pad or keyboard focus stop (except on
        // a TV, [TabPill]): Up from the start circles keeps the focus on the circles. They keep their clicks under a desktop window's drag area
        if (step < HeaderStep.NO_SHOULDERS) ShoulderLabel(GlyphRole.LEFT_SHOULDER)
        sides.forEachIndexed { i, side ->
            TabPill(side.logo, labels[i], side == current, Modifier.onStatusBarLine().padding(horizontal = SideSwitchWidth.TAB_SIDE.px),
                collapse = collapse, changeCue = null) { onPick(side) }
        }
        if (step < HeaderStep.NO_SHOULDERS) ShoulderLabel(GlyphRole.RIGHT_SHOULDER)
    } }
}

/**
 * The visible width of a [SideSwitch] with every label shown (stage px): the L1 and R1 badges (their 14 px padding, 1 px border and their
 * [SHOULDER_OUTSET] toward the tabs) and the tabs (5 px outside, 25 px padding, a [SettingsLayout.TAB_ICON] glyph, 14 apart from the
 * label), from the measured label widths.
 */
internal object SideSwitchWidth {
    /** The room outside each side of a tab. */
    const val TAB_SIDE = 5f

    private fun badges(shoulder: Float) = 2f * (2f * 14f + 2f + shoulder) + 2f * SHOULDER_OUTSET
    private fun tab(label: Float) = 2f * TAB_SIDE + 2f * 25f + SettingsLayout.TAB_ICON + 14f + label

    fun row(labels: List<Float>, shoulder: Float): Float = badges(shoulder) + labels.sumOf { tab(it).toDouble() }.toFloat()

    /** The same with the longest label alone, the others' tabs only their icons (18 at their sides); without a [shoulder] no badges. */
    fun icons(labels: List<Float>, shoulder: Float?): Float =
        (shoulder?.let(::badges) ?: 0f) + tab(labels.max()) + (labels.size - 1) * (2f * TAB_SIDE + 2f * 18f + SettingsLayout.TAB_ICON)
}
