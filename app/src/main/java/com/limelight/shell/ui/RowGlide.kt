package com.limelight.shell.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.modifier.modifierLocalConsumer
import androidx.compose.runtime.mutableStateOf
import com.limelight.shell.shadowRadius
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.min

/**
 * The one focus plate of a list: its optional tint, ring and shadow glide together instead of each
 * item fading its own layers. Like [GlideRing] it is told about the focused
 * row by [rowGlideTarget] and drawn behind the host's content by [RowGlideHost]; unlike it the plate is *not* animated
 * in window space. A list that scrolls while the plate glides would leave a window-space animation behind (and restart
 * it with every scrolled frame), so the plate is drawn at the focused row's bounds in this very frame plus a carry that
 * shrinks to nothing ([RowGlideMotion]): it travels with the row it heads for and at rest sits exactly on it. Everything
 * the draw phase needs is snapshot state read there (or plain arrays changed together with one), so a glide or scroll
 * frame redraws the plate without recomposing rows. The shadow's paint and clipping path are reused.
 */
@Stable
class RowGlide internal constructor(private val scope: CoroutineScope) {
    private var host: LayoutCoordinates? = null
    private var holder: Any? = null
    private var holderCoordinates: LayoutCoordinates? = null

    /** The focused row's press: the plate squeezes with it ([RowGlideMotion.pressedScale]). Kept while the plate fades from the row. */
    private var press: PressPulse? = null

    /** Reduced motion: the ring jumps from row to row. Kept up to date by the host. */
    internal var reduced = false

    /** The ring's drops: they run on from row to row. Kept up to date by the host; null: a still ring. */
    internal var wave: FocusWave? = null

    /** The focused row's bounds in the host, pixels: left, top, right, bottom. */
    private val bounds = FloatArray(4)

    /** Whether [bounds] hold a row the ring has been on (it keeps them while it fades out, so a quick next focus glides from there). */
    private var placed = false

    /** What the ring still trails those bounds by (same order) until [progress] runs out. */
    private val carry = FloatArray(4)

    /** Bumped whenever [bounds] or [carry] change, so the draw phase redraws. */
    private var tick by mutableIntStateOf(0)

    /** The glide's linear progress, 0 when it starts and 1 once the ring has arrived. */
    private var progress by mutableFloatStateOf(1f)
    private val alpha = Animatable(0f)
    private var glideJob: Job? = null
    private var fadeJob: Job? = null

    internal var entrance by mutableStateOf<EntranceVisibility?>(null)
        private set
    internal var entranceBoundary by mutableStateOf<EntranceVisibility?>(null)
    internal val entranceAlpha: Float get() = entrance?.alphaSince(entranceBoundary) ?: 1f

    internal fun entering(key: Any, visibility: EntranceVisibility?) {
        if (holder == key) entrance = visibility
    }

    internal fun refresh() { update() }

    private val glowPainter = PlateShadow()
    private var ringStroke: Stroke? = null
    private var gapStroke: Stroke? = null

    /** The focused row's own ring and glow colour (a risky setting's [StatusColors.danger]); null: the palette's accent. */
    private var tint: Color? = null
    private var tinted: Pair<DelosColors, DelosColors>? = null

    internal fun attach(coordinates: LayoutCoordinates) {
        host = coordinates
        update()
    }

