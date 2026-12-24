package com.limelight.shell.keyboard

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.em
import androidx.compose.ui.zIndex
import com.limelight.R
import com.limelight.shell.MenuDirection
import com.limelight.shell.platform.SystemClock
import com.limelight.shell.platform.stringResource
import com.limelight.shell.ui.BarZoom
import com.limelight.shell.ui.EaseOut
import com.limelight.shell.ui.EaseSpring
import com.limelight.shell.ui.FIELD_HEIGHT
import com.limelight.shell.ui.Figtree
import com.limelight.shell.ui.GlassRole
import com.limelight.shell.ui.GlideRingHost
import com.limelight.shell.ui.LocalDelosColors
import com.limelight.shell.ui.LocalReducedMotion
import com.limelight.shell.ui.LocalStage
import com.limelight.shell.ui.Motion
import com.limelight.shell.ui.StageMetrics
import com.limelight.shell.ui.Symbol
import com.limelight.shell.ui.Symbols
import com.limelight.shell.ui.animatePressScale
import com.limelight.shell.ui.compact
import com.limelight.shell.ui.consumeAllTouches
import com.limelight.shell.ui.entranceLayer
import com.limelight.shell.ui.glass
import com.limelight.shell.ui.glassHalo
import com.limelight.shell.ui.glideTarget
import com.limelight.shell.ui.px
import com.limelight.shell.ui.stageUnit
import com.limelight.shell.ui.tpx
import com.limelight.shell.ui.fullLook
import kotlin.math.roundToInt
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * The DELOS keyboard for text fields (docs/gui/TEXT_KEYBOARD.md): the Full keyboard's keys with a text layout, docked at the bottom, and
 * over them the edited field itself. The field morphs (docs/DESIGN_SYSTEM.md, "Field morph"): one element flies from its place in the
 * dialog to the bar and back, its text and cursor inside it the whole way.
 */

/** The measures of the text keyboard on one stage, in stage px. */
internal data class TextKeyboardMetrics(val keyHeight: Float, val bodyWidth: Float, val fieldWidth: Float, val barHeight: Float) {
    val fontSize: Float get() = keyHeight * KeyboardMetrics.FONT_PER_KEY

    companion object {
        /** A letter key's width: the Full keyboard's. */
        const val UNIT = 122f

        /** The keys to the field: the accent strip of the first letter row stays clear of it. */
        const val FIELD_GAP = 40f

        /** The keys to the hint bar's row. */
        const val HINT_GAP = 0f

        /** The bar is at least as wide as a dialog. */
        const val MIN_FIELD = 760f

        /** The most a compact stage's keyboard takes of its height, the field and the hint bar included. */
        const val COMPACT_SHARE = .78f

        fun of(stageWidth: Float, stageHeight: Float, compact: Boolean, units: Float, rows: Int, hintBar: Float): TextKeyboardMetrics {
            val room = stageWidth - 2 * KeyboardMetrics.SIDE
            val body = minOf(units * UNIT + (units - 1) * KeyboardMetrics.GAP, room)
            val wide = (stageWidth * KeyboardMetrics.WIDTH_PER_KEY).coerceIn(KeyboardMetrics.MIN_KEY, KeyboardMetrics.MAX_KEY)
            val frame = KeyboardMetrics.TOP_PAD + FIELD_HEIGHT + FIELD_GAP + hintBar + HINT_GAP + (rows - 1) * KeyboardMetrics.GAP
            val key = if (compact) ((stageHeight * COMPACT_SHARE - frame) / rows).coerceIn(KeyboardMetrics.MIN_KEY, KeyboardMetrics.MAX_KEY) else wide
            return TextKeyboardMetrics(key, body, maxOf(body, minOf(MIN_FIELD, room)), frame + rows * key)
        }
    }
}

/** The height the hint bar takes at the bottom of the window, in the stage's own px (the bars are zoomed). */
internal fun hintBarHeight(stage: StageMetrics): Float = 92f * BarZoom.factor + stage.safe.bottom

/** The morph's times (docs/DESIGN_SYSTEM.md, "Field morph"), in ms from the start of the flight. */
private object Morph {
    /** On landing the label grows in, the count [COUNT] later. */
    const val LAND = 420L
    const val COUNT = 120L

