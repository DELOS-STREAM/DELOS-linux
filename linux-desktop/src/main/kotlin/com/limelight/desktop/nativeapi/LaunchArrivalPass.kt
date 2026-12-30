// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.binding.video.LaunchArrival
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.Surface
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * The end of the launch tunnel on DELOS for Linux: Android's arrival pass over the decoder's output (`LaunchArrival` for the pose,
 * `assets/delos/arrival.frag` and `ArrivalGlPass`; Apple's `arrivalFragment`) as a Skia runtime effect over the video in the DELOS
 * window. The shell's loader drives it exactly as on Android ([setProgress] from `StreamLoader`: 0 while the tunnel still hides the
 * picture, then the opening to 1); while it runs, the picture is drawn into a surface of its own size, blurred there, and drawn
 * posed (zoom, squash, skew, wave, RGB split) into its place. Once it is ready it rests until [LaunchArrival.DRAWN_FROM], as the tunnel
 * is opaque so far (LaunchArrival.rests). It is ready once a frame went through it and complete once a frame
 * was drawn plainly at the end (Android's `DelosOutput.arrivalFramePresented`).
 *
 * The one difference: Android blurs by sampling a small mip level of the picture, magnified with a cubic B-spline; SkSL cannot choose a
 * mip level, so the picture is blurred with a Gaussian of the same variance ([blurSigma]) before the pose samples it. It has no texels to
 * show as squares.
 */
class LaunchArrivalPass(private val log: (String) -> Unit) {
    private val mutableProgress = MutableStateFlow(-1f)
    /** How far the arrival is, -1 when it does not run; the video's layer redraws when it changes. */
    val progress: StateFlow<Float> = mutableProgress
    @Volatile var ready = false
        private set
    @Volatile var complete = false
        private set
    @Volatile var error: String? = null
        private set

    private val pose = FloatArray(LaunchArrival.POSE_FLOATS)
    private var surface: Surface? = null
    private var surfaceContext: DirectContext? = null

    /** From the loader: 0 to 1, negative to stop. Ignored once the arrival completed or failed (as Android's). */
    fun setProgress(value: Float) {
        if ((complete || error != null) && value >= 0f) return
        val progress = if (value.isNaN() || value < 0f) -1f else minOf(value, 1f)
        if (progress < 0f && !complete) ready = false
        mutableProgress.value = progress
    }

    /** The loader gave up on the effect: the stream goes on without it (Android's StreamSurfaceController). */
    fun reportError(message: String) {
        log("Launch image effect unavailable: $message")
        setProgress(-1f)
    }

    /** The pass draws the next frame: between its start and its end, not while it rests, and not after a failure. */
    val active: Boolean get() = mutableProgress.value.let { it >= 0f && it < 1f && !(ready && it < LaunchArrival.DRAWN_FROM) } && error == null

    /**
     * Draws the picture posed at the current progress into [destination] on [canvas]: [drawPicture] draws it plainly into a canvas
     * and rectangle (the renderer's own draw, either route). [context]: the window's GL, null to work in CPU memory.
     */
    fun draw(canvas: Canvas, width: Int, height: Int, destination: Rect, context: DirectContext?,
             drawPicture: (Canvas, Rect) -> Boolean): Boolean {
        val effect = effect ?: return fail("the arrival shader does not compile: $effectError")
        val progress = mutableProgress.value
        LaunchArrival.writePose(progress, pose)
        val target = surface(width, height, context) ?: return fail("no ${width}x$height surface for the arrival")
        val source = target.canvas
        val sigma = blurSigma(pose[LaunchArrival.BLUR])
        if (sigma > 0f) Paint().use { paint ->
            ImageFilter.makeBlur(sigma, sigma, FilterTileMode.CLAMP, null, null).use { blur ->
                paint.imageFilter = blur
                source.saveLayer(null, paint)
            }
        }
        val drawn = try { drawPicture(source, Rect.makeWH(width.toFloat(), height.toFloat())) } finally { if (sigma > 0f) source.restore() }
        if (!drawn) return false
        target.makeImageSnapshot().use { picture ->
            picture.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, LINEAR, null).use { child ->
                RuntimeShaderBuilder(effect).use { builder ->
                    builder.child("source", child)
                    builder.uniform("sourceSize", width.toFloat(), height.toFloat())
                    builder.uniform("area", destination.left, destination.top, destination.width, destination.height)
                    builder.uniform("pose", pose[LaunchArrival.SCALE_X], pose[LaunchArrival.SCALE_Y], pose[LaunchArrival.SKEW], pose[LaunchArrival.WARP])
                    builder.uniform("chromatic", pose[LaunchArrival.CHROMATIC])
                    builder.makeShader().use { shader ->
                        Paint().use { paint ->
                            paint.shader = shader
                            canvas.drawRect(destination, paint)
                        }
                    }
                }
            }
        }
        ready = true
        return true
    }

    /** A frame was drawn plainly: at the end of the arrival that completes it, and its surface goes. */
    fun drewPlainly() {
        if (complete || mutableProgress.value < 1f || error != null) return
        ready = true
        complete = true
        release()
    }

    /** Closes the pass's surface, on the drawing thread. */
    fun release() {
        surface?.close()
        surface = null
        surfaceContext = null
    }

    private fun fail(message: String): Boolean {
        if (error == null) {
            error = message
            log("Launch image effect failed: $message")
        }
        ready = false
        mutableProgress.value = -1f
        release()
        return false
    }

    private fun surface(width: Int, height: Int, context: DirectContext?): Surface? {
        surface?.let { if (it.width == width && it.height == height && surfaceContext === context) return it }
        release()
        surface = if (context != null) Surface.makeRenderTarget(context, false, ImageInfo.makeN32Premul(width, height))
            else Surface.makeRasterN32Premul(width, height)
        surfaceContext = context
        return surface
    }

    companion object {
        private val LINEAR = FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE)
        private var effectError: String? = null

        /**
         * `arrival.frag` in SkSL: the same pose maths in the picture's own top-left coordinates (as Apple's `arrivalFragment`),
         * [area] the picture's place on the canvas; `source` is the already blurred picture, so the mip level's blur is not here.
         */
        private val effect: RuntimeEffect? by lazy {
            runCatching {
                RuntimeEffect.makeForShader(
                    """
                    uniform shader source;
                    uniform float2 sourceSize;
                    uniform float4 area;
                    uniform float4 pose;
                    uniform float chromatic;
                    float3 filtered(float2 p) {
                        p = clamp(p, 0.5 / sourceSize, 1.0 - 0.5 / sourceSize);
                        return source.eval(p * sourceSize).rgb;
                    }
                    half4 main(float2 position) {
                        float2 p = (position - area.xy) / area.zw - 0.5;
                        p.y -= p.x * pose.z;
                        p /= pose.xy;
                        p += float2(sin(p.y * 8.0) * cos(p.x * 3.0), sin(p.x * 7.0) * cos(p.y * 3.0)) * pose.w * 0.45 / sourceSize;
                        p += 0.5;
                        float3 rgb;
                        if (chromatic < 0.05) {
                            rgb = filtered(p);
                        } else {
                            float2 split = float2(1.0, 0.2) * chromatic / sourceSize;
                            rgb = float3(filtered(p - split).r, filtered(p).g, filtered(p + split).b);
                        }
                        return half4(half3(rgb), 1.0);
                    }
                    """.trimIndent(),
                )
            }.onFailure { effectError = it.message ?: it.toString() }.getOrNull()
        }

        /**
         * The Gaussian of the arrival's [blur] (source pixels), as wide as Android's (arrival.frag, filtered): it mixes the two mip levels
         * around log2(1 + blur) - 0.5, so their variances mix as well.
         */
        fun blurSigma(blur: Float): Float {
            val lod = maxOf(0f, log2(1f + maxOf(0f, blur)) - .5f)
            val level = floor(lod)
            return sqrt(levelVariance(level) * (1f - (lod - level)) + levelVariance(level + 1f) * (lod - level))
        }

        /** What mip [level] adds: its box of n = 2^level pixels, (n² - 1) / 12, and the B-spline that magnifies it, n² / 3; the picture itself nothing. */
        private fun levelVariance(level: Float): Float = if (level < 1f) 0f else 4f.pow(level).let { (it - 1f) / 12f + it / 3f }
    }
}
