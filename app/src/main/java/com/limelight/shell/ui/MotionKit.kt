package com.limelight.shell.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.modifier.modifierLocalConsumer
import androidx.compose.ui.modifier.modifierLocalOf
import androidx.compose.ui.modifier.modifierLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.offset
import androidx.compose.ui.zIndex
import com.limelight.shell.platform.SystemClock
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * The building blocks of the motion language (docs/GUI.md, "Motion"): modifiers, state holders, a switch, the gliding
 * ring and the transitions of layers and screens. The numbers are in [Motion]; everything here follows reduced motion
 * (LocalReducedMotion): transforms are dropped, fades remain.
 */

/** Pixels per stage pixel: what a distance in stage pixels is while drawing or inside a graphics layer. */
@Composable
fun stageUnit(): Float = LocalStage.current.dpPerPx * LocalDensity.current.density

/** This color at [fraction] of its own opacity. */
fun Color.fade(fraction: Float): Color = copy(alpha = alpha * fraction)

/**
 * The move between two pages of one flow (the tutorial's pages, the device benchmark's slides): the new page fades in and glides a sixth
 * of the width in from the side it comes from, the old one leaves faster an eighth the other way. [forward]: to a later page. Reduced
 * motion only fades.
 */
fun pageSlide(forward: Boolean, reduced: Boolean): ContentTransform =
    if (reduced) fadeIn(tween(Motion.FADE)) togetherWith fadeOut(tween(Motion.FADE))
    else {
        val dir = if (forward) 1 else -1
        (fadeIn(tween(520, 120)) + slideInHorizontally(tween(720, easing = EaseOut)) { dir * it / 6 }) togetherWith
            (fadeOut(tween(260)) + slideOutHorizontally(tween(420, easing = Motion.In)) { -dir * it / 8 })
    }

/**
 * Directional fade-through (docs/DESIGN_SYSTEM.md, Patterns; Home's info row): when [targetState] changes by its [contentKey], the old
 * content fades out over [Motion.INFO_OUT] while the new one fades in over [Motion.FADE] from [Motion.INFO_IN_DELAY], both on
 * [Motion.Ease], and, unless [travel] gives 0, both slide [Motion.INFO_SLIDE] stage px along the move on [Motion.TitleEase]: the new one
 * in from the side the focus went to ([Motion.infoTravel]: +1 right, −1 left) over [Motion.TITLE_IN], the old one out against it over
 * [Motion.INFO_OUT]. Give 0 for reduced motion and a TV: the fade alone. [size]: how the place follows a content of another size.
 *
 * A fading content is drawn into a layer of its own size, which would cut what it draws past its edges (capitals raised over their line, a
 * text's shadow, a pill's glow) until the fade is over: the layer has [room] around the content, which the layout does not see.
 */
@Composable
fun <T> FadeThrough(
    targetState: T, modifier: Modifier = Modifier, travel: (from: T, to: T) -> Int, contentKey: (T) -> Any?, label: String,
    size: SizeTransform? = null, room: Float = FADE_ROOM, content: @Composable AnimatedContentScope.(T) -> Unit,
) {
    val k = stageUnit()
    val margin = room.px
    AnimatedContent(
        targetState,
        modifier.layout { measurable, constraints ->
            val out = margin.roundToPx()
            val placeable = measurable.measure(constraints.offset(2 * out, 2 * out))
            layout(placeable.width - 2 * out, placeable.height - 2 * out) { placeable.place(-out, -out) }
        },
        transitionSpec = { directionalFadeThrough(travel(initialState, targetState), k) using size },
        contentKey = contentKey, label = label,
    ) { shown -> Box(Modifier.padding(margin)) { content(shown) } }
}

/** The room around a fading content, stage px: more than any raised capitals, shadow or glow in it reaches. */
private const val FADE_ROOM = 32f

private fun directionalFadeThrough(travel: Int, stagePx: Float): ContentTransform {
    val fade = fadeIn(tween(Motion.FADE, Motion.INFO_IN_DELAY, Motion.Ease)) togetherWith fadeOut(tween(Motion.INFO_OUT, easing = Motion.Ease))
    val slide = (Motion.INFO_SLIDE * stagePx).roundToInt() * travel
    if (slide == 0) return fade
    return (fade.targetContentEnter + slideInHorizontally(tween(Motion.TITLE_IN, easing = Motion.TitleEase)) { slide }) togetherWith
        (fade.initialContentExit + slideOutHorizontally(tween(Motion.INFO_OUT, easing = Motion.TitleEase)) { -slide })
}

/**
 * How one sheet gives way to the next ([SheetThrough]). [travel]: the side the next one comes from, as in [FadeThrough]; [zoom]: its tiles' size
 * against the leaving one's, scaled round [leaves] in the old sheet and [comes] in the new one (raw px). Reduced motion and a TV: neither.
 */
class SheetMove(val travel: Int = 0, val zoom: Float = 1f, val leaves: Offset = Offset.Zero, val comes: Offset = Offset.Zero)

/** One sheet on its way, with its own motion: what interrupts it goes on from here. */
internal class Sheet<T>(var value: T, alpha: Float) {
    val alpha = Animatable(alpha)
    val scale = Animatable(1f)
    val slide = Animatable(0f)
    var pivot = Offset.Zero
    var scaleTo = 1f
    var slideTo = 0f
}

