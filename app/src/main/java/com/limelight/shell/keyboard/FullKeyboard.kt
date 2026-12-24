package com.limelight.shell.keyboard

import com.limelight.shell.platform.stringResource
import com.limelight.R
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.limelight.shell.MenuDirection
import com.limelight.shell.ui.ControllerGlyphs
import com.limelight.shell.ui.EaseOut
import com.limelight.shell.ui.EaseSpring
import com.limelight.shell.ui.FocusRing
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.GlideRingHost
import com.limelight.shell.ui.Glyph
import com.limelight.shell.ui.GlyphButton
import com.limelight.shell.ui.InputKind
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.animatePressScale
import com.limelight.shell.ui.entranceLayer
import com.limelight.shell.ui.fullLook
import com.limelight.shell.ui.glideTarget
import com.limelight.shell.ui.px
import com.limelight.shell.ui.stageUnit
import com.limelight.shell.ui.tpx
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/*
 * The Full keyboard (docs/GUI.md, "Full keyboard"): the approved "Flat console" prototype. A solid bar docked to the
 * bottom edge with six rows of flat keys, a hint strip under them and, for the controller, one gold ring that glides
 * between the keys. Everything moves with the shared motion language (Motion.kt, MotionKit.kt) like the stream menu.
 */

/**
 * The ring: a 4 px gold line 1 px inside the edge of a key of corner 11 (the dense-grid look of docs/GUI.md, "Focus spacing": no lift,
 * the ring inside the key), so it never reaches the neighbours [KeyboardMetrics.GAP] away ([KeyboardMetrics.KEYS]).
 */
internal val KeyRing = FocusRing(width = 4f, gap = -5f)
internal const val KEY_CORNER = 11f

/** The popup stands this far above the key and is 1.1 keys wide and 1.15 keys tall at least. */
private const val POPUP_LIFT = 10f
private const val POPUP_MIN_WIDTH = 1.1f
private const val POPUP_HEIGHT = 1.15f

/** Opacity of the popup's transition (`--d-fade` is too slow for a popup that lives 75 ms past the release). */
private const val POPUP_FADE_MS = 75

/**
 * The keyboard. [state] says what it shows; it is laid out in the width it is given and as tall as it needs, with room
 * above for the popup of the top row. It lays out on the 1080-high stage like the rest of the new UI (the keys of a 21:9 or
 * 4:3 screen are what [keyboardMetrics] makes of its width); on a compact stage [KeyboardFit] lays out the 16:9 keys on the
 * shell's stage, in seven rows where six do not fit. While [FullKeyboardState.present] is false it takes no room.
 */
@Composable
fun FullKeyboard(state: FullKeyboardState) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val prefs = state.prefs
        val stage = remember(maxWidth, maxHeight, prefs, measurer) {
            KeyboardFit.stage(maxWidth.value, maxHeight.value, prefs) { text, size, hide -> measureLegend(measurer, text, size, hide) }
        }
        SideEffect { state.arrange(stage.metrics.arrangement) }
        val screenHeight = with(LocalDensity.current) { maxHeight.toPx() }
        CompositionLocalProvider(LocalStage provides StageMetrics(stage.dpPerPx)) {
            KeyboardLayer(state, stage.metrics, screenHeight)
        }
    }
}

/** Text is measured at 1 px per sp, so a legend of size stage px measures in stage px. */
private val StagePxDensity = Density(1f, 1f)

/** The width in stage px of [text] in the legend face (the Hide key's when [hide]) at [size] stage px. */
private fun measureLegend(measurer: TextMeasurer, text: String, size: Float, hide: Boolean): Float =
    measureText(measurer, text, size, if (hide) FontWeight.Bold else FontWeight.SemiBold, if (hide) .1.em else .01.em)

/** The width in stage px of [text] on one line at [size] stage px. */
private fun measureText(measurer: TextMeasurer, text: String, size: Float, weight: FontWeight, spacing: TextUnit): Float {
    val style = TextStyle(fontSize = size.sp, fontFamily = Figtree, fontWeight = weight, letterSpacing = spacing)
    return measurer.measure(text, style, maxLines = 1, softWrap = false, density = StagePxDensity).size.width.toFloat()
}

