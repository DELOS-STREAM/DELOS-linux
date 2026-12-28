package com.limelight.shell.companion

import com.limelight.shell.side.PlatformSide
import com.limelight.shell.xbox.xboxColors
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import com.limelight.shell.ui.DelosColors
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.Legibility
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.Unbounded
import com.limelight.shell.ui.hsl
import com.limelight.shell.ui.px
import com.limelight.shell.ui.readableOn
import com.limelight.shell.ui.tpx

/*
 * The look of the Companion Screen (docs/DUAL_SCREEN.md, "Look"): a pure black panel with solid boxes that fill it, no glass, no blur, no lines. One
 * canvas for every panel, the approved prototype's: its numbers are used 1:1 through [px] and [tpx].
 */

/** The canvas a panel is drawn on: 1240 units wide like the AYN Thor's lower panel, wider on a panel too flat for [MIN_HEIGHT]; always 900 units high or more. */
internal object CompanionCanvas {
    const val WIDTH = 1240f
    const val MIN_HEIGHT = 900f

    /** The margin around the panel's content and the gap between its boxes. */
    const val MARGIN = 22
    const val GAP = 18

    /** Dp per unit for a panel of [width] x [height] dp. */
    fun unit(width: Float, height: Float): Float = minOf(width / WIDTH, height / MIN_HEIGHT)
}

/** Lays [content] out on the companion's canvas: inside it [px] and [tpx] are the prototype's pixels. */
@Composable
internal fun CompanionStage(content: @Composable BoxScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val unit = CompanionCanvas.unit(maxWidth.value, maxHeight.value)
        if (unit <= 0f) return@BoxWithConstraints
        // The device's smallest text holds here too (docs/DESIGN_SYSTEM.md, L18): 29 units on the Thor's lower panel
        val stage = StageMetrics(unit, maxWidth.value / unit, maxHeight.value / unit, LocalStage.current.shape, minTextDp = LocalStage.current.minTextDp)
        CompositionLocalProvider(LocalStage provides stage) { Box(Modifier.fillMaxSize(), content = content) }
    }
}

/** The solid fills of the Companion Screen; text and accents come from [LocalDelosColors], which [CompanionLook] sets for it. */
@Immutable
internal data class CompanionFills(
    /** A box on the black panel, and a tile inside a box. */
    val box: Color,
    val tile: Color,
    /** A tile that is on or chosen: its fill and the quiet text on it. */
    val on: Color,
    val onText: Color,
    /** The keyboard's plate (top and bottom), a key and a quiet key. */
    val plateTop: Color,
    val plateBottom: Color,
    val key: Color,
    val quietKey: Color,
    /** The dots of the touch surface. */
    val dot: Color,
    /** The muted microphone. */
    val muted: Color,
)

internal val LocalCompanionFills = staticCompositionLocalOf<CompanionFills> { error("CompanionLook is missing") }

internal object CompanionPalette {
    fun fills(colors: DelosColors, side: PlatformSide): CompanionFills {
        val playStation = side == PlatformSide.PLAYSTATION
        val h = if (playStation) PS_HUE else colors.baseHue
        // The palette's own saturation at most: the muted palettes stay muted
        fun s(value: Float) = value
        // XBOX's grey is almost neutral, its green belongs to what is on
        if (side == PlatformSide.XBOX) return CompanionFills(
            box = hsl(h, 9f, 11.5f), tile = hsl(h, 8f, 17f), on = hsl(XBOX_HUE, 70f, 18f), onText = hsl(100f, 30f, 84f),
            plateTop = hsl(h, 10f, 13f), plateBottom = hsl(h, 11f, 9.5f), key = hsl(h, 9f, 20f), quietKey = hsl(h, 9f, 14.5f),
            dot = hsl(h, 12f, 72f, .17f), muted = hsl(352f, 58f, 33f),
        )
        return CompanionFills(
            box = if (playStation) hsl(h, 45f, 12f) else hsl(h, s(28f), 11.5f),
            tile = if (playStation) hsl(h, 40f, 18f) else hsl(h, s(26f), 17f),
            on = if (playStation) hsl(214f, 62f, 27f) else hsl(colors.accentHue, 52f, 25f),
            onText = if (playStation) hsl(210f, 40f, 86f) else hsl(colors.accentHue, 30f, 82f),
            plateTop = hsl(h, 44f, 13f), plateBottom = hsl(h, 47f, 9.5f), key = hsl(h, 39f, 20f), quietKey = hsl(h, 42f, 14.5f),
            dot = if (playStation) hsl(212f, 45f, 74f, .17f) else hsl(h, 20f, 72f, .17f),
            muted = hsl(352f, 58f, 33f),
        )
    }