internal class SheetTurn<T>(first: T) {
    var now by mutableStateOf(Sheet(first, 1f))
    var leaving by mutableStateOf<Sheet<T>?>(null)
    private var scaleFrom = 1f
    private var slideFrom = 0f

    /** Before anything is read of it in this composition: the next sheet is there in the frame its [target] is. */
    fun show(target: T, key: (T) -> Any?, move: (T, T) -> SheetMove, slidePx: Float) {
        if (key(target) == key(now.value)) { now.value = target; return }
        // Only one more is ever composed: the one that is seen more goes on leaving, the other was never really there
        val old = leaving.let { if (it != null && it.alpha.value > now.alpha.value) it else now }
        val to = move(old.value, target)
        if (old === now) {
            old.pivot = to.leaves
            old.scaleTo = old.scale.value * Motion.zoomScale(to.zoom)
            old.slideTo = -slidePx * to.travel
            leaving = old
        }
        now = Sheet(target, 0f).also { it.pivot = to.comes }
        slideFrom = slidePx * to.travel
        scaleFrom = 1f / Motion.zoomScale(to.zoom)
    }

    suspend fun run() = coroutineScope {
        val old = leaving
        val new = now
        if (old != null) launch {
            launch { old.scale.animateTo(old.scaleTo, tween(Motion.INFO_OUT, easing = Motion.Ease)) }
            launch { old.slide.animateTo(old.slideTo, tween(Motion.INFO_OUT, easing = Motion.TitleEase)) }
            old.alpha.animateTo(0f, tween(Motion.INFO_OUT, easing = Motion.Ease))
            leaving = null
        }
        if (new.alpha.value < 1f) {
            new.scale.snapTo(scaleFrom)
            new.slide.snapTo(slideFrom)
            launch { new.slide.animateTo(0f, tween(Motion.TITLE_IN, easing = Motion.TitleEase)) }
            launch { new.scale.animateTo(1f, tween(Motion.FADE, Motion.INFO_IN_DELAY, Motion.Ease)) }
            launch { new.alpha.animateTo(1f, tween(Motion.FADE, Motion.INFO_IN_DELAY, Motion.Ease)) }
        }
    }
}

/**
 * [FadeThrough] for a large sheet that is costly to compose (a grid of covers; docs/DESIGN_SYSTEM.md, Patterns, "Sheet zoom"): on its numbers, and with
 * [SheetMove.zoom] the old sheet scales towards the new tiles' size as it fades while the new one arrives from the other side of that scale. Nothing
 * in a sheet travels by itself. A change during a change goes on from what is seen, and never more than one leaving sheet is composed.
 */
@Composable
fun <T> SheetThrough(target: T, modifier: Modifier = Modifier, contentKey: (T) -> Any?, move: (from: T, to: T) -> SheetMove, content: @Composable (T) -> Unit) {
    val turn = remember { SheetTurn(target) }
    turn.show(target, contentKey, move, Motion.INFO_SLIDE * stageUnit())
    LaunchedEffect(turn.now) { turn.run() }
    Box(modifier) {
        for (sheet in listOfNotNull(turn.leaving, turn.now)) key(sheet) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                alpha = sheet.alpha.value
                scaleX = sheet.scale.value
                scaleY = sheet.scale.value
                translationX = sheet.slide.value
                if (size.width > 0f && size.height > 0f) transformOrigin = TransformOrigin(sheet.pivot.x / size.width, sheet.pivot.y / size.height)
            }) { content(sheet.value) }
        }
    }
}

// ---- Entrance ----

/** The counter of the screen, menu or page that is being composed (see [EntranceStagger]); the default animates nothing. */
val LocalEntranceStagger = staticCompositionLocalOf { EntranceStagger(enabled = false) }

/**
 * A screen, a menu or a dialog whose elements enter one after the other: everything inside that takes
 * [staggerEntrance] without an index gets the next place, up to [cap]; elements that appear later than [lateAfterMs]
 * after this scope was composed (a row that shows up when data arrives, a lazy list that scrolls) just appear.
 */
@Composable
fun EntranceScope(
    enabled: Boolean = true,
    cap: Int = Motion.STAGGER_CAP,
    lateAfterMs: Long = Motion.STAGGER_WINDOW,
    content: @Composable () -> Unit,
) {
    val stagger = rememberEntranceStagger(enabled = enabled, cap = cap, lateAfterMs = lateAfterMs)
    CompositionLocalProvider(LocalEntranceStagger provides stagger, content = content)
}

/** [staggerEntrance] in the place the surrounding [EntranceScope] (or stream menu page) hands out next. */
@Composable
fun Modifier.staggerEntrance(): Modifier {
    val stagger = LocalEntranceStagger.current
    val index = remember { stagger.take() }
    return staggerEntrance(index)
}

/** A fresh [EntranceStagger] for a screen, remembered for as long as [key] stays the same (a tab that is switched starts a new entrance). */
@Composable
fun rememberEntranceStagger(
    key: Any? = Unit,
    enabled: Boolean = true,
    cap: Int = Motion.STAGGER_CAP,
    lateAfterMs: Long = Motion.STAGGER_WINDOW,
): EntranceStagger = remember(key) { EntranceStagger(enabled, cap, lateAfterMs) }