    /** Going back the count and the label leave first, and the flight starts [BACK] in. */
    const val OUT_COUNT = 120
    const val OUT_LABEL = 200
    const val BACK = 120L
}

/** Where the dialog is drawn: over the keys while they leave, under them while they come. */
fun Modifier.dialogOverKeys(entry: TextEntry): Modifier = if (entry.session != null && !entry.isOpen) zIndex(DIALOG_Z) else this

private const val DIALOG_Z = 1f
private const val FIELD_Z = 2f

/** The bar's progress: all of it is read while drawing or placing. */
private class MorphState {
    /** 0 at the field's own place, 1 on the keyboard. */
    val flight = Animatable(0f)
    val label = Animatable(0f)
    val count = Animatable(0f)
    val alpha = Animatable(1f)
}

/**
 * The keyboard and the field's bar over the whole window; [TextEntry.cover] tells the dialog how far to step aside. Nothing is composed
 * while no field is edited.
 */
@Composable
fun TextKeyboardLayer(entry: TextEntry) {
    val cover = entry.cover
    val session = entry.session ?: return
    val state = entry.state
    val stage = LocalStage.current
    val colors = LocalDelosColors.current
    val palette = remember(colors) { keyboardPalette(colors) }
    val reduced = LocalReducedMotion.current
    val open = state.open
    val morph = remember(session) { MorphState() }
    val barFade = remember(session) { Animatable(0f) }
    val rows = remember(session) { List(state.rows.size) { Animatable(0f) } }
    // The layout stays what it was while the keyboard leaves
    val units = remember(session, state.layout) { state.rows.maxOf { row -> row.sumOf { it.weight.toDouble() } }.toFloat() / 100f }
    val metrics = TextKeyboardMetrics.of(stage.stageWidth, stage.stageHeight, stage.compact, units, rows.size, hintBarHeight(stage))

    LaunchedEffect(session, open, entry.sourceGone) {
        if (open) {
            coroutineScope {
                launch { cover.animateTo(1f, tween(Motion.EXIT, easing = Motion.Ease)) }
                launch { barFade.animateTo(1f, tween(Motion.CARD_FADE_IN, easing = Motion.Ease)) }
                rows.forEachIndexed { i, row ->
                    launch {
                        delay(Motion.staggerDelay(i, Motion.ROW_DELAY, Motion.STAGGER_ROW).toLong())
                        row.animateTo(1f, tween(Motion.ROW_IN, easing = EaseOut))
                    }
                }
                if (reduced) {
                    morph.flight.snapTo(1f)
                    morph.label.snapTo(1f)
                    morph.count.snapTo(1f)
                } else {
                    launch { morph.flight.animateTo(1f, spring(Motion.GEO_DAMPING, Motion.GEO_STIFFNESS, visibilityThreshold = .0005f)) }
                    launch {
                        delay(Morph.LAND)
                        launch { morph.label.animateTo(1f, tween(Motion.FADE, easing = EaseOut)) }
                        delay(Morph.COUNT)
                        morph.count.animateTo(1f, tween(Motion.FADE, easing = Motion.Ease))
                    }
                }
            }
        } else {
            coroutineScope {
                launch { barFade.animateTo(0f, tween(Motion.EXIT, easing = Motion.Ease)) }
                rows.forEach { row -> launch { row.animateTo(0f, tween(Motion.EXIT, easing = Motion.In)) } }
                launch { cover.animateTo(0f, tween(if (reduced) Motion.FADE else Motion.POP_IN, easing = EaseOut)) }
                when {
                    entry.sourceGone -> morph.alpha.animateTo(0f, tween(Motion.EXIT, easing = Motion.Ease))
                    reduced -> entry.fieldHidden = false
                    else -> {
                        launch { morph.count.animateTo(0f, tween(Morph.OUT_COUNT, easing = Motion.In)) }
                        launch { morph.label.animateTo(0f, tween(Morph.OUT_LABEL, easing = Motion.In)) }
                        delay(Morph.BACK)
                        morph.flight.animateTo(0f, spring(Motion.GEO_DAMPING, Motion.GEO_STIFFNESS, visibilityThreshold = .002f))
                        // The hand-off: the field shows under the bar, which fades out over it
                        entry.fieldHidden = false
                        morph.alpha.animateTo(0f, tween(Motion.FOCUS_RING_IN, easing = Motion.Ease))
                    }
                }
            }
            entry.ended()
        }
    }
    LaunchedEffect(state.holding) {
        entry.hold.snapTo(0f)
        if (state.holding) entry.hold.animateTo(1f, tween(TextInputState.HOLD_MS.toInt(), easing = LinearEasing))
    }
    // The state keeps no clock of its own
    val wakeAt = state.wakeAt
    LaunchedEffect(wakeAt) {
        if (wakeAt == null) return@LaunchedEffect
        delay((wakeAt - SystemClock.uptimeMillis()).coerceAtLeast(0L))
        state.tick(maxOf(SystemClock.uptimeMillis(), wakeAt))
    }

    var root by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { root = it }
            // A touch beside the keyboard closes it; nothing under it is pressed
            .then(
                if (!open) Modifier.consumeAllTouches() else Modifier.pointerInput(entry) {
                    awaitEachGesture {
                        // The keys take theirs first
                        awaitFirstDown().consume()
                        waitForUpOrCancellation()?.let {
                            it.consume()
                            entry.cancel()
                        }
                    }
                },
            ),
    ) {
        Keys(entry, metrics, palette, barFade, rows, { root }, Modifier.align(Alignment.BottomCenter))
        if (!session.spec.digits) LanguageTag(state, barFade, Modifier.align(Alignment.BottomStart))
    }
    // The bar flies over the returning dialog, which comes back over the leaving keys ([dialogOverKeys])
    Box(Modifier.fillMaxSize().zIndex(FIELD_Z)) { FieldBar(session, state, metrics, morph, { root }) }
}

