// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.binding.video.AmbientBars
import com.limelight.binding.video.AmbientGeometry
import com.limelight.binding.video.AmbientGlow
import com.limelight.binding.video.AmbientRect
import com.limelight.binding.video.AmbientSettings
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Ambient mode on DELOS for Linux (#174): Android's `AmbientRenderer` (binding/video/AmbientRenderer.kt) in the stream window's own
 * drawing, as DELOS for Apple's `MetalAmbient` lives in its renderer. The bars around a fitted picture are filled with a soft
 * background made from the same picture, with the shared maths (`AmbientGeometry`, `AmbientGlow`, `AmbientSettings`) and Android's
 * shaders in SkSL. The picture is copied from the frame being drawn ([draw]'s `drawPicture`, the renderer's own draw), so both
 * routes work: a GPU slot of the video engine on the window's GL, and the CPU's 4:2:0 planes (with no GL, the whole pass runs in
 * Skia's CPU raster). As on Android, a copy is made at most [SAMPLE_INTERVAL_MS] apart, and only of a frame not copied yet:
 * - Blur (AmbientRenderer.kt:252-260): the whole picture copied at [AmbientGeometry.blurCopySize], a Gaussian of standard deviation
 *   `blur × scale / 12` copy pixels, drawn with `saturate(1.15)` and the opacity.
 * - Glow (AmbientRenderer.kt:217-234, 262-275): the whole picture at [AmbientGeometry.glowCopySize], read back; its edge bands
 *   ([AmbientGeometry.bandProfiles]) step [AmbientGlow]; the light field at 1/4 of the screen ([GLOW], Android's glow shader) is
 *   blurred (0.35 × the blur value) and drawn with the opacity. A copy that equals the last one is no new frame: nothing moves.
 *
 * Android's two-pass blur shader (AmbientRenderer.kt:542) is Skia's Gaussian here: the same standard deviation and clamped edges;
 * Android cuts its kernel at 64 texels, which only an 8K screen's largest blur would reach.
 *
 * Everything runs on the drawing thread, as the renderer's other passes ([LaunchArrivalPass]).
 */
class AmbientPass(private val clock: () -> Long = { System.nanoTime() / 1_000_000L }, private val log: (String) -> Unit) {
    private var context: DirectContext? = null
    private var failed = false

    /** The style the pass draws now: another starts again from nothing (AmbientRenderer.setSettings). */
    private var style: AmbientSettings.Style? = null

    /** What the last good copy holds: the style it was made for (null: none yet). */
    private var copiedStyle: AmbientSettings.Style? = null
    private var copiedFrame = Long.MIN_VALUE
    private var lastCopy = 0L
    private var lastHash = 0
    private var copyWidth = 0
    private var copyHeight = 0
    private var bitmap: Bitmap? = null
    private var pixels = IntArray(0)

    private val copyTarget = Target()
    private val fieldTarget = Target()
    private val layerTarget = Target()

    /** Blur's copy of the picture. */
    private var copy: Image? = null

    /** What the bars show (the blurred copy, or Glow's blurred light field), and what it was made for (null: make it again). */
    private var layer: Image? = null
    private var layerKey: LayerKey? = null

    private var glow: AmbientGlow? = null
    private var lastStep = 0L
    private var lastFrame = 0L
    private var time = 0f
    private val colours = FloatArray(4 * 2 * MAXIMUM_SLICES)
    private val flares = FloatArray(2 * MAXIMUM_SLICES)

    private data class LayerKey(val style: AmbientSettings.Style, val blur: Int, val width: Float, val height: Float, val picture: AmbientRect)

    /**
     * Fills the bars around [picture] on a [width] × [height] [canvas] (the picture's place on the stream's screen) as [settings] ask;
     * nothing when Ambient mode is off or the picture leaves no bars (Fill, Stretch, or a picture of the screen's shape). [frame]
     * identifies the frame being drawn (a new one may be copied); [drawPicture] draws it plainly into a canvas and rectangle.
     * [context]: the window's GL, null to work in CPU memory. Black until the first copy, as Android's.
     */
    fun draw(canvas: Canvas, settings: AmbientSettings, width: Float, height: Float, picture: Rect, frame: Long, context: DirectContext?,
             drawPicture: (Canvas, Rect) -> Boolean) {
        if (!settings.enabled || failed || width < 1f || height < 1f) {
            if (!settings.enabled) release()
            return
        }
        val rect = AmbientRect(picture.left, picture.top, picture.width, picture.height)
        val bars = AmbientBars.of(rect, width, height) ?: return
        if (context !== this.context) {
            release()
            this.context = context
        }
        if (settings.style != style) {
            style = settings.style
            copiedStyle = null
            glow = null
            closeLayer()
        }
        try {
            val now = clock()
            if (copiedStyle != settings.style || frame != copiedFrame && now - lastCopy >= SAMPLE_INTERVAL_MS) {
                copy(settings, width, height, rect, bars, frame, now, drawPicture)
            }
            if (copiedStyle != settings.style) return
            val key = LayerKey(settings.style, settings.blur, width, height, rect)
            if (layer == null || key != layerKey) makeLayer(settings, width, height, rect, bars)
            layerKey = key
            composite(canvas, settings, width, height, rect, bars)
        } catch (e: RuntimeException) {
            fail(e.message ?: e.toString())
        }
    }

    /** One copy of the picture at the size the style needs (AmbientRenderer.copy and onCopy). */
    private fun copy(settings: AmbientSettings, width: Float, height: Float, picture: AmbientRect, bars: AmbientBars, frame: Long, now: Long,
                     drawPicture: (Canvas, Rect) -> Boolean) {
        val style = settings.style
        val size = when (style) {
            AmbientSettings.Style.BLUR -> AmbientGeometry.blurCopySize(blurCrop(settings, width, height, picture), width, height)
            AmbientSettings.Style.GLOW -> AmbientGeometry.glowCopySize(AmbientGlow.slices(bars.topAndBottom), bars.topAndBottom,
                picture.width, picture.height)
        }
        lastCopy = now
        copiedFrame = frame
        // The copy's surface is drawn into again: its last snapshot goes first, so Skia need not keep it apart
        if (style == AmbientSettings.Style.BLUR) {
            copy?.close()
            copy = null
            if (copiedStyle == style) copiedStyle = null
        }
        val surface = copyTarget.surface(size[0], size[1], context)
        surface.canvas.clear(Color.BLACK)
        if (!drawPicture(surface.canvas, Rect.makeWH(size[0].toFloat(), size[1].toFloat()))) return
        val w = size[0]
        val h = size[1]
        when (style) {
            AmbientSettings.Style.BLUR -> copy = surface.makeImageSnapshot()
            AmbientSettings.Style.GLOW -> {
                if (!readPixels(surface, w, h)) return
                val hash = pixels.contentHashCode()
                if (copiedStyle == style && hash == lastHash && w == copyWidth && h == copyHeight) return
                lastHash = hash
                stepGlow(bars, w, h, now)
            }
        }
        copyWidth = w
        copyHeight = h
        copiedStyle = style
        layerKey = null
    }

    /** The copy's pixels as `0xAARRGGBB`, rows from the top (AmbientGeometry.bandProfiles reads them so). */
    private fun readPixels(surface: Surface, w: Int, h: Int): Boolean {
        val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
        val target = bitmap?.takeIf { it.width == w && it.height == h } ?: Bitmap().also {
            bitmap?.close()
            check(it.allocPixels(info)) { "no ${w}x$h bitmap for Glow's copy" }
            bitmap = it
            pixels = IntArray(w * h)
        }
        if (!surface.readPixels(target, 0, 0)) return false
        val bytes = target.readPixels(info, w * 4, 0, 0) ?: return false
        // B, G, R, A in memory: little-endian, each pixel is 0xAARRGGBB
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(pixels)
        return true
    }

    /** Glow, steps 1–5 for a new frame: the bands' colours into [AmbientGlow]; its own time moves with the frames. */
    private fun stepGlow(bars: AmbientBars, w: Int, h: Int, now: Long) {
        val slices = AmbientGlow.slices(bars.topAndBottom)
        var glow = glow
        if (glow == null || glow.slices != slices) {
            glow = AmbientGlow(slices)
            this.glow = glow
            lastStep = 0
            lastFrame = 0
        }
        if (lastFrame != 0L) time += min(AmbientGlow.MAXIMUM_STEP, (now - lastFrame) / 1000f)
        lastFrame = now
        glow.step(AmbientGeometry.bandProfiles(pixels, w, h, slices, bars.topAndBottom),
            if (lastStep == 0L) 0f else (now - lastStep) / 1000f)
        lastStep = now
    }

    private fun blurCrop(settings: AmbientSettings, width: Float, height: Float, picture: AmbientRect): AmbientRect =
        AmbientGeometry.blurCrop(picture.width, picture.height, width, height,
            AmbientGlow.margin(settings.blur, AmbientGeometry.scale(width, height)))

    /** The layer the bars show, from the newest copy (AmbientRenderer.draw). */
    private fun makeLayer(settings: AmbientSettings, width: Float, height: Float, picture: AmbientRect, bars: AmbientBars) {
        closeLayer()
        val scale = AmbientGeometry.scale(width, height)
        when (settings.style) {
            AmbientSettings.Style.BLUR -> {
                val source = copy ?: return
                layer = blurred(source, settings.blur * scale / AmbientGeometry.BLUR_DIVISOR)
            }
            AmbientSettings.Style.GLOW -> {
                val glow = glow ?: return
                val fw = ceil(width / AmbientGeometry.GLOW_DIVISOR).toInt()
                val fh = ceil(height / AmbientGeometry.GLOW_DIVISOR).toInt()
                val field = fieldTarget.surface(fw, fh, context)
                drawField(field, glow, width, height, picture, bars, AmbientGlow.margin(settings.blur, scale))
                field.makeImageSnapshot().use { layer = blurred(it, AmbientGlow.SOFTNESS * settings.blur * scale / AmbientGeometry.GLOW_DIVISOR) }
            }
        }
    }

    /** [source] blurred with a Gaussian of standard deviation [sigma] pixels, clamped at its edges, at its own size. */
    private fun blurred(source: Image, sigma: Float): Image {
        val target = layerTarget.surface(source.width, source.height, context)
        val s = AmbientGeometry.blurKernel(sigma)[0]
        target.canvas.clear(Color.BLACK)
        Paint().use { paint ->
            ImageFilter.makeBlur(s, s, FilterTileMode.CLAMP, null, null).use { blur ->
                paint.imageFilter = blur
                target.canvas.drawImage(source, 0f, 0f, paint)
            }
        }
        return target.makeImageSnapshot()
    }

    /** Glow, step 6: each slice's lobe of the two edges that face bars, additive over black, at 1/4 of the screen's size. */
    private fun drawField(field: Surface, glow: AmbientGlow, width: Float, height: Float, picture: AmbientRect, bars: AmbientBars, margin: Float) {
        val effect = glowEffect ?: throw IllegalStateException("the glow shader does not compile: $effectError")
        colours.fill(0f)
        flares.fill(0f)
        for (e in 0..1) {
            val edge = glow.edges[e]
            for (i in 0 until glow.slices) {
                val o = 4 * (e * MAXIMUM_SLICES + i)
                colours[o] = edge.colour[3 * i]
                colours[o + 1] = edge.colour[3 * i + 1]
                colours[o + 2] = edge.colour[3 * i + 2]
                colours[o + 3] = edge.envelope[i]
                flares[e * MAXIMUM_SLICES + i] = edge.flare[i]
            }
        }
        RuntimeShaderBuilder(effect).use { builder ->
            builder.uniform("size", width, height)
            builder.uniform("fieldSize", field.width.toFloat(), field.height.toFloat())
            builder.uniform("viewport", picture.x, picture.y, picture.width, picture.height)
            builder.uniform("topAndBottom", if (bars.topAndBottom) 1f else 0f)
            builder.uniform("count", glow.slices)
            builder.uniform("time", time)
            builder.uniform("margin", margin)
            builder.uniform("bars", bars.first, bars.second)
            builder.uniform("seeds", AmbientGlow.SEED_FIRST, AmbientGlow.SEED_SECOND)
            builder.uniform("slices", colours)
            builder.uniform("flares", flares)
            builder.makeShader().use { shader ->
                Paint().use { paint ->
                    paint.shader = shader
                    field.canvas.drawRect(Rect.makeWH(field.width.toFloat(), field.height.toFloat()), paint)
                }
            }
        }
    }

    /** The layer drawn into each bar (AmbientRenderer.draw, its composite): Blur's colour lift and the opacity, over black. */
    private fun composite(canvas: Canvas, settings: AmbientSettings, width: Float, height: Float, picture: AmbientRect, bars: AmbientBars) {
        val layer = layer ?: return
        val effect = compositeEffect ?: throw IllegalStateException("the composite shader does not compile: $effectError")
        // The part of the layer that lies under the whole screen
        val (crop, saturation) = when (settings.style) {
            AmbientSettings.Style.BLUR -> blurCrop(settings, width, height, picture) to AmbientSettings.BLUR_SATURATION
            AmbientSettings.Style.GLOW -> AmbientRect(0f, 0f, 1f, 1f) to 1f
        }
        val sx = width / (crop.width * layer.width)
        val sy = height / (crop.height * layer.height)
        val place = Matrix33(sx, 0f, -crop.x * width / crop.width, 0f, sy, -crop.y * height / crop.height, 0f, 0f, 1f)
        layer.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, LINEAR, place).use { child ->
            RuntimeShaderBuilder(effect).use { builder ->
                builder.child("layer", child)
                builder.uniform("opacity", settings.opacity / 100f)
                builder.uniform("saturation", saturation)
                builder.makeShader().use { shader ->
                    Paint().use { paint ->
                        paint.shader = shader
                        for (bar in bars.rectangles(width, height)) {
                            val x = bar.x.roundToInt()
                            val y = bar.y.roundToInt()
                            val rw = (bar.x + bar.width).roundToInt() - x
                            val rh = (bar.y + bar.height).roundToInt() - y
                            if (rw <= 0 || rh <= 0) continue
                            canvas.drawRect(Rect.makeXYWH(x.toFloat(), y.toFloat(), rw.toFloat(), rh.toFloat()), paint)
                        }
                    }
                }
            }
        }
    }

    private fun closeLayer() {
        layer?.close()
        layer = null
        layerKey = null
    }

    /** Lets every surface and image go, on the drawing thread: the fill is off, the window's GL changed, or the video goes. */
    fun release() {
        closeLayer()
        copy?.close()
        copy = null
        for (target in listOf(copyTarget, fieldTarget, layerTarget)) target.release()
        bitmap?.close()
        bitmap = null
        copiedStyle = null
        copiedFrame = Long.MIN_VALUE
        glow = null
        context = null
    }

    private fun fail(message: String) {
        if (!failed) log("Ambient: the fill could not be drawn, the bars stay black: $message")
        failed = true
        release()
    }

    /** A surface that is made again when its size or the GL it lives in changes. */
    private class Target {
        private var surface: Surface? = null
        private var context: DirectContext? = null

        fun surface(width: Int, height: Int, context: DirectContext?): Surface {
            surface?.let { if (it.width == width && it.height == height && this.context === context) return it }
            release()
            val info = ImageInfo.makeN32Premul(width, height)
            val made = if (context != null) Surface.makeRenderTarget(context, false, info) else Surface.makeRaster(info)
            surface = made
            this.context = context
            return made
        }

        fun release() {
            surface?.close()
            surface = null
            context = null
        }
    }

    companion object {
        /**
         * The copies of the picture are at least this far apart, about 30 a second (Android's AmbientRenderer.SAMPLE_INTERVAL_MS):
         * the fill is blurred or smoothed over a few hundred milliseconds, and Glow's copy is read back from the GPU.
         */
        const val SAMPLE_INTERVAL_MS = 33L

        /** The slices of an edge the glow shader holds: the most an edge has ([AmbientGlow.SLICES_ALONG_WIDTH]). */
        private const val MAXIMUM_SLICES = AmbientGlow.SLICES_ALONG_WIDTH

        private val LINEAR = FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE)
        private var effectError: String? = null

        private fun compile(source: String): RuntimeEffect? =
            runCatching { RuntimeEffect.makeForShader(source) }.onFailure { effectError = it.message ?: it.toString() }.getOrNull()

        /**
         * Glow, step 6: Android's glow shader (AmbientRenderer.kt:564, AmbientGlow.lobe computes the same) in SkSL. Each slice of each
         * edge that faces a bar draws one soft elliptical lobe anchored at its own place on the edge; only the ±8 slices around the
         * pixel's place along the edge can reach it; each edge lights only its own half of the screen; the brightest channel m
         * becomes 1 − e^(−1.6 m) and the others follow it. SkSL indexes a uniform array only by loop counters and constants, so the
         * slices sit at a fixed stride: `slices[e × 64 + i]` holds slice i of edge e (colour in rgb, strength in a), and
         * `flares[(e × 64 + i) / 4]` its flare, four to an entry. `position` runs over the field, `p` over the screen.
         */
        private val glowEffect: RuntimeEffect? by lazy {
            compile(
                """
                uniform float2 size;
                uniform float2 fieldSize;
                uniform float4 viewport;
                uniform float topAndBottom;
                uniform int count;
                uniform float time;
                uniform float margin;
                uniform float2 bars;
                uniform float2 seeds;
                uniform float4 slices[${2 * MAXIMUM_SLICES}];
                uniform float4 flares[${2 * MAXIMUM_SLICES / 4}];
                float ambientNoise(float x, float t, float seed) {
                    return 0.5 * sin(x * 0.9 + t * 0.23 + seed) + 0.3 * sin(x * 2.3 - t * 0.41 + seed * 1.7)
                        + 0.2 * sin(x * 4.1 + t * 0.67 + seed * 2.9);
                }
                float ambientFalloff(float r) {
                    if (r <= 0.25) return 1.0 - 0.25 * r / 0.25;
                    if (r <= 0.6) return 0.75 - 0.4 * (r - 0.25) / 0.35;
                    if (r < 1.0) return 0.35 * (1.0 - (r - 0.6) / 0.4);
                    return 0.0;
                }
                half4 main(float2 position) {
                    float2 p = position / fieldSize * size;
                    bool tb = topAndBottom > 0.5;
                    float slice = (tb ? viewport.z : viewport.w) / float(count);
                    float start = tb ? viewport.x : viewport.y;
                    float along = tb ? p.x : p.y;
                    int centre = int(floor((along - start) / slice));
                    float3 light = float3(0.0);
                    bool firstHalf = (tb ? p.y : p.x) < (tb ? viewport.y + 0.5 * viewport.w : viewport.x + 0.5 * viewport.z);
                    for (int e = 0; e < 2; e++) {
                        float bar = e == 0 ? bars.x : bars.y;
                        if (bar <= 0.0 || (e == 0) != firstHalf) continue;
                        float reachBase = bar + margin;
                        float seed = e == 0 ? seeds.x : seeds.y;
                        float edgeLine = tb ? (e == 0 ? viewport.y : viewport.y + viewport.w) : (e == 0 ? viewport.x : viewport.x + viewport.z);
                        for (int i = 0; i < $MAXIMUM_SLICES; i++) {
                            if (i >= count || i > centre + 8) break;
                            if (i < centre - 8) continue;
                            float4 s = slices[e * $MAXIMUM_SLICES + i];
                            float strength = s.a;
                            if (strength < 0.01) continue;
                            float4 f = flares[(e * $MAXIMUM_SLICES + i) / 4];
                            int c = (e * $MAXIMUM_SLICES + i) - 4 * ((e * $MAXIMUM_SLICES + i) / 4);
                            float flare = c == 0 ? f.x : c == 1 ? f.y : c == 2 ? f.z : f.w;
                            float x = float(i);
                            float pulse = 1.0 + 0.05 * sin(time * 2.1 + x * 0.7);
                            float reach = reachBase * (0.45 + 1.22 * pow(strength, 0.6))
                                * (1.0 + 0.25 * ambientNoise(x * 0.21, time, seed) + 0.35 * flare) * pulse;
                            float halfWidth = slice * (1.8 + 1.4 * strength) * (1.0 + 0.25 * ambientNoise(x * 0.3, time * 0.8, seed + 5.0));
                            float intensity = min(1.0, 2.6 * (slice / halfWidth) * pow(strength, 0.6) * (1.0 + 0.3 * flare));
                            float tilt = 0.25 * ambientNoise(x * 0.25, time * 0.6, seed + 3.0);
                            float position = start + (x + 0.5) * slice;
                            float2 anchor = tb ? float2(position, edgeLine) : float2(edgeLine, position);
                            float2 d = p - anchor;
                            float co = cos(tilt);
                            float sn = sin(tilt);
                            float2 local = float2(co * d.x + sn * d.y, -sn * d.x + co * d.y);
                            float2 axes = tb ? float2(halfWidth, reach) : float2(reach, halfWidth);
                            light += s.rgb * intensity * ambientFalloff(length(local / axes));
                        }
                    }
                    float m = max(light.r, max(light.g, light.b));
                    return half4(half3(m > 0.0 ? light * ((1.0 - exp(-1.6 * m)) / m) : light), 1.0);
                }
                """.trimIndent(),
            )
        }

        /** Android's composite (AmbientRenderer.kt:616): the layer with Blur's colour lift (CSS saturate()) and the opacity, over black. */
        private val compositeEffect: RuntimeEffect? by lazy {
            compile(
                """
                uniform shader layer;
                uniform float opacity;
                uniform float saturation;
                half4 main(float2 position) {
                    float3 rgb = layer.eval(position).rgb;
                    float luma = dot(rgb, float3(0.2126, 0.7152, 0.0722));
                    rgb = clamp(mix(float3(luma), rgb, saturation), 0.0, 1.0);
                    return half4(half3(rgb * opacity), 1.0);
                }
                """.trimIndent(),
            )
        }
    }
}