    /**
     * The colours of text and accents: the dark theme's in every theme (the panel is black), PlayStation's blue ones and XBOX's own palette. The
     * texts read on the boxes and the tiles in them, the accent as text also on a tile that is on, and what sits on an accent is the ink that
     * reads there (docs/DESIGN_SYSTEM.md, C1, C2).
     */
    fun colors(dark: DelosColors, side: PlatformSide): DelosColors {
        val black = (if (side == PlatformSide.XBOX) xboxColors(dark = true) else dark).copy(bg = Color.Black)
        val fills = fills(black, side)
        val own = if (side != PlatformSide.PLAYSTATION) black else hsl(212f, 100f, 62f).let { accent ->
            val accent2 = hsl(205f, 100f, 72f)
            black.copy(
                accent = accent, accent2 = accent2, accentText = accent, accent2Text = accent2, onAccent = Legibility.inkOn(accent, Color.White, PS_HUE),
                onAccent2 = Legibility.markOn(listOf(accent, accent2), Color.White, PS_HUE),
                fill = accent, onFill = Legibility.inkOn(accent, Color.White, PS_HUE), progress = accent2,
            )
        }
        return own.readableOn(listOf(fills.box, fills.tile)).let { it.copy(accentText = Legibility.lifted(it.accentText, fills.on.luminance(), lighter = true)) }
    }

    private const val PS_HUE = 222f
    private const val XBOX_HUE = 120f
}

/** The companion's colours for what follows; [side]: whose stream or page it is. [LocalDelosColors] must be the dark theme's. */
@Composable
internal fun CompanionLook(side: PlatformSide, content: @Composable () -> Unit) {
    val dark = LocalDelosColors.current
    val colors = remember(dark, side) { CompanionPalette.colors(dark, side) }
    val fills = remember(dark, side) { CompanionPalette.fills(if (side == PlatformSide.XBOX) colors else dark, side) }
    CompositionLocalProvider(LocalDelosColors provides colors, LocalCompanionFills provides fills, content = content)
}

/** The companion's own easing (`--e` of the prototype). */
internal val CompanionEase = CubicBezierEasing(.2f, .8f, .2f, 1f)

/** A solid rounded box, the panel's building block. */
@Composable
internal fun CompanionBox(modifier: Modifier = Modifier, corner: Int = 48, fill: Color = LocalCompanionFills.current.box, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.clip(RoundedCornerShape(corner.px)).background(fill), content = content)
}

/** A box whose blocks stand under each other, 30 inside its edge and 24 apart (`.box`). */
@Composable
internal fun CompanionColumnBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    CompanionBox(modifier) { Column(Modifier.fillMaxSize().padding(30.px), verticalArrangement = Arrangement.spacedBy(24.px), content = content) }
}

/** Answers every press of a control with a click under the finger, as it goes down. */
@Composable
internal fun rememberFeltPresses(): MutableInteractionSource {
    val source = remember { MutableInteractionSource() }
    val haptics by rememberUpdatedState(LocalTouchHaptics.current)
    LaunchedEffect(source) { source.interactions.collect { if (it is PressInteraction.Press) haptics.key() } }
    return source
}

/** A touch surface that squeezes to [scale] under the finger and answers a tap with [onClick]. */
@Composable
internal fun Modifier.companionPress(enabled: Boolean = true, scale: Float = Motion.PRESS_SCALE, onClick: () -> Unit): Modifier {
    val source = rememberFeltPresses()
    val pressed by source.collectIsPressedAsState()
    val reduced = LocalReducedMotion.current
    val s = animateFloatAsState(if (pressed) scale else 1f, if (reduced) snap() else tween(140, easing = Motion.EaseOutCss), label = "companionPress")
    return graphicsLayer { scaleX = s.value; scaleY = s.value }.clickable(source, null, enabled, role = Role.Button, onClick = onClick)
}