/**
 * The entrance of one element of a staggered list: it rises [rise] stage pixels and fades in ([duration] ms), starting
 * [baseDelay] ms after it is composed plus [step] ms for every place before it. With reduced motion it only fades;
 * a negative [index] (not part of the entrance) leaves the element alone. The element is usable all the time, the
 * entrance is only what it looks like.
 */
@Composable
fun Modifier.staggerEntrance(
    index: Int,
    baseDelay: Int = Motion.ROW_DELAY,
    step: Int = Motion.STAGGER_ROW,
    rise: Float = Motion.RISE,
    duration: Int = Motion.ROW_IN,
): Modifier {
    val appear = remember { Animatable(if (index < 0) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (index >= 0) {
            delay(Motion.staggerDelay(index, baseDelay, step).toLong())
            appear.animateTo(1f, tween(duration, easing = EaseOut))
        }
    }
    if (index < 0) return this
    // Enclose the entire existing chain, even when a caller put focusEffects before the entrance.
    return Modifier.entranceLayer(progress = { appear.value }, rise = rise).then(this)
}

/**
 * [staggerEntrance]'s place and length, but the element pops in instead of rising: it fades in and grows from
 * [Motion.POP_FROM_SCALE] on [EaseSpring], so it springs a little past its size (owner, 2026-12-06: the start screen's settings
 * buttons). With reduced motion it only fades.
 */
@Composable
fun Modifier.popEntrance(): Modifier {
    val stagger = LocalEntranceStagger.current
    val index = remember { stagger.take() }
    return popEntrance(index)
}

/**
 * [popEntrance] at an explicit place, like [staggerEntrance]'s: buttons that should not rise into place pop in instead (owner,
 * 2026-12-14: the benchmark slides' buttons rose from below and looked cut off at first).
 */
@Composable
fun Modifier.popEntrance(index: Int, baseDelay: Int = Motion.ROW_DELAY, step: Int = Motion.STAGGER_ROW): Modifier {
    if (index < 0) return this
    val reduced = LocalReducedMotion.current
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(Motion.staggerDelay(index, baseDelay, step).toLong())
        appear.animateTo(1f, tween(Motion.ROW_IN, easing = EaseSpring))
    }
    return Modifier.entranceLayer(progress = { appear.value.coerceIn(0f, 1f) }, rise = 0f)
        .graphicsLayer {
            if (!reduced) {
                val scale = Motion.POP_FROM_SCALE + (1f - Motion.POP_FROM_SCALE) * appear.value
                scaleX = scale
                scaleY = scale
            }
        }
        .then(this)
}

/**
 * Bubble (docs/DESIGN_SYSTEM.md, Motion "Bubble", M1; owner, 2026-12-19: "tap onto the cover", prototype `build/bubble-proto` variant 6):
 * the element of this [AnimatedVisibilityScope] taps into place out of [tip] (its pointer's tip as a [TransformOrigin] of its own box,
 * given its size; its centre when it has no pointer) from [Motion.BUBBLE_FROM] on the bubble spring ([Motion.BUBBLE_STIFFNESS],
 * [Motion.BUBBLE_DAMPING]), opaque after [Motion.BUBBLE_ALPHA_IN]; leaving, it shrinks to [Motion.BUBBLE_OUT_TO] and fades over
 * [Motion.BUBBLE_OUT] on [Motion.In]. The ripple and the rim's shimmer are the hint layer's (`hintRipple`, `liquidGlass(shimmer)`).
 * Reduced motion fades ([Motion.FADE] in, [Motion.EXIT] out); the Android TV look fades shortly ([Motion.BUBBLE_TV]).
 */
@Composable
fun AnimatedVisibilityScope.bubble(tip: GraphicsLayerScope.() -> TransformOrigin = { TransformOrigin.Center }): Modifier {
    val reduced = LocalReducedMotion.current
    val still = reduced || TvLook.on
    val scale = transition.animateFloat(
        transitionSpec = {
            when {
                still -> snap()
                targetState == EnterExitState.Visible -> androidx.compose.animation.core.spring(Motion.BUBBLE_DAMPING, Motion.BUBBLE_STIFFNESS)
                else -> tween(Motion.BUBBLE_OUT, easing = Motion.In)
            }
        },
        label = "bubbleScale",
    ) {
        when {
            it == EnterExitState.Visible || still -> 1f
            it == EnterExitState.PreEnter -> Motion.BUBBLE_FROM
            else -> Motion.BUBBLE_OUT_TO
        }
    }
    val alpha = transition.animateFloat(
        transitionSpec = {
            val inn = targetState == EnterExitState.Visible
            when {
                TvLook.on && !reduced -> tween(Motion.BUBBLE_TV, easing = if (inn) Motion.Ease else Motion.In)
                inn -> tween(if (reduced) Motion.FADE else Motion.BUBBLE_ALPHA_IN, easing = Motion.Ease)
                else -> tween(if (reduced) Motion.EXIT else Motion.BUBBLE_OUT, easing = Motion.In)
            }
        },
        label = "bubbleAlpha",
    ) { if (it == EnterExitState.Visible) 1f else 0f }
    return Modifier.graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
        this.alpha = alpha.value
        transformOrigin = tip()
    }
}

