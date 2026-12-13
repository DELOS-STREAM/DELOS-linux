package com.limelight.binding.video

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.view.PixelCopy
import android.view.Surface
import com.limelight.LimeLog
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Ambient mode on Android (#174; DELOS for Apple `MetalAmbient` and AmbientShaders.metal, the approved prototype
 * `build/ambient-proto`): the bars around the fitted stream are filled with a soft background made from the same picture.
 *
 * The decoder (MediaCodec, or the upscaler and PyroWave renderers) presents straight to the stream's SurfaceView, which has no GL
 * stage of its own to draw from. So the fill lives in its own transparent TextureView over the stream container (clear where
 * the picture shows, so the SurfaceView's picture is seen through it) and samples the picture with `PixelCopy` from the stream's
 * surface into a small bitmap, at most [SAMPLE_INTERVAL_MS] apart and one copy at a time, on this renderer's own thread:
 * - Blur: the whole picture copied at the size where its part that covers the screen and the prototype's margin
 *   ([AmbientGeometry.blurCrop]) is 1/12 of the screen; a two-pass Gaussian (standard deviation = the blur value), drawn with
 *   `saturate(1.15)` and the opacity.
 * - Glow: the whole picture at four pixels per slice along the edges that face bars; the bands' slice averages
 *   ([AmbientGeometry.bandProfiles]) are smoothed by [AmbientGlow], and a light field drawn at 1/4 of the screen's size from those
 *   values is blurred (0.35 × the blur value) and drawn with the opacity.
 * A copy that equals the last one is no new frame: nothing moves (a paused game, as Glow's time moves with new frames only).
 *
 * Remove letterboxing (#289; DELOS for Apple `MetalAmbient`): every [LetterboxDetector.SAMPLE_INTERVAL_MS] two thin copies of the
 * picture, [LetterboxDetector.SAMPLES_ACROSS] pixels across its full height and across its full width, give each row's and each
 * column's brightest luma; [LetterboxDetector] finds the bars the game draws inside its picture and [LetterboxTrim] eases the
 * cut. The fill is drawn around the picture's part that stays, over the cut part: the picture's own size and place do not change.
 *
 * Every GL and copy call runs on the renderer's thread; the setters may be called from any thread.
 */
class AmbientRenderer {
    private val thread = HandlerThread("Video - Ambient", Process.THREAD_PRIORITY_DEFAULT).apply { start() }
    private val handler = Handler(thread.looper)

    // Only touched on the renderer's thread
    private var settings = AmbientSettings()
    private var source: Surface? = null
    private var width = 0
    private var height = 0
    private var picture: AmbientRect? = null
    private var output: SurfaceTexture? = null

    // Null while there is none (no EGL work before the fill first shows)
    private var display: EGLDisplay? = null
    private var context: EGLContext? = null
    private var config: EGLConfig? = null
    private var window: EGLSurface? = null
    private var programs: Programs? = null
    private var failed = false

    private var bitmap: Bitmap? = null
    private var pixels = IntArray(0)
    private var copyWidth = 0
    private var copyHeight = 0
    private var lastHash = 0
    private var copying = false

    /** What the last good copy holds: the style it was made for (null: none yet). */
    private var copiedStyle: AmbientSettings.Style? = null
    private val copyTexture = Target()
    private val spare = Target()
    private val blurred = Target()
    private val field = Target()
    private val fieldSpare = Target()

    private var glow: AmbientGlow? = null
    private var lastStep = 0L
    private var lastFrame = 0L
    private var time = 0f
    private val sliceData = FloatArray(AmbientGeometry.sliceDataLength(AmbientGlow.SLICES_ALONG_WIDTH))

    // Remove letterboxing: the thin copies and their profiles, the detector, the cut as shown
    private var reducedMotion = false
    private var detector = LetterboxDetector()
    private val trim = LetterboxTrim()
    private var rowsBitmap: Bitmap? = null
    private var columnsBitmap: Bitmap? = null
    private var profilePixels = IntArray(0)
    private var rows = FloatArray(0)
    private var columns = FloatArray(0)
    private var lastProfiles = 0
    private var lastSample = 0L
    /** The window shows nothing (no bars to fill): it is not drawn again until there are. */
    private var blank = false

    fun setSettings(next: AmbientSettings) {
        handler.post {
            if (next == settings) return@post
            val restyled = next.style != settings.style
            settings = next
            if (restyled) {
                copiedStyle = null
                glow = null
            }
            if (!next.removeLetterbox) {
                // The picture grows back to its full size
                detector = LetterboxDetector()
                trim.move(LetterboxInset.NONE, SystemClock.uptimeMillis(), reducedMotion)
            }
            update()
        }
    }

    /** Reduced motion (Settings → Appearance): the letterbox trim jumps instead of easing. */
    fun setReducedMotion(reduced: Boolean) {
        handler.post { reducedMotion = reduced }
    }

    /** The stream's surface the picture is copied from; null while it has none. */
    fun setSource(surface: Surface?) {
        handler.post {
            source = surface
            update()
        }
    }

    /** The fill's [width] × [height] screen and the picture's rectangle on it; null while there is no picture. */
    fun setLayout(width: Int, height: Int, picture: AmbientRect?) {
        handler.post {
            if (width == this.width && height == this.height && picture == this.picture) return@post
            this.width = width
            this.height = height
            this.picture = picture
            update()
        }
    }

    /** The TextureView's surface the fill is drawn into; null when it goes away (the call returns once it is let go). */
    fun setOutput(texture: SurfaceTexture?) {
        val done = CountDownLatch(1)
        handler.post {
            if (texture !== output) {
                releaseWindow()
                output = texture
            }
            update()
            done.countDown()
        }
        if (texture == null) done.await(RELEASE_WAIT_MS, TimeUnit.MILLISECONDS)
    }

    /** Lets every GL object go and ends the thread. */
    fun release() {
        handler.post {
            releaseWindow()
            releaseContext()
            for (made in listOf(bitmap, rowsBitmap, columnsBitmap)) made?.recycle()
            bitmap = null
            rowsBitmap = null
            columnsBitmap = null
            thread.quitSafely()
        }
    }

    /**
     * The picture's part that stays after the letterbox trim as shown at [now]: where it is on the screen and which part of the
     * picture it shows; null while there is no picture.
     */
    private fun content(now: Long): Pair<AmbientRect, AmbientRect>? =
        picture?.let { AmbientGeometry.trimmed(it, trim.shown(now)) }

    /** The bars around [content] on the screen. */
    private fun bars(content: AmbientRect?): AmbientBars? = content?.let { AmbientBars.of(it, width.toFloat(), height.toFloat()) }

    /** There is something to fill now, or to look for: bars around the picture, or Remove letterboxing on. */
    private val active: Boolean get() = settings.enabled && output != null && width > 0 && height > 0 && picture != null &&
        !failed && (settings.removeLetterbox || bars(content(SystemClock.uptimeMillis())?.first) != null)

    /** After a change: a window to draw into, the copies running and the bars drawn again with what is there. */
    private fun update() {
        if (!active) return
        if (!ensureWindow()) return
        draw()
        if (!copying && !handler.hasCallbacks(tick)) schedule(0)
        if (trim.moving(SystemClock.uptimeMillis())) animateNext()
    }

    /** While the trim eases, the fill is drawn again every [ANIMATION_FRAME_MS] without waiting for a copy, to its last step. */
    private val animate: Runnable = Runnable {
        if (!settings.enabled || window == null || failed) return@Runnable
        draw()
        if (trim.moving(SystemClock.uptimeMillis())) animateNext()
    }

    private fun animateNext() {
        handler.removeCallbacks(animate)
        handler.postDelayed(animate, ANIMATION_FRAME_MS)
    }

    /** The next copy after [delay] ms; only one is ever pending, and a stopped fill copies nothing. */
    private fun schedule(delay: Long) {
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, delay)
    }

    private val tick: Runnable = Runnable { if (active && !copying) copy() }

    /**
     * One copy of the picture at the size the style needs, or a letterbox sample when one is due; the next is due
     * [SAMPLE_INTERVAL_MS] after it.
     */
    private fun copy() {
        val surface = source
        val picture = picture
        val now = SystemClock.uptimeMillis()
        if (surface == null || !surface.isValid || picture == null) {
            schedule(SAMPLE_INTERVAL_MS)
            return
        }
        if (settings.removeLetterbox && now - lastSample >= LetterboxDetector.SAMPLE_INTERVAL_MS) {
            sampleLetterbox(surface, picture, now)
            return
        }
        // The copy is sized for the cut the trim is going to, so it is not made again on every step of an easing
        val (content, shown) = AmbientGeometry.trimmed(picture, trim.target)
        val bars = bars(content)
        if (bars == null) {
            // Nothing to fill: only the letterbox samples go on
            schedule(if (settings.removeLetterbox) max(1L, lastSample + LetterboxDetector.SAMPLE_INTERVAL_MS - now) else SAMPLE_INTERVAL_MS)
            return
        }
        val size = when (settings.style) {
            AmbientSettings.Style.BLUR -> AmbientGeometry.blurCopySize(AmbientGeometry.within(shown, blurCrop(content)),
                width.toFloat(), height.toFloat())
            AmbientSettings.Style.GLOW -> AmbientGeometry.glowCopySize(AmbientGlow.slices(bars.topAndBottom), bars.topAndBottom,
                content.width, content.height).let {
                // The whole picture is copied: its kept part has four pixels per slice
                intArrayOf(max(1, (it[0] / shown.width).roundToInt()), max(1, (it[1] / shown.height).roundToInt()))
            }
        }
        val target = bitmap?.takeIf { it.width == size[0] && it.height == size[1] }
            ?: Bitmap.createBitmap(size[0], size[1], Bitmap.Config.ARGB_8888).also {
                bitmap?.recycle()
                bitmap = it
                pixels = IntArray(size[0] * size[1])
            }
        val style = settings.style
        val started = SystemClock.uptimeMillis()
        copying = true
        try {
            // Before Android 14 the request blocks this thread while the render thread copies (a few milliseconds)
            PixelCopy.request(surface, target, { result ->
                copying = false
                if (result == PixelCopy.SUCCESS && target === bitmap) onCopy(target, style)
                schedule((SAMPLE_INTERVAL_MS - (SystemClock.uptimeMillis() - started)).coerceAtLeast(1))
            }, handler)
        } catch (e: IllegalArgumentException) {
            // The surface went away between the check and the copy
            copying = false
            schedule(SAMPLE_INTERVAL_MS)
        }
    }

    /**
     * A letterbox sample: the picture into a bitmap [LetterboxDetector.SAMPLES_ACROSS] pixels wide and as tall as it is on the
     * screen (its rows), then one as wide and as many pixels tall (its columns); the profiles go to [onProfiles].
     */
    private fun sampleLetterbox(surface: Surface, picture: AmbientRect, now: Long) {
        val across = LetterboxDetector.SAMPLES_ACROSS
        val tall = picture.height.roundToInt().coerceIn(1, MAXIMUM_PROFILE)
        val wide = picture.width.roundToInt().coerceIn(1, MAXIMUM_PROFILE)
        val forRows = rowsBitmap?.takeIf { it.width == across && it.height == tall }
            ?: Bitmap.createBitmap(across, tall, Bitmap.Config.ARGB_8888).also { rowsBitmap?.recycle(); rowsBitmap = it }
        val forColumns = columnsBitmap?.takeIf { it.width == wide && it.height == across }
            ?: Bitmap.createBitmap(wide, across, Bitmap.Config.ARGB_8888).also { columnsBitmap?.recycle(); columnsBitmap = it }
        lastSample = now
        copying = true
        val done = { copied: Boolean ->
            copying = false
            if (copied && forRows === rowsBitmap && forColumns === columnsBitmap) onProfiles(forRows, forColumns)
            schedule(1)
        }
        try {
            PixelCopy.request(surface, forRows, { first ->
                if (first != PixelCopy.SUCCESS || !surface.isValid) {
                    done(false)
                    return@request
                }
                try {
                    PixelCopy.request(surface, forColumns, { second -> done(second == PixelCopy.SUCCESS) }, handler)
                } catch (e: IllegalArgumentException) {
                    done(false)
                }
            }, handler)
        } catch (e: IllegalArgumentException) {
            // The surface went away between the check and the copy
            copying = false
            schedule(SAMPLE_INTERVAL_MS)
        }
    }

    /** A letterbox sample arrived: a new frame's profiles go to the detector, and a new cut starts the trim's easing. */
    private fun onProfiles(forRows: Bitmap, forColumns: Bitmap) {
        if (!active || !settings.removeLetterbox) return
        val size = max(forRows.width * forRows.height, forColumns.width * forColumns.height)
        if (profilePixels.size < size) profilePixels = IntArray(size)
        if (rows.size != forRows.height) rows = FloatArray(forRows.height)
        if (columns.size != forColumns.width) columns = FloatArray(forColumns.width)
        forRows.getPixels(profilePixels, 0, forRows.width, 0, 0, forRows.width, forRows.height)
        LetterboxDetector.profile(profilePixels, forRows.width, forRows.height, true, rows)
        forColumns.getPixels(profilePixels, 0, forColumns.width, 0, 0, forColumns.width, forColumns.height)
        LetterboxDetector.profile(profilePixels, forColumns.width, forColumns.height, false, columns)
        // The same profiles again are no new frame (a paused game): DELOS for Apple samples new frames only
        val hash = rows.contentHashCode() * 31 + columns.contentHashCode()
        if (hash == lastProfiles) return
        lastProfiles = hash
        if (!detector.sample(rows, columns)) return
        val now = SystemClock.uptimeMillis()
        trim.move(detector.inset, now, reducedMotion)
        if (!ensureWindow()) return
        draw()
        if (trim.moving(now)) animateNext()
    }

    /** A copy arrived: a new frame moves the fill on. */
    private fun onCopy(target: Bitmap, style: AmbientSettings.Style) {
        if (!active || style != settings.style) return
        val w = target.width
        val h = target.height
        target.getPixels(pixels, 0, w, 0, 0, w, h)
        val hash = pixels.contentHashCode()
        if (copiedStyle == style && hash == lastHash && w == copyWidth && h == copyHeight) return
        lastHash = hash
        copyWidth = w
        copyHeight = h
        copiedStyle = style
        if (!ensureWindow()) return
        when (style) {
            AmbientSettings.Style.BLUR -> copyTexture.upload(target)
            AmbientSettings.Style.GLOW -> stepGlow(w, h)
        }
        draw()
    }

    /** Glow, steps 1–5 for a new frame: the kept part's bands' colours into [AmbientGlow]; its own time moves with the frames. */
    private fun stepGlow(w: Int, h: Int) {
        val now = SystemClock.uptimeMillis()
        val (content, shown) = content(now) ?: return
        val bars = bars(content) ?: return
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
        glow.step(AmbientGeometry.bandProfiles(pixels, w, h, slices, bars.topAndBottom, shown),
            if (lastStep == 0L) 0f else (now - lastStep) / 1000f)
        lastStep = now
    }

    private fun blurCrop(picture: AmbientRect): AmbientRect = AmbientGeometry.blurCrop(picture.width, picture.height,
        width.toFloat(), height.toFloat(), AmbientGlow.margin(settings.blur, AmbientGeometry.scale(width.toFloat(), height.toFloat())))

    /** The bars drawn from the newest copy (black until there is one) around the kept part of the picture, and shown. */
    private fun draw() {
        val p = programs ?: return
        val (picture, shown) = content(SystemClock.uptimeMillis()) ?: return
        val bars = bars(picture)
        if (bars == null) {
            // Nothing to fill: the window is cleared once and left so
            if (!blank) {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
                GLES30.glViewport(0, 0, width, height)
                GLES30.glClearColor(0f, 0f, 0f, 0f)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
                if (!EGL14.eglSwapBuffers(display, window)) LimeLog.warning("Ambient: swap failed " + EGL14.eglGetError())
                blank = true
            }
            return
        }
        blank = false
        val w = width.toFloat()
        val h = height.toFloat()
        val scale = AmbientGeometry.scale(w, h)
        // The layer the bars show and the part of it that lies under the whole screen
        val layer: Target?
        val crop: AmbientRect
        val saturation: Float
        when (settings.style) {
            AmbientSettings.Style.BLUR -> {
                crop = AmbientGeometry.within(shown, blurCrop(picture))
                saturation = AmbientSettings.BLUR_SATURATION
                layer = if (copiedStyle == AmbientSettings.Style.BLUR) {
                    blurred.ensure(copyWidth, copyHeight)
                    spare.ensure(copyWidth, copyHeight)
                    blur(p, copyTexture, blurred, settings.blur * scale / AmbientGeometry.BLUR_DIVISOR)
                    blurred
                } else null
            }
            AmbientSettings.Style.GLOW -> {
                crop = AmbientRect(0f, 0f, 1f, 1f)
                saturation = 1f
                val glow = glow
                layer = if (copiedStyle == AmbientSettings.Style.GLOW && glow != null) {
                    val fw = (width + AmbientGeometry.GLOW_DIVISOR - 1) / AmbientGeometry.GLOW_DIVISOR
                    val fh = (height + AmbientGeometry.GLOW_DIVISOR - 1) / AmbientGeometry.GLOW_DIVISOR
                    field.ensure(fw, fh)
                    fieldSpare.ensure(fw, fh)
                    drawField(p, glow, bars, picture, AmbientGlow.margin(settings.blur, scale))
                    blur(p, field, field, AmbientGlow.SOFTNESS * settings.blur * scale / AmbientGeometry.GLOW_DIVISOR)
                    field
                } else null
            }
        }
        // Clear where the picture shows: the stream's surface is seen through the window there
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        val rects = bars.rectangles(w, h).mapNotNull { rect ->
            val x = rect.x.roundToInt()
            val y = rect.y.roundToInt()
            val rw = (rect.x + rect.width).roundToInt() - x
            val rh = (rect.y + rect.height).roundToInt() - y
            if (rw <= 0 || rh <= 0) null else intArrayOf(x, y, rw, rh)
        }
        if (layer != null) {
            GLES30.glUseProgram(p.composite)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, layer.texture)
            GLES30.glUniform1i(p.compositeLayer, 0)
            GLES30.glUniform1f(p.compositeOpacity, settings.opacity / 100f)
            GLES30.glUniform1f(p.compositeSaturation, saturation)
            GLES30.glUniform1f(p.compositeFlip, 1f)
            for ((x, y, rw, rh) in rects) {
                // GL counts rows from the bottom; the layer's coordinates run from the screen's top
                GLES30.glViewport(x, height - y - rh, rw, rh)
                GLES30.glUniform4f(p.compositeCrop, crop.x + x / w * crop.width, crop.y + y / h * crop.height,
                    rw / w * crop.width, rh / h * crop.height)
                GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            }
        } else {
            // No copy yet: the bars stay black
            GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            for ((x, y, rw, rh) in rects) {
                GLES30.glScissor(x, height - y - rh, rw, rh)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            }
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
        }
        if (!EGL14.eglSwapBuffers(display, window)) LimeLog.warning("Ambient: swap failed " + EGL14.eglGetError())
    }

    /** Glow, step 6: each slice's lobe of the two edges that face bars, additive over black, at 1/4 of the screen's size. */
    private fun drawField(p: Programs, glow: AmbientGlow, bars: AmbientBars, picture: AmbientRect, margin: Float) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, field.framebuffer)
        GLES30.glViewport(0, 0, field.width, field.height)
        GLES30.glUseProgram(p.glow)
        GLES30.glUniform4f(p.glowCrop, 0f, 0f, 1f, 1f)
        GLES30.glUniform1f(p.glowFlip, 0f)
        GLES30.glUniform2f(p.glowSize, width.toFloat(), height.toFloat())
        GLES30.glUniform4f(p.glowViewport, picture.x, picture.y, picture.width, picture.height)
        GLES30.glUniform1f(p.glowTopAndBottom, if (bars.topAndBottom) 1f else 0f)
        GLES30.glUniform1i(p.glowCount, glow.slices)
        GLES30.glUniform1f(p.glowTime, time)
        GLES30.glUniform1f(p.glowMargin, margin)
        GLES30.glUniform2f(p.glowBars, bars.first, bars.second)
        GLES30.glUniform2f(p.glowSeeds, AmbientGlow.SEED_FIRST, AmbientGlow.SEED_SECOND)
        AmbientGeometry.sliceData(glow, sliceData)
        GLES30.glUniform4fv(p.glowSlices, AmbientGeometry.sliceDataLength(glow.slices) / 4, sliceData, 0)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
    }

    /** A two-pass Gaussian blur of [from] (standard deviation [sigma] texels), through [spare], into [into] (its size). */
    private fun blur(p: Programs, from: Target, into: Target, sigma: Float) {
        val kernel = AmbientGeometry.blurKernel(sigma)
        val via = if (into === field) fieldSpare else this.spare
        GLES30.glUseProgram(p.blur)
        GLES30.glUniform4f(p.blurCrop, 0f, 0f, 1f, 1f)
        GLES30.glUniform1f(p.blurFlip, 0f)
        GLES30.glUniform1f(p.blurSigma, kernel[0])
        GLES30.glUniform1i(p.blurRadius, kernel[1].toInt())
        GLES30.glUniform1i(p.blurSource, 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        for ((input, target, horizontal) in listOf(Triple(from, via, true), Triple(via, into, false))) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, target.framebuffer)
            GLES30.glViewport(0, 0, target.width, target.height)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, input.texture)
            GLES30.glUniform2f(p.blurStep, if (horizontal) 1f / input.width else 0f, if (horizontal) 0f else 1f / input.height)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        }
    }

    /** The EGL context and a window surface on [output], made when missing; false (and the fill off) when GL cannot run. */
    private fun ensureWindow(): Boolean {
        if (window != null) return true
        val texture = output ?: return false
        try {
            if (context == null) createContext()
            texture.setDefaultBufferSize(width, height)
            val surface = EGL14.eglCreateWindowSurface(display, config, texture, intArrayOf(EGL14.EGL_NONE), 0)
            check(surface != null && surface != EGL14.EGL_NO_SURFACE) { "window surface " + EGL14.eglGetError() }
            window = surface
            check(EGL14.eglMakeCurrent(display, surface, surface, context)) { "make current " + EGL14.eglGetError() }
            if (programs == null) programs = Programs()
            return true
        } catch (e: RuntimeException) {
            LimeLog.warning("Ambient: GL unavailable, the bars stay black: " + e.message)
            failed = true
            releaseWindow()
            releaseContext()
            return false
        }
    }

    private fun createContext() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "EGL init" }
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, EGL14.EGL_NONE),
            0, configs, 0, 1, count, 0) && count[0] > 0) { "EGL config" }
        config = configs[0]
        val made = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        check(made != null && made != EGL14.EGL_NO_CONTEXT) { "EGL context " + EGL14.eglGetError() }
        context = made
    }

    private fun releaseWindow() {
        blank = false
        val surface = window ?: return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, context)
        EGL14.eglDestroySurface(display, surface)
        window = null
    }

    private fun releaseContext() {
        val display = display ?: return
        if (context != null) {
            // The GL objects go with the context
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroyContext(display, context)
        }
        EGL14.eglTerminate(display)
        programs = null
        for (target in listOf(copyTexture, spare, blurred, field, fieldSpare)) target.forget()
        copiedStyle = null
        context = null
        this.display = null
    }

    /** A texture that can be drawn into, made again when its size changes. */
    private class Target {
        var texture = 0
        var framebuffer = 0
        var width = 0
        var height = 0

        fun ensure(w: Int, h: Int) {
            if (texture != 0 && w == width && h == height) return
            allocate(w, h)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
            attach()
        }

        fun upload(bitmap: Bitmap) {
            if (texture != 0 && bitmap.width == width && bitmap.height == height) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
                GLUtils.texSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, bitmap)
                return
            }
            allocate(bitmap.width, bitmap.height)
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        }

        private fun allocate(w: Int, h: Int) {
            delete()
            val id = IntArray(1)
            GLES30.glGenTextures(1, id, 0)
            texture = id[0]
            width = w
            height = h
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        }

        private fun attach() {
            val id = IntArray(1)
            GLES30.glGenFramebuffers(1, id, 0)
            framebuffer = id[0]
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture, 0)
        }

        private fun delete() {
            if (texture != 0) GLES30.glDeleteTextures(1, intArrayOf(texture), 0)
            if (framebuffer != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(framebuffer), 0)
            forget()
        }

        /** The context that held them is gone. */
        fun forget() {
            texture = 0
            framebuffer = 0
            width = 0
            height = 0
        }
    }

    /** The three programs and their uniforms. */
    private class Programs {
        val blur = link(BLUR)
        val blurCrop = GLES30.glGetUniformLocation(blur, "crop")
        val blurFlip = GLES30.glGetUniformLocation(blur, "flipY")
        val blurSource = GLES30.glGetUniformLocation(blur, "source")
        val blurStep = GLES30.glGetUniformLocation(blur, "stepUv")
        val blurSigma = GLES30.glGetUniformLocation(blur, "sigma")
        val blurRadius = GLES30.glGetUniformLocation(blur, "radius")
        val glow = link(GLOW)
        val glowCrop = GLES30.glGetUniformLocation(glow, "crop")
        val glowFlip = GLES30.glGetUniformLocation(glow, "flipY")
        val glowSize = GLES30.glGetUniformLocation(glow, "size")
        val glowViewport = GLES30.glGetUniformLocation(glow, "viewport")
        val glowTopAndBottom = GLES30.glGetUniformLocation(glow, "topAndBottom")
        val glowCount = GLES30.glGetUniformLocation(glow, "count")
        val glowTime = GLES30.glGetUniformLocation(glow, "time")
        val glowMargin = GLES30.glGetUniformLocation(glow, "margin")
        val glowBars = GLES30.glGetUniformLocation(glow, "bars")
        val glowSeeds = GLES30.glGetUniformLocation(glow, "seeds")
        val glowSlices = GLES30.glGetUniformLocation(glow, "slices")
        val composite = link(COMPOSITE)
        val compositeCrop = GLES30.glGetUniformLocation(composite, "crop")
        val compositeFlip = GLES30.glGetUniformLocation(composite, "flipY")
        val compositeLayer = GLES30.glGetUniformLocation(composite, "layer")
        val compositeOpacity = GLES30.glGetUniformLocation(composite, "opacity")
        val compositeSaturation = GLES30.glGetUniformLocation(composite, "saturation")

        private fun link(fragment: String): Int {
            val program = GLES30.glCreateProgram()
            val vertex = compile(GLES30.GL_VERTEX_SHADER, VERTEX)
            val pixel = compile(GLES30.GL_FRAGMENT_SHADER, fragment)
            GLES30.glAttachShader(program, vertex)
            GLES30.glAttachShader(program, pixel)
            GLES30.glLinkProgram(program)
            GLES30.glDeleteShader(vertex)
            GLES30.glDeleteShader(pixel)
            val ok = IntArray(1)
            GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, ok, 0)
            check(ok[0] != 0) { "link: " + GLES30.glGetProgramInfoLog(program) }
            return program
        }

        private fun compile(type: Int, source: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)
            val ok = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "compile: " + GLES30.glGetShaderInfoLog(shader) }
            return shader
        }
    }

    companion object {
        /**
         * The copies of the picture are at least this far apart (about 30 a second): the fill is blurred or smoothed over a few
         * hundred milliseconds, and each copy is a small GPU read of the stream's surface. Android only; DELOS for Apple reads
         * every frame inside its own renderer.
         */
        const val SAMPLE_INTERVAL_MS = 33L

        /** While the letterbox trim eases, the fill is drawn again this often (a 60 Hz display's frame). */
        const val ANIMATION_FRAME_MS = 16L

        /** The letterbox sample's copies are at most this long (pixels of the picture on the screen). */
        private const val MAXIMUM_PROFILE = 3840

        /** How long the UI thread waits for the fill to let its TextureView's surface go. */
        private const val RELEASE_WAIT_MS = 500L

        private const val EGL_OPENGL_ES3_BIT = 0x40

        /** One strip over the viewport; `uv` runs over [crop] of the source, from its top (the composite flips the window's rows). */
        private const val VERTEX = "#version 300 es\n" +
            "uniform vec4 crop; uniform float flipY; out highp vec2 uv;\n" +
            "void main() { vec2 p = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1));\n" +
            "  gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);\n" +
            "  uv = crop.xy + vec2(p.x, flipY > 0.5 ? 1.0 - p.y : p.y) * crop.zw; }\n"

        /** One direction of a Gaussian blur (CSS `blur()`: the radius is the standard deviation), clamped at the texture's edges. */
        private const val BLUR = "#version 300 es\n" +
            "precision highp float;\n" +
            "in highp vec2 uv; out vec4 color;\n" +
            "uniform sampler2D source; uniform vec2 stepUv; uniform float sigma; uniform int radius;\n" +
            "void main() {\n" +
            "  vec3 sum = texture(source, uv).rgb; float total = 1.0; float k = -0.5 / (sigma * sigma);\n" +
            // Two texels per sample: the linear filter weighs the pair
            "  for (int i = 1; i <= radius; i += 2) {\n" +
            "    float w0 = exp(float(i * i) * k); float w1 = exp(float((i + 1) * (i + 1)) * k); float w = w0 + w1;\n" +
            "    vec2 offset = stepUv * (float(i) + w1 / w);\n" +
            "    sum += (texture(source, uv + offset).rgb + texture(source, uv - offset).rgb) * w; total += 2.0 * w;\n" +
            "  }\n" +
            "  color = vec4(sum / total, 1.0);\n" +
            "}\n"

        /**
         * Glow, step 6 (AmbientGlow.lobe computes the same): each slice of each edge that faces a bar draws one soft elliptical
         * lobe anchored at its own place on the edge; only the ±8 slices around the pixel's place along the edge can reach it.
         * Each edge lights only its own half of the screen. Exposure: the brightest channel m becomes 1 − e^(−1.6 m) and the
         * others follow it, so faint light is lifted and light that adds up past full rolls off with its hue kept.
         * `slices`: colour in rgb and strength in a per slice of edge 0 then edge 1; then the flares, four to an entry.
         */
        private const val GLOW = "#version 300 es\n" +
            "precision highp float;\n" +
            "in highp vec2 uv; out vec4 color;\n" +
            "uniform vec2 size; uniform vec4 viewport; uniform float topAndBottom; uniform int count; uniform float time;\n" +
            "uniform float margin; uniform vec2 bars; uniform vec2 seeds; uniform vec4 slices[160];\n" +
            "float ambientNoise(float x, float t, float seed) {\n" +
            "  return 0.5 * sin(x * 0.9 + t * 0.23 + seed) + 0.3 * sin(x * 2.3 - t * 0.41 + seed * 1.7)\n" +
            "    + 0.2 * sin(x * 4.1 + t * 0.67 + seed * 2.9);\n" +
            "}\n" +
            // AmbientGlow.FALLOFF_STOPS: 0 → 1, 0.25 → 0.75, 0.6 → 0.35, 1 → 0
            "float ambientFalloff(float r) {\n" +
            "  if (r <= 0.25) return 1.0 - 0.25 * r / 0.25;\n" +
            "  if (r <= 0.6) return 0.75 - 0.4 * (r - 0.25) / 0.35;\n" +
            "  if (r < 1.0) return 0.35 * (1.0 - (r - 0.6) / 0.4);\n" +
            "  return 0.0;\n" +
            "}\n" +
            "void main() {\n" +
            "  vec2 p = uv * size; bool tb = topAndBottom > 0.5;\n" +
            "  float slice = (tb ? viewport.z : viewport.w) / float(count);\n" +
            "  float start = tb ? viewport.x : viewport.y; float along = tb ? p.x : p.y;\n" +
            "  int centre = int(floor((along - start) / slice));\n" +
            "  vec3 light = vec3(0.0);\n" +
            "  bool firstHalf = (tb ? p.y : p.x) < (tb ? viewport.y + 0.5 * viewport.w : viewport.x + 0.5 * viewport.z);\n" +
            "  for (int e = 0; e < 2; e++) {\n" +
            "    float bar = e == 0 ? bars.x : bars.y;\n" +
            "    if (bar <= 0.0 || (e == 0) != firstHalf) continue;\n" +
            "    float reachBase = bar + margin; float seed = e == 0 ? seeds.x : seeds.y;\n" +
            "    float edgeLine = tb ? (e == 0 ? viewport.y : viewport.y + viewport.w) : (e == 0 ? viewport.x : viewport.x + viewport.z);\n" +
            "    for (int i = max(0, centre - 8); i <= min(count - 1, centre + 8); i++) {\n" +
            "      vec4 s = slices[e * count + i]; float strength = s.a;\n" +
            "      if (strength < 0.01) continue;\n" +
            "      int k = e * count + i; vec4 f = slices[2 * count + k / 4]; int c = k - 4 * (k / 4);\n" +
            "      float flare = c == 0 ? f.x : c == 1 ? f.y : c == 2 ? f.z : f.w;\n" +
            "      float x = float(i); float pulse = 1.0 + 0.05 * sin(time * 2.1 + x * 0.7);\n" +
            "      float reach = reachBase * (0.45 + 1.22 * pow(strength, 0.6))\n" +
            "        * (1.0 + 0.25 * ambientNoise(x * 0.21, time, seed) + 0.35 * flare) * pulse;\n" +
            "      float halfWidth = slice * (1.8 + 1.4 * strength) * (1.0 + 0.25 * ambientNoise(x * 0.3, time * 0.8, seed + 5.0));\n" +
            "      float intensity = min(1.0, 2.6 * (slice / halfWidth) * pow(strength, 0.6) * (1.0 + 0.3 * flare));\n" +
            "      float tilt = 0.25 * ambientNoise(x * 0.25, time * 0.6, seed + 3.0);\n" +
            "      float position = start + (x + 0.5) * slice;\n" +
            "      vec2 anchor = tb ? vec2(position, edgeLine) : vec2(edgeLine, position);\n" +
            "      vec2 d = p - anchor; float co = cos(tilt); float sn = sin(tilt);\n" +
            "      vec2 local = vec2(co * d.x + sn * d.y, -sn * d.x + co * d.y);\n" +
            "      vec2 axes = tb ? vec2(halfWidth, reach) : vec2(reach, halfWidth);\n" +
            "      light += s.rgb * intensity * ambientFalloff(length(local / axes));\n" +
            "    }\n" +
            "  }\n" +
            "  float m = max(light.r, max(light.g, light.b));\n" +
            "  color = vec4(m > 0.0 ? light * ((1.0 - exp(-1.6 * m)) / m) : light, 1.0);\n" +
            "}\n"

        /** The fill drawn into one bar: the layer with Blur's colour lift and the opacity, over black. */
        private const val COMPOSITE = "#version 300 es\n" +
            "precision highp float;\n" +
            "in highp vec2 uv; out vec4 color;\n" +
            "uniform sampler2D layer; uniform float opacity; uniform float saturation;\n" +
            "void main() {\n" +
            "  vec3 rgb = texture(layer, uv).rgb;\n" +
            // CSS saturate(): away from the colour's luminance
            "  float luma = dot(rgb, vec3(0.2126, 0.7152, 0.0722));\n" +
            "  rgb = clamp(mix(vec3(luma), rgb, saturation), 0.0, 1.0);\n" +
            "  color = vec4(rgb * opacity, 1.0);\n" +
            "}\n"
    }
}