/** A text of the Companion Screen in the body face. Never under the device's smallest text. */
@Composable
internal fun CompanionText(
    text: String, size: Number, modifier: Modifier = Modifier, color: Color = LocalDelosColors.current.text, weight: FontWeight = FontWeight.SemiBold,
    maxLines: Int = 1, align: TextAlign = TextAlign.Start, lineHeight: Float = 1.2f, display: Boolean = false,
) {
    BasicText(
        text, modifier,
        style = TextStyle(
            color = color, fontFamily = if (display) Unbounded else Figtree, fontWeight = weight, fontSize = size.tpx, lineHeight = lineHeight.em, textAlign = align,
            fontFeatureSettings = "tnum",
        ),
        maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    )
}

/**
 * A tile (`.t`): the icon at the top, the [label] under it, the [state] in the top right corner. [on] gives it the warm fill and the filled icon.
 * [inBox]: it lies in a box and is one step lighter. [row]: icon and label beside each other (a tile too low for two lines).
 */
@Composable
internal fun CompanionTileButton(
    label: String, icon: String?, onClick: () -> Unit, modifier: Modifier = Modifier, state: String? = null, note: String? = null, on: Boolean = false,
    inBox: Boolean = false, row: Boolean = false, primary: Boolean = false, enabled: Boolean = true, centred: Boolean = false,
) {
    val colors = LocalDelosColors.current
    val fills = LocalCompanionFills.current
    val fill = when { primary -> colors.accent; on -> fills.on; inBox -> fills.tile; else -> fills.box }
    val text = if (primary) colors.onAccent else colors.text
    val quiet = when { primary -> colors.onAccent; on -> fills.onText; else -> colors.text2 }
    val tint = when { primary -> colors.onAccent; on -> colors.accentText; else -> colors.accent2Text }
    val alpha = if (enabled) 1f else .4f
    Box(
        modifier.companionPress(enabled, onClick = onClick).graphicsLayer { this.alpha = alpha }.clip(RoundedCornerShape(44.px)).background(fill)
            .padding(horizontal = (if (row) 24 else 30).px, vertical = (if (row) 0 else 26).px),
        contentAlignment = if (centred) Alignment.Center else Alignment.CenterStart,
    ) {
        if (row || centred) {
            Row(horizontalArrangement = Arrangement.spacedBy(22.px), verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) Symbol(icon, 60.tpx, tint, filled = on || primary)
                Column(if (centred) Modifier else Modifier.weight(1f)) {
                    CompanionText(label, 34, color = text, maxLines = 2, lineHeight = 1.12f)
                    if (state != null) CompanionText(state, 28, color = if (on) colors.accentText else quiet)
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().align(Alignment.TopStart), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) Symbol(icon, 76.tpx, tint, filled = on || primary) else Box(Modifier)
                if (state != null) CompanionText(state, 31, Modifier.padding(start = 12.px).weight(1f), color = if (on) colors.accentText else quiet, align = TextAlign.End)
            }
            Column(Modifier.align(Alignment.BottomStart), verticalArrangement = Arrangement.spacedBy(10.px)) {
                CompanionText(label, 37, color = text, maxLines = 2, lineHeight = 1.12f)
                if (note != null) CompanionText(note, 29, color = quiet, weight = FontWeight.Normal, maxLines = 3, lineHeight = 1.32f)
            }
        }
    }
}

/** One action of a [CompanionActions] row; [weight]: its share of the row's width. */
@Immutable
internal data class CompanionAction(val label: String, val icon: String?, val onClick: () -> Unit, val primary: Boolean = false, val enabled: Boolean = true, val weight: Float = 1f)

/** The buttons at the bottom of a page (`.btns`), 150 high: the primary one first, in the accent. */
@Composable
internal fun CompanionActions(actions: List<CompanionAction>, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(150.px), horizontalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
        actions.forEach { CompanionTileButton(it.label, it.icon, it.onClick, Modifier.weight(it.weight).fillMaxHeight(), primary = it.primary, enabled = it.enabled, centred = true) }
    }
}

