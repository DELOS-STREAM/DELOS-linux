package com.limelight.shell.companion

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.em
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.limelight.shell.keyboard.KeyDef
import com.limelight.shell.keyboard.KeyGlyph
import com.limelight.shell.keyboard.KeyKind
import com.limelight.shell.keyboard.keyboardPlatformTextStyle
import com.limelight.shell.platform.LocalConfiguration
import com.limelight.shell.platform.ShellKeys
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.Legibility
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.hsl
import com.limelight.shell.ui.px
import com.limelight.shell.ui.stageUnit
import com.limelight.shell.ui.symbolsRegular
import com.limelight.shell.ui.tpx
import java.util.WeakHashMap
import kotlin.math.roundToInt

private const val PLATE_PAD = 22
private const val KEY_GAP = 10

/** Caps Lock as the keyboard of each stream left it: the PC keeps it on while another page is open. */
private val capsOf = WeakHashMap<StreamCommands, Boolean>()

/**
 * The keyboard of the stream (`.kb`): the Full keyboard's "Flat console" look on a plate that fills the page, its keys in the order of the app's language
 * ([CompanionKeys]). What is typed is on the PC, so there is no text here. Whatever is down is let go when the page or the window leaves.
 */
@Composable
internal fun KeyboardPage(state: CompanionState.Stream) {
    val commands = state.commands
    val keys = remember(commands) {
        CompanionKeyState(caps = commands != null && capsOf[commands] == true, onCaps = { if (commands != null) capsOf[commands] = it }) { code, down -> commands?.sendKey?.invoke(code, down) }
    }
    val haptics by rememberUpdatedState(LocalTouchHaptics.current)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, keys) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) keys.releaseAll() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            keys.releaseAll()
        }
    }
    val open = LocalStreamPageOpen.current
    LaunchedEffect(open) { if (!open) keys.releaseAll() }
    val language = LocalConfiguration.current.locales[0].toLanguageTag()
    val letters = remember(language) { CompanionKeyPlate(CompanionKeys.letters(CompanionKeys.layout(language))) }
    val functions = remember { CompanionKeyPlate(CompanionKeys.functions) }
    val fills = LocalCompanionFills.current
    val k = stageUnit()
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(fills.plateTop, fills.plateBottom)), RoundedCornerShape(48.px))
            // One reader for the whole plate: a finger keeps its key when the rows change under it, and one between two keys still types
            .pointerInput(keys, letters, k) {
                val pad = PLATE_PAD * k
                val gap = KEY_GAP * k
                try {
                    awaitPointerEventScope {
                        while (true) {
                            for (change in awaitPointerEvent().changes) {
                                val id = change.id.value
                                if (change.changedToDown()) {
                                    val plate = if (keys.fn) functions else letters
                                    val key = plate.keyAt(change.position.x - pad, change.position.y - pad, size.width - 2 * pad, size.height - 2 * pad, gap)
                                    keys.press(id, key, change.uptimeMillis)
                                    haptics.key()
                                } else if (!change.pressed && change.previousPressed) {
                                    // A gesture the system takes away arrives as an up that is already consumed
                                    keys.lift(id, change.uptimeMillis, cancelled = change.isConsumed)
                                }
                                change.consume()
                            }
                        }
                    }
                } finally {
                    keys.releaseAll()
                }
            }
            .padding(PLATE_PAD.px),
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(KEY_GAP.px)) {
            val turn = if (LocalReducedMotion.current) snap<Float>() else tween(Motion.FADE, easing = Motion.Ease)
            letters.rows.indices.forEach { row ->
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    // The bottom row is the same on both sides
                    if (row == letters.rows.lastIndex) KeyRow(letters, row, keys)
                    else Crossfade(keys.fn, animationSpec = turn, label = "companionFn") { KeyRow(if (it) functions else letters, row, keys) }
                }
            }
        }
        KeyBubble(keys, letters, functions)
    }
}

@Composable
private fun KeyRow(plate: CompanionKeyPlate, row: Int, state: CompanionKeyState) {
    val gap = KEY_GAP * stageUnit()
    Layout({ plate.rows[row].forEach { key(it.code) { PlateKey(it, state) } } }, Modifier.fillMaxSize()) { keys, constraints ->
        val spans = plate.spans(row, constraints.maxWidth.toFloat(), gap)
        val placed = keys.mapIndexed { i, key ->
            val left = spans[i].start.roundToInt()
            key.measure(Constraints.fixed(spans[i].end.roundToInt() - left, constraints.maxHeight))
        }
        layout(constraints.maxWidth, constraints.maxHeight) { placed.forEachIndexed { i, key -> key.place(spans[i].start.roundToInt(), 0) } }
    }
}