// ---- The field's bar ----

@Composable
private fun FieldBar(session: TextEntrySession, state: TextInputState, metrics: TextKeyboardMetrics, morph: MorphState, root: () -> LayoutCoordinates?) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val k = stageUnit()
    var box by remember(session) { mutableStateOf(Size.Zero) }
    val docked = Rect(
        Offset((stage.stageWidth - metrics.fieldWidth) / 2f * k, (stage.stageHeight - metrics.barHeight + KeyboardMetrics.TOP_PAD) * k),
        Size(metrics.fieldWidth * k, FIELD_HEIGHT * k),
    )
    fun place(): Rect {
        val origin = root()?.takeIf { it.isAttached }?.positionInWindow() ?: Offset.Zero
        return lerp(session.from.translate(-origin.x, -origin.y), docked, morph.flight.value)
    }
    Row(
        Modifier
            .layout { measurable, _ ->
                val r = place()
                box = r.size
                val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(r.width.roundToInt().coerceAtLeast(1), r.height.roundToInt().coerceAtLeast(1)))
                layout(placeable.width, placeable.height) { placeable.place(r.left.roundToInt(), r.top.roundToInt()) }
            }
            .graphicsLayer { alpha = morph.alpha.value }
            // The glass of the field it is
            .glassHalo(CircleShape)
            .clip(CircleShape)
            .glass(GlassRole.CONTROL, colors.surface2, CircleShape)
            // Being edited: the second accent, not the focus ring, which is on the keys
            .border(2.px, colors.accent2, CircleShape)
            .consumeAllTouches()
            .padding(horizontal = 28.px),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.px),
    ) {
        Symbol(session.icon, 34.tpx, colors.text3)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            BasicText(
                session.label.uppercase(),
                Modifier
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, (placeable.height * morph.label.value).roundToInt()) { placeable.place(0, 0) }
                    }
                    .graphicsLayer { alpha = morph.label.value },
                style = TextStyle(color = colors.text3, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 17.tpx, letterSpacing = .08.em),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            EditedText(session, state)
        }
        if (session.spec.maxLength < Int.MAX_VALUE) BasicText(
            "${session.text.text.length} / ${session.spec.maxLength}",
            Modifier.graphicsLayer { alpha = morph.count.value },
            style = TextStyle(color = colors.text3, fontFamily = Figtree, fontSize = 20.tpx), maxLines = 1,
        )
    }
}