    /** The row [key], now at [coordinates], has the focus: the ring glides to it from where it is, or appears on it, and presses with [press]. */
    internal fun focus(key: Any, coordinates: LayoutCoordinates, visibility: EntranceVisibility?, press: PressPulse?, tint: Color? = null) {
        this.tint = tint
        // Where the ring is drawn right now, before anything changes
        val glide = placed && RowGlideMotion.glides(alpha.value, reduced) && entranceAlpha == 1f &&
            (visibility?.alphaSince(entranceBoundary) ?: 1f) == 1f
        val eased = Motion.Glide.transform(progress)
        val l = RowGlideMotion.edge(bounds[0], carry[0], eased)
        val t = RowGlideMotion.edge(bounds[1], carry[1], eased)
        val r = RowGlideMotion.edge(bounds[2], carry[2], eased)
        val b = RowGlideMotion.edge(bounds[3], carry[3], eased)
        holder = key
        holderCoordinates = coordinates
        this.press = press
        entrance = visibility
        fadeJob?.cancel()
        glideJob?.cancel()
        val found = update()
        if (glide && found) wave?.moved(coordinates) else wave?.arrive(coordinates)
        if (glide && found) {
            carry[0] = RowGlideMotion.carry(l, bounds[0])
            carry[1] = RowGlideMotion.carry(t, bounds[1])
            carry[2] = RowGlideMotion.carry(r, bounds[2])
            carry[3] = RowGlideMotion.carry(b, bounds[3])
            progress = 0f
            glideJob = scope.launch {
                val start = withFrameNanos { it }
                while (progress < 1f) {
                    val now = withFrameNanos { it }
                    progress = ((now - start) / 1_000_000f / Motion.ROW_FOCUS).coerceIn(0f, 1f)
                }
            }
        } else {
            carry.fill(0f)
            progress = 1f
        }
        tick++
        fadeJob = scope.launch {
            if (reduced || entranceAlpha < 1f) alpha.snapTo(1f)
            else alpha.animateTo(1f, tween(120, easing = Motion.Ease))
        }
    }

    /** The focused row moved (scrolled, resized) or was laid out again: the ring follows. */
    internal fun moved(key: Any, coordinates: LayoutCoordinates) {
        if (holder != key) return
        holderCoordinates = coordinates
        update()
    }

    /** The row [key] lost the focus; the ring waits a moment for the next row (the focus passes through "nothing") before it fades. */
    internal fun blur(key: Any) {
        if (holder != key) return
        holder = null
        holderCoordinates = null
        fadeJob?.cancel()
        fadeJob = scope.launch {
            delay(70)
            alpha.animateTo(0f, tween(Motion.FADE, easing = Motion.Ease))
        }
    }

    /** The row [key] left the composition (another tab, a list that was replaced): the ring is gone with it, like a ring a row draws itself. */
    internal fun release(key: Any) {
        if (holder != key) return
        holder = null
        holderCoordinates = null
        press = null
        entrance = null
        placed = false
        tick++
        glideJob?.cancel()
        fadeJob?.cancel()
        fadeJob = scope.launch { alpha.snapTo(0f) }
    }

    /** Re-reads the focused row's bounds in the host. Returns whether there were bounds to read. */
    private fun update(): Boolean {
        val h = host ?: return false
        val c = holderCoordinates ?: return false
        if (!h.isAttached || !c.isAttached) return false
        val origin = h.localPositionOf(c, Offset.Zero)
        val left = origin.x
        val top = origin.y
        val right = left + c.size.width
        val bottom = top + c.size.height
        placed = true
        if (left != bounds[0] || top != bounds[1] || right != bounds[2] || bottom != bounds[3]) {
            bounds[0] = left
            bounds[1] = top
            bounds[2] = right
            bounds[3] = bottom
            tick++
        }
        return true
    }

