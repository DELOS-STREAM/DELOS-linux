package com.limelight.shell.companion

import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.limelight.R
import com.limelight.shell.StreamMenuHost
import com.limelight.shell.StreamStats
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.px
import com.limelight.shell.ui.tpx
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** The touchpad of the stream: a PC's (cursor, glide, two fingers) or a console's (the DualSense's own, 1:1). */
@Composable
internal fun TouchPage(state: CompanionState.Stream) {
    val commands = state.commands
    if (commands == null) {
        CompanionMessage(state.gameName.orEmpty(), stringResource(R.string.companion_menu_unavailable), Modifier.fillMaxSize())
        return
    }
    val (settings, _) = rememberCompanionTouchSettings()
    val haptics = LocalTouchHaptics.current
    val line: @Composable BoxScope.() -> Unit = { StreamLine(state.gameName.orEmpty(), state.stats, figures = !commands.menu.inputOnly) }
    if (commands.menu.playStation) {
        val pad = remember(commands) { ConsolePad(commands.touch) }
        SideEffect { pad.haptics = haptics }
        ConsoleTouch(pad, commands, line)
    } else {
        val pad = remember(commands) { PointerPad(commands.touch) }
        SideEffect {
            pad.settings = settings
            pad.haptics = haptics
        }
        var used by remember(pad) { mutableStateOf(false) }
        TouchSurface(
            pad, SolidColor(LocalCompanionFills.current.box), LocalDelosColors.current.accent2, Modifier.fillMaxSize(), onTouched = { used = true }, under = line,
        ) { Hints(PC_HINTS, used) }
    }
}

/** The DualSense's touchpad over its buttons (`.ds`): the pad takes the full width. */
@Composable
private fun ConsoleTouch(pad: ConsolePad, commands: StreamCommands, line: @Composable BoxScope.() -> Unit) {
    val colors = LocalDelosColors.current
    val fills = LocalCompanionFills.current
    var used by remember(pad) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
        TouchSurface(
            pad, remember(fills) { Brush.verticalGradient(listOf(quieter(fills.tile), quieter(fills.box))) }, remember(colors) { lerp(colors.accent, colors.accent2, .5f) },
            Modifier.weight(1f).fillMaxWidth(), onTouched = { used = true }, under = line,
        ) { Hints(CONSOLE_HINTS, used) }
        ConsoleButtons(commands)
    }
}

/** [color] with a third less of its colour and the same lightness: the console's pad stands out from the blue buttons under it. */
private fun quieter(color: Color): Color {
    val grey = (maxOf(color.red, color.green, color.blue) + minOf(color.red, color.green, color.blue)) / 2f
    fun mix(channel: Float) = channel + (grey - channel) / 3f
    return Color(mix(color.red), mix(color.green), mix(color.blue), color.alpha)
}

/**
 * Over the surface (`.st`): what plays, its frame rate and the total latency. A figure that is not measured is a dash; Remote Input has
 * no picture to measure, so no [figures].
 */
@Composable
private fun BoxScope.StreamLine(name: String, stats: StreamStats?, figures: Boolean) {
    val fps = stats?.fps?.roundToInt()?.toString() ?: DASH
    val latency = stats?.totalLatencyMs?.roundToInt()?.coerceAtMost(999)?.toString() ?: DASH
    Row(
        Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(start = 38.px, end = 38.px, top = 32.px),
        horizontalArrangement = Arrangement.spacedBy(26.px), verticalAlignment = Alignment.CenterVertically,
    ) {
        CompanionText(name, 30, Modifier.weight(1f), color = LocalDelosColors.current.text3)
        if (figures) {
            Figure(stringResource(R.string.settings_value_fps, fps), fps)
            Figure(stringResource(R.string.companion_touch_latency, latency), latency)
        }
    }
}

/** [text] with its [value] a step brighter. */
@Composable
private fun Figure(text: String, value: String) {
    val colors = LocalDelosColors.current
    val at = text.indexOf(value)
    val styled = if (at < 0) AnnotatedString(text) else buildAnnotatedString {
        append(text)
        addStyle(SpanStyle(color = colors.text2, fontWeight = FontWeight.Bold), at, at + value.length)
    }
    BasicText(
        styled, maxLines = 1,
        style = TextStyle(color = colors.text3, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 30.tpx, fontFeatureSettings = "tnum"),
    )
}

/** One gesture of the hints (`.tip`): its drawing in a square of 96, [faint] the quiet part of it, what the fingers do and what comes of it. */
private class TouchHint(val drawing: String, val title: Int, val note: Int, val faint: String? = null)