/** The text with its cursor, which stays in view at every width of the flight; dots for a secret field until its eye is pressed. */
@Composable
private fun EditedText(session: TextEntrySession, state: TextInputState) {
    val colors = LocalDelosColors.current
    val k = stageUnit()
    val typed = session.text.text.toString()
    val shown = if (session.spec.secret && !state.revealed) "\u2022".repeat(typed.length) else typed
    val cursor = session.text.selection.end.coerceIn(0, shown.length)
    var result by remember { mutableStateOf<TextLayoutResult?>(null) }
    var width by remember { mutableStateOf(0) }
    // Solid after every edit, then blinking
    val blink = remember { Animatable(1f) }
    LaunchedEffect(shown, cursor) {
        blink.snapTo(1f)
        while (true) {
            delay(CURSOR_BLINK_MS)
            blink.snapTo(1f - blink.value)
        }
    }
    val style = TextStyle(color = colors.text, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 30.tpx)
    fun cursorX(): Float = result?.takeIf { cursor <= it.layoutInput.text.length }?.getCursorRect(cursor)?.left ?: 0f
    Box(Modifier.fillMaxWidth().clipToBounds().onSizeChanged { width = it.width }) {
        BasicText(
            shown,
            Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = androidx.compose.ui.unit.Constraints.Infinity))
                    val room = constraints.maxWidth - 4f * k
                    layout(constraints.maxWidth, placeable.height) { placeable.place(-(cursorX() - room).coerceAtLeast(0f).roundToInt(), 0) }
                }
                .drawBehind {
                    val x = cursorX()
                    drawRect(colors.accent, Offset(x, size.height * .1f), Size(3f * k, size.height * .8f), alpha = blink.value)
                },
            style = style, maxLines = 1, softWrap = false, onTextLayout = { result = it },
        )
    }
}

private const val CURSOR_BLINK_MS = 500L

/** The language typed, where the hint bar starts; only where the hints leave it room. */
@Composable
private fun LanguageTag(state: TextInputState, fade: Animatable<Float, *>, modifier: Modifier) {
    val stage = LocalStage.current
    if (stage.stageWidth < TAG_MIN_STAGE) return
    val colors = LocalDelosColors.current
    val locale = remember(state.letters.tag) { java.util.Locale.forLanguageTag(state.letters.tag) }
    Row(
        modifier.height(hintBarHeight(stage).px).padding(start = (72f * BarZoom.factor + stage.safe.left).px).graphicsLayer { alpha = fade.value },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.px),
    ) {
        Symbol(Symbols.PUBLIC, 22.tpx, colors.text3)
        BasicText(
            state.letters.name.uppercase(locale),
            style = TextStyle(color = colors.text3, fontFamily = Figtree, fontWeight = FontWeight.SemiBold, fontSize = 17.tpx, letterSpacing = .14.em), maxLines = 1,
        )
    }
}

private const val TAG_MIN_STAGE = 1900f

// ---- The keys ----

