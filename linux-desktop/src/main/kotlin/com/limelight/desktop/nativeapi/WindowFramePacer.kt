// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.nativeapi

import org.jetbrains.skia.Canvas
import org.jetbrains.skiko.SkiaLayer
import org.jetbrains.skiko.SkiaLayerProperties
import org.jetbrains.skiko.SkikoRenderDelegate
import java.awt.Window
import javax.swing.SwingUtilities

/**
 * The stream's frame pacing in the DELOS window. Lowest latency draws a decoded frame as soon as it arrives and leaves the display's
 * refresh to the compositor, which shows only the last frame drawn before it: a second frame for the same refresh is held for the next
 * one ([StreamPacing]), where Moonlight Qt's vsync swap makes it wait.
 *
 * Skiko swaps the window with vsync: on Linux the UI thread then blocks in the swap until the compositor has taken the frame,
 * about 9 ms of each 11 ms refresh at 90 Hz (measured on the Steam Deck under KWin), and a frame decoded in that time waits for it.
 * While the stream shows, the window swaps without waiting ([attach] gives its Skiko renderer vsync-off properties; Skiko then also
 * skips its frame limiter), so the UI thread draws a frame the moment it is decoded and the compositor shows the newest frame at
 * its refresh: the latch at the vsync is the compositor's. Which picture each draw shows, and how long a draw without a new picture
 * (the menu's animation, the statistics) waits for one, is the stream's shared pacing ([StreamPacing], [PacedDraws]), the very one
 * the HDR stream window runs ([HdrFramePacer]). DELOS Tide adds its draws: one for each generated step at the time the DELOS output plans
 * it ([com.limelight.binding.video.LinuxDelosOutput.nextDrawNanos]), without waiting for a decoded frame first. [detach] restores
 * the window.
 */
class WindowFramePacer(private val renderer: FfmpegVideoRenderer, private val log: (String) -> Unit) {
    private class Attachment(val layer: SkiaLayer, val delegate: SkikoRenderDelegate, val glRenderer: Any?, val properties: SkiaLayerProperties?)

    private var attachments: List<Attachment> = emptyList()
    private val draws = PacedDraws(renderer.pacing)
    private var tried = false
    private val scheduledRedraw = androidx.compose.runtime.mutableIntStateOf(0)
    private val redrawTimer by lazy {
        javax.swing.Timer(0) { scheduledRedraw.intValue++ }.apply { isRepeats = false }
    }

    internal fun drawableFrame(): PresentedVideoFrame? {
        // Track the redraw requested at a queued frame's deadline or for DELOS Tide's next generated step
        scheduledRedraw.intValue
        return draws.picture()
    }

    internal fun pictureDrawn() {
        val queued = draws.drawn()
        // DELOS Tide: the window draws once more for each generated step, just after the refresh before the step's own (its picture
        // stays the newest decoded one; the stage shows the step whose refresh the draw lands in)
        val step = renderer.delosOutput?.nextDrawNanos()?.takeIf { it > 0L }
        val next = if (queued != null && step != null) minOf(queued, step) else queued ?: step ?: return redrawTimer.stop()
        val remaining = next - System.nanoTime()
        redrawTimer.initialDelay = ((remaining + 999_999L) / 1_000_000L).coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
        redrawTimer.restart()
    }

    /** On the UI thread, while the window draws the stream; once (later calls do nothing). */
    fun attach() {
        if (tried) return
        tried = true
        val layers = Window.getWindows().filter { it.isShowing }.flatMap { SkikoGlContext.layers(it).toList() }
        val refresh = WindowPacingMode.displayRefreshHz(layers.firstOrNull()?.let(SwingUtilities::getWindowAncestor))
        draws.clock(refresh)
        // DELOS_VIDEO_PACING=skiko keeps Skiko's own vsync swap and frame limiter, for comparison
        if ((System.getenv("DELOS_VIDEO_PACING") ?: System.getProperty("delos.video.pacing")) == "skiko") {
            log("Frame pacing: Skiko's vsync swap and frame limiter (DELOS_VIDEO_PACING=skiko)")
            return
        }
        attachments = layers.mapNotNull { layer ->
            val delegate = layer.renderDelegate ?: return@mapNotNull null
            val glRenderer = SkikoGlContext.openGlRenderers(layer).firstOrNull { it.javaClass.name == LINUX_GL_RENDERER }
            val properties = glRenderer?.let { swapWithoutVsync(it) }
            layer.renderDelegate = PacedDelegate(delegate)
            Attachment(layer, delegate, glRenderer, properties)
        }
        if (attachments.isEmpty()) return
        val vblank = draws.readVBlanks(DisplayVBlank.start(refresh))
        val swapping = attachments.any { it.properties != null }
        // The statistics' present times (LinuxPresentTimes): a window that swaps without vsync is shown by the compositor at the next
        // refresh after its swap, by the kernel's vblanks or else this refresh's timer; a vsync swap leaves no estimate
        if (swapping) {
            renderer.presents.refreshHz = refresh.toFloat()
            renderer.presents.estimate = java.util.function.LongUnaryOperator { swapped -> draws.presentAfter(swapped) }
        }
        log("Frame pacing: ${if (swapping) "the window swaps without waiting for vsync while the stream shows (the compositor shows the newest frame at its refresh)" else "the window keeps Skiko's swap (no Linux OpenGL renderer found)"}; " +
            "a frame without new video waits for one, at most until ${StreamPacing.SLACK_NANOS / 1_000_000} ms before the end of the next refresh (${if (vblank) "the display's DRM vblank" else "a $refresh Hz timer"})")
    }

    /** On the UI thread, when the stream's video leaves the window. */
    fun detach() {
        redrawTimer.stop()
        for (attachment in attachments) {
            if (attachment.layer.renderDelegate is PacedDelegate) attachment.layer.renderDelegate = attachment.delegate
            if (attachment.glRenderer != null && attachment.properties != null) runCatching { propertiesField(attachment.glRenderer)?.set(attachment.glRenderer, attachment.properties) }
        }
        attachments = emptyList()
        renderer.presents.estimate = null
        draws.stop()
    }

    private inner class PacedDelegate(private val delegate: SkikoRenderDelegate) : SkikoRenderDelegate {
        override fun onRender(canvas: Canvas, width: Int, height: Int, nanoTime: Long) {
            // The frame's time is when it really starts: an animation must not draw a moment it already left behind
            delegate.onRender(canvas, width, height, draws.beforeDraw(renderer.delosOutput?.stepDue(System.nanoTime()) == true))
        }
    }

    private companion object {
        const val LINUX_GL_RENDERER = "org.jetbrains.skiko.renderer.LinuxOpenGLRenderer"

        fun propertiesField(glRenderer: Any) =
            SkikoGlContext.fieldsOf(glRenderer).firstOrNull { it.type == SkiaLayerProperties::class.java }

        /** Gives Skiko's Linux GL renderer properties without vsync; returns its own to restore, null when that is not possible. */
        fun swapWithoutVsync(glRenderer: Any): SkiaLayerProperties? = runCatching {
            val field = propertiesField(glRenderer) ?: return null
            val own = field.get(glRenderer) as SkiaLayerProperties
            field.set(glRenderer, SkiaLayerProperties(
                isVsyncEnabled = false,
                isVsyncFramelimitFallbackEnabled = own.isVsyncFramelimitFallbackEnabled,
                frameBuffering = own.frameBuffering,
                renderApi = own.renderApi,
                adapterPriority = own.adapterPriority,
                gpuResourceCacheLimit = own.gpuResourceCacheLimit,
            ))
            own
        }.getOrNull()
    }
}