    /**
     * Draws the plate at the same moving bounds, [focusScale] times the focused row's size (squeezed with the row's press): under
     * the rows the glow and the [fill] (null when a frosted-glass plate carries it, see [RowGlideHost]), over that the [decoration]
     * and the ring ([over]).
     */
    internal fun draw(
        drawScope: DrawScope, ring: FocusRing?, corner: Float, focusScale: Float,
        colors: DelosColors, stage: StageMetrics, fill: Color?, glow: FocusGlow?,
        decoration: (DrawScope.(Float) -> Unit)?, over: Boolean,
    ) {
        // Reading the tick is what redraws the ring when the row's bounds or the carry change; reading the press, while it squeezes
        if (tick == Int.MIN_VALUE) return
        if (!placed) return
        val colors = tint?.let { t ->
            tinted?.takeIf { it.first === colors && it.second.accent == t }?.second
                ?: colors.copy(accent = t, glow = t.copy(alpha = colors.glow.alpha)).also { tinted = colors to it }
        } ?: colors
        val scale = RowGlideMotion.pressedScale(focusScale, press?.amount ?: 0f)
        val a = alpha.value * entranceAlpha
        if (a <= 0f) return
        val eased = Motion.Glide.transform(progress)
        val l = RowGlideMotion.edge(bounds[0], carry[0], eased)
        val t = RowGlideMotion.edge(bounds[1], carry[1], eased)
        val r = RowGlideMotion.edge(bounds[2], carry[2], eased)
        val b = RowGlideMotion.edge(bounds[3], carry[3], eased)
        if (r - l <= 0f || b - t <= 0f) return
        with(drawScope) {
            inset(
                RowGlideMotion.grownNear(l, r, scale), RowGlideMotion.grownNear(t, b, scale),
                size.width - RowGlideMotion.grownFar(l, r, scale), size.height - RowGlideMotion.grownFar(t, b, scale),
            ) {
                val radius = min(stagePx(corner, stage), this.size.minDimension / 2f)
                if (!over) {
                    if (glow != null) drawGlow(glow, radius, a, colors, stage, scale)
                    if (fill != null) drawRoundRect(fill.copy(alpha = fill.alpha * a), cornerRadius = CornerRadius(radius))
                    return@inset
                }
                decoration?.invoke(this, a)
                if (ring != null) {
                    val width = stagePx(ring.width, stage)
                    val gap = stagePx(ring.gap, stage)
                    val stroke = ringStroke?.takeIf { it.width == width } ?: Stroke(width).also { ringStroke = it }
                    val gapStyle = if (gap > 0f) {
                        gapStroke?.takeIf { it.width == gap } ?: Stroke(gap).also { gapStroke = it }
                    } else null
                    drawFocusRing(ring, radius, a, colors, stage, stroke, gapStyle, wave)
                }
            }
        }
    }

    /** The plate's current rectangle in the host and its visibility, for the frosted-glass plate; null while hidden. */
    internal fun plate(focusScale: Float): Pair<androidx.compose.ui.geometry.Rect, Float>? {
        if (tick == Int.MIN_VALUE) return null
        if (!placed) return null
        val scale = RowGlideMotion.pressedScale(focusScale, press?.amount ?: 0f)
        val a = alpha.value * entranceAlpha
        if (a <= 0f) return null
        val eased = Motion.Glide.transform(progress)
        val l = RowGlideMotion.edge(bounds[0], carry[0], eased)
        val t = RowGlideMotion.edge(bounds[1], carry[1], eased)
        val r = RowGlideMotion.edge(bounds[2], carry[2], eased)
        val b = RowGlideMotion.edge(bounds[3], carry[3], eased)
        if (r - l <= 0f || b - t <= 0f) return null
        val rect = androidx.compose.ui.geometry.Rect(
            RowGlideMotion.grownNear(l, r, scale), RowGlideMotion.grownNear(t, b, scale),
            RowGlideMotion.grownFar(l, r, scale), RowGlideMotion.grownFar(t, b, scale),
        )
        return rect to a
    }

    /** The existing CSS-style shadow, clipped outside the plate so its translucent tint is not darkened. */
    private fun DrawScope.drawGlow(glow: FocusGlow, radius: Float, alpha: Float, colors: DelosColors, stage: StageMetrics, focusScale: Float) {
        if (TvLook.on) return
        val k = stagePx(1f, stage) * focusScale
        val blur = shadowRadius(glow.blur * k)
        val offset = glow.offsetY * k
        val color = colors.glow.copy(alpha = colors.glow.alpha * alpha)
        val spread = (glow.spread * k).coerceAtLeast(-size.minDimension / 2f)
        val innerRadius = (radius + spread).coerceAtLeast(0f)
        glowPainter.draw(this, radius, innerRadius, spread, blur, offset, color)
    }
}

/** The focus plate of the surrounding [RowGlideHost]; null outside one (a row then draws its own focus effects). */
val LocalRowGlide = staticCompositionLocalOf<RowGlide?> { null }

/**
 * One locally styled focus plate for a list or choice grid. [fill], [ring] and [glow] may each be
 * omitted; [decoration] draws context-specific accents inside the current moving bounds, receiving
 * the plate's visibility alpha. Settings keep the accepted default tint and glow. Targets register
 * through [rowGlideTarget] or `focusEffects(glide = true)` and draw no local focus plate.
 * Give the host the viewport's size, fade and clip modifiers. [focusScale] grows its bounds around
 * the target's center. First focus and reduced motion do not glide.
 */