@Composable
private fun KeyboardLayer(state: FullKeyboardState, metrics: KeyboardMetrics, screenHeight: Float) {
    val colors = LocalDelosColors.current
    val palette = remember(colors) { keyboardPalette(colors) }
    val k = stageUnit()
    val open = state.open
    // The bar's glass fades in with the card's fade and out with every exit; the rows rise one after the other
    val barFade = remember { Animatable(0f) }
    val rows = remember { List(KeyboardMetrics.MAX_ROWS) { Animatable(0f) } }
    LaunchedEffect(open) {
        coroutineScope {
            launch { barFade.animateTo(if (open) 1f else 0f, tween(if (open) Motion.CARD_FADE_IN else Motion.EXIT, easing = Motion.Ease)) }
            rows.forEachIndexed { i, row ->
                launch {
                    if (open) {
                        delay(Motion.staggerDelay(i, Motion.ROW_DELAY, Motion.STAGGER_ROW).toLong())
                        row.animateTo(1f, tween(Motion.ROW_IN, easing = EaseOut))
                    } else {
                        row.animateTo(0f, tween(Motion.EXIT, easing = Motion.In))
                    }
                }
            }
        }
    }
    // The ring appears when the keys are in, then follows them
    LaunchedEffect(open) {
        if (open) {
            delay(Motion.RING.toLong())
            state.settled()
        }
    }
    // The popup is placed in the keyboard's own coordinates: the layer reports where it is
    val root = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Box(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { root[0] = it }
            // Not present: measured like any layout, but no room, nothing drawn and nothing to touch
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints)
                if (state.present) layout(placeable.width, placeable.height) { placeable.place(0, 0) } else layout(0, 0) {}
            },
    ) {
        Box(
            Modifier
                .matchParentSize()
                .drawBehind {
                    val alpha = barFade.value
                    if (alpha > 0f && size.height > 0f) drawRect(shade(size.height, metrics.popupRoom * k, screenHeight), alpha = alpha)
                },
        )
        Column(Modifier.fillMaxWidth()) {
            Spacer(Modifier.height(metrics.popupRoom.px))
            KeyboardBar(state, metrics, palette, barFade, rows)
        }
        KeyPopupLayer(state, metrics, palette, root)
    }
}

/** The prototype's `#shade`: black fading in from half the screen's height to .38 at the bottom edge, only where there is something to darken. */
private fun shade(height: Float, barTop: Float, screenHeight: Float): Brush {
    val top = screenHeight - height
    val half = screenHeight / 2f
    fun alphaAt(y: Float) = SHADE_MAX * ((y + top - half) / half).coerceIn(0f, 1f)
    fun color(alpha: Float) = Color(4, 6, 14).copy(alpha = alpha)
    val stops = buildList {
        add(0f to color(0f))
        add((barTop / height) to color(alphaAt(barTop)))
        if (half - top > barTop && half - top < height) add(((half - top) / height) to color(0f))
        add(1f to color(SHADE_MAX))
    }
    return Brush.verticalGradient(colorStops = stops.toTypedArray(), startY = 0f, endY = height)
}

private const val SHADE_MAX = .38f