@Composable
private fun Keys(
    entry: TextEntry, metrics: TextKeyboardMetrics, palette: KeyboardPalette, barFade: Animatable<Float, *>, rowIn: List<Animatable<Float, *>>,
    root: () -> LayoutCoordinates?, modifier: Modifier,
) {
    val state = entry.state
    val k = stageUnit()
    val reduced = LocalReducedMotion.current
    val caps = remember { mutableStateMapOf<Int, LayoutCoordinates>() }
    val focusedPressed = state.input == InputMode.CONTROLLER && state.rows.getOrNull(state.focus.row)?.getOrNull(state.focus.col)?.code in state.pressed
    val ringScale = animatePressScale(focusedPressed, label = "textRing")
    val nudge = remember { Animatable(0f) }
    LaunchedEffect(state.nudgeCount) {
        if (state.nudgeCount == 0 || reduced) return@LaunchedEffect
        nudge.snapTo(0f)
        nudge.animateTo(1f, tween((Motion.CHOICE_BUMP * .4f).toInt(), easing = EaseSpring))
        nudge.animateTo(0f, tween((Motion.CHOICE_BUMP * .6f).toInt(), easing = EaseSpring))
    }
    fun nudged(): Offset = when (state.nudgeDirection) {
        MenuDirection.LEFT -> Offset(-1f, 0f)
        MenuDirection.RIGHT -> Offset(1f, 0f)
        MenuDirection.UP -> Offset(0f, -1f)
        MenuDirection.DOWN -> Offset(0f, 1f)
    } * (Motion.CHEVRON_BUMP * k * nudge.value)
    Box(modifier.fillMaxWidth().height(metrics.barHeight.px).consumeAllTouches()) {
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = barFade.value }
                .fullLook { dropShadow(RectangleShape) {
                    radius = 60f * k
                    spread = -8f * k
                    offset = Offset(0f, -24f * k)
                    color = Color.Black
                    alpha = .5f
                } }
                .background(Brush.verticalGradient(listOf(palette.barTop, palette.barBottom))),
        )
        GlideRingHost(
            ring = KeyRing, corner = KEY_CORNER, focusScale = 1f, inFront = true,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = (KeyboardMetrics.TOP_PAD + FIELD_HEIGHT + TextKeyboardMetrics.FIELD_GAP).px)
                .width(metrics.bodyWidth.px),
            scale = { ringScale.value },
            offset = { if (state.strip == null) nudged() else Offset.Zero },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(KeyboardMetrics.GAP.px)) {
                state.rows.forEachIndexed { r, keys ->
                    Row(
                        Modifier.fillMaxWidth().height(metrics.keyHeight.px).entranceLayer(progress = { rowIn.getOrNull(r)?.value ?: 1f }),
                        horizontalArrangement = Arrangement.spacedBy(KeyboardMetrics.GAP.px),
                    ) {
                        keys.forEachIndexed { c, key ->
                            androidx.compose.runtime.key(key.code) {
                                Box(Modifier.weight(key.weight).fillMaxHeight()) { TextKey(state, key, KeyPos(r, c), metrics.fontSize, palette) { caps[key.code] = it } }
                            }
                        }
                    }
                }
            }
        }
    }
    KeyBubble(state.popup, state.popupOn, metrics.keyHeight, palette, caps, root)
    AccentStripLayer(state, metrics, palette, caps, root, ::nudged)
}

@Composable
private fun TextKey(state: TextInputState, key: KeyDef, pos: KeyPos, fontSize: Float, palette: KeyboardPalette, placed: (LayoutCoordinates) -> Unit) {
    val focused by remember(pos) { derivedStateOf { state.open && state.input == InputMode.CONTROLLER && state.strip == null && state.focus == pos } }
    val pressed by remember(key.code) { derivedStateOf { key.code in state.pressed } }
    val latched by remember(key.code) {
        derivedStateOf { (key.code == TextKeys.SHIFT && state.shift != TextShift.OFF) || (key.code == TextKeys.REVEAL && state.revealed) }
    }
    val label by remember(key) { derivedStateOf { state.label(key) } }
    KeyFace(
        key, focused, latched, pressed, palette,
        Modifier
            .onGloballyPositioned(placed)
            .glideTarget(focused),
        Modifier.keyFinger(key.code, { state.touchDown(it, SystemClock.uptimeMillis()) }, { state.touchUp(it, canceled = false, SystemClock.uptimeMillis()) }),
    ) { content ->
        when (key.code) {
            TextKeys.BACKSPACE -> Symbol(Symbols.BACKSPACE, (fontSize * 1.1f).tpx, content)
            TextKeys.SHIFT -> Symbol(Symbols.HIGH_WEIGHT, (fontSize * 1.1f).tpx, content, filled = state.shift == TextShift.CAPS, fadeMillis = Motion.FADE)
            TextKeys.REVEAL -> Symbol(if (state.revealed) Symbols.VISIBILITY_OFF else Symbols.VISIBILITY, (fontSize * 1.1f).tpx, content)
            TextKeys.PASTE -> IconLegend(Symbols.CLIPBOARD_SYNC, stringResource(R.string.keyboard_key_paste), fontSize, content, content, focused)
            TextKeys.DONE -> IconLegend(Symbols.CHECK, stringResource(R.string.keyboard_key_done), fontSize, content, if (pressed) content else palette.hideIcon, focused)
            else -> KeyLegend(key, label, fontSize, content, palette, focused, pressed)
        }
    }
}

// ---- The accent strip ----

