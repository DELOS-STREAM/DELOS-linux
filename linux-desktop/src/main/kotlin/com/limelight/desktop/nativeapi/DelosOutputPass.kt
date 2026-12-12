// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import com.limelight.binding.video.LinuxDelosOutput
import org.jetbrains.skia.BackendRenderTarget
import org.jetbrains.skia.BackendTexture
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.jetbrains.skia.SurfaceColorFormat
import org.jetbrains.skia.SurfaceOrigin
import kotlin.math.roundToInt

/**
 * The DELOS output ([LinuxDelosOutput]: DELOS Pearl, Sharpen only) inside the DELOS window's Skia draw. The stage's GL passes run
 * at once in the window's context, before Skia flushes the frame's own drawing, so Skia then draws their result into the picture's
 * place like any image, with a bilinear resample (Android's `supersample_present.frag`). A GPU slot goes in as it is; the 4:2:0
 * planes are first turned into colour by Skia, into a texture of the pass's own. DELOS Tide's schedule gets each draw's refresh: the
 * window's estimate of the refresh a draw is shown at ([presents], [WindowFramePacer]) and the display's period. Drawing thread only.
 */
internal class DelosOutputPass(val stage: LinuxDelosOutput, private val presents: com.limelight.binding.video.LinuxPresentTimes) {
    // The stage's output adopted by a Skia image (which deletes it when closed)
    private var image: Image? = null
    private var imageTexture = 0
    private var imageContext: DirectContext? = null
    // The planes' colour: a texture and framebuffer of this pass, which Skia draws into as a borrowed render target
    private var planesTexture = 0
    private var planesFramebuffer = 0
    private var planesSurface: Surface? = null
    private var planesWidth = 0
    private var planesHeight = 0
    private var planesPicture = -1L
    private var glContext = 0L

    /**
     * Draws [frame]'s picture, the window GL's texture [texture] with its top row first, through the stage into [destination] on
     * [canvas]. False when the stage is off or stopped (draw the picture directly).
     */
    fun drawTexture(canvas: Canvas, context: DirectContext, texture: Int, frame: PresentedVideoFrame, destination: Rect): Boolean {
        stage.place(frame.width, frame.height, destination.width.roundToInt(), destination.height.roundToInt())
        if (!stage.active) return false
        val current = NativeVideoFrames.currentGlContext()
        if (current != glContext) {
            dropImages()
            glContext = current
        }
        releasePending(current)
        val now = System.nanoTime()
        // The refresh this draw shows on: the window's estimate when it swaps without vsync, else the draw's own time
        val present = presents.estimate?.applyAsLong(now) ?: now
        val refreshHz = presents.refreshHz.takeIf { it > 0f } ?: WindowPacingMode.displayRefreshHz().toFloat()
        val output = try {
            stage.render(texture, frame.width, frame.height, false, destination.width.roundToInt(), destination.height.roundToInt(),
                frame.presentationId, current, frame.presentationTimeUs * 1000L, present, (1e9 / refreshHz).toLong())
        } finally {
            // The passes used the context's GL directly: Skia must not trust its cached GL state
            context.resetGLAll()
        }
        if (output == null) return false
        val picture = imageOf(context, output) ?: return false
        canvas.drawImageRect(picture, Rect.makeWH(output.width.toFloat(), output.height.toFloat()), destination, LINEAR, null, true)
        return true
    }

    /**
     * The 4:2:0 path: [drawColour] draws [frame]'s colour at the stream's size into a texture of this pass (once per picture), which
     * then goes through the stage like a GPU slot. False when the stage is off or stopped, or the texture cannot be made.
     */
    fun drawPlanes(canvas: Canvas, context: DirectContext, frame: PresentedVideoFrame, destination: Rect, drawColour: (Canvas) -> Boolean): Boolean {
        stage.place(frame.width, frame.height, destination.width.roundToInt(), destination.height.roundToInt())
        if (!stage.active) return false
        val surface = planesSurface(context, frame.width, frame.height) ?: return false
        if (planesPicture != frame.presentationId) {
            if (!drawColour(surface.canvas)) return false
            surface.flushAndSubmit()
            planesPicture = frame.presentationId
        }
        return drawTexture(canvas, context, planesTexture, frame, destination)
    }