@Composable
private fun KeyboardBar(
    state: FullKeyboardState,
    metrics: KeyboardMetrics,
    palette: KeyboardPalette,
    barFade: Animatable<Float, *>,
    rows: List<Animatable<Float, *>>,
) {
    val k = stageUnit()
    val alignment = when (state.prefs.align) {
        KeyboardAlign.LEFT -> Alignment.TopStart
        KeyboardAlign.CENTER -> Alignment.TopCenter
        KeyboardAlign.RIGHT -> Alignment.TopEnd
    }
    val opacity = state.prefs.opacityPercent / 100f
    Box(Modifier.fillMaxWidth()) {
        // The group the opacity setting dims: the bar, its shadow, the keys and the ring. Touches on it never reach the stream
        Box(
            Modifier
                .fillMaxWidth()
                .graphicsLayer { alpha = opacity }
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false).consume() } },
        ) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = barFade.value }
                    // No blurred shadow over a TV's 4K stream (docs/gui/PERFORMANCE.md)
                    .fullLook { dropShadow(RectangleShape) {
                        radius = 60f * k
                        spread = -8f * k
                        offset = Offset(0f, -24f * k)
                        color = Color.Black
                        alpha = .5f
                    } }
                    .background(Brush.verticalGradient(listOf(palette.barTop, palette.barBottom))),
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = KeyboardMetrics.SIDE.px, end = KeyboardMetrics.SIDE.px, top = KeyboardMetrics.TOP_PAD.px, bottom = KeyboardMetrics.BOTTOM_PAD.px),
            ) {
                KeyRows(state, metrics, palette, rows, Modifier.width(metrics.bodyWidth.px).align(alignment))
            }
        }
        // The hints are not dimmed with the keys: they say what the buttons do
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = KeyboardMetrics.SIDE.px, end = KeyboardMetrics.SIDE.px, bottom = HINT_BOTTOM.px),
        ) {
            HintStrip(state, palette, metrics.bodyWidth, Modifier.width(metrics.bodyWidth.px).align(alignment))
        }
    }
}

private const val HINT_BOTTOM = 14f
private const val HINT_HEIGHT = 48f

@Composable
private fun KeyRows(state: FullKeyboardState, metrics: KeyboardMetrics, palette: KeyboardPalette, rows: List<Animatable<Float, *>>, modifier: Modifier) {
    val reduced = LocalReducedMotion.current
    val k = stageUnit()
    // The ring squeezes with the key under it
    val focus = state.focus
    val focusedPressed = state.focusVisible && focus != null && state.grid.key(focus).code in state.pressed
    val ringScale = animatePressScale(focusedPressed, label = "keyRingScale")
    // At the edge of the keyboard the ring bumps against it and returns (the chevron nudge of the choices)
    val nudge = remember { Animatable(0f) }
    LaunchedEffect(state.nudgeCount) {
        if (state.nudgeCount == 0 || reduced) return@LaunchedEffect
        nudge.snapTo(0f)
        nudge.animateTo(1f, tween((Motion.CHOICE_BUMP * .4f).toInt(), easing = EaseSpring))
        nudge.animateTo(0f, tween((Motion.CHOICE_BUMP * .6f).toInt(), easing = EaseSpring))
    }
    GlideRingHost(
        ring = KeyRing,
        corner = KEY_CORNER,
        focusScale = 1f,
        modifier = modifier,
        inFront = true,
        scale = { ringScale.value },
        offset = {
            val d = when (state.nudgeDirection) {
                MenuDirection.LEFT -> Offset(-1f, 0f)
                MenuDirection.RIGHT -> Offset(1f, 0f)
                MenuDirection.UP -> Offset(0f, -1f)
                MenuDirection.DOWN -> Offset(0f, 1f)
            }
            d * (Motion.CHEVRON_BUMP * k * nudge.value)
        },
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(KeyboardMetrics.GAP.px)) {
            metrics.arrangement.rows.forEachIndexed { r, row -> KeyRow(r, row, metrics.tracks?.get(r), state, metrics, palette, rows[r]) }
        }
    }
}

/** One row of keys: by [tracks] (widths with margins, stage px) where [KeyboardFit] laid it out, else by the keys' weights. */
@Composable
private fun KeyRow(
    row: Int,
    keys: List<KeyDef>,
    tracks: List<Float>?,
    state: FullKeyboardState,
    metrics: KeyboardMetrics,
    palette: KeyboardPalette,
    progress: Animatable<Float, *>,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(metrics.keyHeight.px)
            .entranceLayer(progress = { progress.value }),
        horizontalArrangement = Arrangement.spacedBy(KeyboardMetrics.GAP.px),
    ) {
        keys.forEachIndexed { col, key ->
            Box(
                Modifier
                    .then(if (tracks == null) Modifier.weight(key.weight) else Modifier.width(tracks[col].px))
                    .fillMaxHeight()
                    .padding(start = if (key.marginStart) KeyboardMetrics.SEP.px else 0.dp, end = if (key.marginEnd) KeyboardMetrics.SEP.px else 0.dp),
            ) {
                KeyCap(key, KeyPos(row, col), state, metrics, palette)
            }
        }
    }
}