/** Entrance opacity travels down the modifier tree, including through non-focusable containers. */
internal val ModifierLocalEntrance = modifierLocalOf<EntranceVisibility?> { null }

/** Uses an existing entrance clock, so custom entrances (the keyboard) share the same ring rule. */
@Composable
internal fun Modifier.entranceLayer(progress: () -> Float, rise: Float = Motion.RISE): Modifier {
    val reduced = LocalReducedMotion.current
    val distance = rise * stageUnit()
    val currentProgress by rememberUpdatedState(progress)
    val entrance = remember { EntranceVisibility { currentProgress() } }
    return modifierLocalConsumer { entrance.parent = ModifierLocalEntrance.current }
        .modifierLocalProvider(ModifierLocalEntrance) { entrance }
        .graphicsLayer {
            alpha = currentProgress()
            translationY = Motion.rise(distance, currentProgress(), reduced)
            // Keep focus glow and rings outside the element's bounds, without an offscreen clip.
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }
}

// ---- Press and focus ----

/**
 * The press of an element ([Motion.PRESS]): [pressed] while a finger or a mouse button is down on it ([down], [up]) and for
 * [Motion.PRESS_HOLD] after an activation ([fire]) or a release that tapped. [amount] is the squeeze, 0 at rest and 1 fully pressed: in
 * [Motion.PRESS] on the spring, back in [Motion.FOCUS] (reduced motion: it jumps). Drawn by [pressLook]; read it only while drawing.
 */
@Stable
class PressPulse internal constructor(private val scope: CoroutineScope, private val reduced: Boolean) {
    var pressed by mutableStateOf(false)
        private set
    private val squeeze = Animatable(0f)
    val amount: Float get() = squeeze.value
    private var hold: Job? = null
    private var motion: Job? = null
    private var held = false
    private var downAt = 0L

    private fun show(on: Boolean) {
        if (pressed == on) return
        pressed = on
        motion?.cancel()
        motion = scope.launch {
            val target = if (on) 1f else 0f
            if (reduced) squeeze.snapTo(target) else squeeze.animateTo(target, tween(if (on) Motion.PRESS else Motion.FOCUS, easing = EaseSpring))
        }
    }

    /** An activation (A, Enter, a tap): the squeeze for [Motion.PRESS_HOLD]; while a finger or a button still holds it, nothing more. */
    fun fire() {
        if (held) return
        // A tap's press already started at the finger's down: its squeeze lands from there
        if (!pressed) downAt = SystemClock.uptimeMillis()
        hold?.cancel()
        show(true)
        hold = scope.launch {
            delay(Motion.PRESS_HOLD)
            show(false)
        }
    }

    /** A finger or the primary mouse button went down on the element: it stays squeezed until [up]. */
    fun down() {
        hold?.cancel()
        held = true
        downAt = SystemClock.uptimeMillis()
        show(true)
    }

    /** It went up: after a tap ([tapped]) the squeeze is held [Motion.PRESS_HOLD] more, a press a scroll took over lets go at once. */
    fun up(tapped: Boolean) {
        if (!held) return
        held = false
        hold?.cancel()
        if (!tapped) return show(false)
        hold = scope.launch {
            delay(Motion.PRESS_HOLD)
            show(false)
        }
    }

    /** Runs a tap's or a click's [action] once the squeeze has landed ([Motion.pressLandsIn]): the press is seen before the screen changes. */
    fun afterSqueeze(action: () -> Unit) {
        val wait = Motion.pressLandsIn(SystemClock.uptimeMillis() - downAt)
        if (wait == 0L || reduced) action() else scope.launch {
            delay(wait)
            action()
        }
    }
}

@Composable
fun rememberPressPulse(): PressPulse {
    val scope = rememberCoroutineScope()
    val reduced = LocalReducedMotion.current
    return remember(reduced) { PressPulse(scope, reduced) }
}

/**
 * The focus lift of an element: the focus lifts it to [focusScale] with the overshooting spring ([focusMillis], by default
 * [Motion.FOCUS]; a settings row with a gliding ring takes the calmer [Motion.ROW_FOCUS]). While it is [pressed] the lift drops to 1 in
 * [Motion.PRESS], so with the shared squeeze of [pressLook] a pressed element stands at [Motion.PRESS_SCALE] of its size at rest, below
 * every focus scale. With reduced motion it jumps.
 */
@Composable
fun animateFocusScale(
    focused: Boolean,
    pressed: Boolean,
    focusScale: Float,
    label: String = "focusScale",
    focusMillis: Int = Motion.FOCUS,
): State<Float> {
    val reduced = LocalReducedMotion.current
    return animateFloatAsState(
        Motion.scaleTarget(focused, pressed, focusScale),
        if (reduced) snap() else tween(if (pressed) Motion.PRESS else focusMillis, easing = EaseSpring),
        label = label,
    )
}

/** A squeeze of its own for what has no [PressPulse] (the Full keyboard's keys and ring): [Motion.PRESS_SCALE] while [pressed]. */
@Composable
fun animatePressScale(pressed: Boolean, label: String = "pressScale"): State<Float> {
    val reduced = LocalReducedMotion.current
    return animateFloatAsState(
        if (pressed) Motion.PRESS_SCALE else 1f,
        if (reduced) snap() else tween(if (pressed) Motion.PRESS else Motion.FOCUS, easing = EaseSpring),
        label = label,
    )
}

