package com.limelight.shell.ps

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import com.limelight.R
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.FocusGlow
import com.limelight.shell.ui.FocusRing
import com.limelight.shell.ui.FocusRow
import com.limelight.shell.ui.FocusSpacing
import com.limelight.shell.ui.InitialFocus
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.backdropBlur
import com.limelight.shell.ui.dialogEnter
import com.limelight.shell.ui.dialogExit
import com.limelight.shell.ui.focusEffects
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.px
import com.limelight.shell.ui.rowNavScope
import com.limelight.shell.ui.staggerEntrance
import com.limelight.shell.ui.tpx
import dev.chrisbanes.haze.HazeState
import com.limelight.shell.ui.contentAreaPadding

/** The console models whose settings DELOS keeps apart (#180), in the order the card shows them: PS4 left, PS5 right. */
internal enum class PsModel(val ps5: Boolean, val glyph: String, val fullName: String, val meta: Int) {
    PS4(false, Symbols.CONSOLE_PS4, "PlayStation 4", R.string.ps_model_ps4_meta), // l10n-ignore: product name
    PS5(true, Symbols.CONSOLE_PS5, "PlayStation 5", R.string.ps_model_ps5_meta); // l10n-ignore: product name

    companion object {
        fun of(ps5: Boolean) = if (ps5) PS5 else PS4
    }
}

/**
 * "Which console?" (#180, owner 2026-12-06, prototype B): PlayStation settings open this card in the middle of the screen, as a
 * dialog does (it grows out of the middle over the scrim), with a tile per model. Choosing one, the card closes first and then
 * that model's settings open ([onPick] is called once the card has gone). The focus starts on the left one, the PS4 (owner), and stays inside.
 */
@Composable
internal fun PsModelLayer(open: Boolean, haze: HazeState, onPick: (PsModel) -> Unit) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val density = LocalDensity.current.density
    val reduced = LocalReducedMotion.current
    val isOpen by rememberUpdatedState(open)
    // Centred in the content area, clear of the status bar and the hint bar (docs/DESIGN_SYSTEM.md L1–L2)
    Box(Modifier.fillMaxSize().contentAreaPadding(), contentAlignment = Alignment.Center) {
        AnimatedVisibility(open, enter = dialogEnter(reduced), exit = dialogExit(reduced)) {
            val first = remember { FocusRequester() }
            InitialFocus(first)
            val k = stage.dpPerPx * density
            val shape = RoundedCornerShape(40.px)
            Column(
                Modifier
                    .focusProperties { onExit = { if (isOpen) cancelFocusChange() } }
                    .focusGroup()
                    .rowNavScope()
                    .dropShadow(shape) {
                        radius = 100f * k
                        spread = -30f * k
                        offset = Offset(0f, 40f * k)
                        color = Color.Black
                        alpha = .7f
                    }
                    .clip(shape)
                    .backdropBlur(haze, 24f, colors.surface)
                    .border(1.px, colors.line, shape)
                    .width(1100.px)
                    .padding(horizontal = 64.px, vertical = 56.px),
            ) {
                // The prototype's card (owner, 2026-12-06): title and question at the left, the two tiles filling the width under them
                BasicText(stringResource(R.string.ps_settings_title), Modifier.staggerEntrance(0, Motion.MENU_DELAY),
                    style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 34.tpx))
                BasicText(stringResource(R.string.ps_model_note), Modifier.staggerEntrance(1, Motion.MENU_DELAY).padding(top = 10.px, bottom = 40.px),
                    style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 22.tpx))
                FocusRow(FocusSpacing.TILE, 28f, Modifier.staggerEntrance(2, Motion.MENU_DELAY)) {
                    for (model in PsModel.entries) {
                        ModelTile(model, if (model == PsModel.PS4) Modifier.focusRequester(first) else Modifier) { onPick(model) }
                    }
                }
            }
        }
    }
}

/** A model's tile: its console glyph, its full name and what it streams. */
@Composable
private fun ModelTile(model: PsModel, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalDelosColors.current
    var lit by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(28.px)
    Column(
        modifier
            .focusEffects(onClick = onClick, corner = 28f, focusScale = FocusSpacing.TILE.scale, ring = FocusRing(5f, 5f), glow = FocusGlow(),
                onLookChange = { lit = it })
            .width(458.px).height(260.px)
            .clip(shape)
            .glass(colors.surface)
            .border(1.px, colors.line, shape),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.px, Alignment.CenterVertically),
    ) {
        Symbol(model.glyph, 80.tpx, colors.accent2, filled = lit)
        BasicText(model.fullName, style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 28.tpx))
        BasicText(stringResource(model.meta), style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 20.tpx))
    }
}