/** A key (`.k`): held it takes the second accent and shrinks a little, latched it takes the accent and a bar, so the state never relies on color alone. */
@Composable
private fun PlateKey(key: KeyDef, state: CompanionKeyState) {
    val colors = LocalDelosColors.current
    val fills = LocalCompanionFills.current
    val reduced = LocalReducedMotion.current
    val k = stageUnit()
    val pressed by remember(state, key.code) { derivedStateOf { key.code in state.pressed } }
    val latched by remember(state, key.code) {
        derivedStateOf {
            when (key.code) {
                CompanionKeys.FN -> state.fn
                ShellKeys.KEYCODE_CAPS_LOCK -> state.capsOn
                else -> key.code in state.latched
            }
        }
    }
    val label by remember(state, key) { derivedStateOf { CompanionKeys.label(key, state.shifted, state.capsOn) } }
    // A press is seen at once, however short the tap; it fades as the finger lifts
    val press = animateFloatAsState(if (pressed) 1f else 0f, if (reduced) snap() else tween(if (pressed) PRESS_IN_MS else Motion.FADE, easing = Motion.Ease), label = "keyPress")
    val latch = animateFloatAsState(if (latched) 1f else 0f, if (reduced) snap() else tween(Motion.FADE, easing = Motion.Ease), label = "keyLatch")
    val base = if (CompanionKeys.quiet(key)) fills.quietKey else fills.key
    val onPressed = remember(colors) { Legibility.inkOn(colors.accent2, hsl(colors.accent2Hue, 85f, 9f), colors.accent2Hue) }
    fun ink(rest: Color) = ColorProducer { lerp(lerp(rest, colors.onAccent, latch.value), onPressed, press.value) }
    val ink = remember(colors) { ink(colors.text) }
    val quietInk = remember(colors) { ink(colors.text2) }
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer {
                val scale = 1f - (1f - Motion.PRESS_SCALE) * press.value
                scaleX = scale
                scaleY = scale
            }
            .drawBehind {
                drawRoundRect(lerp(lerp(base, colors.accent, latch.value), colors.accent2, press.value), cornerRadius = CornerRadius(18 * k))
                if (latch.value > 0f) {
                    drawRoundRect(ink(), Offset(size.width * .35f, size.height - 17 * k), Size(size.width * .3f, 5 * k), CornerRadius(3 * k), alpha = .85f * latch.value)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        when {
            key.code == ShellKeys.KEYCODE_DEL -> Legend(Symbols.BACKSPACE, 50, ink, symbolsRegular)
            key.code == ShellKeys.KEYCODE_META_LEFT -> Legend(Symbols.DESKTOP_WINDOWS, 50, ink, symbolsRegular)
            key.glyph == KeyGlyph.SPACE -> Box(
                Modifier.fillMaxSize().drawBehind {
                    drawRoundRect(ink(), Offset(size.width * .28f, size.height / 2 - 2 * k), Size(size.width * .44f, 4 * k), CornerRadius(2 * k), alpha = .55f)
                },
            )
            else -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.px)) {
                label.secondary?.let { Legend(it, 28, quietInk) }
                Legend(label.primary, if (key.kind == KeyKind.CHAR) 46 else 32, ink)
            }
        }
    }
}

private const val PRESS_IN_MS = 50

private val LegendLineHeight = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/** What is on a key, on a line exactly as high as [size] so signs and letters share their centre; [ink] is read as it is drawn. */
@Composable
private fun Legend(text: String, size: Int, ink: ColorProducer, family: FontFamily = Figtree, weight: FontWeight = FontWeight.SemiBold) {
    BasicText(
        text,
        style = TextStyle(
            fontFamily = family, fontWeight = if (family == Figtree) weight else null, fontSize = size.tpx, lineHeight = size.tpx, lineHeightStyle = LegendLineHeight,
            letterSpacing = .01.em, platformStyle = keyboardPlatformTextStyle(),
        ),
        maxLines = 1, softWrap = false, color = ink,
    )
}

/** The bubble (`.pop`) over the finger with the character its key types: at least 124 x 150, inside the panel. */
@Composable
private fun KeyBubble(state: CompanionKeyState, letters: CompanionKeyPlate, functions: CompanionKeyPlate) {
    val popup = state.popup ?: return
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val fade = animateFloatAsState(if (state.popupOn) 1f else 0f, if (reduced || state.popupOn) snap() else tween(POPUP_OUT_MS), label = "companionPopup")
    val settle = remember(popup) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(popup) { settle.animateTo(1f, tween(POPUP_IN_MS, easing = PopupEase)) }
    val k = stageUnit()
    val gap = KEY_GAP * k
    val ink = remember(colors) { ColorProducer { colors.bg } }
    Layout(
        {
            Box(
                Modifier
                    .graphicsLayer {
                        val at = settle.value
                        alpha = fade.value * (.2f + .8f * at).coerceIn(0f, 1f)
                        val scale = .9f + .1f * at
                        scaleX = scale
                        scaleY = scale
                        translationY = size.height * .2f * (1f - at)
                    }
                    .background(colors.text, RoundedCornerShape(26.px)).padding(horizontal = 24.px),
                contentAlignment = Alignment.Center,
            ) { Legend(popup.text, 68, ink, weight = FontWeight.Bold) }
        },
        Modifier.fillMaxSize(),
    ) { bubbles, constraints ->
        val width = constraints.maxWidth
        val height = (150 * k).roundToInt()
        val bubble = bubbles.first().measure(Constraints(minWidth = (124 * k).roundToInt(), minHeight = height, maxHeight = height))
        layout(width, constraints.maxHeight) {
            for (plate in arrayOf(letters, functions)) {
                val row = plate.rows.indexOfFirst { line -> line.any { it.code == popup.code } }
                if (row < 0) continue
                val span = plate.spans(row, width.toFloat(), gap)[plate.rows[row].indexOfFirst { it.code == popup.code }]
                val keyTop = row * (plate.rowHeight(constraints.maxHeight.toFloat(), gap) + gap)
                bubble.place(
                    (span.center - bubble.width / 2f).roundToInt().coerceIn(0, width - bubble.width),
                    // The plate's inside starts 44 under the panel's edge: 6 of them stay free over the bubble of the top row
                    (keyTop - 8 * k - bubble.height).roundToInt().coerceAtLeast(((6 - 2 * PLATE_PAD) * k).roundToInt()),
                )
                break
            }
        }
    }
}

private const val POPUP_IN_MS = 120
private const val POPUP_OUT_MS = 75
private val PopupEase = CubicBezierEasing(.3f, 1.6f, .5f, 1f)