/** A round icon button, 104 across (Back in a box's heading). */
@Composable
internal fun CompanionRoundButton(icon: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.size(104.px).companionPress(onClick = onClick).clip(CircleShape).background(LocalCompanionFills.current.tile), contentAlignment = Alignment.Center) {
        Symbol(icon, 52.tpx, LocalDelosColors.current.text)
    }
}

/** A box's heading (`.h`), 104 high: Back, the icon, the title in the display face and what belongs at its end (a switch). */
@Composable
internal fun CompanionHeading(title: String, icon: String?, onBack: (() -> Unit)? = null, end: (@Composable () -> Unit)? = null) {
    val colors = LocalDelosColors.current
    Row(Modifier.fillMaxWidth().height(104.px), horizontalArrangement = Arrangement.spacedBy(24.px), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) CompanionRoundButton(Symbols.CHEVRON_LEFT, onBack)
        if (icon != null) Symbol(icon, 62.tpx, colors.accentText, filled = true)
        CompanionText(title, 44, Modifier.weight(1f), display = true)
        end?.invoke()
    }
}

/** The switch (`.sw`), 190 x 100. */
@Composable
internal fun CompanionSwitch(on: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val colors = LocalDelosColors.current
    val fills = LocalCompanionFills.current
    val p by animateFloatAsState(if (on) 1f else 0f, if (LocalReducedMotion.current) snap() else tween(320, easing = CompanionEase), label = "companionSwitch")
    Box(
        Modifier.size(190.px, 100.px).graphicsLayer { alpha = if (enabled) 1f else .4f }.clip(CircleShape).background(fills.tile)
            .drawBehind { drawRect(Brush.horizontalGradient(listOf(colors.accent2, colors.accent)), alpha = p) }
            .clickable(rememberFeltPresses(), null, enabled, role = Role.Switch) { onChange(!on) },
        contentAlignment = Alignment.CenterStart,
    ) {
        val travel = 90.px
        Box(Modifier.padding(start = 12.px).graphicsLayer { translationX = travel.toPx() * p }.size(76.px).clip(CircleShape).background(if (on) colors.onAccent2 else colors.text2))
    }
}

/**
 * A value with its slider between minus and plus (`.ste`, 132 high), the [label] and the value [text] over them when given. The slider follows the finger from
 * anywhere on it; [onChange] gets every value (snapped to [step]), [onCommit] the one the finger lifts at and every step of the buttons.
 */
@Composable
internal fun CompanionSlider(
    value: Int, min: Int, max: Int, step: Int, onChange: (Int) -> Unit, modifier: Modifier = Modifier, label: String? = null, text: String? = null,
    enabled: Boolean = true, onCommit: (Int) -> Unit = {},
) {
    val colors = LocalDelosColors.current
    val fills = LocalCompanionFills.current
    val change by rememberUpdatedState(onChange)
    val commit by rememberUpdatedState(onCommit)
    fun nudge(by: Int) { val next = (value + by).coerceIn(min, max); if (next != value) { change(next); commit(next) } }
    Column(modifier.fillMaxWidth().graphicsLayer { alpha = if (enabled) 1f else .4f }, verticalArrangement = Arrangement.spacedBy(16.px)) {
        if (label != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            CompanionText(label, 36, Modifier.weight(1f))
            if (text != null) CompanionText(text, 52, color = colors.accent2Text)
        }
        Row(Modifier.fillMaxWidth().height(132.px), horizontalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
            StepButton("\u2212", enabled) { nudge(-step) }
            var last by remember { mutableStateOf(value) }
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(44.px)).background(fills.tile)
                    .pointerInput(enabled, min, max, step) {
                        if (!enabled) return@pointerInput
                        awaitEachGesture {
                            fun at(x: Float) = snapSliderValue(x / size.width.coerceAtLeast(1), min, max, step)
                            val down = awaitFirstDown()
                            down.consume()
                            last = at(down.position.x)
                            change(last)
                            while (true) {
                                val pointer = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                val next = at(pointer.position.x)
                                if (next != last) { last = next; change(next) }
                                pointer.consume()
                                if (!pointer.pressed) break
                            }
                            commit(last)
                        }
                    }
                    .drawBehind {
                        val f = ((value - min).toFloat() / (max - min).coerceAtLeast(1)).coerceIn(0f, 1f)
                        if (f > 0f) drawRoundRect(Brush.horizontalGradient(listOf(colors.accent2, colors.accent), 0f, size.width * f), Offset.Zero, Size(size.width * f, size.height), CornerRadius(size.height / 3f))
                    },
            )
            StepButton("+", enabled) { nudge(step) }
        }
    }
}

