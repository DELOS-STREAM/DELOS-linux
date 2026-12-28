package com.limelight.shell.companion

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import com.limelight.R
import com.limelight.shell.platform.stringResource
import com.limelight.shell.side.PlatformSide
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx

/** The pages of a running stream, in the order of their tabs. */
internal enum class StreamTab(val icon: String, val label: Int) {
    TOUCHPAD(Symbols.TOUCHPAD, R.string.companion_tab_touchpad),
    CONTROLS(Symbols.GRID_VIEW, R.string.companion_tab_controls),
    KEYBOARD(Symbols.KEYBOARD, R.string.companion_tab_keyboard);

    companion object {
        /** A console takes no keyboard, and an XBOX has no touchpad either. */
        fun of(side: PlatformSide): List<StreamTab> = when (side) {
            PlatformSide.PC -> entries
            PlatformSide.PLAYSTATION -> listOf(TOUCHPAD, CONTROLS)
            PlatformSide.XBOX -> listOf(CONTROLS)
        }
    }
}

/** False from the moment another tab was chosen, while this page still leaves: what a page holds down on the PC or console is let go then. */
internal val LocalStreamPageOpen = androidx.compose.runtime.compositionLocalOf { true }

/** The running stream: one page over the tabs, which switch it with [CompanionPageTurn] toward the side the tab lies on. */
@Composable
internal fun StreamFrame(state: CompanionState.Stream, startTab: StreamTab = StreamTab.TOUCHPAD, startSheet: String? = null) {
    val tabs = StreamTab.of(state.commands?.menu?.side ?: PlatformSide.PC)
    var chosen by remember { mutableStateOf(startTab) }
    val tab = chosen.takeIf { it in tabs } ?: tabs.first()
    // Counts the taps on the tab that is open: Controls then goes back from a sheet to its tiles
    var again by remember { mutableStateOf(0) }
    Column(Modifier.fillMaxSize().padding(CompanionCanvas.MARGIN.px), verticalArrangement = Arrangement.spacedBy(20.px)) {
        CompanionPages(tab, Modifier.weight(1f).fillMaxWidth(), direction = { from, to -> to.ordinal.compareTo(from.ordinal) }) { page ->
            CompositionLocalProvider(LocalStreamPageOpen provides (page == tab)) {
                when (page) {
                    StreamTab.TOUCHPAD -> TouchPage(state)
                    StreamTab.CONTROLS -> ControlsPage(state, startSheet, again)
                    StreamTab.KEYBOARD -> KeyboardPage(state)
                }
            }
        }
        if (tabs.size > 1) StreamTabs(tabs, tab) { if (it == tab) again++ else chosen = it }
    }
}

/** The tabs at the bottom (`.tabs`), 132 high: the accent pill glides to the chosen one. */
@Composable
private fun StreamTabs(tabs: List<StreamTab>, selected: StreamTab, onSelect: (StreamTab) -> Unit) {
    val colors = LocalDelosColors.current
    val at = animateFloatAsState(tabs.indexOf(selected).toFloat(), if (LocalReducedMotion.current) snap() else tween(380, easing = CompanionEase), label = "companionTab")
    CompanionBox(Modifier.fillMaxWidth().height(132.px), corner = 66) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(9.px)) {
            val cell = maxWidth / tabs.size
            Box(Modifier.graphicsLayer { translationX = at.value * cell.toPx() }.width(cell).fillMaxHeight().clip(CircleShape).background(colors.accent))
            Row(Modifier.fillMaxSize()) {
                tabs.forEach { tab ->
                    val on = tab == selected
                    val color = if (on) colors.onAccent else colors.text2
                    Row(
                        Modifier.weight(1f).fillMaxHeight().clickable(rememberFeltPresses(), null, role = Role.Tab) { onSelect(tab) },
                        horizontalArrangement = Arrangement.spacedBy(18.px, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Symbol(tab.icon, 52.tpx, color, filled = on)
                        CompanionText(stringResource(tab.label), 34, color = color)
                    }
                }
            }
        }
    }
}