/** The scale of a slider's knob: it grows to [Motion.KNOB_FOCUS_SCALE] while its row is focused. */
@Composable
fun animateKnobScale(focused: Boolean): State<Float> {
    val reduced = LocalReducedMotion.current
    return animateFloatAsState(
        if (focused) Motion.KNOB_FOCUS_SCALE else 1f,
        if (reduced) tween(0) else tween(Motion.FOCUS, easing = EaseSpring),
        label = "knobScale",
    )
}

// ---- A choice changing its value ----

/**
 * What a choice row shows when a key steps its value: the new value slides in from the side the key came from, the
 * chevron it went toward nudges. [step] starts it; [bump] and [slide] run from 0 to 1 (back to 0 for the bump).
 */
@Stable
class ChoiceMotion {
    var direction by mutableIntStateOf(0)
        private set
    var count by mutableIntStateOf(0)
        private set
    val bump = Animatable(0f)
    val slide = Animatable(1f)

    fun step(direction: Int) {
        this.direction = direction
        count++
    }
}

@Composable
fun rememberChoiceMotion(): ChoiceMotion {
    val motion = remember { ChoiceMotion() }
    val reduced = LocalReducedMotion.current
    LaunchedEffect(motion.count) {
        if (motion.count == 0) return@LaunchedEffect
        coroutineScope {
            if (!reduced) launch {
                motion.bump.snapTo(0f)
                motion.bump.animateTo(1f, tween((Motion.CHOICE_BUMP * .4f).toInt(), easing = EaseSpring))
                motion.bump.animateTo(0f, tween((Motion.CHOICE_BUMP * .6f).toInt(), easing = EaseSpring))
            }
            motion.slide.snapTo(0f)
            motion.slide.animateTo(1f, tween(Motion.CHOICE_SLIDE, easing = EaseOut))
        }
    }
    return motion
}