// ---- A key ----

@Composable
private fun KeyCap(key: KeyDef, pos: KeyPos, state: FullKeyboardState, metrics: KeyboardMetrics, palette: KeyboardPalette) {
    // Each key only recomposes when its own state changes, not on every move of the focus
    val focused by remember(pos) { derivedStateOf { state.focusVisible && state.focus == pos } }
    val latched by remember(key.code) { derivedStateOf { key.code in state.latched } }
    val pressed by remember(key.code) { derivedStateOf { key.code in state.pressed } }
    // What the key shows follows Shift and Caps Lock; only the keys whose label changes recompose
    val label by remember(key) { derivedStateOf { keyLabel(key, state.shifted, state.capsOn) } }
    val fontSize = metrics.fontSize
    KeyFace(
        key, focused, latched, pressed, palette,
        Modifier
            .onGloballyPositioned { state.keyCoordinates[key.code] = it }
            // The gliding ring measures this box, before the press squeezes it
            .glideTarget(focused),
        Modifier.keyFinger(key.code, state::touchDown, state::touchUp),
    ) { content ->
        if (key.glyph == KeyGlyph.HIDE) IconLegend(Symbols.CLOSE, KeyboardFit.HIDE_LABEL, fontSize, content, if (pressed) content else palette.hideIcon, focused)
        else KeyLegend(key, label, fontSize, content, palette, focused, pressed)
    }
}

/**
 * A key's box, the same for the stream's keyboard and the one for text fields: its fill, the press squeeze and a latched key's bar. [outer]
 * is placed before the squeeze, [touch] on the key itself; [legend] draws what is on it in the content color of its state.
 */
@Composable
internal fun KeyFace(
    key: KeyDef,
    focused: Boolean,
    latched: Boolean,
    pressed: Boolean,
    palette: KeyboardPalette,
    outer: Modifier,
    touch: Modifier,
    legend: @Composable (content: Color) -> Unit,
) {
    val lit = latched && !focused
    // The look, by priority: pressed (cyan), sticky (gold), focused (white, inverted), the Hide key's tint, quiet and plain keys
    val fillTarget = when {
        pressed -> palette.pressed
        lit -> palette.latched
        focused -> palette.focus
        key.kind == KeyKind.HIDE -> palette.hide
        key.quiet -> palette.quiet
        else -> palette.key
    }
    val contentTarget = when {
        pressed -> palette.onPressed
        lit -> palette.onLatched
        focused -> palette.onFocus
        else -> palette.text
    }
    val fill by animateColorAsState(fillTarget, tween(Motion.FADE, easing = Motion.Ease), label = "keyFill")
    val content by animateColorAsState(contentTarget, tween(Motion.FADE, easing = Motion.Ease), label = "keyContent")
    val scale = animatePressScale(pressed, label = "keyScale")
    Box(
        Modifier
            .fillMaxSize()
            .then(outer)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .clip(RoundedCornerShape(KEY_CORNER.px))
            .drawBehind { drawRect(fill) }
            .then(touch),
        contentAlignment = Alignment.Center,
    ) {
        legend(content)
        // A latched modifier carries a bar under its legend: the state never relies on color alone
        if (latched) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8f.px)
                    .fillMaxWidth(.3f)
                    .height(4f.px)
                    .clip(RoundedCornerShape(2f.px))
                    .background(if (focused) palette.latchedBarFocused else palette.onLatched.copy(alpha = .85f)),
            )
        }
    }
}

