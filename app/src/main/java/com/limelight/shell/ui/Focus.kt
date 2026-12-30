package com.limelight.shell.ui

import androidx.compose.animation.core.Animatable
import com.limelight.shell.platform.shellKeyEvent
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.launch
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.modifier.modifierLocalConsumer
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.shadow.DropShadowPainter
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.ceil
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.limelight.shell.ContextMenu
import com.limelight.shell.LocalContextMenuOpener
import com.limelight.shell.LocalFocusTracker

/**
 * saturate(.86) brightness(.92): unfocused covers are slightly muted. Applied as the image's color
 * filter (cheap, drawn with the image) rather than as a layer effect on the whole tile.
 */
val IdleCoverFilter: ColorFilter = ColorFilter.colorMatrix(
    ColorMatrix().apply {
        setToSaturation(.86f)
        timesAssign(ColorMatrix(floatArrayOf(.92f, 0f, 0f, 0f, 0f, 0f, .92f, 0f, 0f, 0f, 0f, 0f, .92f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
    }
)

/**
 * The covers behind an open context menu (the prototype's `.menu-open .gt:not(.sel)`: saturate(.6) brightness(.5)):
 * [IdleCoverFilter] when [open] is 0, the dimmed look at 1.
 */
fun menuDimCoverFilter(open: Float): ColorFilter {
    if (open <= 0f) return IdleCoverFilter
    val saturation = .86f + (.6f - .86f) * open
    val brightness = .92f + (.5f - .92f) * open
    return ColorFilter.colorMatrix(
        ColorMatrix().apply {
            setToSaturation(saturation)
            timesAssign(ColorMatrix(floatArrayOf(brightness, 0f, 0f, 0f, 0f, 0f, brightness, 0f, 0f, 0f, 0f, 0f, brightness, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
        }
    )
}

/**
 * The focus ring: an accent band of [width] stage pixels, [gap] pixels outside the element (the gap
 * is filled with the background color). Tiles use 5 / 5, list rows 3 / 0. Its drops ([Mercury]) are [drops] of their size.
 */
@Immutable
data class FocusRing(val width: Float = 5f, val gap: Float = 5f, val drops: Float = Mercury.fitting(width))

/** The accent glow under a focused element: CSS box-shadow 0 [offsetY] [blur] [spread], stage pixels. */
@Immutable
data class FocusGlow(val offsetY: Float = 30f, val blur: Float = 80f, val spread: Float = -18f)

/**
 * The focus language of the prototype (`.f`, `.tile.is-focus`, `.row.is-focus`, `.sweep`): a spring
 * scale, a ring, an accent glow and optionally a sweep of light. Makes the element focusable (always,
 * also in touch mode); A, Enter, D-pad center and taps activate it. The focused element registers with
 * the [com.limelight.shell.FocusTracker], with its [contextMenu] and whether it is [adjustable] with
 * left/right. Every element is also a source and a target of the row-first Up / Down ([RowNav]).
 *
 * Every activation drops its focus lift and squeezes it ([pressLook]: pressed, it stands at [Motion.PRESS_SCALE] of its size at rest,
 * the glow blurred out to [Motion.PRESS_GLOW]); a tap
 * or a click squeezes from the finger's down and acts once the squeeze has landed. The pointer focuses it by moving over it and opens
 * its Options with a right click, both without scrolling it into view ([PointerFocus], docs/GUI.md, "Keyboard and pointer").
 *
 * Sizes are in stage pixels (see [px]).
 */
fun Modifier.focusEffects(
    onClick: () -> Unit,
    corner: Float,
    focusScale: Float = 1.055f,
    ring: FocusRing? = FocusRing(),
    glow: FocusGlow? = FocusGlow(),
    sweep: Boolean = false,
    /** Where the scale grows from: the wide first cover grows to the left, so it never covers its neighbour. */
    origin: TransformOrigin = TransformOrigin.Center,
    clickCue: Cue? = Cue.SELECT,
    contextMenu: ContextMenu? = null,
    adjustable: Boolean = false,
    controllerAdjust: ((direction: Int, repeatCount: Int) -> Unit)? = null,
    onFocusChange: ((Boolean) -> Unit)? = null,
    /**
     * Whether the element LOOKS focused: it has the focus, or its context menu is open ([com.limelight.shell.FocusTracker.hold]).
     * For what a caller draws itself (a cover's colors, a label, a pulse); [onFocusChange] stays the focus itself (sounds, hero, info).
     */
    onLookChange: ((Boolean) -> Unit)? = null,
    /** How long the focus spring of the scale takes ([Motion.FOCUS]). */
    focusMillis: Int = Motion.FOCUS,
    /** False for a focus target that does nothing when activated (a text panel that scrolls): no press. */
    press: Boolean = true,
    /**
     * The element's press when its caller draws a focus lift of its own (the stream menu's tile) or hands it to its list's plate
     * ([rowGlideTarget]): it drops that lift while pressed.
     */
    pressPulse: PressPulse? = null,
    /** Share the surrounding list's moving plate instead of drawing a separate ring and glow. */
    glide: Boolean = false,
    /** The element's focus requester when its caller needs it too (a part of the element that takes its own taps); otherwise its own. */
    focusRequester: FocusRequester? = null,
    /**
     * Touch only (issue #92): what a tap does instead of the A button's activation. Called after the tap has requested the focus,
     * with whether the element had the focus before the tap; returns whether the tap still activates like A. Keys and the
     * gamepad never reach it.
     */
    onTouchTap: ((wasFocused: Boolean) -> Boolean)? = null,
    /** What Options (the right menu button, Start) does while the element has the focus, instead of opening [contextMenu]; null: the menu. */
    onOptions: (() -> Unit)? = null,
): Modifier = composed {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val feedback = LocalFeedback.current
    val tracker = LocalFocusTracker.current
    val reduced = LocalReducedMotion.current
    val plate = if (glide) LocalRowGlide.current else null
    var entrance by remember { mutableStateOf<EntranceVisibility?>(null) }
    val entering by remember { derivedStateOf { (entrance?.alphaSince(null) ?: 1f) < 1f } }
    var focused by remember { mutableStateOf(false) }
    val ownRequester = remember { FocusRequester() }
    val requester = focusRequester ?: ownRequester
    // While its context menu is open the focus is in the menu, but the element keeps its focus look (ring, scale, glow, plate)
    val look = focused || tracker.holds(requester)
    val currentLookChange by rememberUpdatedState(onLookChange)
    // The look is reported at once in the focus callback below, so the caller recomposes in the same frame as this element; the
    // effect only catches what the callback cannot see (a context menu holding the look) and never repeats a report
    val reported = remember { BooleanArray(2) } // [0]: a look was reported, [1]: that look
    fun reportLook(value: Boolean) {
        if (reported[0] && reported[1] == value) return
        reported[0] = true
        reported[1] = value
        currentLookChange?.invoke(value)
    }
    LaunchedEffect(look) { reportLook(look) }
    // A press drops the focus lift and pressLook below squeezes the rest: pressed, the element stands at Motion.PRESS_SCALE of its size at rest
    val ownPulse = rememberPressPulse()
    val pulse = pressPulse ?: ownPulse
    val scale by animateFocusScale(look, press && pulse.pressed, focusScale, focusMillis = if (plate != null) Motion.ROW_FOCUS else focusMillis)
    // Hosted rows never draw an independent ring or glow.
    val ringAlpha by animateFloatAsState(
        if (look) 1f else 0f,
        if (reduced || entering) snap() else tween(if (look) Motion.FOCUS_RING_IN else Motion.FOCUS_RING_OUT, easing = EaseOut), label = "focusRing",
    )
    val k = stage.dpPerPx * LocalDensity.current.density
    // A round corner (500 or more) is half the element's short side: the shape of a pill or a circle
    val shape = if (corner >= 500f) RoundedCornerShape(50) else RoundedCornerShape(corner.px)
    // The glow of a rounded box or a pill: CSS box-shadow 0 offsetY blur spread in the glow color (a circle and a row on a plate draw
    // theirs differently)
    val glowShadow = if (plate != null || glow == null || TvLook.on) null else
        Shadow(radius = glow.blur.px, color = colors.glow, spread = glow.spread.px, offset = DpOffset(0.dp, glow.offsetY.px))
    // The glow of a press: the same shadow blurred Motion.PRESS_GLOW times as much, cross-faded in by the squeeze (never re-blurred per frame)
    val pressGlowShadow = if (glowShadow == null || glow == null) null else
        Shadow(radius = (glow.blur * Motion.PRESS_GLOW).px, color = colors.glow, spread = glow.spread.px, offset = DpOffset(0.dp, glow.offsetY.px))
    val glowTint = remember(colors.glow) { ColorFilter.tint(colors.glow) }
    // The border's drops, and the border in a layer of its own: they redraw it alone, not the element nor its glow
    val wave = if (plate == null && ring != null) rememberFocusWave() else null
    val ownLayer = if (wave != null) Modifier.graphicsLayer() else Modifier
    val sweepPos = remember { Animatable(0f) }
    // A TV runs no sweep: 1.3 s of full-tile gradient redraws after every focus move kept its GPU busy into the next move
    // (docs/gui/PERFORMANCE.md)
    LaunchedEffect(look) {
        if (look && sweep && !TvLook.on) {
            sweepPos.snapTo(0f)
            sweepPos.animateTo(1f, tween(1250, delayMillis = 80, easing = EaseOut))
        }
    }
    val interaction = remember { MutableInteractionSource() }
    val position = remember { arrayOfNulls<LayoutCoordinates>(1) }
    // The anchored row the element sits in, and what it still glided and how many focus steps it had taken at the element's last layout
    val row = LocalAnchoredRow.current
    val laidRest = remember { FloatArray(1) }
    val laidStep = remember { IntArray(1) }
    // A key or the pad activates at once; a tap or a click squeezes first and acts once the squeeze has landed
    val activate = { pointer: Boolean ->
        clickCue?.let(feedback::play)
        pulse.fire()
        if (pointer) pulse.afterSqueeze(onClick) else onClick()
    }
    val currentActivate by rememberUpdatedState(activate)
    val currentAdjust by rememberUpdatedState(controllerAdjust)
    val currentTouchTap by rememberUpdatedState(onTouchTap)
    val currentOptions by rememberUpdatedState(onOptions)
    val currentOpener by rememberUpdatedState(LocalContextMenuOpener.current)
    val currentMenu by rememberUpdatedState(contextMenu)
    val menuScope = rememberCoroutineScope()

    /** The pointer moved the focus here: where the element is (no focus scroller follows the pointer, PointerFocus), with a rarer cue. */
    fun pointerFocus() {
        if (focused) return
        if (!PointerFocus.cue(com.limelight.shell.platform.SystemClock.uptimeMillis())) feedback.silenceNextFocus()
        runCatching { requester.requestFocus() }
    }

    /** A right click or a two-finger click: the focus comes here and the element's Options run (its context menu), as Start does. */
    fun secondaryClick() {
        pointerFocus()
        currentOptions?.let { return it() }
        val menu = currentMenu ?: return
        currentOpener?.invoke(menu, position[0]?.takeIf { it.isAttached }?.boundsInRoot())
    }

    // The animated values (scale, glow and ring alpha) are only read while drawing, never while composing:
    // a focus change would otherwise rebuild both affected elements on every frame of the animation
    this
        .modifierLocalConsumer { entrance = ModifierLocalEntrance.current }
        // In a breathing row or column (FocusRow, FocusColumn) the gaps beside it open while it looks focused
        .breathingItem(FocusLook(focusScale, outset = ring?.gap ?: 0f, band = ring?.width ?: 0f), lit = look)
        .then(if (plate != null) Modifier.rowGlideTarget(look, if (press) pulse else null) else Modifier)
        // The focused element is drawn above its neighbours, so its ring and scale are never covered
        .zIndex(if (look) 1f else 0f)
        .then(if (press) Modifier.pressLook(pulse, origin) else Modifier)
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            transformOrigin = origin
        }
        .then(
            if (glowShadow == null || glow == null) Modifier
            else Modifier.drawBehind {
                val a = ringAlpha
                if (a <= 0f) return@drawBehind
                val p = pulse.amount
                // A circle draws its glow itself, centered on it: the blurred shadow of dropShadow is cut off at the element's square.
                // A pill keeps the box-shadow, so its glow follows its whole capsule instead of a disc in its middle.
                if (glowIsDisc(corner, size.width, size.height)) {
                    // A press blurs the glow out to Motion.PRESS_GLOW times its reach
                    drawDiscGlow(glow.spread * k, glow.blur * k * Motion.lerp(1f, Motion.PRESS_GLOW, p), colors.glow.copy(alpha = colors.glow.alpha * a))
                } else {
                    // The blurred shadow is rendered once per shape, size and glow (GlowMasks shares it between elements) and only
                    // its opacity follows the focus: a shadow whose own alpha is animated is blurred again, in software, on every frame
                    if (p < 1f) GlowMasks.draw(this, shape, glowShadow, glowTint, a * (1f - p))
                    if (p > 0f && pressGlowShadow != null) GlowMasks.draw(this, shape, pressGlowShadow, glowTint, a * p)
                }
            }
        )
        .then(ownLayer)
        .drawWithContent {
            drawContent()
            val r = min(stagePx(corner, stage), size.minDimension / 2f)
            if (sweep && look && !TvLook.on && sweepPos.value < 1f) drawSweep(sweepPos.value, r)
            // Local rings live inside the item's entrance layer; hosted rings read that same layer. The drops keep their size as the element grows
            if (plate == null && ring != null && ringAlpha > 0f) drawFocusRing(ring, r, ringAlpha, colors, stage, wave = wave, dropScale = 1f / focusScale)
        }
        .then(ownLayer)
        .onGloballyPositioned {
            position[0] = it
            // What the element's anchored row still glides at this layout, which these coordinates are of (a long press's menu)
            row?.let { r ->
                laidRest[0] = r.remaining
                laidStep[0] = r.steps
            }
            if (focused) tracker.moved(requester, it)
        }
        .onFocusChanged {
            if (it.isFocused != focused) {
                focused = it.isFocused
                if (focused) {
                    // Back while the border still stands (a menu held it, or it fades): it goes on, and does not start anew
                    if (ringAlpha > 0f) wave?.moved(position[0]) else wave?.arrive(position[0])
                    feedback.focusMoved()
                    tracker.focused(
                        requester,
                        position[0],
                        contextMenu,
                        adjustable,
                        activate = { currentActivate(false) },
                        adjust = if (controllerAdjust == null) null else { direction, repeatCount ->
                            currentAdjust?.invoke(direction, repeatCount)
                        },
                        options = if (onOptions == null) null else { { currentOptions?.invoke() } },
                    )
                }
                onFocusChange?.invoke(focused)
                reportLook(focused || tracker.holds(requester))
            }
        }
        .onKeyEvent {
            // Handled on both edges so Android does not synthesize a fallback key (A → D-pad center)
            if (it.key !in ACTIVATE_KEYS) return@onKeyEvent false
            if (it.type == KeyEventType.KeyUp && !it.shellKeyEvent.isCanceled) activate(false)
            true
        }
        // Up and Down that reach the shell's root go to the first element of the next row (RowNav); a caller's focusProperties win
        .rowNavItem(requester)
        // Always focusable, also in touch mode: `clickable` would only be focusable after a key press,
        // but a console UI always shows the focus (and the game background that goes with it)
        .focusRequester(requester)
        .focusable(interactionSource = interaction)
        // The pointer (docs/GUI.md, "Keyboard and pointer"): moving over the element focuses it where it is, a right click (a trackpad's two-finger
        // click) also opens its Options. Watched before the taps, so a secondary click is taken here and never activates
        .pointerInput(requester) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull() ?: continue
                    when (event.type) {
                        PointerEventType.Enter, PointerEventType.Move -> if (!change.pressed && PointerFocus.hovers(change.type)) {
                            val at = position[0]?.takeIf { it.isAttached }?.localToRoot(change.position) ?: continue
                            if (PointerFocus.moved(at.x, at.y)) pointerFocus()
                        }
                        PointerEventType.Press -> if (event.buttons.isSecondaryPressed && !event.buttons.isPrimaryPressed) {
                            change.consume()
                            secondaryClick()
                        }
                    }
                }
            }
        }
        .pointerInput(requester) {
            detectTapGestures(onLongPress = {
                // Touch: a long press opens the element's context menu, as Start does (the tap's own handling is not reached after it)
                val open = currentOpener
                val menu = currentMenu
                if (menu != null && open != null) {
                    val hadFocus = focused
                    val stepsBefore = row?.steps ?: 0
                    requester.requestFocus()
                    fun bounds() = position[0]?.takeIf { it.isAttached }?.boundsInRoot()
                    if (hadFocus) {
                        open(menu, bounds())
                    } else if (row != null) {
                        // In an anchored row the focus glides the cover to its place (RowAnchor): the menu opens at once where the cover
                        // will rest, its bounds at the last layout moved back by what the row still glides from there, and the cover lands
                        // under it. MENU_SETTLE_MAX_MS only guards against a step that never comes
                        menuScope.launch {
                            var frames = 0
                            val end = System.nanoTime() + MENU_SETTLE_MAX_MS * 1_000_000L
                            while (true) {
                                val rest = AnchorRow.menuRest(
                                    asked = row.steps > stepsBefore, laidOut = laidStep[0] > stepsBefore,
                                    restAtLayout = laidRest[0], restNow = row.remaining, frames = frames,
                                )
                                if (rest != null || System.nanoTime() >= end) {
                                    open(menu, bounds()?.translate(-(rest ?: 0f), 0f))
                                    break
                                }
                                withFrameNanos { }
                                frames++
                            }
                        }
                    } else {
                        // The focus scrolls the element into view first (a list's margin scroll): the menu opens where the element comes
                        // to rest, not where it was pressed (at most MENU_STILL_MAX_MS, 4 still frames in a row)
                        menuScope.launch {
                            var last = bounds()
                            var still = 0
                            val end = System.nanoTime() + MENU_STILL_MAX_MS * 1_000_000L
                            while (still < 4 && System.nanoTime() < end) {
                                withFrameNanos { }
                                val now = bounds()
                                still = if (now == last) still + 1 else 0
                                last = now
                            }
                            open(menu, bounds())
                        }
                    }
                }
            }, onTap = {
                val wasFocused = focused
                requester.requestFocus()
                // The latest lambdas: this gesture handler outlives the composition it was created in
                if (currentTouchTap?.invoke(wasFocused) != false) currentActivate(true)
            })
        }
        .semantics {
            role = Role.Button
            onClick { activate(false); true }
        }
}

/** A long press outside an anchored row: the longest it waits for its element to stand still before its menu opens, milliseconds. */
private const val MENU_STILL_MAX_MS = 900L

/**
 * A long press in an anchored row: the longest it waits for the row's focus step before its menu opens where the element is,
 * milliseconds; a safety net past the longest glide to rest (about 1.85 s across the whole screen, [ListScrollDriver]).
 */
private const val MENU_SETTLE_MAX_MS = 2_200L

/** A on the gamepad, Enter, numpad Enter and D-pad center activate the focused element. */
private val ACTIVATE_KEYS = setOf(Key.ButtonA, Key.Enter, Key.NumPadEnter, Key.DirectionCenter)

private fun min(a: Float, b: Float) = if (a < b) a else b

/**
 * The blurred masks of the focus glows (CSS box-shadow), each blurred once per shape, size and shadow and shared by every element that
 * has them; drawing one only tints it ([draw]). Compose's shadow painter blurs its shadow again, in software, on every draw where the
 * platform's shadow context keeps no cache (DELOS for Linux: the focused cover's glow was blurred again in every frame its cover redrew,
 * a sixth of the UI thread while scrolling the library). The mask is the painter's own, drawn once in black into an alpha bitmap, and is
 * drawn as the painter draws its shadow: tinted in the glow color, [Shadow.radius] + [Shadow.spread] outside the element, moved by
 * [Shadow.offset].
 */
internal object GlowMasks {
    private data class Key(val shape: Shape, val size: Size, val radius: Float, val spread: Float, val density: Float, val direction: LayoutDirection)

    /** Enough for every glow size on screen at once (covers, the wide first cover, buttons, pills) and the press glows. */
    private const val MAX = 24

    private val masks = object : LinkedHashMap<Key, ImageBitmap>(MAX, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, ImageBitmap>?) = size > MAX
    }

    fun draw(scope: DrawScope, shape: Shape, shadow: Shadow, tint: ColorFilter, alpha: Float) {
        with(scope) {
            val radius = shadow.radius.toPx()
            val spread = shadow.spread.toPx()
            val key = Key(shape, size, radius, spread, density, layoutDirection)
            val mask = masks[key] ?: render(shape, shadow, radius, spread)?.also { masks[key] = it } ?: return
            val inset = radius + spread
            drawImage(mask, topLeft = Offset(shadow.offset.x.toPx() - inset, shadow.offset.y.toPx() - inset), alpha = alpha, colorFilter = tint)
        }
    }

    private fun DrawScope.render(shape: Shape, shadow: Shadow, radius: Float, spread: Float): ImageBitmap? {
        val width = ceil(size.width + 2f * (radius + spread)).toInt()
        val height = ceil(size.height + 2f * (radius + spread)).toInt()
        if (width <= 0 || height <= 0) return null
        val mask = ImageBitmap(width, height, ImageBitmapConfig.Alpha8)
        val painter = DropShadowPainter(shape, Shadow(radius = shadow.radius, color = Color.Black, spread = shadow.spread))
        val element = size
        CanvasDrawScope().draw(this, layoutDirection, Canvas(mask), Size(width.toFloat(), height.toFloat())) {
            translate(radius + spread, radius + spread) { with(painter) { draw(element) } }
        }
        return mask.finished()
    }
}

/**
 * The soft shadow a small glass element (a circle, a pill) stands on at rest where the theme has one ([DelosColors.restShadow]): white glass
 * on a pale ground would be lost without it. CSS box-shadow 0 10 26 −18; it gives way to the ring and the glow while [focused], lies outside
 * [shape] only (glass is clear) and is blurred once per size ([GlowMasks]). None on a TV ([pillLine] instead).
 */
@Composable
internal fun Modifier.restShadow(shape: Shape, focused: Boolean = false): Modifier {
    val color = LocalDelosColors.current.restShadow
    if (color.alpha == 0f || TvLook.on) return this
    val share = animateFloatAsState(if (focused) 0f else 1f, tween(Motion.FOCUS, easing = EaseOut), label = "restShadow")
    val shadow = Shadow(radius = 26.px, color = Color.Black, spread = (-18).px, offset = DpOffset(0.dp, 10.px))
    val tint = remember(color) { ColorFilter.tint(color.copy(alpha = 1f)) }
    return drawWithCache {
        val path = Path().apply { addOutline(shape.createOutline(size, layoutDirection, this@drawWithCache)) }
        onDrawBehind {
            val alpha = share.value * color.alpha
            if (alpha > 0f) clipPath(path, ClipOp.Difference) { GlowMasks.draw(this, shape, shadow, tint, alpha) }
        }
    }
}

/** A rounded stroke [offset] outside the element's bounds (box-shadow 0 0 0 spread). */
private fun DrawScope.drawRing(color: Color, radius: Float, offset: Float, width: Float, stroke: Stroke? = null) {
    drawRoundRect(
        color = color,
        topLeft = Offset(-offset, -offset),
        size = Size(size.width + offset * 2f, size.height + offset * 2f),
        cornerRadius = CornerRadius(radius + offset),
        style = stroke ?: Stroke(width),
    )
}

/**
 * The focus ring (`box-shadow: 0 0 0 gap bg, 0 0 0 gap+width accent`) around an element with corner [radius]: the still band, or with a [wave]
 * the liquid one ([Mercury]) on the same line. [dropScale]: against a layer that grows with the element.
 */
internal fun DrawScope.drawFocusRing(
    ring: FocusRing, radius: Float, alpha: Float, colors: DelosColors, stage: StageMetrics,
    stroke: Stroke? = null, gapStroke: Stroke? = null, wave: FocusWave? = null, dropScale: Float = 1f,
) {
    val width = stagePx(ring.width, stage)
    val gap = stagePx(ring.gap, stage)
    if (wave == null) drawRing(colors.accent.copy(alpha = alpha), radius, gap + width / 2f, width, stroke)
    if (gap > 0f) drawRing(colors.bg.copy(alpha = alpha), radius, gap / 2f, gap, gapStroke)
    // Over the gap, which the inner glow falls on
    val out = gap + width / 2f
    wave?.draw(this, -out, -out, size.width + 2f * out, size.height + 2f * out, radius + out, ring.width, stagePx(1f, stage), ring.drops * dropScale, alpha, colors.accent)
}

/**
 * Whether a [focusEffects] element of [corner] and [width] × [height] wears the centered disc glow: only a circle (a round corner and
 * sides within a pixel of each other). A pill, round only at its ends, wears the box-shadow of its capsule; a disc in its middle
 * would leave its ends dark.
 */
internal fun glowIsDisc(corner: Float, width: Float, height: Float): Boolean =
    corner >= 500f && kotlin.math.abs(width - height) < 1f

/**
 * The glow of a circle, centered on it: the [color] up to its outline grown by [spread], a third of it halfway out and nothing [blur]
 * beyond it.
 */
private fun DrawScope.drawDiscGlow(spread: Float, blur: Float, color: Color) {
    val inner = (size.minDimension / 2f + spread).coerceAtLeast(1f)
    val outer = inner + blur
    val center = Offset(size.width / 2f, size.height / 2f)
    drawCircle(
        Brush.radialGradient(
            *blockSafeStops(
                0f to color,
                inner / outer to color,
                (inner / outer + 1f) / 2f to color.copy(alpha = color.alpha * .32f),
                1f to Color.Transparent,
            ),
            center = center, radius = outer,
        ),
        radius = outer, center = center,
    )
}

/**
 * linear-gradient(115deg, transparent 30%, white .28 48%, transparent 66%) at background-size 260%,
 * moving from background-position 130% to -40%.
 */
private fun DrawScope.drawSweep(progress: Float, radius: Float) {
    val imageWidth = size.width * 2.6f
    val position = 1.3f - 1.7f * progress
    val left = (size.width - imageWidth) * position
    val brush = cssLinearGradient(
        115f, Size(imageWidth, size.height),
        .3f to Color.White.copy(alpha = 0f), .48f to Color.White.copy(alpha = .28f), .66f to Color.White.copy(alpha = 0f),
        origin = Offset(left, 0f),
    )
    val clip = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(radius))) }
    clipPath(clip) { drawRect(brush) }
}
