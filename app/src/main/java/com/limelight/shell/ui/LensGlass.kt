package com.limelight.shell.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.unit.IntSize
import dev.chrisbanes.haze.HazeEffectDrawScope
import dev.chrisbanes.haze.HazeEffectFactory
import dev.chrisbanes.haze.HazeEffectLayoutScope
import dev.chrisbanes.haze.HazeEffectRenderer
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeSampling
import dev.chrisbanes.haze.hazeEffect
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * DELOS's own glass (docs/DESIGN_SYSTEM.md G1, "The glass is Apple's, measured"): the lens, tone and edge light measured on the owner's iPad,
 * as formulas in one AGSL pass over what Haze captured behind the glass. Where runtime shaders run ([lensGlassRuns]); elsewhere Haze's glass
 * with the nearest numbers ([glassStyle]). Lengths of the formulas are the iPad's points, [GLASS_POINT] stage px each.
 */
@Immutable
internal data class LensStyle(
    val large: Boolean, val dark: Boolean, val tint: Color, val shape: RoundedCornerShape,
    /** Pixels per point ([GLASS_POINT] stage px). */
    val unit: Float,
    val light: GlassLight,
    /** The finger on it, for glass that reacts to touch. */
    val press: GlassPress? = null,
    /** The tint is the glass's own, under its edge light (small glass over the stream's video), not a fill over it. */
    val tintUnderLight: Boolean = false,
    /** Whether it bends the picture and has its own edge light; false for a card's box, which a contour cuts ([CaretCardGlass]). */
    val edges: Boolean = true,
    /** Where it stands in its window; [lensGlass] gives it. */
    val place: GlassPlace? = null,
    /** The darkest tone it shows ([LensGlass.floor]), 0: none. */
    val floor: Float = 0f,
)

/** Stage px per point of the measured glass: the same element has its lens, blur and edge in the same share of its size as on the iPad. */
internal const val GLASS_POINT = 1.433f

/**
 * SkSL and AGSL alike; lengths in pixels. It fills whole pixels: the element's clip, which is anti-aliased, cuts the outline, once. The two steps
 * of the edge light are the share of the pixel they cover, mixed as light, so the line is as bright over two pixels as over one. Where the lens
 * squeezes several pixels of the picture into one it reads them all (up to 10, along the squeeze); elsewhere one.
 */
