package com.limelight.shell.ui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Edge dissolve (owner, 2026-12-15; prototype `build/edge-blur-proto`, variant F1 "ideal"): an edge of an element inside the screen (a
 * row, list, panel, card, menu or box) that fades because content goes on behind it ([fadeMask], [fadeEdges], [edgeFade]) also blurs
 * that content, the blur growing pixel by pixel from nothing where the fade starts to [LocalEdgeBlur] stage px (Gaussian σ; Settings →
 * Appearance → Edge blur) where it ends. Inside elements yes, whole-screen scroll no: a fade of the whole screen or content area (the
 * game overview's page, a centred content column) and a picture fading into the page pass `dissolve = false`.
 * Only the fade strip is blurred: the row's own pixels, never the rest of the row and never what lies behind it.
 *
 * How it is drawn ([DissolveBackend]):
 * - [DissolveBackend.SHADER] (Android 13+, DELOS for Linux): one layer the size of the strip (plus the kernel's reach) whose RenderEffect
 *   is [SHADER] twice, across and then along the strip: a Gaussian whose σ is computed for every pixel. Two passes of at most 2 · [TAPS] + 1
 *   samples a pixel over the strip alone, nothing else of the row.
 * - [DissolveBackend.BANDS] (Android 12, no RuntimeShader): as the prototype's CSS does it, [BANDS] layers over the strip, each a fixed
 *   RenderEffect blur (σ · 1/4 … 4/4) cut by a gradient that rises across its quarter of the fade and stays to the edge.
 * - [DissolveBackend.NONE] (below Android 12, no RenderEffect): today's plain fade.
 *
 * Plain fade as well with Edge blur Off, on a TV, in Battery Saver and with reduced motion. A resting row is not blurred again: the strip
 * layer is recorded only when the row draws (scroll, motion), its effect object is reused while the strip's geometry stays.
 */
object EdgeDissolve {
    /** Android 12's stacked layers per edge (the prototype's "ideal" F1: σ / 4, σ / 2, 3σ / 4, σ). */
    const val BANDS = 4

    /** The kernel's reach: 3 σ on each side. */
    const val REACH = 3f

    /** The shader's most taps on each side of a pixel (the loop bound in [SHADER]). */
    const val TAPS = 24

    /**
     * One pass of the variable Gaussian (AGSL on Android, SkSL on Linux) along [dir], σ grown from 0 at [inner] to [sigma] at [outer]
     * (layer px along x, or along y when [axis] is 1): every pixel out to 3σ on each side counts, so no detail falls between taps and
     * nothing bands. One tap takes two pixels: it lies between them where the system's linear filter weighs them as the Gaussian does, so
     * [TAPS] reach σ 16 px (Strong at 1080p) with half the samples of one a pixel. Only past that do the pixels spread evenly over the reach.
     * Taps past 3σ are skipped. Fewer, spread taps are no way to save more: with 16, one-pixel stripes came through whole at some columns.
     */
    const val SHADER = """
        uniform shader content;
        uniform float2 dir;
        uniform float axis;
        uniform float inner;
        uniform float outer;
        uniform float sigma;
        half4 main(float2 p) {
            float c = axis < 0.5 ? p.x : p.y;
            float s = sigma * clamp((c - inner) / (outer - inner), 0.0, 1.0);
            if (s < 0.25) { return content.eval(p); }
            float gap = max(1.0, 1.5 * s / $TAPS.0);
            float n = ceil(1.5 * s / gap);
            float k = -0.5 / (s * s);
            float4 sum = float4(content.eval(p));
            float total = 1.0;
            for (int i = 1; i <= $TAPS; i++) {
                if (float(i) <= n) {
                    float x2 = 2.0 * float(i) * gap;
                    float x1 = x2 - gap;
                    float a = exp(k * x1 * x1);
                    float b = exp(k * x2 * x2);
                    float w = a + b;
                    float2 o = dir * ((x1 * a + x2 * b) / w);
                    sum += w * (float4(content.eval(p + o)) + float4(content.eval(p - o)));
                    total += 2.0 * w;
                }
            }
            return half4(sum / total);
        }
    """

    /** Debug builds (Settings → About → Edge blur cost): the cost line at the top of the screen. */
    var costLine by mutableStateOf(false)
}

/**
 * The edge blur of this composition, stage px at the fade's outer end (0: the plain fade): Settings → Appearance → Edge blur
 * ([com.limelight.shell.settings.EdgeBlur]), provided with the appearance at each root (ShellHost, the stream menu, the statistics).
 */
val LocalEdgeBlur = staticCompositionLocalOf { com.limelight.shell.settings.EdgeBlur.SOFT.sigma }

/** How this device draws the dissolve. */
enum class DissolveBackend { SHADER, BANDS, NONE }

/**
 * Where an edge fade is transparent and opaque.
 * - [Fixed] ([fadeMask]): stage px from each edge, transparent up to the clear distance, opaque from the solid one, each edge shown
 *   [startShow] / [endShow] (0..1, read while drawing; [edgeShows]): its zones and its blur both scale with it, so an edge comes and goes in step with the scroll.
 * - [Live] ([fadeEdges]): each edge fades over [start] / [end] stage px; [startPx] / [endPx] get that length in raw px while drawing
 *   and return how much of it shows (what is hidden behind the edge); the blur scales with the part shown.
 */
/** An edge shown whole ([FadeSpec.Fixed]'s default). */
val ShowWhole: () -> Float = { 1f }

sealed interface FadeSpec {
    data class Fixed(
        val startClear: Float, val startSolid: Float, val endSolid: Float, val endClear: Float, val startShow: () -> Float = ShowWhole, val endShow: () -> Float = ShowWhole,
    ) : FadeSpec

    class Live(val start: Float, val end: Float, val startPx: (Float) -> Float, val endPx: (Float) -> Float) : FadeSpec
}

/**
 * The edge fade of [spec] along one axis ([vertical]), dissolving ([EdgeDissolve]) unless [dissolve] is false (inside elements yes, whole-screen scroll no:
 * a whole-screen scroll or a picture fading into the page pass false). Draws a DstIn mask: the element (or the layer the caller gives it) must composite
 * offscreen, as [fadeMask] and [fadeEdges] do with their own layer.
 */
fun Modifier.edgeFade(stage: StageMetrics, vertical: Boolean, spec: FadeSpec, dissolve: Boolean = true): Modifier =
    this then EdgeFadeElement(stage, vertical, spec, dissolve)

/**
 * How much of each scroll edge's fade shows (docs/DESIGN_SYSTEM.md, Patterns, "Edge dissolve"): linked to the scroll distance left to that
 * end ([EdgeFadeShow.strength]), so the fade and its blur thin out as the row glides into its end and come back as it leaves it, in step
 * with the motion; 0 at that end (an item resting at the very start or end is never dimmed) and 0 at both ends of a row that does not
 * scroll. Pass [start] / [end] as [fadeMask]'s `startShow` / `endShow` (read while drawing: a scroll redraws the fade, it never recomposes).
 */
@Stable
class EdgeShows internal constructor(private val startState: State<Float>, private val endState: State<Float>) {
    val start: () -> Float = { startState.value }
    val end: () -> Float = { endState.value }
}

/** [EdgeShows] of a row or list scrolled by this [ScrollState], over [zone] stage px (at most what the row can scroll at all). */
@Composable
fun ScrollState.edgeShows(zone: Float = EdgeFadeShow.ZONE): EdgeShows {
    val zonePx = zone * stageUnit()
    // A row that scrolls less than the zone reaches its full fade at its far end all the same
    fun zoneNow() = if (maxValue in 1 until Int.MAX_VALUE) min(zonePx, maxValue.toFloat()) else zonePx
    fun endLeft() = if (maxValue == Int.MAX_VALUE) 0f else (maxValue - value).toFloat()
    return EdgeShows(rememberEdgeShow { EdgeFadeShow.strength(value.toFloat(), zoneNow()) }, rememberEdgeShow { EdgeFadeShow.strength(endLeft(), zoneNow()) })
}

/** [EdgeShows] of a lazy row or list ([state]), over [zone] stage px; an end that is not laid out yet is far away (whole). */
@Composable
fun LazyListState.edgeShows(zone: Float = EdgeFadeShow.ZONE): EdgeShows {
    val zonePx = zone * stageUnit()
    return EdgeShows(
        rememberEdgeShow { EdgeFadeShow.strength(roomBack() ?: Float.MAX_VALUE, zonePx) },
        rememberEdgeShow { EdgeFadeShow.strength(roomForward() ?: Float.MAX_VALUE, zonePx) },
    )
}

/** [EdgeShows] of what a page scrolls by its own count: raw px [back] to its start and [forward] to its end, over [zone] stage px. */
@Composable
fun edgeShows(back: () -> Float, forward: () -> Float, zone: Float = EdgeFadeShow.ZONE): EdgeShows {
    val zonePx = zone * stageUnit()
    return EdgeShows(rememberEdgeShow { EdgeFadeShow.strength(back(), zonePx) }, rememberEdgeShow { EdgeFadeShow.strength(forward(), zonePx) })
}

/**
 * One edge's strength following [target] (read from the scroll state): frame by frame while the scroll moves, so it is in step with the
 * glide; a jump ([EdgeFadeShow.jumps]: a programmatic jump, a wrap round the row) eases there over [EdgeFadeShow.JUMP_SPEC] instead,
 * unless motion is reduced.
 */
@Composable
private fun rememberEdgeShow(target: () -> Float): State<Float> {
    val reduced = LocalReducedMotion.current
    val target by rememberUpdatedState(target)
    val show = remember { Animatable(target()) }
    LaunchedEffect(reduced) {
        snapshotFlow { target() }.collect { to ->
            if (!reduced && (show.isRunning || EdgeFadeShow.jumps(show.value, to))) launch { show.animateTo(to, EdgeFadeShow.JUMP_SPEC) }
            else show.snapTo(to)
        }
    }
    return show.asState()
}

/** How an edge fade comes and goes ([edgeShows]). */
object EdgeFadeShow {
    /** The scroll distance (stage px) over which an edge's fade thins out towards its end: about one cover of the home row. */
    const val ZONE = 300f

    /** A change of strength this large between two frames is a jump, not a glide. */
    const val JUMP = .34f

    /** A jump's ease: [Motion.FADE] on [Motion.Ease]. */
    val JUMP_SPEC: AnimationSpec<Float> = tween(Motion.FADE, easing = Motion.Ease)

    /** The strength of an edge with [distance] px of scroll left to its end over a zone of [zone] px: 0 at the end, 1 a zone away, eased. */
    fun strength(distance: Float, zone: Float): Float = when {
        distance <= 0f -> 0f
        zone <= 0f || distance >= zone -> 1f
        else -> Motion.Ease.transform(distance / zone)
    }

    /** Whether going from strength [from] to [to] in one frame is a jump ([JUMP]). */
    fun jumps(from: Float, to: Float): Boolean = abs(to - from) > JUMP
}

/** The fade's zones in raw px from each edge. */
internal data class FadeZones(val startClear: Float, val startSolid: Float, val endSolid: Float, val endClear: Float)

/**
 * One layer of a dissolving edge along the fade's axis, raw px from the element's start: the layer covers [layerFrom] to [layerTo]
 * (the zone and the kernel's reach inwards), its output is drawn from [drawFrom] to [drawTo] (the zone, never the reach), and in the
 * layer's own coordinates the effect starts at [inner] (σ 0, or a band's transparent end) and is whole at [outer].
 */
internal data class DissolveStrip(val layerFrom: Int, val layerTo: Int, val drawFrom: Float, val drawTo: Float, val inner: Float, val outer: Float)

/**
 * The layer of one edge ([start] or end) of an element [length] px long whose effect runs from [rampFrom] px from that edge (σ 0, or a
 * band's transparent end) to [rampTo] (whole), drawn from [clear] to [rampFrom] px from the edge, with [reach] px of content inwards for
 * the kernel. Null when there is less than a pixel to dissolve.
 */
internal fun dissolveStrip(start: Boolean, rampFrom: Float, rampTo: Float, clear: Float, length: Float, reach: Float): DissolveStrip? {
    if (rampFrom - clear < 1f || length < 1f) return null
    val end = ceil(length).toInt()
    return if (start) {
        DissolveStrip(0, min(end, ceil(rampFrom + reach).toInt()), clear, rampFrom, rampFrom, rampTo)
    } else {
        val from = max(0, floor(length - rampFrom - reach).toInt())
        DissolveStrip(from, end, length - rampFrom, length - clear, length - rampFrom - from, length - rampTo - from)
    }
}

/**
 * The fade's zones as the dissolve uses them: each edge's opaque end at most half of [length] (the two never overlap), its clear end
 * inside that.
 */
internal fun dissolveZones(z: FadeZones, length: Float): FadeZones {
    val half = length / 2f
    val ss = min(z.startSolid, half).coerceAtLeast(0f)
    val es = min(z.endSolid, half).coerceAtLeast(0f)
    return FadeZones(z.startClear.coerceIn(0f, ss), ss, es, z.endClear.coerceIn(0f, es))
}

/** Where a fade's mask is not opaque, whole px along the fade's axis: up to [startTo] and from [endFrom]. */
internal data class MaskParts(val startTo: Float, val endFrom: Float)

/**
 * The two ends of an element [length] px long that the mask of [z] changes: between them it is opaque and leaves every pixel as it is, so
 * it is drawn over the ends alone, not over a whole list. Null where the two meet: one mask over all of it (two would fade the shared part twice).
 */
internal fun maskParts(z: FadeZones, length: Float): MaskParts? {
    val startTo = ceil(z.startSolid.coerceIn(0f, length))
    val endFrom = floor(length - z.endSolid.coerceIn(0f, length))
    return if (startTo > endFrom) null else MaskParts(startTo, endFrom)
}

/** The debug cost line (Settings → About → Edge blur cost): strips recorded and their pixels, counted while drawing. */
internal object EdgeDissolveStats {
    var records = 0
    var pixels = 0L
    var reason: String? = null

    fun take(): String {
        val line = "Edge dissolve · ${reason ?: dissolveBackend.name} · $records strip records/s · ${"%.2f".format(pixels / 1e6)} Mpx/s" // l10n-ignore: debug builds only
        records = 0
        pixels = 0L
        return line
    }
}

/** The debug cost line at the top of the screen (debug builds, Settings → About → Edge blur cost). */
@Composable
fun EdgeDissolveCostOverlay() {
    if (!EdgeDissolve.costLine) return
    var line by remember { mutableStateOf("Edge dissolve …") } // l10n-ignore: debug builds only
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            line = EdgeDissolveStats.take()
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        BasicText(line, Modifier.padding(top = 4.dp).background(Color(0xCC000000)).padding(horizontal = 8.dp, vertical = 3.dp),
            style = TextStyle(color = Color.White, fontSize = 12.sp, fontFamily = FontFamily.Monospace))
    }
}

private class EdgeFadeElement(val stage: StageMetrics, val vertical: Boolean, val spec: FadeSpec, val dissolve: Boolean) :
    ModifierNodeElement<EdgeFadeNode>() {
    override fun create() = EdgeFadeNode(stage, vertical, spec, dissolve)

    override fun update(node: EdgeFadeNode) {
        node.stage = stage
        node.vertical = vertical
        node.spec = spec
        node.dissolve = dissolve
        node.invalidateDraw()
    }

    override fun equals(other: Any?): Boolean =
        other is EdgeFadeElement && other.stage == stage && other.vertical == vertical && other.spec == spec && other.dissolve == dissolve

    override fun hashCode(): Int = ((stage.hashCode() * 31 + vertical.hashCode()) * 31 + spec.hashCode()) * 31 + dissolve.hashCode()

    override fun InspectorInfo.inspectableProperties() {
        name = "edgeFade"
        properties["vertical"] = vertical
        properties["spec"] = spec
        properties["dissolve"] = dissolve
    }
}

/** A strip's layer and the inputs of the effect it last got: the effect is kept while they stay the same (no new RenderEffect per frame). */
private class StripLayer(val layer: GraphicsLayer) {
    var vertical = false
    var inner = Float.NaN
    var outer = Float.NaN
    var sigma = Float.NaN
}

private class EdgeFadeNode(var stage: StageMetrics, var vertical: Boolean, var spec: FadeSpec, var dissolve: Boolean) :
    Modifier.Node(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    /** Start edge 0 until [EdgeDissolve.BANDS], end edge after (the shader uses the first of each). */
    private val strips = arrayOfNulls<StripLayer>(2 * EdgeDissolve.BANDS)

    override fun onDetach() {
        val context = requireGraphicsContext()
        for (i in strips.indices) {
            strips[i]?.let { context.releaseGraphicsLayer(it.layer) }
            strips[i] = null
        }
    }

    override fun ContentDrawScope.draw() {
        val length = if (vertical) size.height else size.width
        val live = spec as? FadeSpec.Live
        // How far each edge is shown (0..1): its blur scales with it as its zones do, so the dissolve never outlasts the fade and jumps off
        var startShow = 1f
        var endShow = 1f
        val zones = when (val s = spec) {
            is FadeSpec.Fixed -> {
                startShow = s.startShow().coerceIn(0f, 1f)
                endShow = s.endShow().coerceIn(0f, 1f)
                FadeZones(stagePx(s.startClear, stage) * startShow, stagePx(s.startSolid, stage) * startShow,
                    stagePx(s.endSolid, stage) * endShow, stagePx(s.endClear, stage) * endShow)
            }
            is FadeSpec.Live -> {
                val fullStart = stagePx(s.start, stage)
                val fullEnd = stagePx(s.end, stage)
                val shownStart = s.startPx(fullStart).coerceIn(0f, fullStart)
                val shownEnd = s.endPx(fullEnd).coerceIn(0f, fullEnd)
                startShow = if (fullStart > 0f) shownStart / fullStart else 0f
                endShow = if (fullEnd > 0f) shownEnd / fullEnd else 0f
                FadeZones(0f, shownStart, shownEnd, 0f)
            }
        }
        // A fade with nothing behind either edge draws nothing (the focus ring of an item resting at an end stays whole)
        if (length <= 0f || (zones.startSolid <= 0f && zones.endSolid <= 0f)) {
            drawContent()
            return
        }
        val sigma = sigma()
        if (sigma > 0f) drawDissolved(dissolveZones(zones, length), length, sigma * startShow, sigma * endShow) else drawContent()
        drawMask(zones, length, live != null)
    }

    /** σ in raw px, or 0 where the dissolve is off (and why, for the cost line). */
    private fun ContentDrawScope.sigma(): Float {
        if (!dissolve) return 0f
        val setting = currentValueOf(LocalEdgeBlur)
        val reason = when {
            dissolveBackend == DissolveBackend.NONE -> "off: no RenderEffect" // l10n-ignore: debug cost line
            setting <= 0f -> "off: setting" // l10n-ignore: debug cost line
            currentValueOf(LocalReducedMotion) -> "off: reduced motion" // l10n-ignore: debug cost line
            else -> dissolveDeviceBlock()
        }
        EdgeDissolveStats.reason = reason
        return if (reason == null) stagePx(setting, stage) else 0f
    }

    /** The dissolve of [z] with the blur [startSigma] at the start edge's outer end and [endSigma] at the end's (0: that edge stays sharp). */
    private fun ContentDrawScope.drawDissolved(z: FadeZones, length: Float, startSigma: Float, endSigma: Float) {
        val content = this
        when (dissolveBackend) {
            DissolveBackend.SHADER -> {
                val start = if (startSigma > 0f) dissolveStrip(true, z.startSolid, z.startClear, z.startClear, length, ceil(EdgeDissolve.REACH * startSigma)) else null
                val end = if (endSigma > 0f) dissolveStrip(false, z.endSolid, z.endClear, z.endClear, length, ceil(EdgeDissolve.REACH * endSigma)) else null
                if (start == null && end == null) {
                    drawContent()
                    return
                }
                // The sharp part between the strips; the strips draw their own
                along(start?.drawTo ?: 0f, end?.drawFrom ?: length) { content.drawContent() }
                start?.let { drawStrip(0, it, startSigma) { dissolveShaderEffect(vertical, it.inner, it.outer, startSigma) } }
                end?.let { drawStrip(EdgeDissolve.BANDS, it, endSigma) { dissolveShaderEffect(vertical, it.inner, it.outer, endSigma) } }
            }
            DissolveBackend.BANDS -> {
                // The sharp row under all of it, then each quarter's blur over it (σ / 4 … σ), as the prototype stacks its layers
                drawContent()
                for (k in 0 until EdgeDissolve.BANDS) {
                    fun band(solid: Float, clear: Float, start: Boolean, bandSigma: Float) = if (bandSigma <= 0f) null else dissolveStrip(start,
                        solid - (solid - clear) * k / EdgeDissolve.BANDS, solid - (solid - clear) * (k + 1) / EdgeDissolve.BANDS, clear, length,
                        ceil(EdgeDissolve.REACH * bandSigma))
                    val startBand = startSigma * (k + 1) / EdgeDissolve.BANDS
                    val endBand = endSigma * (k + 1) / EdgeDissolve.BANDS
                    band(z.startSolid, z.startClear, true, startBand)?.let { drawStrip(k, it, startBand) { dissolveBandEffect(vertical, it.inner, it.outer, startBand) } }
                    band(z.endSolid, z.endClear, false, endBand)?.let { drawStrip(EdgeDissolve.BANDS + k, it, endBand) { dissolveBandEffect(vertical, it.inner, it.outer, endBand) } }
                }
            }
            DissolveBackend.NONE -> drawContent()
        }
    }

    /** Records [strip] of the content into layer [index] with the effect [effect] makes (of blur [sigma]), and draws its output part. */
    private fun ContentDrawScope.drawStrip(index: Int, strip: DissolveStrip, sigma: Float, effect: () -> RenderEffect?) {
        val content = this
        val holder = strips[index] ?: StripLayer(requireGraphicsContext().createGraphicsLayer()).also { strips[index] = it }
        val layer = holder.layer
        val extent = strip.layerTo - strip.layerFrom
        if (extent <= 0) return
        val origin = if (vertical) IntOffset(0, strip.layerFrom) else IntOffset(strip.layerFrom, 0)
        val layerSize = if (vertical) IntSize(ceil(size.width).toInt(), extent) else IntSize(extent, ceil(size.height).toInt())
        if (layerSize.width <= 0 || layerSize.height <= 0) return
        layer.record(layerSize) { translate(-origin.x.toFloat(), -origin.y.toFloat()) { content.drawContent() } }
        layer.topLeft = origin
        if (holder.vertical != vertical || holder.inner != strip.inner || holder.outer != strip.outer || holder.sigma != sigma) {
            layer.renderEffect = effect()
            holder.vertical = vertical
            holder.inner = strip.inner
            holder.outer = strip.outer
            holder.sigma = sigma
        }
        along(strip.drawFrom, strip.drawTo) { drawLayer(layer) }
        EdgeDissolveStats.records++
        EdgeDissolveStats.pixels += layerSize.width.toLong() * layerSize.height
    }

    private inline fun DrawScope.along(from: Float, to: Float, crossinline block: DrawScope.() -> Unit) {
        if (to <= from) return
        if (vertical) clipRect(top = from, bottom = to) { block() } else clipRect(left = from, right = to) { block() }
    }

    /** Today's fade mask: [fadeMask]'s six stops, or [fadeEdges]'s four (each edge at most half the length). */
    private fun ContentDrawScope.drawMask(z: FadeZones, length: Float, live: Boolean) {
        val stops = if (live) {
            blockSafeStops(
                0f to if (z.startSolid > 0f) Color.Transparent else Color.Black, (z.startSolid / length).coerceIn(0f, .5f) to Color.Black,
                (1f - z.endSolid / length).coerceIn(.5f, 1f) to Color.Black, 1f to if (z.endSolid > 0f) Color.Transparent else Color.Black,
            )
        } else {
            fun at(px: Float) = (px / length).coerceIn(0f, 1f)
            arrayOf(
                0f to Color.Transparent, at(z.startClear) to Color.Transparent, at(z.startSolid) to Color.Black,
                (1f - at(z.endSolid)) to Color.Black, (1f - at(z.endClear)) to Color.Transparent, 1f to Color.Transparent,
            )
        }
        val brush = if (vertical) Brush.verticalGradient(*stops) else Brush.horizontalGradient(*stops)
        val parts = maskParts(z, length)
        if (parts == null) drawRect(brush, blendMode = BlendMode.DstIn) else {
            drawMaskPart(brush, 0f, parts.startTo)
            drawMaskPart(brush, parts.endFrom, length)
        }
    }

    private fun DrawScope.drawMaskPart(brush: Brush, from: Float, to: Float) {
        if (to <= from) return
        if (vertical) drawRect(brush, Offset(0f, from), Size(size.width, to - from), blendMode = BlendMode.DstIn)
        else drawRect(brush, Offset(from, 0f), Size(to - from, size.height), blendMode = BlendMode.DstIn)
    }
}