/** What a key without a symbol of its own shows: a character (with the other one small above it), an arrow or the space bar's line. */
@Composable
internal fun KeyLegend(key: KeyDef, label: KeyLabel, fontSize: Float, content: Color, palette: KeyboardPalette, focused: Boolean, pressed: Boolean) {
    when {
        key.glyph == KeyGlyph.ARROW -> ArrowGlyph(arrowOf(key.code)!!, fontSize * 1.1f, content)
        key.glyph == KeyGlyph.SPACE -> Box(
            Modifier
                .fillMaxWidth(.38f)
                .sizeIn(maxWidth = 120f.px)
                .height(3f.px)
                .clip(RoundedCornerShape(2f.px))
                .background(content.copy(alpha = content.alpha * .55f)),
        )
        key.glyph == KeyGlyph.STACKED || label.secondary != null -> StackedLegend(label, fontSize, content, palette, focused, pressed)
        else -> FadingLegend(label.primary, if (key.small) fontSize * .8f else fontSize, content)
    }
}

/** A symbol over a small word: Hide, Paste, Done. */
@Composable
internal fun IconLegend(icon: String, label: String, fontSize: Float, content: Color, iconColor: Color, focused: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy((fontSize * .1f).px)) {
        Symbol(icon, (fontSize * 1.05f).tpx, iconColor, filled = focused, fadeMillis = Motion.FADE)
        BasicText(label.uppercase(), style = legendStyle(fontSize * .52f, content, FontWeight.Bold, .1.em), maxLines = 1, softWrap = false)
    }
}

/** Touch, as the keys always took it: a key reads its own finger (so several keys can be held), down presses, up or cancel releases. */
internal fun Modifier.keyFinger(code: Int, down: (Int) -> Boolean, up: (Int) -> Unit): Modifier = pointerInput(code) {
    awaitEachGesture {
        val finger = awaitFirstDown(requireUnconsumed = false)
        finger.consume()
        if (!down(code)) return@awaitEachGesture
        try {
            // The finger holds the key until it lifts, wherever it has wandered to (the touch listener of the old keys did so too)
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                val change = event.changes.firstOrNull { it.id == finger.id } ?: break
                change.consume()
                if (!change.pressed) break
            }
        } finally {
            up(code)
        }
    }
}

@Composable
private fun StackedLegend(label: KeyLabel, fontSize: Float, content: Color, palette: KeyboardPalette, focused: Boolean, pressed: Boolean) {
    val hintTarget = when {
        pressed -> palette.onPressed
        focused -> palette.focusTop
        else -> palette.text2
    }
    val hint by animateColorAsState(hintTarget, tween(Motion.FADE, easing = Motion.Ease), label = "stackHint")
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy((fontSize * .08f).px)) {
        // The other character small above, the one the key types now below: Shift swaps them with a crossfade, so nothing moves
        FadingLegend(label.secondary.orEmpty(), fontSize * .7f, hint)
        FadingLegend(label.primary, fontSize, content)
    }
}

/** A legend that crossfades when its text changes (Shift, Caps Lock): both texts are centered in the same box, so the key does not jump. */
@Composable
private fun FadingLegend(text: String, size: Float, color: Color) {
    Crossfade(text, Modifier.fillMaxWidth(), animationSpec = tween(Motion.FADE, easing = Motion.Ease), label = "legend") { shown ->
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Legend(shown, size, color) }
    }
}

@Composable
private fun Legend(text: String, size: Float, color: Color) {
    BasicText(text, style = legendStyle(size, color, FontWeight.SemiBold, .01.em), maxLines = 1, softWrap = false)
}

private val LegendLineHeight = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both)

@Composable
private fun legendStyle(size: Float, color: Color, weight: FontWeight, spacing: TextUnit) = TextStyle(
    color = color,
    fontSize = size.tpx,
    fontFamily = Figtree,
    fontWeight = weight,
    letterSpacing = spacing,
    lineHeight = size.tpx,
    lineHeightStyle = LegendLineHeight,
    platformStyle = keyboardPlatformTextStyle(),
)