private fun circle(x: Int, y: Int, r: Int) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0" // l10n-ignore: a drawing

private val TWO_FINGERS = circle(30, 48, 13) + circle(66, 48, 13)
private const val UP_AND_DOWN = "M30 24V12m-7 7 7-7 7 7M66 72v12m-7-7 7 7 7-7" // l10n-ignore: a drawing
private const val ALL_WAYS = "M48 24V8m-7 7 7-7 7 7M48 72V88m-7-7 7 7 7-7M24 48H8m7-7-7 7 7 7M72 48H88m-7-7 7 7-7 7" // l10n-ignore: a drawing

/** The marks of the Create and the Options button on the controller, on a square of 58. */
private const val CREATE_MARK = "M29 10V26M10 18 20 31M48 18 38 31" // l10n-ignore: a drawing
private const val OPTIONS_MARK = "M12 17H46M12 29H46M12 41H46" // l10n-ignore: a drawing

private val PC_HINTS = listOf(
    TouchHint(circle(48, 48, 13), R.string.companion_touch_tap, R.string.companion_touch_tap_note, circle(48, 48, 28)),
    TouchHint(TWO_FINGERS, R.string.companion_touch_two, R.string.companion_touch_two_note),
    TouchHint(TWO_FINGERS + UP_AND_DOWN, R.string.companion_touch_scroll, R.string.companion_touch_scroll_note),
)

private val CONSOLE_HINTS = listOf(
    TouchHint(circle(48, 48, 13), R.string.companion_touch_console_tap, R.string.companion_touch_console_tap_note, circle(48, 48, 28)),
    TouchHint(
        circle(48, 48, 12) + ALL_WAYS,
        R.string.companion_touch_console_swipe, R.string.companion_touch_console_swipe_note,
    ),
    TouchHint(TWO_FINGERS, R.string.companion_touch_two, R.string.companion_touch_console_two_note),
)

/** What the fingers can do here, until the first of them lands. */
@Composable
private fun BoxScope.Hints(hints: List<TouchHint>, used: Boolean) {
    val colors = LocalDelosColors.current
    val shown = animateFloatAsState(if (used) 0f else 1f, if (LocalReducedMotion.current) snap() else tween(500), label = "touchHints")
    Row(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 38.px, end = 38.px, bottom = 44.px).graphicsLayer { alpha = shown.value },
        horizontalArrangement = Arrangement.spacedBy(64.px, Alignment.CenterHorizontally), verticalAlignment = Alignment.Top,
    ) {
        hints.forEach { hint ->
            Column(Modifier.widthIn(max = 330.px), horizontalAlignment = Alignment.CenterHorizontally) {
                LineDrawing(hint.drawing, 96, 96f, 4f, colors.accent2.copy(alpha = .75f), hint.faint)
                CompanionText(stringResource(hint.title), 28, Modifier.padding(top = 14.px), color = colors.text2, maxLines = 2, align = TextAlign.Center)
                CompanionText(
                    stringResource(hint.note), 26, Modifier.padding(top = 14.px), color = colors.text3, weight = FontWeight.Medium, maxLines = 2, align = TextAlign.Center,
                )
            }
        }
    }
}

/** A drawing of lines with round ends, [size] units large, made on a square of [box] with lines [width] wide; [faint] at 40 % of the colour. */
@Composable
private fun LineDrawing(drawing: String, size: Int, box: Float, width: Float, color: Color, faint: String? = null) {
    val line = remember(drawing) { PathParser().parsePathString(drawing).toPath() }
    val quiet = remember(faint) { faint?.let { PathParser().parsePathString(it).toPath() } }
    Box(
        Modifier.size(size.px).drawBehind {
            val stroke = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
            scale(this.size.width / box, Offset.Zero) {
                drawPath(line, color, style = stroke)
                if (quiet != null) drawPath(quiet, color, alpha = .4f, style = stroke)
            }
        },
    )
}