internal const val LENS_GLASS_SHADER = """
    uniform shader content;
    uniform float2 origin;    // the glass's corner in the captured picture, outside it where the window cuts the glass
    uniform float2 captured;  // the picture's size in whole pixels
    uniform float2 size;
    uniform float radius;
    uniform float2 lens;      // depth, pull
    uniform float oblique;    // regular glass pulls a little toward its middle too
    uniform float unit;       // pixels per point of the measured glass
    uniform float4 curve;     // luma out = c0 + c1 L + c2 L^2 + c3 L^3
    uniform float2 chroma;    // k0 + k1 L
    uniform float3 edge;      // light of the line, of the glow, their rise with the tone
    uniform float2 axis;      // toward the light
    uniform float floor_;     // the darkest tone (a light theme's texts)
    uniform float4 tint;      // straight colour, alpha
    uniform float over;       // 1: the tint lies over the edge light, 0: under it
    uniform float soft;       // half the width of a sharp picture's one-pixel softness
    uniform float4 press;     // a finger: x, y, radius, how far it is down

    // Outside the window there is no picture: its last pixel goes on
    half4 look(float2 at) { return content.eval(clamp(at, float2(.5), max(captured - .5, float2(.5)))); }
    float sd(float2 p, float r) {
        float2 q = abs(p - size * .5) - size * .5 + r;
        return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    }
    float2 normal(float2 p, float r) {
        float2 c = p - size * .5;
        float2 q = abs(c) - size * .5 + r;
        float2 n = (q.x > 0.0 && q.y > 0.0) ? normalize(q) : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
        return n * float2(c.x < 0.0 ? -1.0 : 1.0, c.y < 0.0 ? -1.0 : 1.0);
    }
    // The share of the pixel round depth s that lies between the depths a and b; h: half the pixel's width across the edge, wider on a slant
    float band(float s, float a, float b, float h) { return max(min(s + h, b) - max(s - h, a), 0.0) / (2.0 * h); }
    float pull(float d) {
        if (lens.y <= 0.0) return 0.0;
        float x = clamp(1.0 - d / lens.x, 0.0, 1.0);
        return lens.y * (1.0 - sqrt(max(1.0 - x * x, 0.0)));
    }
    half4 main(float2 at) {
        float2 p = at - origin;
        float s = -sd(p, radius);
        float2 outline = normal(p, radius);
        float h = .5 * (abs(outline.x) + abs(outline.y));
        float inside = clamp(s / (2.0 * h) + .5, 0.0, 1.0);
        if (inside <= 0.0 && s < -2.0) return half4(0.0);
        float2 n = normal(p, min(radius * 1.5, min(size.x, size.y) * .5));
        float2 dir = normalize(n + oblique * (p - size * .5) / (size * .5));
        float near = max(s - h, 0.0);
        float far = max(s + h, 0.0);
        float count = lens.y <= 0.0 || near >= lens.x ? 1.0 : clamp(ceil(abs(pull(near) - pull(far) - far + near) / 1.5), 1.0, 10.0);
        half4 c = half4(0.0);
        if (count < 1.5) {
            float2 from = p - dir * pull(max(s, 0.0)) + origin;
            c = soft <= 0.0 ? look(from) : (look(from + float2(soft, soft)) + look(from + float2(-soft, soft)) +
                look(from + float2(soft, -soft)) + look(from + float2(-soft, -soft))) * .25;
        } else {
            float2 across = float2(-n.y, n.x) * soft;
            for (int i = 0; i < 10; i++) {
                float k = float(i);
                if (k >= count) break;
                float d = mix(near, far, (k + .5) / count);
                float2 from = p + n * (s - d) - dir * pull(d) + origin;
                c += look(from + (mod(k, 2.0) < .5 ? across : -across));
            }
            c /= half(count);
        }
        float3 rgb = c.a > 0.0 ? float3(c.rgb) / float(c.a) : float3(0.0);
        float finger = press.w <= 0.0 ? 0.0 : press.w * (1.0 - smoothstep(0.0, press.z, distance(p, press.xy)));
        float l = dot(rgb, float3(.2126, .7152, .0722));
        float t = clamp(((curve.w * l + curve.z) * l + curve.y) * l + curve.x, 0.0, 1.0);
        if (floor_ > 0.0) t = min(.5 * (t + floor_ + sqrt((t - floor_) * (t - floor_) + .0036)), 1.0);
        rgb = clamp(float3(t) + (rgb - l) * (chroma.x + chroma.y * l) + .04 * finger, 0.0, 1.0);
        rgb = mix(rgb, tint.rgb, tint.a * (1.0 - over));
        float pt = max(s, 0.0) / unit;
        float ny = dot(n, axis) * dot(n, axis);
        float rise = 1.0 + edge.z * (t - .24);
        float glow = edge.y * ny * ny * ny * exp(-max(pt - 1.25, 0.0) / 1.75) * (1.0 - smoothstep(7.0, 9.0, pt));
        rgb = clamp(rgb + glow * rise, 0.0, 1.0);
        // Apple's line: half a point at full strength, half a point at .44 of it; mixed as light, so it is as bright over two pixels as over one
        float line = edge.x * ny * rise;
        float full = band(s, 0.0, .5 * unit, h) / max(inside, .05);
        float half_ = band(s, .5 * unit, unit, h) / max(inside, .05);
        if (near < unit && line > .001 && full + half_ > 0.0) {
            float3 a1 = pow(min(rgb + line, 1.0), float3(2.2));
            float3 a2 = pow(min(rgb + .44 * line, 1.0), float3(2.2));
            rgb = pow(pow(rgb, float3(2.2)) * max(1.0 - full - half_, 0.0) + a1 * full + a2 * half_, float3(1.0 / 2.2));
        }
        rgb = mix(rgb, tint.rgb, tint.a * over);
        rgb = mix(rgb, float3(1.0), .32 * finger);
        return half4(half3(rgb) * c.a, c.a);
    }
"""