@Composable
internal fun RowGlideHost(
    ring: FocusRing?,
    corner: Float,
    focusScale: Float,
    modifier: Modifier = Modifier,
    fill: Color? = LocalDelosColors.current.surface2,
    glow: FocusGlow? = FocusGlow(offsetY = 20f, blur = 50f, spread = -24f),
    decoration: (DrawScope.(alpha: Float) -> Unit)? = null,
    /** The moving border the [decoration] draws itself, where there is no [ring]. */
    decorationWave: FocusWave? = null,
    content: @Composable () -> Unit,
) {
    val colors = LocalDelosColors.current
    val stage = LocalStage.current
    val reduced = LocalReducedMotion.current
    val scope = rememberCoroutineScope()
    val state = remember { RowGlide(scope) }
    val wave = if (ring != null) rememberFocusWave() else decorationWave
    state.wave = wave
    SideEffect { state.reduced = reduced }
    LaunchedEffect(state.entrance) {
        // Entrance translation changes a graphics layer, not layout. Follow the row on every frame.
        while (state.entranceAlpha < 1f) {
            withFrameNanos { }
            state.refresh()
        }
    }
    // Frosted glass under the focused row (owner, 2026-11-23): the plate's tint blurs the background behind it, like the top
    // bar, wherever the shell's background is there to blur; inside an overlay (no backdrop source) the tint is drawn as before.
    // The glass is a child placed at the plate's moving rectangle; the glow under it and the ring over it stay drawn.
    val glassy = fill != null && LocalBackdropHaze.current != null
    val radius = with(androidx.compose.ui.platform.LocalDensity.current) { corner.px.toPx() }
    CompositionLocalProvider(LocalRowGlide provides state) {
        Box(
            modifier
                .modifierLocalConsumer { state.entranceBoundary = ModifierLocalEntrance.current }
                .onGloballyPositioned { state.attach(it) }
                .drawBehind { state.draw(this, ring, corner, focusScale, colors, stage, if (glassy) null else fill, glow, decoration, over = false) },
        ) {
            if (glassy && fill != null) Box(
                Modifier.matchParentSize().layout { measurable, constraints ->
                    val plate = state.plate(focusScale)
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        if (plate != null) {
                            val (rect, alpha) = plate
                            val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(
                                rect.width.roundToInt().coerceAtLeast(1), rect.height.roundToInt().coerceAtLeast(1)))
                            placeable.placeWithLayer(rect.left.roundToInt(), rect.top.roundToInt()) { this.alpha = alpha }
                        }
                    }
                },
            ) {
                val shape = androidx.compose.foundation.shape.RoundedCornerShape(androidx.compose.foundation.shape.CornerSize(radius))
                Box(Modifier.fillMaxSize().glassHalo(shape).clip(shape).glass(GlassRole.PANEL, fill, shape))
            }
            // The ring in a layer of its own: its drops redraw it alone, not the rows
            Box(Modifier.matchParentSize().then(if (wave != null) Modifier.graphicsLayer() else Modifier).drawBehind {
                state.draw(this, ring, corner, focusScale, colors, stage, null, null, decoration, over = true)
            })
            content()
        }
    }
}

/**
 * Marks a row of a [RowGlideHost]: while it is [focused] the plate glides to it, follows it as it scrolls and squeezes with its
 * [press] (the row's [PressPulse], null for a row that has none). Put it before the row's `focusEffects` (so its bounds are those
 * of the layout, not of the focus scale or the press). Does nothing outside a host.
 */
@Composable
fun Modifier.rowGlideTarget(focused: Boolean, press: PressPulse?, tint: Color? = null): Modifier {
    val ring = LocalRowGlide.current ?: return this
    val key = remember { Any() }
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val entrance = remember { arrayOfNulls<EntranceVisibility>(1) }
    LaunchedEffect(focused, press, tint) {
        if (focused) coordinates[0]?.let { ring.focus(key, it, entrance[0], press, tint) } else ring.blur(key)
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