/** The value of a slider track a finger at [fraction] (0..1) of its width stands for, snapped to [step] and held in [min]..[max]. */
internal fun snapSliderValue(fraction: Float, min: Int, max: Int, step: Int): Int {
    val raw = min + fraction.coerceIn(0f, 1f) * (max - min)
    val snapped = min + Math.round((raw - min) / step) * step
    return snapped.coerceIn(min, max)
}

@Composable
private fun StepButton(sign: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(132.px).companionPress(enabled, .95f, onClick).clip(RoundedCornerShape(44.px)).background(LocalCompanionFills.current.tile), contentAlignment = Alignment.Center) {
        CompanionText(sign, 76, weight = FontWeight.Medium, lineHeight = 1f)
    }
}

/** A fact of a page (`.fc`): what it is over its value; [big]: a number in the display face and the second accent. */
@Immutable
internal data class CompanionFact(val label: String, val value: String, val big: Boolean = false)

/** Facts in rows of [columns], every one a box of the same size; nothing is drawn for a fact the app does not know, so give only known ones. */
@Composable
internal fun CompanionFacts(facts: List<CompanionFact>, modifier: Modifier = Modifier, columns: Int = 3) {
    val colors = LocalDelosColors.current
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
        facts.chunked(columns).forEach { line ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
                line.forEach { fact ->
                    CompanionBox(Modifier.weight(1f).fillMaxHeight(), corner = 40) {
                        Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 32.px), verticalArrangement = Arrangement.spacedBy(12.px)) {
                            CompanionText(fact.label, 27, color = colors.text3)
                            CompanionText(fact.value, if (fact.big) 70 else 38, color = if (fact.big) colors.accent2Text else colors.text, maxLines = if (fact.big) 1 else 2, lineHeight = 1.12f, display = fact.big)
                        }
                    }
                }
            }
        }
    }
}

/** What a page has to say, in the middle of its box (`.mid`): the icon, one short title, one or two sentences and [extra] under them. */
@Composable
internal fun CompanionMessage(title: String, text: String?, modifier: Modifier = Modifier, icon: String? = null, extra: (@Composable () -> Unit)? = null) {
    val colors = LocalDelosColors.current
    CompanionBox(modifier.fillMaxWidth()) {
        Column(Modifier.align(Alignment.Center).padding(48.px), verticalArrangement = Arrangement.spacedBy(26.px), horizontalAlignment = Alignment.CenterHorizontally) {
            if (icon != null) Symbol(icon, 150.tpx, colors.accentText, filled = true)
            CompanionText(title, 60, maxLines = 2, align = TextAlign.Center, lineHeight = 1.15f, display = true)
            if (!text.isNullOrBlank()) CompanionText(text, 38, color = colors.text2, weight = FontWeight.Normal, maxLines = 5, align = TextAlign.Center, lineHeight = 1.42f)
            extra?.invoke()
        }
    }
}

/** A page of the shell (`.full`): its boxes under each other, [CompanionCanvas.MARGIN] from the panel's edges. */
@Composable
internal fun CompanionFullPage(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().padding(CompanionCanvas.MARGIN.px), verticalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px), content = content)
}

/** Equal cells in rows of [columns], filling the height; a last row that is not full keeps the width of its cells. */
@Composable
internal fun <T> CompanionGrid(items: List<T>, columns: Int, modifier: Modifier = Modifier, cell: @Composable RowScope.(T, Int) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
        items.chunked(columns).forEachIndexed { r, line ->
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
                line.forEachIndexed { c, item -> cell(item, r * columns + c) }
                repeat(columns - line.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}