/** What [LENS_GLASS_SHADER] takes. */
internal class LensUniforms(
    val origin: Offset, val captured: Size, val size: Size, val radius: Float, val depth: Float, val pull: Float, val oblique: Float, val unit: Float,
    val curve: FloatArray, val chroma: FloatArray, val edge: FloatArray, val axis: Offset, val floor: Float, val tint: Color, val over: Float,
    val soft: Float, val press: FloatArray,
)

/** The formulas, in points of the measured glass; m is the glass's shorter side. */
internal object LensGlass : HazeEffectFactory<LensStyle> {
    override fun createRenderer(): HazeEffectRenderer<LensStyle> = LensGlassRenderer()

    /** How deep from the edge the lens reaches. */
    fun depth(large: Boolean, m: Float): Float = minOf(20f, (if (large) .25f else .36f) * m)

    /** How far inward it looks at the very edge; at a distance s from it, this times 1 - sqrt(1 - (1 - s / depth)^2). */
    fun pull(large: Boolean, m: Float): Float = minOf(60f, (if (large) .5f else .65f) * m)

    /** Regular glass's blur (sigma): none up to a pill's height, then evenly more up to a panel's; clear glass has none. */
    fun sigma(m: Float): Float = 8.7f * ((m - 64f) / 96f).coerceIn(0f, 1f)

    /** The surroundings small regular glass looks at (sigma), and the side up to which it does. */
    private const val WIDE = 14f
    private const val PANEL_FROM = 126f

    /** One pass: its blur (sigma) and how it lies over the pass before. */
    class Pass(val sigma: Float, val alpha: Float = 1f, val blend: BlendMode = BlendMode.SrcOver)

    private val SHARP = listOf(Pass(0f))

    /**
     * Clear and large regular glass are one pass. Small regular glass holds back what stands out against its surroundings: in a dark theme what
     * is brighter keeps 43 % of its contrast to them, in a light one what is darker 32 %. So: the surroundings, the picture over them, and the
     * picture itself where it is on the quiet side.
     */
    fun passes(large: Boolean, dark: Boolean, m: Float): List<Pass> {
        if (!large) return SHARP
        if (m >= PANEL_FROM) return listOf(Pass(sigma(m)))
        val least = if (dark) .43f else .32f
        val near = least + (1f - least) * ((m - 64f) / (PANEL_FROM - 64f)).coerceIn(0f, 1f)
        return listOf(Pass(WIDE), Pass(sigma(m), alpha = near), Pass(sigma(m), blend = if (dark) BlendMode.Darken else BlendMode.Lighten))
    }

    // The tone: the luma it gives, a cubic of the luma behind it (c0 to c3). Clear glass has one in both themes; regular glass one a theme,
    // between that of a pill (64) and of a panel (126 and more)
    private val CLEAR = floatArrayOf(.125f, .961f, -.0169f, .0117f)
    private val DARK_SMALL = floatArrayOf(.1264f, .9907f, -.3826f, -.0091f)
    private val DARK_LARGE = floatArrayOf(.1207f, .8873f, -.2727f, -.1647f)
    private val LIGHT_SMALL = floatArrayOf(.3998f, .638f, -.0581f, .0129f)
    private val LIGHT_LARGE = floatArrayOf(.408f, .6323f, .1408f, -.1844f)

    fun curve(large: Boolean, dark: Boolean, m: Float): FloatArray {
        if (!large) return CLEAR
        val k = ((m - 64f) / (PANEL_FROM - 64f)).coerceIn(0f, 1f)
        val from = if (dark) DARK_SMALL else LIGHT_SMALL; val to = if (dark) DARK_LARGE else LIGHT_LARGE
        return FloatArray(4) { from[it] + (to[it] - from[it]) * k }
    }

    fun chroma(large: Boolean, dark: Boolean): FloatArray = when {
        !large -> floatArrayOf(1.052f, .014f)
        dark -> floatArrayOf(1.301f, -.58f)
        else -> floatArrayOf(1.206f, -.06f)
    }

    /** What clear glass shows of a flat ground of color [behind], before its tint. */
    fun clear(behind: Color): Color {
        val l = .2126f * behind.red + .7152f * behind.green + .0722f * behind.blue
        val more = tone(large = false, dark = true, m = 40f, behind = l, floor = 0f) - l
        return Color((behind.red + more).coerceIn(0f, 1f), (behind.green + more).coerceIn(0f, 1f), (behind.blue + more).coerceIn(0f, 1f))
    }

