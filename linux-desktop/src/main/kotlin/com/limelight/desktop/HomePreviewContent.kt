// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import com.limelight.shell.ui.*
import com.limelight.desktop.input.ControllerAction

/** Original Home composition adapted for the Linux UI preview; its fixture content never launches or connects. */
@Composable
fun HomePreviewContent(uiScale: Float = 1f, onBack: () -> Unit, onUnavailableAction: () -> Unit) {
    val colors = LocalDelosColors.current
    val reducedMotion = LocalReducedMotion.current
    val stage = LocalStage.current
    val compactLayout = if (stage.compact) com.limelight.shell.screens.HomeCompact.layout(stage.stageWidth, stage.stageHeight, uiScale, stage.safe.top, stage.safe.bottom) else null
    val coverScale = compactLayout?.coverScale ?: 1f
    val tileWidth = com.limelight.shell.screens.HomeCompact.TILE * coverScale
    val coverHeight = com.limelight.shell.screens.HomeCompact.COVER_HEIGHT * coverScale
    val wideCoverWidth = com.limelight.shell.screens.HomeCompact.WIDE * coverScale
    val coverGap = com.limelight.shell.screens.HomeCompact.coverGap(coverScale)
    val games = HomePreviewFixtures.games
    var selectedIndex by remember { mutableIntStateOf(0) }
    var showDetails by remember { mutableStateOf(false) }
    val currentIndex by rememberUpdatedState(selectedIndex)
    val selected = games[selectedIndex]
    val focusRequesters = remember { games.map { FocusRequester() } }
    val stageScale = stageUnit()

    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { focusRequesters[selectedIndex].requestFocus() }
    }
    LaunchedEffect(Unit) {
        HomePreviewController.actions.collect { action ->
            when (action) {
                ControllerAction.RIGHT -> focusRequesters[(currentIndex + 1).coerceAtMost(games.lastIndex)].requestFocus()
                ControllerAction.LEFT -> focusRequesters[(currentIndex - 1).coerceAtLeast(0)].requestFocus()
                ControllerAction.UP -> showDetails = true
                ControllerAction.DOWN -> showDetails = false
                ControllerAction.ACCEPT -> if (showDetails) showDetails = false else onUnavailableAction()
                ControllerAction.SECONDARY, ControllerAction.MENU -> onUnavailableAction()
                ControllerAction.BACK -> if (showDetails) showDetails = false else onBack()
                ControllerAction.EXIT_STREAM -> Unit
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.align(Alignment.TopStart).fillMaxWidth().height(600.px)
                .drawBehind {
                    drawRect(Brush.radialGradient(
                        0f to hsl(selected.hue, 78f, 35f, .38f),
                        .58f to hsl(selected.hue2, 68f, 18f, .22f),
                        1f to Color.Transparent,
                        center = androidx.compose.ui.geometry.Offset(size.width * .25f, size.height * .55f),
                        radius = size.width * .82f,
                    ))
                },
        )
        Row(
            Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = 72.px, top = 46.px, end = 72.px),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText("DELOS", style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 25.tpx, letterSpacing = .12.em))
            BasicText("  /  LIBRARY", Modifier.padding(start = 18.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 17.tpx, letterSpacing = .08.em))
            Spacer(Modifier.weight(1f))
            Symbol(Symbols.DESKTOP_WINDOWS, 22.tpx, colors.text2)
            BasicText("  ${HomePreviewFixtures.host}", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontWeight = FontWeight.Medium, fontSize = 18.tpx))
            BasicText("  ·  ONLINE", style = TextStyle(color = colors.accent2, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 14.tpx, letterSpacing = .06.em))
            BasicText("  ·  ${HomePreviewFixtures.profile}", Modifier.padding(start = 14.px), style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 17.tpx))
        }

        Column(
            Modifier.align(Alignment.TopStart).padding(start = 96.px, top = 150.px).width(1200.px),
            verticalArrangement = Arrangement.spacedBy(12.px),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.px), verticalAlignment = Alignment.CenterVertically) {
                if (selected.running) HomeBadge("RUNNING", colors.accent2)
                if (selected.lastPlayed) HomeBadge("LAST PLAYED", colors.accent)
                if (selected.hdr) HomeBadge("HDR", colors.text2)
            }
            BasicText(selected.name, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 46.tpx, lineHeight = 1.12.em))
            BasicText(
                "${selected.year}  ·  ${selected.genres.take(2).joinToString("  ·  ")}  ·  ${selected.hours} h played",
                style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 20.tpx),
            )
            BasicText(
                selected.themes.joinToString("  ·  ").uppercase(),
                style = TextStyle(color = colors.text2.copy(alpha = .75f), fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 14.tpx, letterSpacing = .08.em),
            )
        }

        val rowPad = if (compactLayout != null) CompactRowPad else com.limelight.shell.screens.HomeStandard.ROW_PAD
        val rowTop = if (compactLayout != null) compactLayout.coverTop - CompactRowPad else com.limelight.shell.screens.HomeStandard.rowTop(uiScale)
        val bottomPad = compactLayout?.let { stage.stageHeight - it.coverBottom } ?: 110f
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .height((stage.stageHeight - rowTop).px)
                .horizontalScroll(rememberScrollState())
                .padding(start = 72.px, end = 72.px, top = rowPad.px, bottom = bottomPad.px),
            horizontalArrangement = Arrangement.spacedBy(coverGap.px),
            verticalAlignment = Alignment.Bottom,
        ) {
            games.forEachIndexed { index, game ->
                val requester = focusRequesters[index]
                val focused = index == selectedIndex
                val scale by animateFloatAsState(
                    if (reducedMotion) 1f else if (focused) FocusSpacing.TILE.scale else 1f,
                    tween(if (focused) Motion.FOCUS else Motion.FADE, easing = EaseSpring), label = "previewCoverScale",
                )
                Box(
                    Modifier
                        .width((if (index == 0) wideCoverWidth else tileWidth).px)
                        .height(coverHeight.px)
                        .focusRequester(requester)
                        .onFocusChanged { if (it.isFocused) selectedIndex = index }
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) false
                            else when (event.key) {
                                Key.DirectionRight -> { val next = (index + 1).coerceAtMost(games.lastIndex); focusRequesters[next].requestFocus(); true }
                                Key.DirectionLeft -> { val next = (index - 1).coerceAtLeast(0); focusRequesters[next].requestFocus(); true }
                                Key.DirectionUp -> { showDetails = true; true }
                                Key.DirectionDown -> { showDetails = false; true }
                                Key.Enter, Key.Spacebar -> { if (showDetails) showDetails = false else onUnavailableAction(); true }
                                Key.Escape -> { if (showDetails) showDetails = false else onBack(); true }
                                else -> false
                            }
                        }
                        .graphicsLayer { scaleX = scale; scaleY = scale }
                        .drawBehind {
                            if (focused) {
                                val outset = 7f * stageScale
                                drawRoundRect(colors.accent.copy(alpha = .95f), topLeft = androidx.compose.ui.geometry.Offset(-outset, -outset), size = androidx.compose.ui.geometry.Size(size.width + outset * 2, size.height + outset * 2), cornerRadius = androidx.compose.ui.geometry.CornerRadius(24f * stageScale))
                            }
                        }
                        .clip(RoundedCornerShape(22.dp))
                        .then(if (!focused) Modifier.border(1.dp, colors.line, RoundedCornerShape(22.dp)) else Modifier)
                        .clickable { selectedIndex = index; onUnavailableAction() },
                ) {
                    PlaceholderArt(
                        hue = game.hue, hue2 = game.hue2, icon = game.icon,
                        title = game.name, titleSize = (if (index == 0) 32f else 25f) * coverScale, titleInset = 22f * coverScale, titleBottom = 24f * coverScale,
                        glyphSize = (if (index == 0) 210f else 165f) * coverScale, glyphAlpha = if (focused) .21f else .16f,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (game.running) HomeBadge("RUNNING", Color.White.copy(alpha = .94f), Modifier.align(Alignment.TopStart).padding(12.px))
                    else if (game.lastPlayed) HomeBadge("LAST PLAYED", Color.White.copy(alpha = .94f), Modifier.align(Alignment.TopStart).padding(12.px))
                }
            }
        }

        BasicText(
            "A / Enter  Launch  ·  ↑  Game info  ·  Esc  Back     ·     Fixed preview library — host discovery and game launch are not connected",
            Modifier.align(Alignment.BottomCenter).padding(bottom = 26.px),
            style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 15.tpx),
        )

        if (showDetails) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .55f)).clickable { showDetails = false }, contentAlignment = Alignment.Center) {
                Column(
                    Modifier.width(1050.px).clip(RoundedCornerShape(28.dp)).background(colors.surface.copy(alpha = .97f))
                        .border(1.dp, colors.line, RoundedCornerShape(28.dp)).padding(52.px),
                    verticalArrangement = Arrangement.spacedBy(16.px),
                ) {
                    BasicText("GAME INFORMATION", style = TextStyle(color = colors.accent2, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 16.tpx, letterSpacing = .12.em))
                    BasicText(selected.name, style = TextStyle(color = colors.text, fontFamily = Unbounded, fontWeight = FontWeight.SemiBold, fontSize = 38.tpx))
                    BasicText(
                        buildString { append(selected.year); if (selected.hdr) append("  ·  HDR"); append("  ·  ${selected.hours} h played") },
                        style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 20.tpx),
                    )
                    BasicText("GENRES  ·  ${selected.genres.joinToString("  ·  ")}", style = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = 18.tpx))
                    BasicText("THEMES  ·  ${selected.themes.joinToString("  ·  ")}", style = TextStyle(color = colors.text, fontFamily = Figtree, fontSize = 18.tpx))
                    BasicText("Fixed Android preview metadata. Live game information and artwork services are not connected.", style = TextStyle(color = colors.text2, fontFamily = Figtree, fontSize = 16.tpx))
                    BasicText("A / Enter / Esc  Close", style = TextStyle(color = colors.accent, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 17.tpx))
                }
            }
        }
    }
}

private const val CompactRowPad = 48f

@Composable
private fun HomeBadge(label: String, color: Color, modifier: Modifier = Modifier) {
    val colors = LocalDelosColors.current
    BasicText(
        label,
        modifier.clip(RoundedCornerShape(50)).background(colors.surface.copy(alpha = .84f)).padding(horizontal = 12.px, vertical = 6.px),
        style = TextStyle(color = color, fontFamily = Figtree, fontWeight = FontWeight.Bold, fontSize = 13.tpx, letterSpacing = .06.em),
    )
}

object HomePreviewController {
    val actions = kotlinx.coroutines.flow.MutableSharedFlow<ControllerAction>(extraBufferCapacity = 16)
}