/** The value of a choice: fades in and slides [Motion.VALUE_SLIDE] stage pixels in from the side [ChoiceMotion.direction] points to. */
@Composable
fun Modifier.valueSlide(motion: ChoiceMotion): Modifier {
    val reduced = LocalReducedMotion.current
    val k = stageUnit()
    return graphicsLayer {
        alpha = motion.slide.value
        translationX = Motion.slide(motion.direction, Motion.VALUE_SLIDE * k, motion.slide.value, reduced)
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}

/** The nudge of the chevron on [side] (-1 left, 1 right) of a choice, toward the key that was pressed. */
@Composable
fun Modifier.chevronBump(motion: ChoiceMotion, side: Int): Modifier {
    val reduced = LocalReducedMotion.current
    val k = stageUnit()
    return graphicsLayer { translationX = Motion.chevronBump(side, motion.direction, motion.bump.value, reduced) * k }
}

// ---- Switch ----

/**
 * The on/off switch of the stream menu and of the settings: the knob springs across and turns from pale to dark as the
 * track fills with the gradient of the accents; [offTrack] is the veil the track wears while it is off, [border] an
 * optional 1 px outline. [width] x [height] are stage pixels; the knob is 12 smaller than the track is high, 6 from its edge.
 */
@Composable
fun MotionSwitch(on: Boolean, width: Float, height: Float, offTrack: Color, modifier: Modifier = Modifier, border: Color? = null) {
    val colors = LocalDelosColors.current
    val reduced = LocalReducedMotion.current
    val k = stageUnit()
    val knob by animateFloatAsState(if (on) 1f else 0f, if (reduced) tween(0) else tween(Motion.FOCUS, easing = EaseSpring), label = "switchKnob")
    val lit by animateFloatAsState(if (on) 1f else 0f, tween(Motion.FADE, easing = Motion.Ease), label = "switchTrack")
    val knobColor by animateColorAsState(if (on) colors.onAccent2 else colors.text2, tween(Motion.FADE, easing = Motion.Ease), label = "switchKnobColor")
    Box(
        modifier
            .size(width.px, height.px)
            .drawBehind {
                // Off: a light veil. On: the accent fading into the second accent, like the slider's fill
                drawRoundRect(offTrack.fade(1f - lit), cornerRadius = CornerRadius(size.height / 2f))
                if (lit > 0f) drawRoundRect(Brush.horizontalGradient(listOf(colors.fill.copy(alpha = lit), colors.gradientEnd.copy(alpha = lit))), cornerRadius = CornerRadius(size.height / 2f))
                if (lit < 1f && colors.offEdge.alpha > 0f) {
                    val edge = 2f * k
                    drawRoundRect(
                        colors.offEdge.fade(1f - lit), topLeft = Offset(edge / 2f, edge / 2f), size = Size(size.width - edge, size.height - edge),
                        cornerRadius = CornerRadius((size.height - edge) / 2f), style = Stroke(edge),
                    )
                }
                if (border != null) {
                    val stroke = k
                    drawRoundRect(
                        border, topLeft = Offset(stroke / 2f, stroke / 2f), size = Size(size.width - stroke, size.height - stroke),
                        cornerRadius = CornerRadius((size.height - stroke) / 2f), style = Stroke(stroke),
                    )
                }
                val d = (height - 12f) * k
                drawCircle(knobColor, radius = d / 2f, center = Offset(6f * k + d / 2f + (width - height) * k * knob, size.height / 2f))
            },
    )
}

// ---- The gliding ring ----

/**
 * Where the ring of a [GlideRingHost] goes: the element that has the focus reports its bounds here.
 *
 * The ring is drawn at the focused element's bounds *of this very frame* plus a [carry] that shrinks to nothing as the glide
 * [progress]es: it never animates towards a position in window space. A row that scrolls (the focus brings the next circle into view)
 * therefore moves its ring with it, and at rest the ring sits exactly on the element. The glide itself only exists while the element
 * keeps its place: the moment the focused element's bounds change (a scroll, a layout) the carry is dropped, so the ring is locked
 * to what the user sees. A new focus starts from where the ring is drawn right then (the old element's current on-screen bounds
 * plus what is left of the carry), cancelling the running glide: fast presses never queue animations.
 */
@Stable
class GlideRing internal constructor(private val scope: CoroutineScope) {
    private var host: LayoutCoordinates? = null
    private var holder: Any? = null
    private var holderCoordinates: LayoutCoordinates? = null
    private var job: Job? = null

    /** The ring's drops: they run on from element to element. Kept up to date by the host; null: a still ring. */
    internal var wave: FocusWave? = null

    /** Whether a new focus may glide from the ring's place (set by the host: the ring is visible, motion is not reduced, the screen has settled). */
    internal var canGlide: () -> Boolean = { false }

    /** The focused element's bounds in the host's coordinates, null while nothing in the host has the focus. */
    var target by mutableStateOf<Rect?>(null)
        private set

    /** The last bounds the ring was on (it stays there while it fades out). */
    private var last: Rect? = null

    /** What the ring still trails [target] by (left, top, right, bottom differences) until [progress] reaches 1. */
    private var carry by mutableStateOf(Rect.Zero)
    private var progress by mutableFloatStateOf(1f)

    internal var entrance by mutableStateOf<EntranceVisibility?>(null)
        private set
    internal var entranceBoundary by mutableStateOf<EntranceVisibility?>(null)
    internal val entranceAlpha: Float get() = entrance?.alphaSince(entranceBoundary) ?: 1f

    internal fun entering(key: Any, visibility: EntranceVisibility?) {
        if (holder == key) entrance = visibility
    }

    /** Where the ring is drawn now (before growing by the focus scale), null before it has ever been placed. */
    internal fun shown(): Rect? {
        val base = target ?: last ?: return null
        return trail(base)
    }

    private fun trail(base: Rect): Rect {
        val rest = 1f - progress
        val c = carry
        return Rect(base.left + c.left * rest, base.top + c.top * rest, base.right + c.right * rest, base.bottom + c.bottom * rest)
    }

    /** Re-reads the focused element's bounds (its layer may have moved without a layout, like an entrance rising). */
    internal fun refresh() = update()

    internal fun attach(coordinates: LayoutCoordinates) {
        host = coordinates
        update()
    }

    internal fun focus(key: Any, coordinates: LayoutCoordinates, visibility: EntranceVisibility?) {
        // Where the ring is drawn right now: the old element's bounds as they are on screen this moment, plus what is left of the carry
        val from = (holderCoordinates?.let { bounds(it) } ?: last)?.let { trail(it) }
        val glide = from != null && canGlide()
        if (glide) wave?.moved(coordinates) else wave?.arrive(coordinates)
        holder = key
        holderCoordinates = coordinates
        entrance = visibility
        job?.cancel()
        val now = bounds(coordinates) ?: return
        last = now
        target = now
        if (glide && from != null) {
            carry = Rect(from.left - now.left, from.top - now.top, from.right - now.right, from.bottom - now.bottom)
            progress = 0f
            job = scope.launch {
                Animatable(0f).animateTo(1f, tween(Motion.RING, easing = Motion.Glide)) { progress = value }
            }
        } else {
            carry = Rect.Zero
            progress = 1f
        }
    }

    internal fun blur(key: Any) {
        if (holder != key) return
        holder = null
        holderCoordinates = null
        target = null
    }

    /** A disposed target must not leave its ring behind during a page or world replacement. */
    internal fun release(key: Any) {
        if (holder != key) return
        blur(key)
        last = null
        entrance = null
        job?.cancel()
    }

    internal fun moved(key: Any, coordinates: LayoutCoordinates) {
        if (holder == key) {
            holderCoordinates = coordinates
            update()
        }
    }

    private fun bounds(c: LayoutCoordinates): Rect? {
        val h = host ?: return null
        if (!h.isAttached || !c.isAttached) return null
        return h.localBoundingBoxOf(c, clipBounds = false)
    }

    /**
     * Puts the ring on the focused element where it is now; returns whether that moved it. A glide under way keeps going: its carry
     * is relative to the element, so the ring glides to where the element is in every frame (it scrolls, rises with its entrance or
     * moves with the screen's transition), not to where it was measured when the focus came.
     */
    private fun update(): Boolean {
        val now = holderCoordinates?.let { bounds(it) } ?: return false
        if (now == target) return false
        target = now
        last = now
        return true
    }
}

/** The ring of the surrounding [GlideRingHost]; null outside one (an element then draws its own ring). */
val LocalGlideRing = staticCompositionLocalOf<GlideRing?> { null }

/**
 * One focus ring for a group of elements that glides to whichever has the focus ([Motion.RING] ms with the slight
 * overshoot of [Motion.Glide]) instead of every element fading its own in and out, like the dock of the stream menu.
 * The elements mark themselves with [glideTarget] and draw no ring of their own while [LocalGlideRing] is set. The ring
 * is drawn behind the host's content, [focusScale] times as big as the element's bounds (the scale the element grows to
 * when focused), so what sits above the elements (a badge) stays above it, unless [inFront] draws it over them (a grid of
 * keys whose neighbours lie closer than the ring is wide). [scale] and [offset] are read while drawing: the ring squeezes
 * with a pressed element and nudges against the edge of the group. With reduced motion it jumps.
 */
@Composable
fun GlideRingHost(
    ring: FocusRing,
    corner: Float,
    focusScale: Float,
    modifier: Modifier = Modifier,
    inFront: Boolean = false,
    scale: () -> Float = { 1f },
    offset: () -> Offset = { Offset.Zero },
    content: @Composable () -> Unit,
) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val reduced = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val state = remember { GlideRing(scope) }
    val wave = rememberFocusWave()
    state.wave = wave
    val alpha = remember { Animatable(0f) }
    // Read in a derived state: the bounds move with every scrolled frame, whether there is a target is all the composition needs
    val placed by remember(state) { derivedStateOf { state.target != null } }
    // A new focus glides whenever the ring is visible (owner, 2026-11-30: it jumped after a tab switch, when the circles were still
    // entering, and on quick moves); the glide follows the element as it moves ([GlideRing.update])
    SideEffect { state.canGlide = { alpha.value > 0f && !reduced } }
    // An element moved by its layer (the screen's transition, an entrance rising) reports no new layout: while the ring appears,
    // and while the focused element enters, its bounds are read every frame. The first stops once the element has stood still for
    // FOLLOW_STILL_FRAMES frames, at the latest after RING_FOLLOW_MS
    LaunchedEffect(placed) {
        if (!placed) return@LaunchedEffect
        val until = System.nanoTime() + Motion.RING_FOLLOW_MS * 1_000_000L
        var still = 0
        while (System.nanoTime() < until && still < FOLLOW_STILL_FRAMES) {
            withFrameNanos { }
            still = if (state.refresh()) 0 else still + 1
        }
    }
    LaunchedEffect(placed, state.entrance) {
        if (!placed) return@LaunchedEffect
        while (state.entranceAlpha < 1f) {
            withFrameNanos { }
            state.refresh()
        }
    }
    LaunchedEffect(placed, state.entrance) {
        if (placed) {
            if (reduced || state.entranceAlpha < 1f) alpha.snapTo(1f)
            else alpha.animateTo(1f, tween(120, easing = Motion.Ease))
        } else {
            // A moment of grace: focus moving from one element to the next passes through "nothing focused" for a frame
            delay(70)
            alpha.animateTo(0f, tween(Motion.FADE, easing = Motion.Ease))
        }
    }
    val drawRing: DrawScope.() -> Unit = {
        val a = alpha.value * state.entranceAlpha
        val r = state.shown()?.grownBy(focusScale)
        if (a > 0f && r != null && r.width > 0f) {
            val o = offset()
            val s = scale()
            withTransform({
                translate(o.x, o.y)
                scale(s, s, pivot = r.center)
            }) {
                inset(r.left, r.top, size.width - r.right, size.height - r.bottom) {
                    drawFocusRing(ring, min(stagePx(corner, stage), this.size.minDimension / 2f), a, colors, stage, wave = wave)
                }
            }
        }
    }
    CompositionLocalProvider(LocalGlideRing provides state) {
        Box(
            modifier
                .modifierLocalConsumer { state.entranceBoundary = ModifierLocalEntrance.current }
                .onGloballyPositioned { state.attach(it) },
        ) {
            // The ring in a layer of its own: its drops redraw it alone, not the elements
            Box(Modifier.matchParentSize().zIndex(if (inFront) 2f else 0f).then(if (wave != null) Modifier.graphicsLayer() else Modifier).drawBehind(drawRing))
            content()
        }
    }
}