    /** The luma the glass shows of a flat ground of luma [behind] before its tint, as the shader draws it (0 to 1, as screen values). */
    fun tone(large: Boolean, dark: Boolean, m: Float, behind: Float, floor: Float): Float {
        val c = curve(large, dark, m)
        val t = (((c[3] * behind + c[2]) * behind + c[1]) * behind + c[0]).coerceIn(0f, 1f)
        return if (floor <= 0f) t else (.5f * (t + floor + sqrt((t - floor) * (t - floor) + .0036f))).coerceAtMost(1f)
    }

    /**
     * The darkest tone of a light theme's regular glass under [tint] on which [text], the palette's second text, still reads
     * ([Legibility.MIN_CONTRAST]): the measured glass alone left it at 3.2 : 1 over a dark picture. 0 where that glass is light enough by itself.
     */
    fun floor(tint: Color, text: Color): Float {
        fun reads(tone: Float) = Legibility.contrast(text.luminance(), tint.compositeOver(Color(tone, tone, tone)).luminance()) >= Legibility.MIN_CONTRAST + .02f
        if (reads(LIGHT_LARGE[0])) return 0f
        var low = LIGHT_LARGE[0]; var high = 1f
        repeat(10) { val mid = (low + high) / 2f; if (reads(mid)) high = mid else low = mid }
        return high
    }

    /** The edge light added over a dark ground: the line's, the glow's inside it, and how both rise with the tone. */
    fun edge(large: Boolean): FloatArray = if (large) floatArrayOf(.19f, .053f, 0f) else floatArrayOf(.37f, .094f, 1.22f)
}

private class LensGlassRenderer : HazeEffectRenderer<LensStyle> {
    private var context: GraphicsContext? = null
    private val layers = ArrayList<GraphicsLayer>()
    private var joined: GraphicsLayer? = null
    private var key: Any? = null

    /**
     * Haze captures only what the window shows of the glass: the layer starts at the window's edge where that cuts the glass, and [modifierBounds]
     * then starts outside it. This scope still starts at the glass, so the finished layer is moved back by as much.
     */
    override fun HazeEffectDrawScope.draw(style: LensStyle) {
        val graphics = currentValueOf(LocalGraphicsContext)
        context = graphics
        val seen = style.place?.window() ?: size.toRect()
        val captured = Size(minOf(size.width, seen.right) + modifierBounds.left, minOf(size.height, seen.bottom) + modifierBounds.top)
        val whole = IntSize(ceil(captured.width).toInt(), ceil(captured.height).toInt())
        if (whole.width <= 0 || whole.height <= 0) return
        // Read while drawing: a tilt or a finger redraws, never recomposes
        val at = style.light.position.value
        val finger = style.press?.now()
        val next = listOf(style, modifierBounds, captured, at, finger)
        if (key != next) {
            key = next
            val bounds = modifierBounds
            val m = bounds.size.minDimension / style.unit
            val passes = LensGlass.passes(style.large, style.dark, m)
            while (layers.size > passes.size) graphics.releaseGraphicsLayer(layers.removeAt(layers.lastIndex))
            while (layers.size < passes.size) layers += graphics.createGraphicsLayer()
            passes.forEachIndexed { i, pass ->
                layers[i].renderEffect = lensGlassEffect(uniforms(style, bounds, captured, m, pass, at, finger), pass.sigma * style.unit)
                layers[i].alpha = pass.alpha
                layers[i].blendMode = pass.blend
            }
        }
        for (layer in layers) {
            layer.record(size = whole) {
                // Cut between two pixels, the last one is half empty and the blur would spread that: the picture moved by one lies under it
                if (whole.width > captured.width && seen.right < size.width || whole.height > captured.height && seen.bottom < size.height)
                    this@draw.translate(1f, 1f) { this@draw.drawInput() }
                this@draw.drawInput()
            }
            if (!lensGlassJoins || layers.size == 1) translate(-modifierBounds.left, -modifierBounds.top) { drawLayer(layer) }
        }
        if (!lensGlassJoins || layers.size == 1) return
        val join = joined ?: graphics.createGraphicsLayer().also {
            it.compositingStrategy = androidx.compose.ui.graphics.layer.CompositingStrategy.Offscreen
            joined = it
        }
        join.record(size = whole) { for (layer in layers) drawLayer(layer) }
        translate(-modifierBounds.left, -modifierBounds.top) { drawLayer(join) }
    }