/** Create, the microphone, PS and Options (`.bt`), 168 high; without a microphone the others share the row. */
@Composable
private fun ConsoleButtons(commands: StreamCommands) {
    val colors = LocalDelosColors.current
    val keys = remember(commands) { ConsoleKeys(commands.touch) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { keys.releaseAll() }
    Row(Modifier.fillMaxWidth().height(168.px), horizontalArrangement = Arrangement.spacedBy(CompanionCanvas.GAP.px)) {
        val cell = Modifier.weight(1f).fillMaxHeight()
        HeldButton(keys, ConsoleButton.CREATE, stringResource(R.string.companion_touch_create), cell) {
            LineDrawing(CREATE_MARK, 62, 58f, 5f, colors.text)
        }
        Microphone(commands.menu, cell)
        HeldButton(keys, ConsoleButton.PS, "PS", cell) { Symbol(Symbols.PLAYSTATION_MARK, 62.tpx, colors.text, filled = true) } // l10n-ignore: the button's name
        HeldButton(keys, ConsoleButton.OPTIONS, stringResource(R.string.companion_touch_options), cell) {
            LineDrawing(OPTIONS_MARK, 62, 58f, 5f, colors.text)
        }
    }
}

/** A console's button, down exactly as long as a finger is on it: the finger lifts, slides off or is taken away, or the button itself goes, and it is up. */
@Composable
private fun HeldButton(keys: ConsoleKeys, button: ConsoleButton, label: String, modifier: Modifier, icon: @Composable () -> Unit) {
    var down by remember { mutableStateOf(false) }
    val open = LocalStreamPageOpen.current
    val haptics by rememberUpdatedState(LocalTouchHaptics.current)
    val scale = animateFloatAsState(if (down) PRESS_SCALE else 1f, if (LocalReducedMotion.current) snap() else tween(120), label = "consoleButton")
    ButtonFace(
        label, LocalCompanionFills.current.box,
        modifier.graphicsLayer { scaleX = scale.value; scaleY = scale.value }.pointerInput(keys, button, open) {
            if (!open) return@pointerInput
            awaitEachGesture {
                val finger = awaitFirstDown()
                finger.consume()
                try {
                    keys.press(button)
                    haptics.key()
                    down = true
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == finger.id } ?: break
                        val at = change.position
                        if (!change.pressed || at.x < 0f || at.y < 0f || at.x > size.width || at.y > size.height) break
                        change.consume()
                    }
                } finally {
                    keys.release(button)
                    down = false
                }
            }
        },
        icon,
    )
}

/** The microphone: a tap mutes it, red with a stroke across it while it is. Nothing without one ([StreamMenuHost.microphoneAvailable]). */
@Composable
private fun Microphone(menu: StreamMenuHost, modifier: Modifier) {
    // The menu's getters cannot be observed: read again after every tap and once a second
    var available by remember(menu) { mutableStateOf(menu.microphoneAvailable) }
    var muted by remember(menu) { mutableStateOf(menu.microphoneMuted) }
    LaunchedEffect(menu) {
        while (true) {
            delay(1000)
            available = menu.microphoneAvailable
            muted = menu.microphoneMuted
        }
    }
    if (!available) return
    val colors = LocalDelosColors.current
    val fills = LocalCompanionFills.current
    val reduced = LocalReducedMotion.current
    val fill by animateColorAsState(if (muted) fills.muted else fills.box, if (reduced) snap() else tween(200), label = "microphone")
    val stroke = animateFloatAsState(if (muted) 1f else 0f, if (reduced) snap() else tween(200, easing = CompanionEase), label = "microphoneStroke")
    ButtonFace(
        stringResource(if (muted) R.string.companion_touch_muted else R.string.stream_menu_row_microphone), fill,
        modifier.companionPress(scale = PRESS_SCALE) {
            menu.setMicrophoneMuted(!muted)
            muted = menu.microphoneMuted
        },
    ) {
        Symbol(
            Symbols.MICROPHONE, 62.tpx, colors.text, filled = muted, fadeMillis = 200,
            modifier = Modifier.drawWithContent {
                drawContent()
                if (stroke.value > 0f) rotate(-42f) {
                    // Drawn from its upper end, in a gap of the button's colour
                    val unit = size.height / 62f
                    val top = Offset(center.x - 3.5f * unit, center.y - 36f * unit)
                    val gap = 5f * unit
                    val length = 72f * unit * stroke.value
                    drawRoundRect(fill, Offset(top.x - gap, top.y - gap), Size(7f * unit + 2 * gap, length + 2 * gap), CornerRadius(9f * unit))
                    drawRoundRect(colors.text, top, Size(7f * unit, length), CornerRadius(4f * unit))
                }
            },
        )
    }
}

/** The face of a button under the pad: its icon over its name. */
@Composable
private fun ButtonFace(label: String, fill: Color, modifier: Modifier, icon: @Composable () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(44.px)).background(fill).padding(horizontal = 12.px),
        verticalArrangement = Arrangement.spacedBy(14.px, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Every icon in the same square, or the names under a glyph and under a drawing stand a pixel apart
        Box(Modifier.size(62.px), contentAlignment = Alignment.Center) { icon() }
        CompanionText(label, 31, align = TextAlign.Center)
    }
}

private const val PRESS_SCALE = .95f
private const val DASH = "\u2014" // l10n-ignore: unavailable data marker