/** Frames the element the ring appeared on stands still before its bounds are no longer read every frame (the screen's transition is over). */
private const val FOLLOW_STILL_FRAMES = 4

private fun Rect.grownBy(scale: Float): Rect {
    val halfWidth = width / 2f * scale
    val halfHeight = height / 2f * scale
    return Rect(center.x - halfWidth, center.y - halfHeight, center.x + halfWidth, center.y + halfHeight)
}

/**
 * Marks an element of a [GlideRingHost]: while it is [focused] the ring glides to it. Put it before the element's
 * `focusEffects` (so its bounds are those of the layout, not of the focus scale). Does nothing outside a host.
 */
@Composable
fun Modifier.glideTarget(focused: Boolean): Modifier {
    val ring = LocalGlideRing.current ?: return this
    val key = remember { Any() }
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val entrance = remember { arrayOfNulls<EntranceVisibility>(1) }
    LaunchedEffect(focused) {
        if (focused) coordinates[0]?.let { ring.focus(key, it, entrance[0]) } else ring.blur(key)
    }
    DisposableEffect(ring) { onDispose { ring.release(key) } }
    return modifierLocalConsumer {
        entrance[0] = ModifierLocalEntrance.current
        ring.entering(key, entrance[0])
    }.onGloballyPositioned {
        coordinates[0] = it
        if (focused) ring.moved(key, it)
    }
}