/** The held key's variants as a row of keys in a bubble above it; it comes as a bubble does (docs/DESIGN_SYSTEM.md, "Bubble"). */
@Composable
private fun AccentStripLayer(
    state: TextInputState, metrics: TextKeyboardMetrics, palette: KeyboardPalette, caps: Map<Int, LayoutCoordinates>, root: () -> LayoutCoordinates?,
    nudged: () -> Offset,
) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val open = state.strip
    var shown by remember { mutableStateOf<AccentStrip?>(null) }
    if (open != null) shown = open
    val strip = shown ?: return
    val grow = remember { Animatable(Motion.BUBBLE_FROM) }
    val fade = remember { Animatable(0f) }
    LaunchedEffect(open != null) {
        coroutineScope {
            if (open != null) {
                if (reduced) grow.snapTo(1f) else {
                    grow.snapTo(Motion.BUBBLE_FROM)
                    launch { grow.animateTo(1f, spring(Motion.BUBBLE_DAMPING, Motion.BUBBLE_STIFFNESS)) }
                }
                fade.animateTo(1f, tween(Motion.BUBBLE_ALPHA_IN, easing = Motion.Ease))
            } else {
                if (!reduced) launch { grow.animateTo(Motion.BUBBLE_OUT_TO, tween(Motion.BUBBLE_OUT, easing = Motion.In)) }
                fade.animateTo(0f, tween(Motion.BUBBLE_OUT, easing = Motion.Ease))
                shown = null
            }
        }
    }
    val k = stageUnit()
    val layer = root()?.takeIf { it.isAttached } ?: return
    val key = caps[strip.code]?.takeIf { it.isAttached } ?: return
    val bounds = layer.localBoundingBoxOf(key, clipBounds = false)
    val cell = metrics.keyHeight * STRIP_CELL_WIDTH
    val width = strip.choices.size * cell + (strip.choices.size - 1) * KeyboardMetrics.GAP + 2 * STRIP_PAD
    val height = metrics.keyHeight * STRIP_CELL_HEIGHT + 2 * STRIP_PAD
    val side = KeyboardMetrics.SIDE * k
    // Its first choice over the key, kept inside the window
    val left = (bounds.center.x - (STRIP_PAD + cell / 2f) * k).coerceIn(side, maxOf(side, layer.size.width - side - width * k))
    val stripShape = RoundedCornerShape(STRIP_CORNER.px)
    Row(
        Modifier
            .offset { IntOffset(left.roundToInt(), (bounds.top - (STRIP_LIFT + height) * k).roundToInt()) }
            .graphicsLayer {
                alpha = fade.value
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(((bounds.center.x - left) / (width * k)).coerceIn(0f, 1f), 1f)
                scaleX = grow.value
                scaleY = grow.value
            }
            .fullLook { dropShadow(stripShape) {
                radius = 34f * k
                spread = -8f * k
                offset = Offset(0f, 16f * k)
                color = Color.Black
                alpha = .7f
            } }
            .clip(stripShape)
            .background(palette.barTop)
            .border(1.px, colors.line, stripShape)
            .padding(STRIP_PAD.px),
    ) {
        GlideRingHost(ring = KeyRing, corner = KEY_CORNER, focusScale = 1f, inFront = true, offset = nudged) {
            Row(horizontalArrangement = Arrangement.spacedBy(KeyboardMetrics.GAP.px)) {
                strip.choices.forEachIndexed { i, choice ->
                    val focused = open != null && i == strip.index
                    val def = remember(choice) { KeyDef(i, choice, 100f, KeyKind.CHAR, KeyGlyph.TEXT) }
                    Box(Modifier.size(cell.px, (metrics.keyHeight * STRIP_CELL_HEIGHT).px)) {
                        KeyFace(def, focused, latched = false, pressed = false, palette, Modifier.glideTarget(focused),
                            Modifier.keyFinger(i, { true }, { state.touchChoice(it) })) { content ->
                            KeyLegend(def, KeyLabel(choice), metrics.fontSize * 1.15f, content, palette, focused, pressed = false)
                        }
                    }
                }
            }
        }
    }
}

private const val STRIP_LIFT = 10f
private const val STRIP_PAD = 8f
private const val STRIP_CORNER = 19f
private const val STRIP_CELL_WIDTH = 1.1f
private const val STRIP_CELL_HEIGHT = 1.15f