/** The arrows are strokes (the icon font has no up and down arrows): 24-unit paths drawn with a 2.4 unit round line. */
private val ArrowPaths = mapOf(
    Arrow.UP to "M12 19V5M5.5 11.5 12 5l6.5 6.5", // l10n-ignore
    Arrow.DOWN to "M12 5v14M5.5 12.5 12 19l6.5-6.5", // l10n-ignore
    Arrow.LEFT to "M19 12H5M11.5 5.5 5 12l6.5 6.5", // l10n-ignore
    Arrow.RIGHT to "M5 12h14M12.5 5.5 19 12l-6.5 6.5", // l10n-ignore
)

@Composable
private fun ArrowGlyph(arrow: Arrow, size: Float, color: Color) {
    val path = remember(arrow) { PathParser().parsePathString(ArrowPaths.getValue(arrow)).toPath() }
    Canvas(Modifier.size(size.px)) {
        val unit = this.size.minDimension / 24f
        withTransform({ scale(unit, unit, Offset.Zero) }) {
            drawPath(path, color, style = Stroke(width = 2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

// ---- Popup ----

/** The bubble above the pressed key: where the finger is, so it is not hidden under it. Not dimmed with the keys. */
@Composable
private fun KeyPopupLayer(state: FullKeyboardState, metrics: KeyboardMetrics, palette: KeyboardPalette, root: Array<LayoutCoordinates?>) {
    KeyBubble(state.popup, state.popupOn, metrics.keyHeight, palette, state.keyCoordinates) { root[0] }
}

/** The bubble with [popup]'s character over its key, whose place is in [keys], in the coordinates of [root]; it stays while [on]. */
@Composable
internal fun KeyBubble(
    popup: KeyPopup?, on: Boolean, keyHeight: Float, palette: KeyboardPalette, keys: Map<Int, LayoutCoordinates>, root: () -> LayoutCoordinates?,
) {
    if (popup == null) return
    val layer = root()
    val key = keys[popup.code]
    if (layer == null || key == null || !layer.isAttached || !key.isAttached) return
    val bounds = layer.localBoundingBoxOf(key, clipBounds = false)
    val reduced = LocalReducedMotion.current
    val k = stageUnit()
    val fade by animateFloatAsState(if (on) 1f else 0f, tween(POPUP_FADE_MS, easing = Motion.Ease), label = "popupFade")
    val settle by animateFloatAsState(if (on) 1f else 0f, if (reduced) snap() else tween(Motion.PRESS, easing = EaseSpring), label = "popupSettle")
    if (fade <= 0f && !on) return
    val popupShape = RoundedCornerShape(14f.px)
    Box(
        Modifier
            .offset { IntOffset(bounds.center.x.roundToInt(), (bounds.top - POPUP_LIFT * k).roundToInt()) }
            .graphicsLayer {
                alpha = fade
                // From 88 % of its height below its place and 0.9 big to its place at full size, centered over the key
                translationX = -size.width / 2f
                translationY = -size.height * (.88f + .12f * settle)
                val s = .9f + .1f * settle
                scaleX = s
                scaleY = s
            }
            .fullLook { dropShadow(popupShape) {
                radius = 34f * k
                spread = -8f * k
                offset = Offset(0f, 16f * k)
                color = Color.Black
                alpha = .7f
            } }
            .sizeIn(minWidth = (keyHeight * POPUP_MIN_WIDTH).px, minHeight = (keyHeight * POPUP_HEIGHT).px)
            .clip(popupShape)
            .background(palette.popup)
            .padding(horizontal = 24f.px),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(popup.text, style = legendStyle(40f, palette.onPopup, FontWeight.Bold, TextUnit.Unspecified), maxLines = 1, softWrap = false)
    }
}

// ---- Hints ----

/** A hint of the strip: its button (and a second one for the opposite direction), its label and how long the label stays on a narrow strip ([HintStripFit]). */
private class StripHint(val glyph: Glyph, val label: Int, val rank: Int, val pair: Glyph? = null)

private val PadHints = listOf(
    StripHint(Glyph.A, R.string.keyboard_hint_press, rank = 0),
    StripHint(Glyph.B, R.string.keyboard_hint_delete, rank = 2),
    StripHint(Glyph.X, R.string.keyboard_hint_space, rank = 3),
    StripHint(Glyph.Y, R.string.keyboard_hint_shift, rank = 4),
    StripHint(Glyph.L1, R.string.keyboard_hint_cursor, rank = 5, pair = Glyph.R1),
    StripHint(Glyph.MENU_RIGHT, R.string.keyboard_hint_close, rank = 1),
)

/** A TV remote only presses keys and closes: its Back is no B, and it has none of the other buttons. */
private val RemoteHints = listOf(
    StripHint(Glyph.A, R.string.keyboard_hint_press, rank = 0),
    StripHint(Glyph.B, R.string.keyboard_hint_close, rank = 1),
)

/**
 * `A Press`, `B Delete`, `X Space`, `Y Shift`, `L1 R1 Cursor`, `Start Close` with the glyphs of the controller in use ([GlyphButton]) and
 * the strip's title: only while a controller drives the keyboard. Always one line ([HintStripFit]).
 */
@Composable
private fun HintStrip(state: FullKeyboardState, palette: KeyboardPalette, bodyWidth: Float, modifier: Modifier) {
    val on = state.open && state.input == InputMode.CONTROLLER
    // They come in after the keys (the row delay), go out with everything else
    val visible by animateFloatAsState(
        if (on) 1f else 0f,
        if (on) tween(Motion.FADE, delayMillis = Motion.ROW_DELAY, easing = Motion.Ease) else tween(Motion.EXIT, easing = Motion.Ease),
        label = "hints",
    )
    val hints = if (ControllerGlyphs.kind == InputKind.CONTROLLER && ControllerGlyphs.remote != null) RemoteHints else PadHints
    val labels = hints.map { stringResource(it.label) }
    val title = stringResource(R.string.keyboard_title)
    val measurer = rememberTextMeasurer()
    val fit = remember(hints, labels, title, bodyWidth, measurer) {
        HintStripFit.fit(
            bodyWidth,
            hints.mapIndexed { i, hint ->
                HintStripFit.Item(measureText(measurer, labels[i], HINT_LABEL, FontWeight.SemiBold, TextUnit.Unspecified), hint.pair != null, hint.rank)
            },
            measureText(measurer, title, HINT_TITLE, FontWeight.SemiBold, .14.em),
        )
    }
    Row(
        modifier
            .height(HINT_HEIGHT.px)
            .graphicsLayer { alpha = visible },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The first cap's visible edge stands on the keys' left edge
        Row(
            Modifier.offset(x = (-HintStripFit.CAP_AIR).px),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HintStripFit.HINT_GAP.px),
        ) {
            hints.forEachIndexed { i, hint -> StripHintCell(hint, labels[i].takeIf { fit.labels[i] }, palette) }
        }
        Spacer(Modifier.weight(1f))
        if (fit.title) {
            BasicText(title, style = legendStyle(HINT_TITLE, palette.text3, FontWeight.SemiBold, .14.em), maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun StripHintCell(hint: StripHint, label: String?, palette: KeyboardPalette) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        StripCap(hint.glyph)
        if (hint.pair != null) {
            Spacer(Modifier.width(HintStripFit.PAIR_GAP.px))
            StripCap(hint.pair)
        }
        if (label != null) {
            Spacer(Modifier.width(HintStripFit.LABEL_GAP.px))
            BasicText(label, style = legendStyle(HINT_LABEL, palette.text2, FontWeight.SemiBold, TextUnit.Unspecified), maxLines = 1, softWrap = false)
        }
    }
}

/** A button's cap, as wide for a remote's key (a disc) as for a pad's button. */
@Composable
private fun StripCap(glyph: Glyph) {
    Box(Modifier.width(HintStripFit.CAP.px), contentAlignment = Alignment.Center) { GlyphButton(glyph, HintStripFit.GLYPH) }
}

private const val HINT_LABEL = 22f
private const val HINT_TITLE = 17f
