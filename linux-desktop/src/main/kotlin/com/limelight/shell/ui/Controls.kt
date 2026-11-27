// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.shell.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur

val LocalBackdropHaze = staticCompositionLocalOf<HazeState?> { null }

/** The original Haze glass implementation, using Haze's desktop Skia backend. */
@Composable
fun Modifier.glass(tint: Color): Modifier {
    val haze = LocalBackdropHaze.current ?: return background(tint)
    val radius = 8.px
    return hazeBlur(HazeInput.Sources(haze), style = HazeBlurStyle {
        blurRadius(radius)
        noiseFactor(0f)
        colorEffects(listOf(HazeColorEffect.tint(tint)))
        fallbackColorEffect(HazeColorEffect.tint(tint.copy(alpha = (tint.alpha + .35f).coerceAtMost(.92f))))
    })
}

/** CenterColumn's original geometry, with desktop scrolling on compact windows. */
@Composable
fun CenterColumn(gap: Float, modifier: Modifier = Modifier, minGap: Float = 0f, content: @Composable ColumnScope.() -> Unit) {
    val stage = LocalStage.current
    Box(
        modifier.fillMaxSize().then(if (stage.compact) Modifier.padding(top = Compact.STATUS_BAR.px, bottom = Compact.HINT_BAR.px) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            if (stage.compact) Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Compact.MARGIN.px, vertical = 24.px) else Modifier,
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(maxOf(gap * stage.compactScale, minGap).px),
            content = content,
        )
    }
}

@Composable
fun InitialFocus(requester: FocusRequester, key: Any? = Unit) {
    LaunchedEffect(key) {
        withFrameNanos { }
        requester.requestFocus()
    }
}

/**
 * Desktop input adapter for the original pill: original sizes, fonts, spacing,
 * focus ring, spring and press scale. Native SDL input will feed the same actions.
 */
@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun PillButton(label: String, icon: String?, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, initialFocus: Boolean = false) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    var focused by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    SideEffect { com.limelight.desktop.LocalPillFocusOrder.register(requester, onClick) }
    if (initialFocus) InitialFocus(requester)
    DisposableEffect(requester) {
        onDispose { com.limelight.desktop.LocalPillFocusOrder.unregister(requester) }
    }
    val k = stageUnit()
    val lift by animateFloatAsState(
        if (reduced) 1f else if (pressed) Motion.PRESS_SCALE else if (focused) FocusSpacing.PILL.scale else 1f,
        tween(if (pressed) Motion.PRESS else Motion.FOCUS, easing = EaseSpring), label = "pillLift",
    )
    val focus by animateFloatAsState(if (focused) 1f else 0f, tween(Motion.FADE), label = "pillRing")
    val content = if (primary) colors.onAccent else colors.text
    Row(
        modifier.focusRequester(requester)
            .onFocusChanged {
                focused = it.isFocused
                com.limelight.desktop.LocalPillFocusOrder.focus(requester, it.isFocused)
            }
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) when (it.key) {
                    Key.DirectionRight, Key.DirectionDown -> com.limelight.desktop.LocalPillFocusOrder.move(1)
                    Key.DirectionLeft, Key.DirectionUp -> com.limelight.desktop.LocalPillFocusOrder.move(-1)
                    else -> false
                } else false
            }
            .onPointerEvent(PointerEventType.Move) { requester.requestFocus() }
            .graphicsLayer { scaleX = lift; scaleY = lift }
            .drawBehind {
                if (focus > 0f) {
                    val reach = 50f * k
                    drawRoundRect(
                        Brush.radialGradient(listOf(colors.glow.copy(alpha = colors.glow.alpha * focus), Color.Transparent), center = center, radius = size.width / 2f + reach),
                        topLeft = Offset(-reach, -reach / 2f), size = Size(size.width + 2f * reach, size.height + reach),
                        cornerRadius = CornerRadius(size.height),
                    )
                    val band = FocusSpacing.PILL.band * k
                    val edge = FocusSpacing.PILL.outset * k + band / 2f
                    drawRoundRect(colors.accent.copy(alpha = focus), Offset(-edge, -edge), Size(size.width + edge * 2, size.height + edge * 2), CornerRadius(size.height), style = Stroke(band))
                }
            }
            .clip(CircleShape)
            .then(if (primary) Modifier.background(colors.accent) else Modifier.glass(colors.surface).border(1.px, colors.line, CircleShape))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .height(76.px).padding(horizontal = 40.px),
        horizontalArrangement = Arrangement.spacedBy(14.px), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) Symbol(icon, 32.tpx, content, filled = focused)
        BasicText(label, style = TextStyle(color = content, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 26.tpx))
    }
}