    private fun HazeEffectDrawScope.uniforms(style: LensStyle, bounds: Rect, captured: Size, m: Float, pass: LensGlass.Pass, at: Offset, finger: GlassPress.Now?): LensUniforms {
        val far = at.getDistance()
        return LensUniforms(
            origin = bounds.topLeft, captured = Size(floor(captured.width), floor(captured.height)), size = bounds.size, radius = style.shape.topStart.toPx(bounds.size, this).coerceAtMost(bounds.size.minDimension / 2f),
            depth = LensGlass.depth(style.large, m) * style.unit,
            pull = if (style.edges) LensGlass.pull(style.large, m) * style.unit * (1f + .08f * (finger?.down ?: 0f)) else 0f,
            oblique = if (style.large) .85f else 0f, unit = style.unit,
            curve = LensGlass.curve(style.large, style.dark, m), chroma = LensGlass.chroma(style.large, style.dark),
            edge = if (style.edges) LensGlass.edge(style.large) else FloatArray(3),
            axis = if (far > 0f) at / far else Offset(0f, -1f), floor = style.floor,
            tint = style.tint, over = if (style.tintUnderLight) 0f else 1f, soft = if (pass.sigma < .3f) .25f * style.unit else 0f,
            press = if (finger == null) FloatArray(4) else floatArrayOf(finger.at.x, finger.at.y, .7f * bounds.size.minDimension, finger.down),
        )
    }

    override fun HazeEffectLayoutScope.calculateLayerBounds(style: LensStyle): Rect = modifierBounds

    override fun dispose() {
        for (layer in layers) context?.releaseGraphicsLayer(layer)
        layers.clear()
        joined?.let { context?.releaseGraphicsLayer(it) }
        joined = null
        key = null
    }
}

/** Where a glass stands in its window, asked while drawing: a moving or scaled glass has no value of its own to keep. */
internal class GlassPlace {
    var coordinates: LayoutCoordinates? = null

    /** The window's bounds as the glass sees them, in its own pixels; null before it is placed. */
    fun window(): Rect? = coordinates?.takeIf { it.isAttached }?.let { it.localBoundingBoxOf(it.findRootCoordinates(), clipBounds = false) }
}

/** A finger on glass that reacts to touch: the glass lights up round it and bends a little more, and lets go softly. Never consumes the touch. */
internal class GlassPress {
    private val down = Animatable(0f)
    private val at = mutableStateOf(Offset.Zero)

    data class Now(val at: Offset, val down: Float)

    /** Null while no finger shows, read while drawing. */
    fun now(): Now? = down.value.takeIf { it > .002f }?.let { Now(at.value, it.coerceAtMost(1f)) }

    suspend fun touch(where: Offset) { at.value = where; down.animateTo(1f, spring(stiffness = Spring.StiffnessMedium)) }
    fun move(where: Offset) { at.value = where }
    suspend fun release() { down.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
}

/** [LensGlass] of [style] over [input]: put it inside the element's clip, which cuts its outline. */
@Composable
internal fun Modifier.lensGlass(style: LensStyle, input: HazeInput): Modifier {
    val place = remember { GlassPlace() }
    val glass = onPlaced { place.coordinates = it }
        .hazeEffect(factory = LensGlass, input = input, style = remember(style) { style.copy(place = place) }, sampling = HazeSampling.FullResolution, expandLayerBounds = false)
    val press = style.press ?: return glass
    val scope = rememberCoroutineScope()
    return glass.pointerInput(press) {
        awaitEachGesture {
            val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            scope.launch { press.touch(first.position) }
            do {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == first.id }
                if (change != null) press.move(change.position)
            } while (change != null && change.pressed)
            scope.launch { press.release() }
        }
    }
}

/** The [GlassPress] of an element, or null for glass that does not react ([GlassRole.pressable]). */
@Composable
internal fun rememberGlassPress(role: GlassRole): GlassPress? = remember(role) { if (role.pressable) GlassPress() else null }
