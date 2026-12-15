package com.limelight.shell.ui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
 *   is [SHADER] twice, across and then along the strip: a Gaussian whose σ is computed for every pixel. Two passes of one tap per pixel over the
 *   strip alone, nothing else of the row.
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
    const val TAPS = 96

    /**
     * One pass of the variable Gaussian (AGSL on Android, SkSL on Linux) along [dir], σ grown from 0 at [inner] to [sigma] at [outer]
     * (layer px along x, or along y when [axis] is 1): one tap per pixel out to 3σ on each side, so no detail falls between taps and
     * nothing bands (Strong, 16 stage px, stays at one tap per pixel up to 2 px per stage px); only past [TAPS] pixels (σ over 32 px)
     * do the taps spread evenly over the reach. Taps past 3σ are skipped.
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
            float gap = max(1.0, 3.0 * s / 96.0);
            float n = ceil(3.0 * s / gap);
            float k = -0.5 / (s * s);
            float4 sum = float4(content.eval(p));
            float total = 1.0;
            for (int i = 1; i <= 96; i++) {
                if (float(i) <= n) {
                    float x = float(i) * gap;
                    float w = exp(k * x * x);
                    float2 o = dir * x;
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
 * - [Fixed] ([fadeMask]): stage px from each edge, transparent up to the clear distance, opaque from the solid one.
 * - [Live] ([fadeEdges]): each edge fades over [start] / [end] stage px; [startPx] / [endPx] get that length in raw px while drawing
 *   and return how much of it shows (what is hidden behind the edge).
 */
sealed interface FadeSpec {
    data class Fixed(val startClear: Float, val startSolid: Float, val endSolid: Float, val endClear: Float) : FadeSpec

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
 * How much of a scroll edge's fade shows (docs/DESIGN_SYSTEM.md, Patterns, "Unified list fades"): 1 while content continues behind that
 * edge ([more]), 0 at that end, eased by [spec], so an item resting at the very start or end is never dimmed. Multiply the edge's fade
 * lengths by it ([fadeMask]); [fadeEdges] with a scroll state does the same per pixel scrolled instead.
 */
@Composable
fun animateEdgeFade(more: Boolean, label: String, spec: AnimationSpec<Float> = EdgeFadeShow.LIST): State<Float> =
    animateFloatAsState(if (more) 1f else 0f, spec, label = label)

/** How an edge fade comes and goes ([animateEdgeFade]). */
object EdgeFadeShow {
    /** Lists, columns, rows of controls and the stream dock: [Motion.FADE] on [Motion.Ease]. */
    val LIST: AnimationSpec<Float> = tween(Motion.FADE, easing = Motion.Ease)

    /** The home cover row ([anchorRowFade]), the rows lined up like it ([LogoRow]) and the side menu: 300 ms. */
    val ROW: AnimationSpec<Float> = tween(300)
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
        val zones = when (val s = spec) {
            is FadeSpec.Fixed -> FadeZones(stagePx(s.startClear, stage), stagePx(s.startSolid, stage), stagePx(s.endSolid, stage), stagePx(s.endClear, stage))
            is FadeSpec.Live -> {
                val fullStart = stagePx(s.start, stage)
                val fullEnd = stagePx(s.end, stage)
                FadeZones(0f, s.startPx(fullStart).coerceIn(0f, fullStart), s.endPx(fullEnd).coerceIn(0f, fullEnd), 0f)
            }
        }
        // A live fade with nothing behind either edge draws nothing (the focus ring of an item resting at an end stays whole)
        if (length <= 0f || (live != null && zones.startSolid <= 0f && zones.endSolid <= 0f)) {
            drawContent()
            return
        }
        val sigma = sigma()
        if (sigma > 0f) drawDissolved(dissolveZones(zones, length), length, sigma) else drawContent()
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

    private fun ContentDrawScope.drawDissolved(z: FadeZones, length: Float, sigma: Float) {
        val content = this
        when (dissolveBackend) {
            DissolveBackend.SHADER -> {
                val reach = ceil(EdgeDissolve.REACH * sigma)
                val start = dissolveStrip(true, z.startSolid, z.startClear, z.startClear, length, reach)
                val end = dissolveStrip(false, z.endSolid, z.endClear, z.endClear, length, reach)
                if (start == null && end == null) {
                    drawContent()
                    return
                }
                // The sharp part between the strips; the strips draw their own
                along(start?.drawTo ?: 0f, end?.drawFrom ?: length) { content.drawContent() }
                start?.let { drawStrip(0, it, sigma) { dissolveShaderEffect(vertical, it.inner, it.outer, sigma) } }
                end?.let { drawStrip(EdgeDissolve.BANDS, it, sigma) { dissolveShaderEffect(vertical, it.inner, it.outer, sigma) } }
            }
            DissolveBackend.BANDS -> {
                // The sharp row under all of it, then each quarter's blur over it (σ / 4 … σ), as the prototype stacks its layers
                drawContent()
                for (k in 0 until EdgeDissolve.BANDS) {
                    val bandSigma = sigma * (k + 1) / EdgeDissolve.BANDS
                    val reach = ceil(EdgeDissolve.REACH * bandSigma)
                    fun band(solid: Float, clear: Float, start: Boolean) = dissolveStrip(start,
                        solid - (solid - clear) * k / EdgeDissolve.BANDS, solid - (solid - clear) * (k + 1) / EdgeDissolve.BANDS, clear, length, reach)
                    band(z.startSolid, z.startClear, true)?.let { drawStrip(k, it, bandSigma) { dissolveBandEffect(vertical, it.inner, it.outer, bandSigma) } }
                    band(z.endSolid, z.endClear, false)?.let { drawStrip(EdgeDissolve.BANDS + k, it, bandSigma) { dissolveBandEffect(vertical, it.inner, it.outer, bandSigma) } }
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
        drawRect(if (vertical) Brush.verticalGradient(*stops) else Brush.horizontalGradient(*stops), blendMode = BlendMode.DstIn)
    }
}