// ---- Layers and screens ----

/**
 * A menu or popover growing out of its anchor ([origin], fractions of the layer): it fades in a little faster than it
 * grows from [Motion.POP_FROM_SCALE] with the overshooting spring. Reduced motion: a fade.
 */
fun popEnter(origin: TransformOrigin, reduced: Boolean): EnterTransition =
    if (reduced) fadeIn(tween(Motion.FADE, easing = Motion.Ease))
    else fadeIn(tween(Motion.CARD_FADE_IN, easing = Motion.Ease)) + scaleIn(tween(Motion.POP_IN, easing = EaseSpring), Motion.POP_FROM_SCALE, origin)

/** It shrinks back into its anchor in [Motion.EXIT] ms, faster than it came. */
fun popExit(origin: TransformOrigin, reduced: Boolean): ExitTransition =
    if (reduced) fadeOut(tween(Motion.EXIT, easing = Motion.Ease))
    else fadeOut(tween(Motion.EXIT, easing = Motion.Ease)) + scaleOut(tween(Motion.EXIT, easing = Motion.In), Motion.POP_FROM_SCALE, origin)

/** A dialog or modal in the middle of the screen: it settles in from a slight scale, a little lower than its place. */
fun dialogEnter(reduced: Boolean): EnterTransition =
    if (reduced) fadeIn(tween(Motion.FADE, easing = Motion.Ease))
    else fadeIn(tween(Motion.FADE, easing = Motion.Ease)) +
        scaleIn(tween(Motion.POP_IN, easing = EaseOut), Motion.DIALOG_FROM_SCALE) +
        slideInVertically(tween(Motion.POP_IN, easing = EaseOut)) { it / 25 }

fun dialogExit(reduced: Boolean): ExitTransition =
    if (reduced) fadeOut(tween(Motion.EXIT, easing = Motion.Ease))
    else fadeOut(tween(Motion.EXIT, easing = Motion.Ease)) +
        scaleOut(tween(Motion.EXIT, easing = Motion.In), Motion.DIALOG_FROM_SCALE) +
        slideOutVertically(tween(Motion.EXIT, easing = Motion.In)) { it / 25 }

/**
 * The side menu's box ([SideMenuStyle]) materialises from the left edge (`TopNav.swift · SideMenu.transition`, box): it grows
 * from [SideMenuStyle.FROM_SCALE] towards the edge around [origin] (the box's left middle) and comes a tenth of its width ([slide], as a share
 * of the layer it fades in, [SideMenuStyle.layer]), on the
 * geometry spring, with the fade (its sharpening from a blur is `SideMenuBox`'s); it leaves the same way back over [Motion.EXIT] (`In`).
 * Reduced motion and a TV (the reduced look: no slides) only fade.
 */
fun sideBoxEnter(reduced: Boolean, tv: Boolean, origin: TransformOrigin, slide: Float): EnterTransition =
    if (reduced || tv) fadeIn(tween(Motion.FADE, easing = Motion.Ease))
    else fadeIn(tween(Motion.FADE, easing = Motion.Ease)) +
        scaleIn(androidx.compose.animation.core.spring(Motion.GEO_DAMPING, Motion.GEO_STIFFNESS), SideMenuStyle.FROM_SCALE, origin) +
        slideInHorizontally(androidx.compose.animation.core.spring(Motion.GEO_DAMPING, Motion.GEO_STIFFNESS)) { -(it * slide).toInt() }

fun sideBoxExit(reduced: Boolean, tv: Boolean, origin: TransformOrigin, slide: Float): ExitTransition =
    if (reduced || tv) fadeOut(tween(Motion.EXIT, easing = Motion.Ease))
    else fadeOut(tween(Motion.EXIT, easing = Motion.Ease)) +
        scaleOut(tween(Motion.EXIT, easing = Motion.In), SideMenuStyle.FROM_SCALE, origin) +
        slideOutHorizontally(tween(Motion.EXIT, easing = Motion.In)) { -(it * slide).toInt() }

/**
 * One screen replaced by another (`.screen`): the new one fades in while it settles from a slight zoom, the old one
 * leaves quickly. Reduced motion: only the fades. A TV switches at once (owner, 2026-11-30): two full-screen screens fading through
 * offscreen layers while the new one is built ran its Mali GPU at 30 fps (docs/gui/PERFORMANCE.md).
 */
fun screenTransition(reduced: Boolean): ContentTransform {
    if (TvLook.on) return androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
    val enter = if (reduced) fadeIn(tween(Motion.FADE, easing = Motion.Ease))
    else fadeIn(tween(Motion.FADE, easing = Motion.Ease)) + scaleIn(tween(Motion.SCREEN_IN, easing = EaseOut), Motion.SCREEN_FROM_SCALE)
    val exit = if (reduced) fadeOut(tween(Motion.EXIT, easing = Motion.Ease))
    else fadeOut(tween(Motion.EXIT, easing = Motion.Ease)) + scaleOut(tween(Motion.EXIT, easing = Motion.In), Motion.SCREEN_FROM_SCALE)
    return enter togetherWith exit
}