    private fun planesSurface(context: DirectContext, width: Int, height: Int): Surface? {
        val current = NativeVideoFrames.currentGlContext()
        if (planesSurface != null && planesWidth == width && planesHeight == height && current == glContext) return planesSurface
        return runCatching {
            if (current != glContext) {
                dropImages()
                glContext = current
            }
            releasePlanes()
            planesTexture = LinuxGl.glGenTexture()
            LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, planesTexture)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MIN_FILTER, LinuxGl.GL_LINEAR)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MAG_FILTER, LinuxGl.GL_LINEAR)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_WRAP_S, LinuxGl.GL_CLAMP_TO_EDGE)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_WRAP_T, LinuxGl.GL_CLAMP_TO_EDGE)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MAX_LEVEL, 0)
            LinuxGl.glTexImage2D(LinuxGl.GL_TEXTURE_2D, 0, LinuxGl.GL_RGBA8, width, height, LinuxGl.GL_RGBA, LinuxGl.GL_UNSIGNED_BYTE)
            planesFramebuffer = LinuxGl.glGenFramebuffer()
            LinuxGl.glBindFramebuffer(LinuxGl.GL_FRAMEBUFFER, planesFramebuffer)
            LinuxGl.glFramebufferTexture2D(LinuxGl.GL_FRAMEBUFFER, LinuxGl.GL_COLOR_ATTACHMENT0, LinuxGl.GL_TEXTURE_2D, planesTexture, 0)
            check(LinuxGl.glCheckFramebufferStatus(LinuxGl.GL_FRAMEBUFFER) == LinuxGl.GL_FRAMEBUFFER_COMPLETE) { "planes framebuffer" }
            context.resetGLAll()
            // Top-left origin: Skia's first row is the texture's first, as in a GPU slot
            val target = BackendRenderTarget.makeGL(width, height, 0, 0, planesFramebuffer, LinuxGl.GL_RGBA8)
            Surface.makeFromBackendRenderTarget(context, target, SurfaceOrigin.TOP_LEFT, SurfaceColorFormat.RGBA_8888, null, null)
                .also {
                    planesSurface = it
                    planesWidth = width
                    planesHeight = height
                    planesPicture = -1L
                }
        }.onFailure { context.resetGLAll() }.getOrNull()
    }

    // The window's own copy of the stage's picture: a texture adopted by a Skia image (which deletes it when closed); the stage's
    // textures stay the stage's (its output, Tide's ring), so the image never owns them
    private var copiedTexture = 0
    private var copiedVersion = -1L

    /** The Skia image showing [output]: copied into the window's own texture when its content changed (a GPU copy, no CPU). */
    private fun imageOf(context: DirectContext, output: LinuxDelosOutput.Output): Image? {
        val current = image?.takeIf { imageContext === context && it.width == output.width && it.height == output.height }
        val picture = current ?: run {
            image?.close()
            image = null
            val texture = LinuxGl.glGenTexture()
            LinuxGl.glBindTexture(LinuxGl.GL_TEXTURE_2D, texture)
            LinuxGl.glTexParameteri(LinuxGl.GL_TEXTURE_2D, LinuxGl.GL_TEXTURE_MAX_LEVEL, 0)
            LinuxGl.glTexStorage2D(LinuxGl.GL_TEXTURE_2D, 1, LinuxGl.GL_RGBA8, output.width, output.height)
            context.resetGLAll()
            val adopted = runCatching {
                BackendTexture.makeGL(width = output.width, height = output.height, isMipmapped = false, textureId = texture,
                    textureTarget = LinuxGl.GL_TEXTURE_2D, textureFormat = LinuxGl.GL_RGBA8).use { backend ->
                    Image.adoptTextureFrom(context, backend, SurfaceOrigin.TOP_LEFT, ColorType.RGBA_8888)
                }
            }.getOrNull() ?: run { LinuxGl.glDeleteTexture(texture); return null }
            image = adopted
            imageContext = context
            imageTexture = texture
            copiedVersion = -1L
            adopted
        }
        if (copiedTexture != output.texture || copiedVersion != output.version) {
            LinuxGl.glCopyImageSubData(output.texture, LinuxGl.GL_TEXTURE_2D, imageTexture, LinuxGl.GL_TEXTURE_2D, output.width, output.height)
            context.resetGLAll()
            copiedTexture = output.texture
            copiedVersion = output.version
        }
        return picture
    }

    private fun dropImages() {
        image?.close()
        image = null
        imageTexture = 0
        imageContext = null
        copiedTexture = 0
        copiedVersion = -1L
        planesSurface?.close()
        planesSurface = null
    }

    private fun releasePlanes() {
        planesSurface?.close()
        planesSurface = null
        if (planesFramebuffer != 0) LinuxGl.glDeleteFramebuffer(planesFramebuffer)
        if (planesTexture != 0) LinuxGl.glDeleteTexture(planesTexture)
        planesFramebuffer = 0
        planesTexture = 0
    }

    /**
     * Frees everything, on the drawing thread when the video goes. The GL objects are deleted at once when their context is current,
     * else at the next draw of any stream in that context.
     */
    fun release() {
        dropImages()
        val current = NativeVideoFrames.currentGlContext()
        val context = glContext
        val releaseNow = {
            releasePlanes()
            stage.release()
        }
        if (context == 0L || current == context) runCatching(releaseNow) else synchronized(pending) { pending += context to releaseNow }
        glContext = 0L
    }

    companion object {
        private val LINEAR = FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE)

        // Releases waiting for their context to be current again
        private val pending = mutableListOf<Pair<Long, () -> Unit>>()

        private fun releasePending(current: Long) {
            val due = synchronized(pending) {
                pending.filter { it.first == current }.also { pending.removeAll(it) }
            }
            due.forEach { runCatching { it.second() } }
        }
    }
}
